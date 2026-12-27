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
        accessChanged();
    }

    private void accessChanged() {
        // Android can change microphone sharing when the service connects or
        // disconnects. Keep recording and command dispatch in VoiceService.
        Vox app = Vox.app;
        if (app.voice != null && app.phone != null) app.voice.retryMic(app.phone.focus);
        app.changed();
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {
        // Stop spoken feedback when requested, without disabling call commands.
        if (Vox.app.phone != null) Vox.app.phone.interruptAnnouncement();
    }
    @Override public void onDestroy() {
        if (Vox.app.access == this) {
            Vox.app.access = null;
            accessChanged();
        }
        super.onDestroy();
    }
}
