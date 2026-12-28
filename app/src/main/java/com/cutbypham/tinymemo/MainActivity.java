package com.cutbypham.tinymemo;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    public static final String EXTRA_AUTO_RECORD_IF_NEEDED = "auto_record_if_needed";
    private static final int REQ_PERMISSIONS = 101;

    private TextView btnSource;
    private TextView btnBattery;
    private View livePanel;
    private View recDot;
    private TextView tvRecStatus;
    private TextView tvTimer;
    private LevelBarView levelBar;
    private TextView tvEmpty;
    private TextView btnPause;
    private View recIcon;

    private final List<MemoItem> memos = new ArrayList<>();
    private MemoAdapter adapter;

    private MediaPlayer player;
    private String playingPath;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable playbackTick = new Runnable() {
        @Override
        public void run() {
            if (player != null && player.isPlaying()) {
                adapter.notifyDataSetChanged();
                uiHandler.postDelayed(this, 200L);
            }
        }
    };

    private boolean pendingAutoRecord = false;

    private final RecordService.StateListener stateListener =
            (state, elapsedMs, amplitude, fileName) ->
                    runOnUiThread(() -> renderRecordState(state, elapsedMs, amplitude));

    private final RecordService.SavedListener savedListener = () ->
            runOnUiThread(() -> {
                levelBar.reset();
                refreshMemos();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        TextView tvPath = findViewById(R.id.tvPath);
        btnSource = findViewById(R.id.btnSource);
        btnBattery = findViewById(R.id.btnBattery);
        livePanel = findViewById(R.id.livePanel);
        recDot = findViewById(R.id.recDot);
        tvRecStatus = findViewById(R.id.tvRecStatus);
        tvTimer = findViewById(R.id.tvTimer);
        levelBar = findViewById(R.id.levelBar);
        ListView listView = findViewById(R.id.listMemos);
        tvEmpty = findViewById(R.id.tvEmpty);
        btnPause = findViewById(R.id.btnPause);
        View btnRecord = findViewById(R.id.btnRecord);
        recIcon = findViewById(R.id.recIcon);

        tvPath.setText(MemoStorage.displayPath(this));

        adapter = new MemoAdapter();
        listView.setAdapter(adapter);

        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < memos.size()) {
                togglePlay(memos.get(position));
            }
        });

        listView.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < memos.size()) {
                showMemoMenu(memos.get(position));
            }
            return true;
        });

        btnRecord.setOnClickListener(v -> onRecordTapped());
        btnPause.setOnClickListener(v ->
                RecordService.sendAction(this, RecordService.ACTION_PAUSE_RESUME, false));
        btnSource.setOnClickListener(v -> cycleAudioSource());
        btnBattery.setOnClickListener(v -> openBatterySettings());
        updateSourceBadge();

        pendingAutoRecord = getIntent() != null
                && getIntent().getBooleanExtra(EXTRA_AUTO_RECORD_IF_NEEDED, false);
        requestMissingPermissionsIfNeeded();
        refreshMemos();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra(EXTRA_AUTO_RECORD_IF_NEEDED, false)) {
            pendingAutoRecord = true;
            requestMissingPermissionsIfNeeded();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateBatteryBadge();
        RecordService.addStateListener(stateListener);
        RecordService.addSavedListener(savedListener);
        refreshMemos();
    }

    @Override
    protected void onPause() {
        RecordService.removeStateListener(stateListener);
        RecordService.removeSavedListener(savedListener);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopPlayback();
        super.onDestroy();
    }

    private void updateSourceBadge() {
        int source = RecordService.getSelectedSource(this);
        btnSource.setText(RecordService.sourceLabel(source));
    }

    private void cycleAudioSource() {
        if (RecordService.getCurrentState() != RecordService.STATE_IDLE) {
            Toast.makeText(this, "Stop recording to switch source", Toast.LENGTH_SHORT).show();
            return;
        }
        int cur = RecordService.getSelectedSource(this);
        int next;
        if (cur == RecordService.SOURCE_UNPROCESSED) {
            next = RecordService.SOURCE_CAMCORDER;
        } else if (cur == RecordService.SOURCE_CAMCORDER) {
            next = RecordService.SOURCE_MIC;
        } else {
            next = RecordService.SOURCE_UNPROCESSED;
        }
        RecordService.setSelectedSource(this, next);
        updateSourceBadge();
        Toast.makeText(this, "Source: " + RecordService.sourceDisplayName(next), Toast.LENGTH_SHORT).show();
    }

    private void updateBatteryBadge() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        boolean unrestricted = pm == null || pm.isIgnoringBatteryOptimizations(getPackageName());
        btnBattery.setVisibility(unrestricted ? View.GONE : View.VISIBLE);
    }

    private void openBatterySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (Exception e) {
            try {
                Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception ignored) {
            }
        }
    }

    private void onRecordTapped() {
        if (RecordService.getCurrentState() == RecordService.STATE_IDLE) {
            stopPlayback();
            if (!hasMicPermission()) {
                pendingAutoRecord = true;
                requestMissingPermissionsIfNeeded();
                return;
            }
            RecordService.sendAction(this, RecordService.ACTION_START, true);
        } else {
            RecordService.sendAction(this, RecordService.ACTION_STOP, true);
        }
    }

    private void renderRecordState(int state, long elapsedMs, float amplitude) {
        if (state == RecordService.STATE_IDLE) {
            livePanel.setVisibility(View.GONE);
            btnPause.setVisibility(View.GONE);
            recIcon.setBackgroundResource(R.drawable.bg_rec_dot);
            levelBar.reset();
        } else if (state == RecordService.STATE_RECORDING) {
            livePanel.setVisibility(View.VISIBLE);
            btnPause.setVisibility(View.VISIBLE);
            btnPause.setText("Pause");
            tvRecStatus.setText("Recording");
            recDot.setAlpha(1f);
            tvTimer.setText(MemoStorage.formatDuration(elapsedMs));
            levelBar.pushLevel(amplitude);
            recIcon.setBackgroundResource(R.drawable.bg_stop_square);
        } else {
            livePanel.setVisibility(View.VISIBLE);
            btnPause.setVisibility(View.VISIBLE);
            btnPause.setText("Resume");
            tvRecStatus.setText("Paused");
            recDot.setAlpha(0.3f);
            tvTimer.setText(MemoStorage.formatDuration(elapsedMs));
            recIcon.setBackgroundResource(R.drawable.bg_stop_square);
        }
    }

    private void refreshMemos() {
        memos.clear();
        memos.addAll(MemoStorage.listMemos(this));
        tvEmpty.setVisibility(memos.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void togglePlay(MemoItem memo) {
        if (RecordService.getCurrentState() != RecordService.STATE_IDLE) {
            Toast.makeText(this, "Stop recording first", Toast.LENGTH_SHORT).show();
            return;
        }
        String path = memo.file.getAbsolutePath();
        if (path.equals(playingPath) && player != null) {
            if (player.isPlaying()) {
                player.pause();
                uiHandler.removeCallbacks(playbackTick);
            } else {
                player.start();
                uiHandler.post(playbackTick);
            }
            adapter.notifyDataSetChanged();
            return;
        }
        stopPlayback();
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setDataSource(path);
            mp.setOnCompletionListener(m -> {
                stopPlayback();
                adapter.notifyDataSetChanged();
            });
            mp.prepare();
            mp.start();
            player = mp;
            playingPath = path;
            uiHandler.post(playbackTick);
            adapter.notifyDataSetChanged();
        } catch (Exception e) {
            stopPlayback();
            Toast.makeText(this, "Could not play file", Toast.LENGTH_SHORT).show();
        }
    }

    private void stopPlayback() {
        uiHandler.removeCallbacks(playbackTick);
        try {
            if (player != null) {
                player.stop();
                player.release();
            }
        } catch (Exception ignored) {
        }
        player = null;
        playingPath = null;
    }

    private void showMemoMenu(MemoItem memo) {
        String[] options = new String[]{"Rename", "Share (.m4a)", "Delete"};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(memo.name)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        promptRename(memo);
                    } else if (which == 1) {
                        shareMemo(memo);
                    } else if (which == 2) {
                        confirmDelete(memo);
                    }
                })
                .show();
    }

    private void promptRename(MemoItem memo) {
        EditText input = new EditText(this);
        String current = memo.name.endsWith(".m4a")
                ? memo.name.substring(0, memo.name.length() - 4)
                : memo.name;
        input.setText(current);
        input.setSelection(current.length());
        input.setTextColor(0xFFF2F2F2);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Rename memo")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    if (memo.file.getAbsolutePath().equals(playingPath)) {
                        stopPlayback();
                    }
                    if (MemoStorage.renameMemo(memo, input.getText().toString()) == null) {
                        Toast.makeText(this, "Name already exists or invalid", Toast.LENGTH_SHORT).show();
                    }
                    refreshMemos();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void shareMemo(MemoItem memo) {
        try {
            Uri uri = MemoProvider.uriFor(memo.file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("audio/mp4");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "Share memo"));
        } catch (Exception e) {
            Toast.makeText(this, "Could not share file", Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmDelete(MemoItem memo) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Delete memo?")
                .setMessage(memo.name)
                .setPositiveButton("Delete", (d, w) -> {
                    if (memo.file.getAbsolutePath().equals(playingPath)) {
                        stopPlayback();
                    }
                    MemoStorage.deleteMemo(memo);
                    refreshMemos();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private boolean hasMicPermission() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMissingPermissionsIfNeeded() {
        List<String> needed = new ArrayList<>();
        if (!hasMicPermission()) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            }
        }
        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), REQ_PERMISSIONS);
        } else if (pendingAutoRecord) {
            pendingAutoRecord = false;
            RecordService.sendAction(this, RecordService.ACTION_START, true);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS && pendingAutoRecord && hasMicPermission()) {
            pendingAutoRecord = false;
            RecordService.sendAction(this, RecordService.ACTION_START, true);
        }
        refreshMemos();
    }

    private class MemoAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return memos.size();
        }

        @Override
        public MemoItem getItem(int position) {
            return memos.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView != null
                    ? convertView
                    : LayoutInflater.from(MainActivity.this).inflate(R.layout.item_memo, parent, false);
            MemoItem memo = memos.get(position);

            TextView tvName = view.findViewById(R.id.tvMemoName);
            TextView tvMeta = view.findViewById(R.id.tvMemoMeta);
            TextView tvPlay = view.findViewById(R.id.tvPlay);
            ProgressBar progress = view.findViewById(R.id.playProgress);

            tvName.setText(memo.name);
            boolean isActive = memo.file.getAbsolutePath().equals(playingPath);
            boolean isPlaying = isActive && player != null && player.isPlaying();

            if (isActive && player != null) {
                long cur = player.getCurrentPosition();
                long dur = Math.max(1L, Math.max(player.getDuration(), memo.durationMs));
                tvMeta.setText(MemoStorage.formatDuration(cur) + " / "
                        + MemoStorage.formatDuration(dur) + " · "
                        + MemoStorage.formatSize(memo.sizeBytes));
                progress.setVisibility(View.VISIBLE);
                progress.setMax((int) dur);
                progress.setProgress((int) cur);
                tvPlay.setText(isPlaying ? "II" : "▶");
            } else {
                tvMeta.setText(MemoStorage.formatDuration(memo.durationMs) + " · "
                        + MemoStorage.formatSize(memo.sizeBytes));
                progress.setVisibility(View.GONE);
                tvPlay.setText("▶");
            }

            tvPlay.setOnClickListener(v -> togglePlay(memo));
            return view;
        }
    }
}
