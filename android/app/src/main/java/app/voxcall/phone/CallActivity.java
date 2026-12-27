package app.voxcall.phone;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.telecom.Call;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.view.Gravity;
import android.widget.Chronometer;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.EnumMap;
import static app.voxcall.phone.Ui.*;

@SuppressWarnings("deprecation")
public final class CallActivity extends Activity {
    private final Vox app = Vox.app;
    private final Runnable update = this::render;
    private Ui ui;
    private boolean keypad;
    private String sessionId;
    private PowerManager.WakeLock proximity;
    private Chronometer clock;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Ui(this);
        keypad = getIntent().getBooleanExtra("keypad",false);
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK))
            proximity = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,"VoxCall:earpiece");
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        keypad = intent.getBooleanExtra("keypad",false);
        render();
    }
    @Override protected void onResume() {
        super.onResume();
        app.observers.add(update);
        render();
    }
    @Override protected void onPause() {
        app.observers.remove(update);
        if (proximity != null && proximity.isHeld()) proximity.release();
        if (clock != null) clock.stop();
        super.onPause();
    }

    private void render() {
        PhoneService phone = app.phone;
        PhoneService.Session s = phone == null ? null : phone.focus;
        if (s == null) { finishAndRemoveTask(); return; }
        if (sessionId != null && !sessionId.equals(s.id)) {
            keypad = false;
            ui.scroll.scrollTo(0,0);
        }
        sessionId = s.id;
        boolean active = s.phase() == Command.ACTIVE, held = s.phase() == Command.HELD;
        if (proximity != null) {
            boolean near = active && !phone.speaker && !keypad;
            if (near && !proximity.isHeld()) proximity.acquire(30 * 60 * 1000L);
            if (!near && proximity.isHeld()) proximity.release();
        }
        if (clock != null) clock.stop();
        ui.body.removeAllViews();
        LinearLayout header = ui.row();
        ui.flex(header,ui.text("VoxCall",23,INK,true),0);
        if (app.ready()) {
            header.addView(ui.toggle(app.enabled() ? "Assistant on" : "Assistant off",app.enabled(),value -> {
                if (value) app.enable(); else app.disable();
            }));
        }
        ui.add(ui.body,header,0);
        LinearLayout stage = ui.card(DARK);
        ui.center(stage,s.label(),14,0xff91efd8,true);
        if (!keypad || !active) {
            String initial = s.name.isEmpty() ? "" : s.name.substring(0,s.name.offsetByCodePoints(0,1)).toUpperCase();
            ui.art(stage,initial);
        }
        ui.center(stage,s.title(),25,WHITE,true).setMaxLines(2);
        if (!s.name.isEmpty()) ui.center(stage,s.number,15,HINT,false);
        if (active || held) {
            long since = s.call.getDetails().getConnectTimeMillis();
            if (since > 0) {
                clock = new Chronometer(this);
                clock.setBase(SystemClock.elapsedRealtime()-Math.max(0,System.currentTimeMillis()-since));
                clock.setTextColor(WHITE);
                clock.setGravity(Gravity.CENTER);
                clock.setTextSize(18);
                ui.add(stage,clock,5);
                clock.start();
            }
        }
        ui.center(stage,phone.voiceStatus(),14,HINT,false);
        if (s.phase() == Command.RINGING) {
            LinearLayout row = ui.row();
            ui.flex(row,ui.primary("Answer",() -> phone.perform(s,Command.ANSWER)),0);
            ui.flex(row,ui.button("Decline",RED,WHITE,() -> {
                if (s.phase() == Command.RINGING) phone.perform(s,Command.DECLINE);
            }),10);
            ui.add(stage,row,18);
            ui.add(stage,ui.button("Silence",0xff22424b,WHITE,() -> phone.perform(s,Command.QUIET)),9);
        } else {
            if (s.state() == Call.STATE_SELECT_PHONE_ACCOUNT) accounts(stage,s);
            if (active || held) {
                LinearLayout row = ui.row();
                ui.flex(row,ui.button(phone.speaker ? "Speaker on" : "Speaker off",phone.speaker ? MINT : 0xff22424b,
                        phone.speaker ? GREEN : WHITE,() -> phone.perform(s,phone.speaker ? Command.PRIVATE : Command.SPEAKER)),0);
                ui.flex(row,ui.button(phone.muted ? "Unmute" : "Mute",phone.muted ? MINT : 0xff22424b,
                        phone.muted ? GREEN : WHITE,() -> phone.perform(s,phone.muted ? Command.UNMUTE : Command.MUTE)),10);
                // Keep the hang-up control in the same position while on hold.
                if (held) {
                    row.setAlpha(.45f);
                    for (int i=0;i<row.getChildCount();i++) row.getChildAt(i).setEnabled(false);
                }
                ui.add(stage,row,14);
            }
            if (active || held) {
                LinearLayout row = ui.row();
                if (held || s.call.getDetails().can(Call.Details.CAPABILITY_HOLD))
                    ui.flex(row,ui.button(held ? "Resume" : "Hold",0xff22424b,WHITE,
                            () -> phone.perform(s,held ? Command.RESUME : Command.HOLD)),0);
                if (active) ui.flex(row,ui.button(keypad ? "Hide keys" : "Keypad",0xff22424b,WHITE,
                        () -> { keypad = !keypad; render(); }),row.getChildCount()==0 ? 0 : 10);
                ui.add(stage,row,10);
            }
            ui.add(stage,ui.button("End call",RED,WHITE,() -> phone.perform(s,Command.END)),12);
        }
        if (active && keypad) {
            ui.keypad(ui.body,c -> {
                if (c == '+' || s != phone.focus) return;
                s.call.playDtmfTone(c);
                app.main.postDelayed(s.call::stopDtmfTone,160);
            });
        }
        for (PhoneService.Session other : phone.calls) {
            if (other == s || other.call.getParent() != null) continue;
            LinearLayout row = ui.row();
            ui.flex(row,ui.text(other.title() + " · " + other.label(),15,INK,true),0);
            if (other.phase() == Command.HELD) row.addView(ui.plain("Swap",other.call::unhold));
            else if (other.phase() == Command.ACTIVE) row.addView(ui.button("End",WHITE,RED,other.call::disconnect));
            ui.add(ui.body,row,9);
        }
        if (phone.voiceAllowed(s) && !(keypad && active)) {
            boolean ring = s.phase() == Command.RINGING;
            LinearLayout tips = ui.card(WHITE);
            ui.add(tips,ui.text("Voice commands · " + app.language().name,17,INK,true),2);
            if (app.voice.canRetry(s)) {
                String reason = !ring && phone.muted ? "Try unmuting the call to restore microphone access."
                        : !ring && app.access == null ? "If Android reserves the microphone for calls, hands-free access in VoxCall settings may help."
                        : "Use the call buttons while microphone input is unavailable.";
                ui.add(tips,ui.text(reason,14,MUTED,false),4);
                VoiceService voice = app.voice;
                ui.add(tips,ui.plain("Retry microphone",() -> voice.retryMic(s)),8);
            }
            String prefix = ring ? "" : app.prefix();
            EnumMap<Command,String> phrases = app.phrases();
            boolean shown = false;
            for (Command c : Command.values()) {
                if ((s.phase() & c.phases) == 0) continue;
                if (c == Command.HOLD && !s.call.getDetails().can(Call.Details.CAPABILITY_HOLD)) continue;
                if (c == Command.SPEAKER && phone.speaker || c == Command.PRIVATE && !phone.speaker
                        || c == Command.MUTE && phone.muted || c == Command.UNMUTE && !phone.muted) continue;
                if (VoiceSamples.taughtOnly() && !VoiceSamples.has(c,s.phase())) continue;
                String suffix = c == Command.ANSWER && !app.code().isEmpty() ? " + code" : "";
                String phrase = (prefix + " " + phrases.get(c)).trim();
                if (c == Command.DECLINE && app.defaultDecline())
                    phrase = (prefix + " decline").trim() + "” or “" + phrase;
                String label = c == Command.DECLINE && !ring ? "End call" : c.label;
                ui.add(tips,ui.text(label + "   “" + phrase + "”" + suffix,14,MUTED,false),6);
                shown = true;
            }
            if (!shown) ui.add(tips,ui.text("Teach voice commands in VoxCall after the call.",14,MUTED,false),6);
        }
    }

    private void accounts(LinearLayout box, PhoneService.Session s) {
        Bundle extras = s.call.getDetails().getIntentExtras();
        ArrayList<PhoneAccountHandle> accounts = extras == null ? null : extras.getParcelableArrayList(Call.AVAILABLE_PHONE_ACCOUNTS);
        TelecomManager telecom = getSystemService(TelecomManager.class);
        if (accounts == null) {
            if (s.call.getDetails().getExtras() != null) accounts = s.call.getDetails().getExtras().getParcelableArrayList(Call.AVAILABLE_PHONE_ACCOUNTS);
            if (accounts == null) return;
        }
        for (PhoneAccountHandle handle : accounts) {
            PhoneAccount account = null;
            try { account = telecom.getPhoneAccount(handle); } catch (SecurityException ignored) {}
            String label = account != null ? account.getLabel().toString() : "SIM " + (accounts.indexOf(handle)+1);
            ui.add(box,ui.plain(label,() -> s.call.phoneAccountSelected(handle,false)),8);
        }
    }
}
