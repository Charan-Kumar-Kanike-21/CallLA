package app.voxcall.phone;

import android.media.AudioAttributes;
import android.media.AudioManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

/** Announce outside the listening window. A stalled TTS engine must not block answering. */
final class CallerVoice {
    private final Vox app = Vox.app;
    private TextToSpeech tts;
    private boolean ready;
    private int generation;
    private Runnable pending, completed;

    static boolean select(TextToSpeech engine, VoiceLanguage lang) {
        try {
            if (engine.setLanguage(lang.locale) < 0) return false;
            Voice current = engine.getVoice();
            if (usable(current,lang)) return true;
            for (Voice v : engine.getVoices()) {
                if (usable(v,lang) && engine.setVoice(v) == TextToSpeech.SUCCESS) return true;
            }
        } catch (RuntimeException unavailable) { /* Some engines do not expose local voice data. */ }
        return false;
    }

    private static boolean usable(Voice voice, VoiceLanguage lang) {
        return voice != null && !voice.isNetworkConnectionRequired()
                && !voice.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                && voice.getLocale().getLanguage().equals(lang.locale.getLanguage());
    }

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
            VoiceLanguage lang = app.language();
            if (!select(tts,lang)) {
                app.message("Install a " + lang.name + " voice in Android text-to-speech settings.");
                finish(id);
                return;
            }
            String text = lang.announcement(session.name,session.number);
            if (tts.speak(text,TextToSpeech.QUEUE_FLUSH,null,String.valueOf(id)) == TextToSpeech.ERROR) finish(id);
        };
        app.main.postDelayed(() -> finish(id),5000);
        if (ready) {
            app.main.postDelayed(pending,220);
        } else if (tts == null) {
            tts = new TextToSpeech(app, result -> app.main.post(() -> {
                if (tts == null) return;
                if (result != TextToSpeech.SUCCESS) {
                    if (completed != null) app.message("Check Android text-to-speech in VoxCall Settings.");
                    tts.shutdown();
                    tts = null;
                    finish(generation);
                    return;
                }
                ready = true;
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
        if (ready && tts != null) tts.stop();
    }

    void close() {
        stop();
        if (tts != null) tts.shutdown();
        ready = false;
        tts = null;
    }
}
