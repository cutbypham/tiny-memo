package com.cutbypham.tinymemo;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

import java.io.File;
import java.util.concurrent.CopyOnWriteArraySet;

public class RecordService extends Service {

    public static final int STATE_IDLE = 0;
    public static final int STATE_RECORDING = 1;
    public static final int STATE_PAUSED = 2;

    public static final String ACTION_START = "com.cutbypham.tinymemo.ACTION_START";
    public static final String ACTION_STOP = "com.cutbypham.tinymemo.ACTION_STOP";
    public static final String ACTION_PAUSE_RESUME = "com.cutbypham.tinymemo.ACTION_PAUSE_RESUME";
    public static final String ACTION_TOGGLE = "com.cutbypham.tinymemo.ACTION_TOGGLE";
    public static final String EXTRA_VIBRATE = "vibrate";

    public static final String PREFS_NAME = "tiny_memo_prefs";
    public static final String PREF_AUDIO_SOURCE = "audio_source";

    public static final int SOURCE_MIC = MediaRecorder.AudioSource.MIC;
    public static final int SOURCE_CAMCORDER = MediaRecorder.AudioSource.CAMCORDER;
    public static final int SOURCE_UNPROCESSED = MediaRecorder.AudioSource.UNPROCESSED;

    private static final String CHANNEL_ID = "tiny_memo_recording";
    private static final int NOTIFICATION_ID = 1001;

    public static int getSelectedSource(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(PREF_AUDIO_SOURCE, SOURCE_UNPROCESSED);
    }

    public static void setSelectedSource(Context context, int source) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(PREF_AUDIO_SOURCE, source)
                .apply();
    }

    public static String sourceLabel(int source) {
        if (source == SOURCE_UNPROCESSED) {
            return "RAW";
        }
        if (source == SOURCE_CAMCORDER) {
            return "CAM";
        }
        return "MIC";
    }

    public static String sourceDisplayName(int source) {
        if (source == SOURCE_UNPROCESSED) {
            return "UNPROCESSED";
        }
        if (source == SOURCE_CAMCORDER) {
            return "CAMCORDER";
        }
        return "MIC";
    }

    public interface StateListener {
        void onState(int state, long elapsedMs, float amplitude, String fileName);
    }

    public interface SavedListener {
        void onSaved();
    }

    private static volatile int currentState = STATE_IDLE;
    private static volatile long latestElapsedMs = 0L;
    private static volatile float latestAmplitude = 0f;
    private static volatile String latestFileName = null;

    private static final CopyOnWriteArraySet<StateListener> stateListeners = new CopyOnWriteArraySet<>();
    private static final CopyOnWriteArraySet<SavedListener> savedListeners = new CopyOnWriteArraySet<>();

    private MediaRecorder recorder;
    private File tmpFile;
    private File finalFile;
    private PowerManager.WakeLock wakeLock;

    private long startElapsedRealtime = 0L;
    private long accumulatedMs = 0L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (currentState == STATE_RECORDING) {
                float amp = 0f;
                try {
                    if (recorder != null) {
                        amp = Math.max(0f, Math.min(1f, recorder.getMaxAmplitude() / 32767f));
                    }
                } catch (Exception ignored) {
                }
                long elapsed = currentElapsedMs();
                String name = finalFile != null ? finalFile.getName() : null;
                publishState(STATE_RECORDING, elapsed, amp, name);
                handler.postDelayed(this, 100L);
            }
        }
    };

    public static int getCurrentState() {
        return currentState;
    }

    public static void addStateListener(StateListener listener) {
        stateListeners.add(listener);
        listener.onState(currentState, latestElapsedMs, latestAmplitude, latestFileName);
    }

    public static void removeStateListener(StateListener listener) {
        stateListeners.remove(listener);
    }

    public static void addSavedListener(SavedListener listener) {
        savedListeners.add(listener);
    }

    public static void removeSavedListener(SavedListener listener) {
        savedListeners.remove(listener);
    }

    public static void sendAction(Context context, String action, boolean vibrate) {
        Intent intent = new Intent(context, RecordService.class);
        intent.setAction(action);
        intent.putExtra(EXTRA_VIBRATE, vibrate);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && (ACTION_START.equals(action) || ACTION_TOGGLE.equals(action))) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    private static void publishState(int state, long elapsedMs, float amplitude, String fileName) {
        currentState = state;
        latestElapsedMs = elapsedMs;
        latestAmplitude = amplitude;
        latestFileName = fileName;
        for (StateListener l : stateListeners) {
            l.onState(state, elapsedMs, amplitude, fileName);
        }
    }

    private static void notifySaved() {
        for (SavedListener l : savedListeners) {
            l.onSaved();
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_START.equals(action)) {
            if (currentState == STATE_IDLE) {
                startRecording(intent.getBooleanExtra(EXTRA_VIBRATE, false));
            }
        } else if (ACTION_STOP.equals(action)) {
            if (currentState != STATE_IDLE) {
                stopRecording(true);
            } else {
                stopSelf();
            }
        } else if (ACTION_PAUSE_RESUME.equals(action)) {
            if (currentState == STATE_RECORDING) {
                pauseRecording();
            } else if (currentState == STATE_PAUSED) {
                resumeRecording();
            }
        } else if (ACTION_TOGGLE.equals(action)) {
            if (currentState == STATE_IDLE) {
                startRecording(true);
            } else {
                stopRecording(true);
            }
        }
        return START_NOT_STICKY;
    }

    private void startRecording(boolean vibrate) {
        File[] pair = MemoStorage.createTempAndFinalFiles(this);
        tmpFile = pair[0];
        finalFile = pair[1];

        int source = getSelectedSource(this);
        try {
            MediaRecorder rec = createRecorder();
            rec.setAudioSource(source);
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            rec.setAudioChannels(1);
            rec.setAudioSamplingRate(48000);
            rec.setAudioEncodingBitRate(96000);
            rec.setOutputFile(tmpFile.getAbsolutePath());
            rec.prepare();
            rec.start();
            recorder = rec;
        } catch (Exception e) {
            releaseRecorder();
            if (source != SOURCE_MIC) {
                try {
                    MediaRecorder fallback = createRecorder();
                    fallback.setAudioSource(SOURCE_MIC);
                    fallback.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                    fallback.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                    fallback.setAudioChannels(1);
                    fallback.setAudioSamplingRate(48000);
                    fallback.setAudioEncodingBitRate(96000);
                    fallback.setOutputFile(tmpFile.getAbsolutePath());
                    fallback.prepare();
                    fallback.start();
                    recorder = fallback;
                    source = SOURCE_MIC;
                } catch (Exception ignored) {
                    releaseRecorder();
                    if (tmpFile != null) {
                        tmpFile.delete();
                    }
                    tmpFile = null;
                    finalFile = null;
                    publishState(STATE_IDLE, 0L, 0f, null);
                    stopSelf();
                    return;
                }
            } else {
                if (tmpFile != null) {
                    tmpFile.delete();
                }
                tmpFile = null;
                finalFile = null;
                publishState(STATE_IDLE, 0L, 0f, null);
                stopSelf();
                return;
            }
        }

        acquireWakeLock();
        accumulatedMs = 0L;
        startElapsedRealtime = SystemClock.elapsedRealtime();
        currentState = STATE_RECORDING;

        startForegroundCompat(buildNotification(STATE_RECORDING, 0L));
        if (vibrate) {
            buzz(45L);
        }
        publishState(STATE_RECORDING, 0L, 0f, finalFile.getName());
        handler.post(tickRunnable);
    }

    private void pauseRecording() {
        try {
            if (recorder != null) {
                recorder.pause();
            }
        } catch (Exception ignored) {
            return;
        }
        accumulatedMs += (SystemClock.elapsedRealtime() - startElapsedRealtime);
        currentState = STATE_PAUSED;
        handler.removeCallbacks(tickRunnable);
        releaseWakeLock();
        updateNotification(STATE_PAUSED, accumulatedMs);
        publishState(STATE_PAUSED, accumulatedMs, 0f, finalFile != null ? finalFile.getName() : null);
    }

    private void resumeRecording() {
        try {
            if (recorder != null) {
                recorder.resume();
            }
        } catch (Exception ignored) {
            return;
        }
        acquireWakeLock();
        startElapsedRealtime = SystemClock.elapsedRealtime();
        currentState = STATE_RECORDING;
        updateNotification(STATE_RECORDING, accumulatedMs);
        publishState(STATE_RECORDING, accumulatedMs, 0f, finalFile != null ? finalFile.getName() : null);
        handler.post(tickRunnable);
    }

    private void stopRecording(boolean vibrate) {
        handler.removeCallbacks(tickRunnable);
        try {
            if (recorder != null) {
                recorder.stop();
            }
        } catch (Exception ignored) {
        }
        releaseRecorder();
        releaseWakeLock();

        File saved = (tmpFile != null && finalFile != null)
                ? MemoStorage.finalizeTempFile(tmpFile, finalFile)
                : null;
        tmpFile = null;
        finalFile = null;
        accumulatedMs = 0L;
        currentState = STATE_IDLE;

        if (vibrate) {
            buzz(70L);
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        publishState(STATE_IDLE, 0L, 0f, saved != null ? saved.getName() : null);
        if (saved != null) {
            notifySaved();
        }
        stopSelf();
    }

    private long currentElapsedMs() {
        if (currentState == STATE_RECORDING) {
            return accumulatedMs + (SystemClock.elapsedRealtime() - startElapsedRealtime);
        }
        if (currentState == STATE_PAUSED) {
            return accumulatedMs;
        }
        return 0L;
    }

    @SuppressWarnings("deprecation")
    private MediaRecorder createRecorder() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return new MediaRecorder(this);
        }
        return new MediaRecorder();
    }

    private void releaseRecorder() {
        try {
            if (recorder != null) {
                recorder.reset();
                recorder.release();
            }
        } catch (Exception ignored) {
        }
        recorder = null;
    }

    private void acquireWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            return;
        }
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tiny-memo:recording");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(6L * 60L * 60L * 1000L);
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) {
        }
        wakeLock = null;
    }

    @SuppressWarnings("deprecation")
    private void buzz(long durationMs) {
        try {
            Vibrator vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(durationMs);
            }
        } catch (Exception ignored) {
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) {
                return;
            }
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Recording",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Active voice memo recording");
            channel.setShowBadge(false);
            channel.setSound(null, null);
            nm.createNotificationChannel(channel);
        }
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void updateNotification(int state, long elapsedMs) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification(state, elapsedMs));
        }
    }

    private Notification buildNotification(int state, long elapsedMs) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

        PendingIntent openIntent = PendingIntent.getActivity(
                this,
                0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                flags
        );
        PendingIntent pauseResumeIntent = PendingIntent.getService(
                this,
                1,
                new Intent(this, RecordService.class).setAction(ACTION_PAUSE_RESUME),
                flags
        );
        PendingIntent stopIntent = PendingIntent.getService(
                this,
                2,
                new Intent(this, RecordService.class).setAction(ACTION_STOP),
                flags
        );

        boolean isRecording = (state == STATE_RECORDING);
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        builder.setSmallIcon(R.drawable.ic_mic_tile)
                .setContentTitle(isRecording ? "Recording memo" : "Recording paused")
                .setContentText(isRecording
                        ? "Documents/tiny-memo/"
                        : MemoStorage.formatDuration(elapsedMs) + " · Paused")
                .setContentIntent(openIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setUsesChronometer(isRecording)
                .setWhen(System.currentTimeMillis() - elapsedMs)
                .addAction(new Notification.Action.Builder(
                        null,
                        isRecording ? "Pause" : "Resume",
                        pauseResumeIntent
                ).build())
                .addAction(new Notification.Action.Builder(
                        null,
                        "Stop & Save",
                        stopIntent
                ).build());

        return builder.build();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(tickRunnable);
        releaseWakeLock();
        super.onDestroy();
    }
}
