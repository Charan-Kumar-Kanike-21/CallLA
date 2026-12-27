package app.voxcall.phone;

import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import java.util.Map;

public final class VoiceService extends Service {
    private final OfflineEar ear = new OfflineEar();
    private boolean prepared, closing;
    String status = "Preparing offline voice…";
    private PhoneService.Session listening;
    private int phase;
    private final Vox app = Vox.app;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (!app.prefs.getBoolean("on",false) || !app.ready() || closing) {
            app.starting = false;
            stopSelf();
            return START_NOT_STICKY;
        }
        if (app.voice == this) return START_STICKY;
        try {
            startForeground(Alerts.VOICE, Alerts.controls(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } catch (RuntimeException denied) {
            app.failed("Open VoxCall to restart hands-free mode.");
            stopSelf();
            return START_NOT_STICKY;
        }
        app.starting = false;
        app.voice = this;
        app.refresh();
        ear.prepare(() -> {
            if (closing) return;
            prepared = true;
            status = "Ready · microphone idle";
            if (listening != null) begin();
            updateNotice();
        }, () -> {
            if (!closing) {
                app.failed("Voice model unavailable. Check storage and reopen VoxCall.");
                shutdown();
            }
        });
        return START_STICKY;
    }

    void listen(PhoneService.Session target, int requestedPhase) {
        if (closing || !app.enabled()) return;
        if (target == listening && phase == requestedPhase) return;
        stopInput();
        listening = target;
        phase = requestedPhase;
        if (prepared) begin();
    }

    private void begin() {
        PhoneService.Session target = listening;
        final int expected = phase;
        Map<String,Command> grammar = app.grammar(phase);
        if (phase == Command.ACTIVE) Command.filterRoute(grammar,app.phone.speaker);
        status = "Starting microphone…";
        ear.start(grammar, message -> {
            status = message;
            updateNotice();
        }, command -> {
            if (!app.enabled() || app.phone == null || app.phone.focus != target || target.phase() != expected) return;
            if (expected != Command.RINGING && app.access == null) return;
            app.phone.perform(target,command);
        });
    }

    void routeChanged() {
        if (prepared && !closing && listening != null && phase == Command.ACTIVE) begin();
    }

    void stopInput() {
        ear.stop();
        listening = null;
        phase = 0;
        if (prepared) status = "Ready · microphone idle";
    }

    void updateNotice() {
        if (closing) return;
        Alerts.controlsChanged();
        app.changed();
    }

    void shutdown() {
        if (closing) return;
        closing = true;
        stopInput();
        ear.close();
        if (app.voice == this) app.voice = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        Alerts.controlsChanged();
    }

    @Override public void onTaskRemoved(Intent root) {
        if (!app.dialer()) app.disable();
    }
    @Override public void onDestroy() {
        shutdown();
        app.refresh();
        super.onDestroy();
    }
}
