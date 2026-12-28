package com.cutbypham.tinymemo;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

/**
 * Allows Key Mapper / Tasker / ADB to toggle recording via:
 *   adb shell am broadcast -a com.cutbypham.tinymemo.ACTION_TOGGLE_RECORD -n com.cutbypham.tinymemo/.ToggleRecordReceiver
 */
public class ToggleRecordReceiver extends BroadcastReceiver {

    public static final String ACTION_TOGGLE_RECORD = "com.cutbypham.tinymemo.ACTION_TOGGLE_RECORD";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_TOGGLE_RECORD.equals(intent.getAction())) {
            return;
        }
        boolean hasMic = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        if (!hasMic) {
            return;
        }
        RecordService.sendAction(context, RecordService.ACTION_TOGGLE, true);
    }
}
