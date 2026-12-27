package app.voxcall.phone;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.PowerManager;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** One mic owner for both recognizers. Stop synchronously, release on the audio thread. */
abstract class MicInput {
    static final String LISTENING = "Listening on device";
    static final String BLOCKED = "No mic input · use call buttons";
    static final int RATE = 16000;
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    final Vox app = Vox.app;
    volatile int generation;
    private AudioRecord active;

    interface AudioSink { void accept(short[] pcm,int size) throws Exception; }

    synchronized void stop() {
        generation++;
        if (active != null) {
            try { active.stop(); } catch (IllegalStateException ignored) {}
            active = null;
        }
    }
    final void deliver(int id, Runnable action) {
        app.main.post(() -> { if (id == generation) action.run(); });
    }

    final void read(int id, Consumer<String> status, Runnable reset, AudioSink sink) throws Exception {
        AudioRecord recorder = null;
        PowerManager.WakeLock lock = app.getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"VoxCall:voice");
        try {
            int min = AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if (min < 0 || id != generation) throw new IOException();
            recorder = new AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(Math.max(min * 2,8192)).build();
            synchronized (this) {
                if (id != generation) return;
                recorder.startRecording();
                if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IOException();
                active = recorder;
            }
            lock.acquire(30 * 60 * 1000L);
            short[] buffer = new short[1600];
            boolean silenced = false;
            int frames = 0, zeroSamples = 0;
            String lastStatus = null;
            while (generation == id) {
                int n = recorder.read(buffer,0,buffer.length,AudioRecord.READ_BLOCKING);
                if (id != generation) return;
                if (n <= 0) throw new IOException();
                if (frames++ % 5 == 0) {
                    AudioRecordingConfiguration cfg = recorder.getActiveRecordingConfiguration();
                    silenced = cfg != null && cfg.isClientSilenced();
                }
                // Some devices return only digital zeros during a call without
                // marking this client silenced. Keep polling for real input.
                zeroSamples = Math.min(RATE * 2, zeroSamples + n);
                for (int i = 0; i < n; i++) if (buffer[i] != 0) { zeroSamples = 0; break; }
                boolean blocked = silenced || zeroSamples >= RATE * 2;
                if (!blocked && lastStatus == null && zeroSamples > 0) continue;
                String message = blocked ? BLOCKED : LISTENING;
                if (!message.equals(lastStatus)) {
                    if (lastStatus != null) reset.run();
                    lastStatus = message;
                    deliver(id, () -> status.accept(message));
                }
                if (!blocked) sink.accept(buffer,n);
            }
        } finally {
            synchronized (this) { if (active == recorder) active = null; }
            if (recorder != null) recorder.release();
            if (lock.isHeld()) lock.release();
        }
    }
}
