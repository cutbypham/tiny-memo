package com.cutbypham.tinymemo;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public class RecordTileService extends TileService {

    private final RecordService.StateListener listener =
            (state, elapsedMs, amplitude, fileName) -> updateTile(state);

    @Override
    public void onStartListening() {
        super.onStartListening();
        RecordService.addStateListener(listener);
    }

    @Override
    public void onStopListening() {
        RecordService.removeStateListener(listener);
        super.onStopListening();
    }

    @Override
    public void onClick() {
        super.onClick();
        boolean hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        if (!hasMic) {
            Intent intent = new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(PendingIntent.getActivity(
                        this, 0, intent, PendingIntent.FLAG_IMMUTABLE));
            } else {
                startActivityAndCollapse(intent);
            }
            return;
        }
        RecordService.sendAction(this, RecordService.ACTION_TOGGLE, true);
    }

    private void updateTile(int state) {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        if (state == RecordService.STATE_IDLE) {
            tile.setState(Tile.STATE_INACTIVE);
            tile.setLabel("tiny-memo");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.setSubtitle("Record");
            }
        } else if (state == RecordService.STATE_RECORDING) {
            tile.setState(Tile.STATE_ACTIVE);
            tile.setLabel("Recording");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.setSubtitle("Tap to save");
            }
        } else {
            tile.setState(Tile.STATE_ACTIVE);
            tile.setLabel("Paused");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.setSubtitle("Tap to save");
            }
        }
        tile.updateTile();
    }
}
