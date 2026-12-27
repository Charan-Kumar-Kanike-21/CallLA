package app.voxcall.phone;

import android.Manifest;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.OutcomeReceiver;
import android.provider.ContactsContract.PhoneLookup;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.CallEndpoint;
import android.telecom.CallEndpointException;
import android.telecom.InCallService;
import android.telecom.TelecomManager;
import android.telecom.VideoProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressWarnings("deprecation")
public final class PhoneService extends InCallService {
    private final Vox app = Vox.app;
    private final CallerVoice announcer = new CallerVoice();
    private final ExecutorService lookup = Executors.newSingleThreadExecutor();
    final List<Session> calls = new ArrayList<>();
    Session focus;
    private int lastState = -1;
    private boolean announcing;
    boolean speaker, muted;
    private int routes;
    private List<CallEndpoint> endpoints = new ArrayList<>();
    private int routeRequest;
    private String routeMessage = "";

    final class Session extends Call.Callback {
        final Call call;
        final String id = UUID.randomUUID().toString();
        String name = "", number = "";
        boolean silent, answeredHere, wasRinging, answered, requestedSpeaker, declined;
        Session(Call call) { this.call = call; }

        int state() { return call.getState(); }
        int phase() {
            switch (state()) {
                case Call.STATE_RINGING: case Call.STATE_SIMULATED_RINGING: return Command.RINGING;
                case Call.STATE_ACTIVE: return Command.ACTIVE;
                case Call.STATE_HOLDING: return Command.HELD;
                default: return 0;
            }
        }
        String title() { return !name.isEmpty() ? name : number.isEmpty() ? "Private number" : number; }
        String label() {
            switch (state()) {
                case Call.STATE_RINGING: case Call.STATE_SIMULATED_RINGING: return "Incoming call";
                case Call.STATE_DIALING: return "Calling";
                case Call.STATE_ACTIVE: return "Connected";
                case Call.STATE_HOLDING: return "On hold";
                case Call.STATE_SELECT_PHONE_ACCOUNT: return "Choose a SIM";
                case Call.STATE_DISCONNECTING: return "Ending call";
                default: return "Connecting";
            }
        }

        void identify() {
            Call.Details d = call.getDetails();
            if (d == null) return;
            String next = d.getHandlePresentation() == TelecomManager.PRESENTATION_ALLOWED && d.getHandle() != null
                    ? d.getHandle().getSchemeSpecificPart() : "";
            if (next == null) next = "";
            boolean changed = !next.equals(number);
            if (changed) { number = next; name = ""; }
            if (number.isEmpty() || !app.granted(Manifest.permission.READ_CONTACTS)) return;
            if (Build.VERSION.SDK_INT >= 30 && d.getContactDisplayName() != null) {
                name = d.getContactDisplayName();
            } else if (changed) {
                String key = number;
                lookup.execute(() -> {
                    Uri uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI,Uri.encode(key));
                    try (Cursor c = getContentResolver().query(uri,new String[]{PhoneLookup.DISPLAY_NAME},null,null,null)) {
                        if (c == null || !c.moveToFirst()) return;
                        String found = c.getString(0);
                        app.main.post(() -> {
                            if (!calls.contains(this) || !key.equals(number) || found == null) return;
                            name = found;
                            publish();
                        });
                    } catch (RuntimeException unavailable) { /* A number is enough for manual calls. */ }
                });
            }
        }
        @Override public void onStateChanged(Call call, int state) { reconcile(); }
        @Override public void onDetailsChanged(Call call, Call.Details details) { identify(); reconcile(); }
        @Override public void onParentChanged(Call call,Call parent) { reconcile(); }
    }

    @Override public void onCreate() {
        super.onCreate();
        app.phone = this;
    }

    @Override public void onCallAdded(Call call) {
        super.onCallAdded(call);
        Session s = new Session(call);
        calls.add(s);
        call.registerCallback(s,app.main);
        s.identify();
        Bundle extras = call.getDetails().getExtras();
        s.silent = extras != null && (extras.getBoolean(Call.EXTRA_SILENT_RINGING_REQUESTED)
                || extras.getBoolean(Call.EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB));
        if (Build.VERSION.SDK_INT < 34 && getCallAudioState() != null) onCallAudioStateChanged(getCallAudioState());
        reconcile();
        if (s == focus && s.phase() != Command.RINGING) onBringToForeground(false);
    }

    @Override public void onCallRemoved(Call call) {
        for (Session s : new ArrayList<>(calls)) {
            if (s.call != call) continue;
            call.unregisterCallback(s);
            calls.remove(s);
            Recents.record(s);
        }
        reconcile();
        super.onCallRemoved(call);
    }

    private int priority(Session s) {
        if (s.call.getParent() != null || s.state() == Call.STATE_DISCONNECTED) return -1;
        if (s.phase() == Command.RINGING) return 5;
        if (s.phase() == Command.HELD) return 1;
        if (s.phase() == Command.ACTIVE) return 3;
        return s.state() == Call.STATE_DISCONNECTING ? 0 : 4;
    }

    private void reconcile() {
        Session next = null;
        int rank = -1;
        for (Session s : calls) {
            if (s.phase() == Command.RINGING) s.wasRinging = true;
            if (s.phase() == Command.ACTIVE) s.answered = true;
            int value = priority(s);
            if (value > rank) { next = s; rank = value; }
        }
        int state = next == null ? -1 : next.state();
        boolean changed = focus != next || state != lastState;
        if (changed) {
            routeRequest++;
            routeMessage = "";
            focus = next;
            lastState = state;
            restartVoice();
            if (next != null && next.answeredHere && next.phase() == Command.ACTIVE && !next.requestedSpeaker) {
                next.requestedSpeaker = true;
                if (app.enabled() && app.prefs.getBoolean("speaker", true)) route(true);
            }
        }
        publish();
    }

    void preferencesChanged() {
        restartVoice();
        publish();
    }

    private void restartVoice() {
        announcer.stop();
        announcing = false;
        if (app.voice != null) app.voice.stopInput();
        if (focus == null || !app.enabled()) return;
        Session target = focus;
        if (target.phase() == Command.RINGING) {
            boolean second = false;
            for (Session s : calls) if (s != target && s.phase() == Command.ACTIVE) second = true;
            if (second) {
                if (app.access != null) app.access.listen(target,Command.RINGING);
                return;
            }
            announcing = true;
            announcer.announce(target, () -> {
                if (focus != target || !app.enabled() || target.phase() != Command.RINGING) return;
                announcing = false;
                app.voice.listen(target,Command.RINGING);
                app.voice.updateNotice();
            });
        } else if (target.phase() != 0 && app.access != null && app.prefs.getBoolean("during",true)) {
            app.access.listen(target,target.phase());
        }
    }

    String voiceStatus() {
        if (!routeMessage.isEmpty()) return routeMessage;
        if (!app.enabled()) return "Assistant off";
        if (announcing) return "Announcing caller";
        if (focus != null && (focus.phase() == Command.ACTIVE || focus.phase() == Command.HELD)) {
            if (!app.prefs.getBoolean("during",true)) return "In-call voice off";
            if (app.access == null) return "Use buttons · hands-free access off";
        }
        return app.voice.status;
    }

    void publish() {
        Alerts.showCall(focus);
        Alerts.controlsChanged();
        app.changed();
    }

    @Override public void onBringToForeground(boolean showDialpad) {
        try {
            startActivity(new Intent(this,CallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("keypad",showDialpad));
        } catch (RuntimeException unavailable) { Alerts.showCall(focus); }
    }

    @Override public void onSilenceRinger() {
        if (focus != null && focus.phase() == Command.RINGING) {
            focus.silent = true;
            if (announcing) restartVoice();
        }
    }

    void perform(Session s, Command command) {
        if (s == null || focus != s) return;
        if (command != Command.END && (command.phases & s.phase()) == 0) return;
        try {
            switch (command) {
                case ANSWER:
                    s.answeredHere = true;
                    announcer.stop();
                    announcing = false;
                    if (app.voice != null) app.voice.stopInput();
                    s.call.answer(VideoProfile.STATE_AUDIO_ONLY);
                    break;
                case DECLINE:
                    s.declined = true;
                    s.call.reject(false,null);
                    break;
                case QUIET:
                    onSilenceRinger();
                    getSystemService(TelecomManager.class).silenceRinger();
                    break;
                case SPEAKER: case PRIVATE: route(command == Command.SPEAKER); break;
                case MUTE: case UNMUTE: setMuted(command == Command.MUTE); break;
                case HOLD:
                    if (s.call.getDetails().can(Call.Details.CAPABILITY_HOLD)) s.call.hold();
                    else app.message("Hold is unavailable on this call.");
                    break;
                case RESUME: s.call.unhold(); break;
                case END: if (s.phase() != Command.RINGING) s.call.disconnect(); break;
            }
        } catch (RuntimeException unavailable) {
            app.message("Android could not apply this control.");
            restartVoice();
        }
    }

    private void route(boolean toSpeaker) {
        int request = ++routeRequest;
        routeMessage = "";
        applyRoute(request,toSpeaker,0);
    }

    private void applyRoute(int request, boolean toSpeaker, int attempt) {
        if (request != routeRequest || focus == null || focus.phase() != Command.ACTIVE) return;
        if (speaker == toSpeaker && attempt > 0) return;
        if (attempt >= 4) {
            routeMessage = toSpeaker ? "Speaker unavailable" : "No earpiece or headset available";
            publish();
            app.main.postDelayed(() -> {
                if (request == routeRequest) { routeMessage = ""; publish(); }
            },4500);
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                int[] wanted = toSpeaker ? new int[]{CallEndpoint.TYPE_SPEAKER}
                        : new int[]{CallEndpoint.TYPE_WIRED_HEADSET,CallEndpoint.TYPE_EARPIECE,CallEndpoint.TYPE_BLUETOOTH};
                outer: for (int type : wanted) {
                    for (CallEndpoint endpoint : endpoints) {
                        if (endpoint.getEndpointType() == type) {
                            requestCallEndpointChange(endpoint,getMainExecutor(),new OutcomeReceiver<Void,CallEndpointException>() {
                                @Override public void onResult(Void ok) {}
                                @Override public void onError(CallEndpointException error) { /* Retry against fresh endpoints. */ }
                            });
                            break outer;
                        }
                    }
                }
            } else {
                int target = toSpeaker ? CallAudioState.ROUTE_SPEAKER :
                        (routes & CallAudioState.ROUTE_WIRED_OR_EARPIECE) != 0
                        ? CallAudioState.ROUTE_WIRED_OR_EARPIECE : CallAudioState.ROUTE_BLUETOOTH;
                setAudioRoute(target);
            }
        } catch (RuntimeException ignored) { /* Route discovery can race the transition to active. */ }
        app.main.postDelayed(() -> applyRoute(request,toSpeaker,attempt+1),400L + 120L * attempt);
    }

    @Override public void onCallAudioStateChanged(CallAudioState audio) {
        if (audio == null || Build.VERSION.SDK_INT >= 34) return;
        updateSpeaker(audio.getRoute() == CallAudioState.ROUTE_SPEAKER);
        muted = audio.isMuted();
        routes = audio.getSupportedRouteMask();
        publish();
    }
    @Override public void onAvailableCallEndpointsChanged(List<CallEndpoint> list) { endpoints = new ArrayList<>(list); }
    @Override public void onCallEndpointChanged(CallEndpoint endpoint) {
        updateSpeaker(endpoint != null && endpoint.getEndpointType() == CallEndpoint.TYPE_SPEAKER);
        publish();
    }
    private void updateSpeaker(boolean on) {
        if (speaker == on) return;
        speaker = on;
        routeMessage = "";
        if (app.voice != null) app.voice.routeChanged();
    }
    @Override public void onMuteStateChanged(boolean value) { muted = value; publish(); }

    @Override public void onDestroy() {
        for (Session s : calls) s.call.unregisterCallback(s);
        calls.clear();
        focus = null;
        routeRequest++;
        announcer.close();
        lookup.shutdown();
        if (app.voice != null) app.voice.stopInput();
        if (app.phone == this) app.phone = null;
        publish();
        super.onDestroy();
    }
}
