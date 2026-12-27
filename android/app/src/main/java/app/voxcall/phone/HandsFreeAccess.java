package app.voxcall.phone;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

/**
 * Explicitly enabled assistive input for people who need touch-free call control.
 * No window retrieval, gestures, key events, UI automation or call-stream capture.
 */
public final class HandsFreeAccess extends AccessibilityService {
    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        Vox.app.access = this;
        Vox.app.refresh();
    }
    void listen(PhoneService.Session session, int phase) {
        VoiceService voice = Vox.app.voice;
        if (voice != null && Vox.app.enabled()) voice.listen(session,phase);
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {
        if (Vox.app.voice != null) Vox.app.voice.stopInput();
    }
    @Override public void onDestroy() {
        if (Vox.app.access == this) {
            Vox.app.access = null;
            Vox.app.refresh();
        }
        super.onDestroy();
    }
}
