package app.voxcall.phone;

import android.media.AudioAttributes;
import android.media.AudioManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.util.Locale;

/** Announce outside the listening window. A stalled TTS engine must not block answering. */
final class CallerVoice {
    private final Vox app = Vox.app;
    private TextToSpeech tts;
    private boolean ready;
    private int generation;
    private Runnable pending, completed;

    void announce(PhoneService.Session session, Runnable done) {
        stop();
        if (session.silent || !app.prefs.getBoolean("announce",true)
                || app.getSystemService(AudioManager.class).getRingerMode() != AudioManager.RINGER_MODE_NORMAL) {
            done.run();
            return;
        }
        int id = generation;
        completed = done;
        pending = () -> {
            if (id != generation) return;
            String text = Command.announcement(session.name,session.number);
            if (tts.speak(text,TextToSpeech.QUEUE_FLUSH,null,String.valueOf(id)) == TextToSpeech.ERROR) finish(id);
        };
        app.main.postDelayed(() -> finish(id),5000);
        if (ready) {
            app.main.postDelayed(pending,220);
        } else if (tts == null) {
            tts = new TextToSpeech(app, result -> app.main.post(() -> {
                if (tts == null) return;
                if (result != TextToSpeech.SUCCESS) {
                    tts.shutdown();
                    tts = null;
                    finish(generation);
                    return;
                }
                ready = true;
                tts.setLanguage(Locale.US);
                tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String key) {}
                    @Override public void onDone(String key) { signal(key); }
                    @Override public void onError(String key) { signal(key); }
                    private void signal(String key) {
                        app.main.post(() -> { if (String.valueOf(generation).equals(key)) finish(generation); });
                    }
                });
                if (pending != null) app.main.postDelayed(pending,220);
            }));
        }
    }

    private void finish(int id) {
        if (id != generation || completed == null) return;
        Runnable callback = completed;
        stop();
        callback.run();
    }

    void stop() {
        generation++;
        pending = completed = null;
        if (ready) tts.stop();
    }

    void close() {
        stop();
        if (tts != null) tts.shutdown();
        ready = false;
        tts = null;
    }
}
