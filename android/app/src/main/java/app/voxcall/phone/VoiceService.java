package app.voxcall.phone;

import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.SystemClock;
import java.util.Map;
import java.util.function.Consumer;

public final class VoiceService extends Service {
    private OfflineEar ear;
    private IndicEar indic;
    private VoiceLanguage language;
    private boolean prepared, closing;
    private boolean retryable;
    private int failures, generation;
    private final Runnable retry = this::begin;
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
        selectLanguage();
        app.refresh();
        return START_STICKY;
    }

    private void selectLanguage() {
        if (language == app.language()) return;
        releaseEngine();
        language = app.language();
        if (language != VoiceLanguage.ENGLISH) {
            indic = new IndicEar();
            prepared = true;
            status = "Ready · microphone idle";
            return;
        }
        status = "Preparing offline voice…";
        OfflineEar next = new OfflineEar();
        ear = next;
        next.prepare(() -> {
            if (closing || ear != next) return;
            prepared = true;
            status = "Ready · microphone idle";
            if (listening != null) begin();
            updateNotice();
        }, () -> {
            if (!closing && ear == next) {
                app.failed("Could not load the offline English model. Reopen VoxCall to try again.");
                shutdown();
            }
        });
    }

    void listen(PhoneService.Session target, int requestedPhase) {
        if (closing || !app.enabled()) return;
        selectLanguage();
        if (target == listening && phase == requestedPhase) return;
        stopInput();
        listening = target;
        phase = requestedPhase;
        if (prepared) begin();
    }

    private boolean current(int id) {
        return id == generation && !closing && app.voice == this && language == app.language()
                && listening != null && listening.phase() == phase && app.phone != null
                && app.phone.voiceAllowed(listening);
    }

    private void begin() {
        if (!prepared || !current(generation)) return;
        cancelCapture();
        int id = generation;
        Map<String,Command> grammar;
        try {
            grammar = app.grammar(phase);
        } catch (IllegalArgumentException conflict) {
            status = "Check voice commands in settings";
            updateNotice();
            return;
        }
        if (phase == Command.ACTIVE) Command.filterRoute(grammar,app.phone.speaker);
        status = "Starting microphone…";
        long started = SystemClock.elapsedRealtime();
        Consumer<String> onStatus = message -> {
            if (!current(id)) return;
            retryable = OfflineEar.BLOCKED.equals(message);
            status = message;
            updateNotice();
        };
        Consumer<Command> onCommand = command -> {
            if (!current(id) || retryable || (command.phases & phase) == 0) return;
            app.phone.perform(listening,command);
        };
        Runnable failed = () -> {
            if (!current(id)) return;
            cancelCapture();
            // Telecom can briefly reclaim the mic while connecting or changing routes.
            // Limit attempts on hardware that refuses concurrent microphone input.
            if (SystemClock.elapsedRealtime() - started >= 10000) failures = 0;
            if (failures < 3) {
                status = "Retrying microphone…";
                app.main.postDelayed(retry, 600L << failures++);
            } else {
                status = "Mic unavailable · use call buttons";
                retryable = true;
            }
            updateNotice();
        };
        if (ear != null) ear.start(grammar,onStatus,onCommand,failed);
        else indic.start(grammar,onStatus,onCommand,failed);
    }

    void routeChanged() {
        if (phase == Command.ACTIVE) restart();
    }

    boolean canRetry(PhoneService.Session target) {
        return retryable && target == listening && current(generation);
    }

    void retryMic(PhoneService.Session target) {
        if (canRetry(target)) restart();
    }

    void restart() {
        if (!prepared || !current(generation)) return;
        failures = 0;
        begin();
        updateNotice();
    }

    private void cancelCapture() {
        generation++;
        app.main.removeCallbacks(retry);
        retryable = false;
        if (ear != null) ear.stop();
        if (indic != null) indic.stop();
    }

    void stopInput() {
        cancelCapture();
        failures = 0;
        listening = null;
        phase = 0;
        if (prepared) status = "Ready · microphone idle";
    }

    private void releaseEngine() {
        stopInput();
        prepared = false;
        if (ear != null) ear.close();
        if (indic != null) indic.close();
        ear = null;
        indic = null;
    }

    void updateNotice() {
        if (closing) return;
        selectLanguage();
        Alerts.controlsChanged();
        app.changed();
    }

    void shutdown() {
        if (closing) return;
        closing = true;
        releaseEngine();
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
