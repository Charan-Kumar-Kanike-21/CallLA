package app.voxcall.phone;

import android.content.res.AssetManager;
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
import java.util.function.Consumer;

/** Serialized native model access. PCM exists only in a small in-memory buffer. */
final class OfflineEar extends MicInput {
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

    void close() {
        stop();
        worker.execute(() -> { if (model != null) model.close(); });
        worker.shutdown();
    }

    void start(Map<String,Command> grammar, Consumer<String> status, Consumer<Command> onCommand,
               Runnable onFailure) {
        final int id = ++generation;
        worker.execute(() -> {
            if (id != generation) return;
            JSONArray words = new JSONArray(grammar.keySet()).put("[unk]");
            try (Recognizer recognizer = new Recognizer(model,RATE,words.toString())) {
                recognizer.setWords(true);
                read(id,status,recognizer::reset,(buffer,n) -> {
                    if (!recognizer.acceptWaveForm(buffer,n)) return;
                    JSONObject result = new JSONObject(recognizer.getResult());
                    Command command = Command.match(grammar,result.optString("text",""));
                    if (command == null) return;
                    JSONArray tokens = result.optJSONArray("result");
                    boolean clear = tokens != null && tokens.length() > 0;
                    for (int i=0; clear && i<tokens.length(); i++)
                        clear = tokens.getJSONObject(i).optDouble("conf",0) >= .75;
                    if (clear) deliver(id, () -> onCommand.accept(command));
                });
            } catch (Exception | LinkageError error) {
                deliver(id,onFailure);
            }
        });
    }
}
