package com.cutbypham.tinymemo;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaRecorder;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Captures UNPROCESSED PCM directly via AudioRecord, applies clean fixed makeup gain
 * with a soft limiter (no robotic AGC pumping or noise-gate muffling), and encodes
 * directly to AAC-LC .m4a using built-in MediaCodec + MediaMuxer.
 */
public final class RawNormalizedRecorder {

    private static final int SAMPLE_RATE = 48000;
    private static final int CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO;
    private static final int AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT;
    private static final int BIT_RATE = 192000;

    private static final String PREFS_NAME = "tiny_memo_prefs";
    private static final String PREF_CALIBRATED_GAIN = "calibrated_gain";

    // Fixed gain per recording (ZERO bumps/dips/pumping mid-file).
    // Measured speech level is saved on Stop to auto-calibrate the NEXT recording on any phone.
    private static final float MIN_GAIN = 1.0f;
    private static final float MAX_GAIN = 40.0f;          // up to +32 dB for quiet UNPROCESSED mics
    private static final float DEFAULT_GAIN = 24.0f;      // ~+27.6 dB starting point
    private static final float TARGET_RMS = 0.16f;        // ~-16 dBFS speech target
    private static final float SPEECH_RMS_GATE = 0.0008f; // ~-62 dBFS

    private final Context context;
    private final File outputFile;
    private volatile boolean recording = false;
    private volatile boolean paused = false;
    private volatile float latestAmplitude = 0f;

    private float fixedGain = DEFAULT_GAIN;
    private int speechChunksSeen = 0;
    private double speechRmsSum = 0.0;

    private Thread workerThread;
    private AudioRecord audioRecord;
    private MediaCodec encoder;
    private MediaMuxer muxer;
    private int trackIndex = -1;
    private boolean muxerStarted = false;

    public RawNormalizedRecorder(Context context, File outputFile) {
        this.context = context.getApplicationContext();
        this.outputFile = outputFile;
    }

    public float getLatestAmplitude() {
        return latestAmplitude;
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
        if (paused) {
            latestAmplitude = 0f;
        }
    }

    @SuppressLint("MissingPermission")
    public void start() throws IOException {
        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT);
        if (minBuf <= 0) {
            throw new IOException("Unsupported AudioRecord config");
        }
        int bufSize = Math.max(minBuf * 2, 4096);

        audioRecord = new AudioRecord(
                MediaRecorder.AudioSource.UNPROCESSED,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufSize
        );
        if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
            releaseAudioRecord();
            throw new IOException("UNPROCESSED AudioRecord failed to initialize");
        }

        MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1);
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        format.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, bufSize);

        encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        encoder.start();

        muxer = new MediaMuxer(outputFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        trackIndex = -1;
        muxerStarted = false;

        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        fixedGain = clampGain(prefs.getFloat(PREF_CALIBRATED_GAIN, DEFAULT_GAIN));
        speechChunksSeen = 0;
        speechRmsSum = 0.0;
        audioRecord.startRecording();
        recording = true;
        paused = false;

        final int chunkShorts = 1024;
        workerThread = new Thread(() -> runLoop(chunkShorts), "tiny-memo-raw-enc");
        workerThread.start();
    }

    public void stop() {
        recording = false;
        if (workerThread != null) {
            try {
                workerThread.join(2500L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            workerThread = null;
        }
        releaseAll();
        saveCalibratedGain();
    }

    private void saveCalibratedGain() {
        // Need at least ~0.5s of speech to update the device calibration cleanly
        if (speechChunksSeen < 25) {
            return;
        }
        float avgRms = (float) (speechRmsSum / speechChunksSeen);
        float measuredGain = clampGain(TARGET_RMS / Math.max(avgRms, 0.0005f));
        // Blend smoothly with prior calibration so one unusually quiet/loud memo doesn't skew it
        float blended = clampGain(fixedGain * 0.4f + measuredGain * 0.6f);
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putFloat(PREF_CALIBRATED_GAIN, blended)
                .apply();
    }

    private void runLoop(int chunkShorts) {
        short[] pcm = new short[chunkShorts];
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long totalFramesWritten = 0L;

        try {
            while (recording) {
                int read = audioRecord.read(pcm, 0, pcm.length);
                if (read <= 0) {
                    continue;
                }
                if (paused) {
                    drainEncoder(info, false);
                    continue;
                }

                // Measure speech level in background ONLY to calibrate future recordings (never jumps mid-file)
                double sumSq = 0.0;
                for (int i = 0; i < read; i++) {
                    float s = pcm[i] / 32768f;
                    sumSq += s * s;
                }
                float rawRms = (float) Math.sqrt(sumSq / read);
                if (rawRms > SPEECH_RMS_GATE) {
                    speechRmsSum += rawRms;
                    speechChunksSeen++;
                }

                // Apply rock-steady fixedGain + soft limiter for entire recording
                float peak = 0f;
                for (int i = 0; i < read; i++) {
                    float s = (pcm[i] / 32768f) * fixedGain;
                    float limited = softLimit(s);
                    float abs = Math.abs(limited);
                    if (abs > peak) {
                        peak = abs;
                    }
                    int out = Math.round(limited * 32767f);
                    if (out > 32767) out = 32767;
                    if (out < -32768) out = -32768;
                    pcm[i] = (short) out;
                }
                latestAmplitude = peak;

                int inIndex = encoder.dequeueInputBuffer(10000L);
                if (inIndex >= 0) {
                    ByteBuffer inBuf = encoder.getInputBuffer(inIndex);
                    if (inBuf != null) {
                        inBuf.clear();
                        int bytesToCopy = Math.min(inBuf.remaining(), read * 2);
                        int shortsToCopy = bytesToCopy / 2;
                        for (int i = 0; i < shortsToCopy; i++) {
                            inBuf.putShort(pcm[i]);
                        }
                        long ptsUs = (totalFramesWritten * 1_000_000L) / SAMPLE_RATE;
                        encoder.queueInputBuffer(inIndex, 0, shortsToCopy * 2, ptsUs, 0);
                        totalFramesWritten += shortsToCopy;
                    }
                }
                drainEncoder(info, false);
            }

            // Signal EOS cleanly
            int eosIndex = encoder.dequeueInputBuffer(10000L);
            if (eosIndex >= 0) {
                long ptsUs = (totalFramesWritten * 1_000_000L) / SAMPLE_RATE;
                encoder.queueInputBuffer(eosIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            }
            drainEncoder(info, true);
        } catch (Exception ignored) {
        }
    }

    private float clampGain(float g) {
        if (g < MIN_GAIN) return MIN_GAIN;
        if (g > MAX_GAIN) return MAX_GAIN;
        return g;
    }

    private float softLimit(float x) {
        float threshold = 0.80f;
        float abs = Math.abs(x);
        if (abs <= threshold) {
            return x;
        }
        // Smooth asymptotic curve approaching 0.99 without harsh clipping
        float excess = abs - threshold;
        float headroom = 1.0f - threshold;
        float compressed = threshold + headroom * (excess / (excess + headroom));
        return x >= 0f ? compressed : -compressed;
    }

    private void drainEncoder(MediaCodec.BufferInfo info, boolean waitForEos) {
        int loops = 0;
        while (true) {
            int outIndex = encoder.dequeueOutputBuffer(info, waitForEos ? 10000L : 0L);
            if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!waitForEos || loops++ > 50) {
                    break;
                }
            } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStarted) {
                    trackIndex = muxer.addTrack(encoder.getOutputFormat());
                    muxer.start();
                    muxerStarted = true;
                }
            } else if (outIndex >= 0) {
                ByteBuffer outBuf = encoder.getOutputBuffer(outIndex);
                if (outBuf != null
                        && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        && info.size > 0
                        && muxerStarted) {
                    outBuf.position(info.offset);
                    outBuf.limit(info.offset + info.size);
                    muxer.writeSampleData(trackIndex, outBuf, info);
                }
                encoder.releaseOutputBuffer(outIndex, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    break;
                }
            } else {
                break;
            }
        }
    }

    private void releaseAudioRecord() {
        try {
            if (audioRecord != null) {
                if (audioRecord.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord.stop();
                }
                audioRecord.release();
            }
        } catch (Exception ignored) {
        }
        audioRecord = null;
    }

    private void releaseAll() {
        releaseAudioRecord();
        try {
            if (encoder != null) {
                encoder.stop();
                encoder.release();
            }
        } catch (Exception ignored) {
        }
        encoder = null;
        try {
            if (muxer != null) {
                if (muxerStarted) {
                    muxer.stop();
                }
                muxer.release();
            }
        } catch (Exception ignored) {
        }
        muxer = null;
        muxerStarted = false;
    }
}
