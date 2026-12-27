package app.voxcall.phone;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import static app.voxcall.phone.Ui.*;

/** Check the actual phone's local engines. Do not infer availability from a locale or a permission. */
final class VoiceSetup {
    private final Vox app = Vox.app;
    private final VoiceLanguage lang = app.language();
    private final Ui ui;
    private final Runnable changed;
    private TextToSpeech tts;
    private SpeechRecognizer checker;
    private AlertDialog dialog;
    private TextView pack;
    private ScrollView scroll;
    private int generation;
    private boolean voiceReady, closed;

    VoiceSetup(Ui ui,Runnable changed) { this.ui = ui; this.changed = changed; }

    void show() {
        int session = ++generation;
        scroll = new ScrollView(ui.a);
        LinearLayout form = ui.column();
        scroll.addView(form);
        form.setPadding(ui.dp(22),ui.dp(8),ui.dp(22),ui.dp(10));
        dialog = new AlertDialog.Builder(ui.a).setTitle(lang.label).setView(scroll)
                .setPositiveButton("Done",null).create();
        dialog.setOnDismissListener(d -> close());
        dialog.show();
        app.practice = this::close;

        ui.add(form,ui.text("Caller announcements",17,INK,true),0);
        TextView voice = ui.text("Checking installed voices…",14,MUTED,false);
        ui.add(form,voice,4);
        Button preview = ui.plain("Play a sample",() -> {
            if (voiceReady && tts != null) {
                if (tts.speak(lang.announcement("","42"),TextToSpeech.QUEUE_FLUSH,null,"preview") == TextToSpeech.ERROR)
                    voice.setText("Playback failed. Check Android voice data.");
            } else {
                try { ui.a.startActivity(new Intent("com.android.settings.TTS_SETTINGS")); }
                catch (RuntimeException e) {
                    try { ui.a.startActivity(new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)); }
                    catch (RuntimeException ignored) { app.message("Search Android Settings for text-to-speech."); }
                }
            }
        });
        preview.setEnabled(false);
        ui.add(form,preview,6);
        try {
            tts = new TextToSpeech(ui.a,status -> app.main.post(() -> {
                if (closed || session != generation) return;
                voiceReady = status == TextToSpeech.SUCCESS && CallerVoice.select(tts,lang);
                voice.setText(voiceReady ? lang.name + " voice installed"
                        : "Install a " + lang.name + " voice under Android text-to-speech.");
                preview.setText(voiceReady ? "Play a sample" : "Voice settings");
                preview.setEnabled(true);
            }));
        } catch (RuntimeException missing) {
            voice.setText("Install a text-to-speech engine.");
            preview.setText("Voice settings");
            preview.setEnabled(true);
        }

        ui.add(form,ui.text("Voice commands",17,INK,true),16);
        boolean english = lang == VoiceLanguage.ENGLISH;
        boolean taught = VoiceSamples.taughtOnly();
        pack = ui.text(english ? "English speech is built in." : "Checking offline speech…",14,MUTED,false);
        ui.add(form,pack,4);
        if (!english) {
            if (AndroidSpeech.available()) check(form);
            else pack.setText("Android offline speech is unavailable here. Teach your phrases below.");
            if (taught) {
                ui.add(form,ui.text("Using taught phrases only",14,GREEN,true),10);
                if (AndroidSpeech.available()) ui.add(form,ui.plain("Use Android speech",() -> {
                    VoiceSamples.usePatterns(false);
                    refresh();
                }),6);
            }
        }

        if (!app.granted(Manifest.permission.RECORD_AUDIO)) {
            ui.add(form,ui.text("Allow the microphone under Phone setup before testing or teaching commands.",14,MUTED,false),12);
            return;
        }

        if (english || AndroidSpeech.available() || taught) {
            ui.add(form,ui.plain("Test a command",() -> {
                if (tts != null) tts.stop();
                new VoicePractice(ui,this::refresh).test();
            }),8);
        }
        if (english) return;
        ui.add(form,ui.text("Teach your phrases",17,INK,true),18);
        ui.add(form,ui.text("Say each phrase twice, including any prefix or code. Once you teach a phrase, only taught commands work. Sound patterns stay on this phone. Recordings are discarded.",14,MUTED,false),5);
        boolean separate = !app.prefix().isEmpty();
        for (Command c : Command.values()) {
            int phase = Integer.lowestOneBit(c.phases);
            trainRow(form,c,phase);
            if (c == Command.DECLINE && separate) trainRow(form,c,Command.ACTIVE);
        }
        ui.add(form,ui.button("Delete " + lang.name + " patterns",PAPER,RED,() ->
                new AlertDialog.Builder(ui.a).setMessage("Remove all " + lang.name + " voice patterns from your phone?")
                    .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w) -> {
                        VoiceSamples.clear();
                        refresh();
                    }).show()),14);
    }

    private void trainRow(LinearLayout form,Command c,int phase) {
        LinearLayout row = ui.row();
        String label = c == Command.DECLINE && phase == Command.ACTIVE ? "Decline in call" : c.label;
        ui.flex(row,ui.text(label,14,INK,false),0);
        Button teach = ui.plain(VoiceSamples.has(c,phase) ? "Relearn" : "Teach",() -> {
            if (tts != null) tts.stop();
            new VoicePractice(ui,this::refresh).teach(c,phase);
        });
        teach.setContentDescription("Teach " + label);
        row.addView(teach);
        ui.add(form,row,8);
    }

    private boolean includes(List<String> values) {
        for (String s : values) {
            if (java.util.Locale.forLanguageTag(s.replace('_','-')).getLanguage().equals(lang.locale.getLanguage()))
                return true;
        }
        return false;
    }

    @android.annotation.TargetApi(33)
    private void check(LinearLayout form) {
        int session = generation;
        try {
            checker = SpeechRecognizer.createOnDeviceSpeechRecognizer(ui.a);
            Button download = ui.plain("Download " + lang.name + " speech",() -> {
                try {
                    checker.triggerModelDownload(AndroidSpeech.request(lang));
                    pack.setText("Download requested. Reopen this check after installation.");
                } catch (RuntimeException unavailable) { pack.setText("Download unavailable. Teach phrases below."); }
            });
            download.setVisibility(android.view.View.GONE);
            ui.add(form,download,6);
            checker.checkRecognitionSupport(AndroidSpeech.request(lang),ui.a.getMainExecutor(),new RecognitionSupportCallback() {
                @Override public void onSupportResult(RecognitionSupport support) {
                    if (closed || session != generation) return;
                    if (includes(support.getInstalledOnDeviceLanguages()))
                        pack.setText(lang.name + " speech installed. Test a command before calling.");
                    else if (includes(support.getPendingOnDeviceLanguages()))
                        pack.setText("Waiting for Android to install " + lang.name + " speech.");
                    else if (includes(support.getSupportedOnDeviceLanguages())) {
                        pack.setText("Download the offline pack or teach phrases below.");
                        download.setVisibility(android.view.View.VISIBLE);
                    } else pack.setText("No offline " + lang.name + " pack reported. Teach phrases below.");
                }
                @Override public void onError(int error) {
                    if (!closed && session == generation) pack.setText("Android could not verify this pack. Test a command or teach phrases.");
                }
            });
        } catch (RuntimeException unsupported) { pack.setText("Check failed. Teach phrases below."); }
    }

    private void refresh() {
        int position = scroll.getScrollY();
        close();
        app.refresh();
        changed.run();
        if (!ui.a.isFinishing() && !ui.a.isDestroyed()) {
            closed = false;
            voiceReady = false;
            show();
            scroll.post(() -> scroll.scrollTo(0,position));
        }
    }

    void close() {
        if (closed) return;
        closed = true;
        app.practice = null;
        if (dialog != null) {
            dialog.setOnDismissListener(null);
            dialog.dismiss();
        }
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        if (checker != null) { checker.destroy(); checker = null; }
    }
}
