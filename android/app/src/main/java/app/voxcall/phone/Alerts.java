package app.voxcall.phone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;

final class Alerts {
    static final int VOICE = 81, CALL = 82, PAUSED = 83;
    private static final String RING = "incoming", TALK = "in_call", ASSIST = "voice";
    private static String lastRing;

    static void channels(Vox app) {
        for (String id : new String[]{RING,TALK,ASSIST}) {
            boolean ring = id.equals(RING);
            String label = ring ? "Incoming calls" : id.equals(TALK) ? "Current call" : "Assistant controls";
            NotificationChannel c = new NotificationChannel(id,label,ring ? NotificationManager.IMPORTANCE_HIGH : NotificationManager.IMPORTANCE_LOW);
            // Telecom plays the user's ringtone and handles DND.
            c.setSound(null,null);
            c.enableVibration(false);
            c.setShowBadge(false);
            app.getSystemService(NotificationManager.class).createNotificationChannel(c);
        }
    }

    private static PendingIntent open(boolean phone) {
        Vox app = Vox.app;
        Intent target = new Intent(app,phone ? CallActivity.class : MainActivity.class);
        target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(app,phone ? 2 : 1,target,PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent action(String name,PhoneService.Session session) {
        Vox app = Vox.app;
        String token = session == null ? "idle" : session.id;
        Intent intent = new Intent(app,CallActions.class).setAction(name)
                .setData(Uri.parse("voxcall://control/" + token + "/" + name)).putExtra("call",token);
        return PendingIntent.getBroadcast(app,0,intent,PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static Notification.Action button(String label,String name,PhoneService.Session session) {
        return new Notification.Action.Builder(Icon.createWithResource(Vox.app,R.drawable.signal),label,action(name,session)).build();
    }

    static Notification controls() {
        Vox app = Vox.app;
        PhoneService phone = app.phone;
        PhoneService.Session s = phone == null ? null : phone.focus;
        boolean on = app.enabled() || app.starting;
        String info = !on ? "Voice controls are off" : phone != null && s != null ? phone.voiceStatus()
                : app.voice == null ? "Starting…" : app.voice.status;
        Notification.Builder builder = new Notification.Builder(app,ASSIST)
                .setSmallIcon(R.drawable.signal).setColor(0xff008476)
                .setContentTitle(on ? "VoxCall assistant on" : "VoxCall assistant off")
                .setContentText(info).setOnlyAlertOnce(true).setShowWhen(false).setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open(s != null));
        if (on) builder.addAction(button("Turn off","DISABLE",s));
        else if (app.ready()) builder.addAction(button("Turn on","ENABLE",s));
        else builder.addAction(new Notification.Action.Builder(Icon.createWithResource(app,R.drawable.signal),"Set up",open(false)).build());
        if (s != null && s.phase() == Command.ACTIVE) {
            builder.addAction(button(phone.speaker ? "Speaker off" : "Speaker on", phone.speaker ? "PRIVATE" : "SPEAKER",s));
            builder.addAction(button(phone.muted ? "Unmute" : "Mute", phone.muted ? "UNMUTE" : "MUTE",s));
        }
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return builder.build();
    }

    static void controlsChanged() {
        Vox app = Vox.app;
        NotificationManager nm = app.getSystemService(NotificationManager.class);
        if (app.enabled()) {
            nm.cancel(PAUSED);
            nm.notify(VOICE,controls());
        } else if (app.phone != null && app.phone.focus != null) nm.notify(PAUSED,controls());
        else nm.cancel(PAUSED);
    }

    static void showCall(PhoneService.Session s) {
        Vox app = Vox.app;
        NotificationManager nm = app.getSystemService(NotificationManager.class);
        if (s == null) {
            lastRing = null;
            nm.cancel(CALL);
            return;
        }
        boolean ring = s.phase() == Command.RINGING;
        boolean fresh = ring && !s.id.equals(lastRing);
        lastRing = ring ? s.id : null;
        Notification.Builder b = new Notification.Builder(app,ring ? RING : TALK)
                .setSmallIcon(R.drawable.signal).setColor(0xff008476).setContentTitle(s.title())
                .setContentText(s.label()).setCategory(Notification.CATEGORY_CALL)
                .setOngoing(true).setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(!fresh)
                .setContentIntent(open(true)).setShowWhen(false);
        boolean fullScreen = ring && !s.silent && (Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent());
        if (fullScreen) b.setFullScreenIntent(open(true),true);
        // Telecom binds PhoneService. Its notification is not the microphone
        // foreground notification. Only use CallStyle with a full-screen intent.
        if (Build.VERSION.SDK_INT >= 31 && fullScreen) {
            Person caller = new Person.Builder().setName(s.title()).setImportant(true).build();
            b.setStyle(Notification.CallStyle.forIncomingCall(caller,action("DECLINE",s),action("ANSWER",s)));
        } else if (ring) {
            b.addAction(button("Decline","DECLINE",s)).addAction(button("Answer","ANSWER",s));
        } else b.addAction(button("End call","END",s));
        if (app.enabled()) b.addAction(button("Assistant off","DISABLE",s));
        else if (app.ready()) b.addAction(button("Assistant on","ENABLE",s));
        if (!ring && s.phase() == Command.ACTIVE) {
            b.addAction(button(app.phone.muted ? "Unmute" : "Mute",app.phone.muted ? "UNMUTE" : "MUTE",s));
            long when = s.call.getDetails().getConnectTimeMillis();
            if (when > 0) b.setWhen(when).setShowWhen(true).setUsesChronometer(true);
        }
        if (fresh) nm.cancel(CALL);
        try {
            nm.notify(CALL,b.build());
        } catch (IllegalArgumentException | SecurityException denied) {
            // A device can revoke full-screen access between the check and posting.
            b.setStyle(null).setFullScreenIntent(null,false);
            if (fullScreen) b.addAction(button("Decline","DECLINE",s)).addAction(button("Answer","ANSWER",s));
            nm.notify(CALL,b.build());
        }
    }
}
