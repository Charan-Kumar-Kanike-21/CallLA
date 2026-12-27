package app.voxcall.phone;

import android.Manifest;
import android.app.Application;
import android.app.NotificationManager;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class Vox extends Application {
    static Vox app;
    final Handler main = new Handler(Looper.getMainLooper());
    final Set<Runnable> observers = new LinkedHashSet<>();
    SharedPreferences prefs;
    VoiceService voice;
    HandsFreeAccess access;
    PhoneService phone;
    boolean starting;
    String problem = "";

    @Override public void onCreate() {
        super.onCreate();
        app = this;
        prefs = getSharedPreferences("phone", MODE_PRIVATE);
        Alerts.channels(this);
    }

    boolean granted(String permission) { return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }
    boolean dialer() { return getSystemService(RoleManager.class).isRoleHeld(RoleManager.ROLE_DIALER); }
    boolean notifications() {
        return (Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS))
                && getSystemService(NotificationManager.class).areNotificationsEnabled();
    }
    boolean enabled() { return voice != null && prefs.getBoolean("on", false); }
    boolean ready() { return dialer() && granted(Manifest.permission.RECORD_AUDIO) && notifications(); }
    void changed() { for (Runnable observer : new ArrayList<>(observers)) observer.run(); }
    void message(String text) { Toast.makeText(this,text,Toast.LENGTH_SHORT).show(); }

    Runnable practice;
    void stopPractice() {
        if (practice != null) practice.run();
        practice = null;
    }

    VoiceLanguage language() { return VoiceLanguage.from(prefs.getString("language","en-US")); }
    String prefix() { return prefs.getString(language().key("prefix"),""); }
    String code() { return prefs.getString(language().key("code"),""); }
    boolean defaultDecline() {
        if (language() != VoiceLanguage.ENGLISH) return false;
        try {
            return Command.DECLINE.phrase.equals(phrases().get(Command.DECLINE))
                    && grammar(Command.RINGING).get("decline") == Command.DECLINE
                    && grammar(Command.ACTIVE).get(Command.normalize(prefix()+" decline")) == Command.DECLINE
                    && grammar(Command.HELD).get(Command.normalize(prefix()+" decline")) == Command.DECLINE;
        } catch (IllegalArgumentException conflict) { return false; }
    }

    EnumMap<Command,String> phrases() {
        VoiceLanguage lang = language();
        EnumMap<Command,String> result = new EnumMap<>(Command.class);
        for (Command c : Command.values()) result.put(c,prefs.getString(lang.key(c.name()),lang.phrase(c)));
        return result;
    }
    Map<String,Command> grammar(int phase) {
        return Command.grammar(phrases(),prefix(),code(),phase,language());
    }

    // Start only on explicit interaction with an activity or a notification.
    void enable() {
        if (enabled() || starting) return;
        if (!ready()) {
            message("Open VoxCall to finish phone, microphone and notification setup.");
            return;
        }
        starting = true;
        problem = "";
        prefs.edit().putBoolean("on",true).apply();
        try {
            startForegroundService(new Intent(this, VoiceService.class));
        } catch (RuntimeException e) {
            failed("Open VoxCall and switch on the assistant to start listening.");
        }
        changed();
    }

    void failed(String reason) {
        problem = reason;
        starting = false;
        prefs.edit().putBoolean("on",false).apply();
        message(reason);
        changed();
    }

    void disable() {
        starting = false;
        problem = "";
        prefs.edit().putBoolean("on",false).apply();
        if (voice != null) voice.shutdown();
        else stopService(new Intent(this,VoiceService.class));
        refresh();
    }

    void refresh() {
        if (phone != null) phone.preferencesChanged();
        if (voice != null) voice.updateNotice();
        changed();
    }
}
