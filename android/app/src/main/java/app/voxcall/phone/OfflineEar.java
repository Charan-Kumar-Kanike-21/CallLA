package app.voxcall.phone;

import android.content.Context;
import android.content.res.AssetManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.PowerManager;
import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.LibVosk;
import org.vosk.Model;
import org.vosk.Recognizer;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Serialized native model access. PCM exists only in a small in-memory buffer. */
final class OfflineEar {
    private static final int RATE = 16000;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Vox app = Vox.app;
    private volatile int generation;
    private Model model;

    private void unpack(AssetManager assets, String source, File dest) throws IOException {
        String[] entries = assets.list(source);
        if (entries == null) throw new IOException();
        if (entries.length > 0) {
            if (!dest.isDirectory() && !dest.mkdirs()) throw new IOException();
            for (String child : entries) unpack(assets,source + "/" + child,new File(dest,child));
        } else {
            try (InputStream input = assets.open(source); FileOutputStream output = new FileOutputStream(dest)) {
                byte[] buffer = new byte[65536];
                int n;
                while ((n = input.read(buffer)) != -1) output.write(buffer,0,n);
            }
        }
    }

    void prepare(Runnable ready, Runnable failed) {
        worker.execute(() -> {
            try {
                File dir = new File(app.getNoBackupFilesDir(),"vosk-en-0.15");
                File flag = new File(dir,"ready");
                if (!flag.isFile()) {
                    unpack(app.getAssets(),"model",dir);
                    if (!flag.createNewFile() && !flag.exists()) throw new IOException();
                }
                LibVosk.vosk_set_log_level(-1);
                model = new Model(dir.getAbsolutePath());
                app.main.post(ready);
            } catch (IOException | RuntimeException | LinkageError failure) { app.main.post(failed); }
        });
    }

    void stop() { generation++; }
    void close() {
        stop();
        worker.execute(() -> { if (model != null) model.close(); });
        worker.shutdown();
    }

    private void deliver(int id, Runnable action) {
        app.main.post(() -> { if (id == generation) action.run(); });
    }

    void start(Map<String,Command> grammar, Consumer<String> status, Consumer<Command> onCommand) {
        final int id = ++generation;
        worker.execute(() -> {
            if (id != generation) return;
            AudioRecord recorder = null;
            PowerManager.WakeLock lock = app.getSystemService(PowerManager.class)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"VoxCall:voice");
            JSONArray words = new JSONArray(grammar.keySet()).put("[unk]");
            try (Recognizer recognizer = new Recognizer(model,RATE,words.toString())) {
                recognizer.setWords(true);
                int min = AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
                if (min < 0 || id != generation) throw new IOException();
                recorder = new AudioRecord.Builder()
                        .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                        .setBufferSizeInBytes(Math.max(min * 2,8192)).build();
                recorder.startRecording();
                if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IOException();
                lock.acquire(30 * 60 * 1000L);
                short[] buffer = new short[1600];
                boolean blocked = false;
                int frames = 0;
                deliver(id, () -> status.accept("Listening on device"));
                while (generation == id) {
                    int n = recorder.read(buffer,0,buffer.length,AudioRecord.READ_BLOCKING);
                    if (n <= 0) throw new IOException();
                    if (++frames % 10 == 0) {
                        AudioRecordingConfiguration cfg = recorder.getActiveRecordingConfiguration();
                        boolean muted = cfg != null && cfg.isClientSilenced();
                        if (muted != blocked) {
                            blocked = muted;
                            recognizer.reset();
                            deliver(id, () -> status.accept(muted ? "Mic blocked · use call buttons" : "Listening on device"));
                        }
                    }
                    if (blocked || !recognizer.acceptWaveForm(buffer,n)) continue;
                    JSONObject result = new JSONObject(recognizer.getResult());
                    Command command = Command.match(grammar,result.optString("text",""));
                    if (command == null) continue;
                    JSONArray tokens = result.optJSONArray("result");
                    boolean clear = tokens != null && tokens.length() > 0;
                    for (int i=0; clear && i<tokens.length(); i++)
                        clear = tokens.getJSONObject(i).optDouble("conf",0) >= .75;
                    if (clear) deliver(id, () -> onCommand.accept(command));
                }
            } catch (Exception | LinkageError error) {
                deliver(id, () -> status.accept("Mic unavailable · use call buttons"));
            } finally {
                if (recorder != null) recorder.release();
                if (lock.isHeld()) lock.release();
            }
        });
    }
}
