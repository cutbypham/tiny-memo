package com.cutbypham.tinymemo;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Opt-in, zero-screen-reading AccessibilityService that toggles recording
 * on a double-press of Volume Up (leaves Volume Down untouched for flashlight).
 */
public class VolumeKeyService extends AccessibilityService {

    private static final long DOUBLE_PRESS_WINDOW_MS = 450L;
    private long lastVolumeUpDownMs = 0L;

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event == null || event.getKeyCode() != KeyEvent.KEYCODE_VOLUME_UP) {
            return false;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() > 0) {
            return false;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - lastVolumeUpDownMs <= DOUBLE_PRESS_WINDOW_MS) {
            lastVolumeUpDownMs = 0L;
            boolean hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED;
            if (hasMic) {
                RecordService.sendAction(this, RecordService.ACTION_TOGGLE, true);
            }
            return true; // Consume second press so media volume stays put
        }
        lastVolumeUpDownMs = now;
        return false;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Intentionally unused: this service never reads screen content.
    }

    @Override
    public void onInterrupt() {
        // No ongoing accessibility feedback to interrupt.
    }
}
