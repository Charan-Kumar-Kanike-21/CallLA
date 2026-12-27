package app.voxcall.phone;

import android.app.AlertDialog;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Map;
import java.util.function.Consumer;
import static app.voxcall.phone.Ui.*;

/** Never sends actions to Telecom. Closed on pause or as soon as a real call arrives. */
final class VoicePractice {
    private final Ui ui;
    private final Vox app = Vox.app;
    private final Runnable saved, parent;
    private final Runnable timeout = () -> finish("No match. Try again in a quiet room.");
    private AlertDialog dialog;
    private TextView message;
    private OfflineEar offline;
    private IndicEar indic;
    private boolean closed, finished;

    VoicePractice(Ui ui,Runnable saved) {
        this.ui = ui;
        this.saved = saved;
        parent = app.practice;
        app.practice = () -> { close(); if (parent != null) parent.run(); };
    }

    void test() {
        dialog = new AlertDialog.Builder(ui.a).setTitle("Test without a call")
                .setItems(new String[]{"Ringing","Connected","On hold"},(d,w) -> runTest(1 << w))
                .setOnCancelListener(d -> close()).show();
    }

    private void runTest(int phase) {
        if (closed) return;
        Map<String,Command> grammar;
        try { grammar = app.grammar(phase); }
        catch (IllegalArgumentException bad) { app.message(bad.getMessage()); close(); return; }
        StringBuilder tips = new StringBuilder();
        for (Command c : Command.values()) {
            if ((c.phases & phase) == 0 || VoiceSamples.taughtOnly() && !VoiceSamples.has(c,phase)) continue;
            tips.append(phrase(c,phase)).append("\n");
        }
        open("Say one command",tips.toString().trim());
        if (tips.length() == 0) { finish("Teach a phrase for this stage first."); return; }
        Consumer<Command> result = c -> finish("Recognized “" + c.label + "”. No action taken.");
        Runnable failed = () -> finish("Could not access the microphone or speech model.");
        if (app.language() == VoiceLanguage.ENGLISH) {
            offline = new OfflineEar();
            offline.prepare(() -> {
                if (!closed && !finished) offline.start(grammar,this::status,result,failed);
            },failed);
        } else {
            indic = new IndicEar();
            indic.start(grammar,this::status,result,failed);
        }
    }

    private String phrase(Command c,int phase) {
        String value = app.phrases().get(c);
        if (c == Command.DECLINE && app.defaultDecline()) value = "decline";
        if (phase != Command.RINGING && !app.prefix().isEmpty()) value = app.prefix() + " " + value;
        if (c == Command.ANSWER && !app.code().isEmpty()) value += " + your code";
        return value;
    }

    void teach(Command c,int phase) {
        open("Teach " + c.label,"Say “" + phrase(c,phase) + "” twice. Pause after the first sample and wait for the next prompt.");
        indic = new IndicEar();
        Runnable failed = () -> finish("Microphone unavailable. Check permissions.");
        indic.learn(s -> status(s,"Listening · first sample"),first -> {
            if (first == null) { finish("First sample unclear. Try a longer phrase."); return; }
            app.main.removeCallbacks(timeout);
            app.main.postDelayed(timeout,12000);
            message.setText("Get ready to repeat the same phrase…");
            indic.learn(s -> status(s,"Listening · repeat now"),second -> {
                if (second == null || !VoicePattern.similar(first,second)) {
                    finish("The samples sounded different. Try again at the same distance.");
                    return;
                }
                // Reject a sound-alike when it could trigger a different action in the same phase.
                for (int scope : new int[]{Command.RINGING,Command.ACTIVE,Command.HELD}) {
                    if ((c.phases & scope) == 0) continue;
                    if (c == Command.DECLINE && !app.prefix().isEmpty()
                            && (scope == Command.RINGING) != (phase == Command.RINGING)) continue;
                    Map<Command,byte[][]> others = VoiceSamples.load(app.grammar(scope));
                    others.remove(c);
                    if (VoicePattern.match(first,others) != null || VoicePattern.match(second,others) != null) {
                        finish("Too similar to a different command. Choose a distinct phrase.");
                        return;
                    }
                }
                VoiceSamples.remember(c,phase,first,second);
                close();
                saved.run();
                app.message(c.label + " learned");
            },failed);
        },failed);
    }

    private void open(String title,String hint) {
        LinearLayout form = ui.column();
        form.setPadding(ui.dp(22),ui.dp(10),ui.dp(22),ui.dp(10));
        message = ui.text("Preparing microphone…",16,GREEN,true);
        ui.add(form,message,0);
        ui.add(form,ui.text(hint,15,INK,false),10);
        android.widget.ScrollView scroll = new android.widget.ScrollView(ui.a);
        scroll.addView(form);
        dialog = new AlertDialog.Builder(ui.a).setTitle(title).setView(scroll)
                .setNegativeButton("Close",null).setOnDismissListener(d -> close()).show();
        app.main.postDelayed(timeout,15000);
    }

    private void status(String s) { status(s,"Listening · say one phrase"); }
    private void status(String s,String prompt) {
        if (closed || finished) return;
        if (MicInput.LISTENING.equals(s)) message.setText(prompt);
        else if (MicInput.BLOCKED.equals(s)) message.setText("No audio. Check microphone access.");
        else finish(s);
    }

    private void finish(String text) {
        if (closed || finished) return;
        finished = true;
        message.setText(text);
        stop();
    }

    private void stop() {
        app.main.removeCallbacks(timeout);
        if (offline != null) { offline.close(); offline = null; }
        if (indic != null) { indic.close(); indic = null; }
    }

    private void close() {
        if (closed) return;
        closed = true;
        stop();
        app.practice = parent;
        dialog.setOnDismissListener(null);
        dialog.dismiss();
    }
}
