package com.cutbypham.tinymemo;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Opt-in, zero-screen-reading AccessibilityService that toggles recording
 * on a long-press (500ms) of Volume Up without changing media volume.
 * Short taps still raise volume normally. Leaves Volume Down for flashlight.
 */
public class VolumeKeyService extends AccessibilityService {

    private static final long LONG_PRESS_MS = 500L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean longPressTriggered = false;
    private boolean keyHeld = false;

    private final Runnable longPressRunnable = () -> {
        if (keyHeld) {
            longPressTriggered = true;
            boolean hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED;
            if (hasMic) {
                RecordService.sendAction(this, RecordService.ACTION_TOGGLE, true);
            }
        }
    };

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event == null || event.getKeyCode() != KeyEvent.KEYCODE_VOLUME_UP) {
            return false;
        }
        int action = event.getAction();
        if (action == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() == 0) {
                keyHeld = true;
                longPressTriggered = false;
                handler.postDelayed(longPressRunnable, LONG_PRESS_MS);
            }
            return true; // Hold back OS volume change until we know if it's a tap or hold
        }
        if (action == KeyEvent.ACTION_UP) {
            handler.removeCallbacks(longPressRunnable);
            boolean wasTriggered = longPressTriggered;
            keyHeld = false;
            longPressTriggered = false;
            if (!wasTriggered) {
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    am.adjustVolume(AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                }
            }
            return true;
        }
        return false;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Intentionally unused: this service never reads screen content.
    }

    @Override
    public void onInterrupt() {
        handler.removeCallbacks(longPressRunnable);
        keyHeld = false;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(longPressRunnable);
        super.onDestroy();
    }
}
