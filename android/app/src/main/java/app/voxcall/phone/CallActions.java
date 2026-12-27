package app.voxcall.phone;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class CallActions extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        Vox app = Vox.app;
        String action = intent.getAction();
        String token = intent.getStringExtra("call");
        PhoneService.Session live = app.phone == null ? null : app.phone.focus;
        // A stale lock-screen action must never change a subsequent call.
        if (action == null || token == null || !token.equals(live == null ? "idle" : live.id)) return;
        if ("ENABLE".equals(action)) { app.enable(); return; }
        if ("DISABLE".equals(action)) { app.disable(); return; }
        if (live == null) return;
        // A ringing notification can outlive the transition to a connected call.
        // Only speech recognized during that new phase may reuse the decline phrase.
        if ("DECLINE".equals(action) && live.phase() != Command.RINGING) return;
        try { app.phone.perform(live,Command.valueOf(action)); }
        catch (IllegalArgumentException ignored) {}
    }
}
