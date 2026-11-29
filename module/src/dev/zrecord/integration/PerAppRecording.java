package dev.zrecord.integration;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioPlaybackConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.util.Log;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

final class PerAppRecording {
    private static final String TAG = "ZRecordSplit";
    private static PerAppRecording active;
    private final AudioRecord original;
    private final MediaProjection projection;
    private final AudioManager manager;
    private final java.io.File report;
    private long replaced, stock, gainZero, missingLevel;
    private final Set<Integer> capturedUids = new TreeSet<>();
    private final Method uidMethod;
    private final Method activeMethod;
    private final List<Input> inputs = new ArrayList<>();
    private Set<Integer> previous;
    private long nextScan;
    private long topologyReady;
    private int[] sum = new int[0];
    private boolean closed;

    static void install(ClassLoader loader, Supplier<Context> context) {
        Class<?> capture = XposedHelpers.findClass(
                "com.android.ztescreenshot.recordscreen.glrecord.ScreenCapture", loader);
        XposedHelpers.findAndHookMethod(capture, "initAudioSystemRecord",
                int.class, int.class, int.class, int.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam call) {
                if (call.hasThrowable() || !Boolean.TRUE.equals(call.getResult())
                        || (Integer) call.args[0] != 80) return;
                Context ctx = context.get();
                if (ctx == null) return;
                try {
                    AudioRecord original = (AudioRecord) XposedHelpers.getObjectField(
                            call.thisObject, "mAudioSystemRecord");
                    MediaProjection projection = (MediaProjection) XposedHelpers.getObjectField(
                            call.thisObject, "mMediaProjection");
                    if (original == null || projection == null || original.getChannelCount() != 1
                            || original.getAudioFormat() != AudioFormat.ENCODING_PCM_16BIT) return;
                    setActive(new PerAppRecording(original, projection, ctx));
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    Log.w(TAG, "Split input unavailable", failure);
                }
            }
        });
    }

    private PerAppRecording(AudioRecord original, MediaProjection projection, Context context)
            throws ReflectiveOperationException {
        this.original = original;
        this.projection = projection;
        manager = context.getSystemService(AudioManager.class);
        report = new java.io.File(context.getFilesDir(), "zrecord-split-last.txt");
        uidMethod = AudioPlaybackConfiguration.class.getMethod("getClientUid");
        activeMethod = AudioPlaybackConfiguration.class.getMethod("isActive");
    }

    private static synchronized void setActive(PerAppRecording current) {
        PerAppRecording previous = active;
        active = current;
        if (previous != null) previous.close();
    }

    static synchronized void release(Object record) {
        if (active != null && active.original == record) setActive(null);
    }

    static void apply(Object record, Object output, int offset, int count) {
        PerAppRecording current;
        synchronized (PerAppRecording.class) { current = active; }
        if (current == null || current.original != record) return;
        current.mix(output, offset, count);
    }

    private Set<Integer> activeUids() throws ReflectiveOperationException {
        Set<Integer> result = new TreeSet<>();
        for (AudioPlaybackConfiguration player : manager.getActivePlaybackConfigurations()) {
            if (!Boolean.TRUE.equals(activeMethod.invoke(player))) continue;
            int uid = (Integer) uidMethod.invoke(player);
            int usage = player.getAudioAttributes().getUsage();
            if (uid <= 0 || (usage != AudioAttributes.USAGE_GAME && usage != AudioAttributes.USAGE_MEDIA
                    && usage != AudioAttributes.USAGE_UNKNOWN)) return null;
            result.add(uid);
        }
        return result.size() <= 8 ? result : null;
    }

    private synchronized void mix(Object output, int offset, int count) {
        if (closed) return;
        int frames = output instanceof byte[] ? count / 2 : count;
        if (frames == 0) return;
        try {
            long now = android.os.SystemClock.elapsedRealtime();
            if (now >= nextScan) {
                nextScan = now + 300;
                Set<Integer> uids = activeUids();
                if (!java.util.Objects.equals(previous, uids)) {
                    clearInputs();
                    previous = uids;
                    if (uids != null) {
                        try {
                            for (int uid : uids) {
                                inputs.add(new Input(uid));
                                capturedUids.add(uid);
                            }
                        } catch (RuntimeException failure) {
                            clearInputs();
                            Log.w(TAG, "Split capture rejected", failure);
                        }
                    }
                    topologyReady = now + 100;
                }
            }
            if (inputs.isEmpty() || now < topologyReady) {
                stock += frames;
                return;
            }
            if (sum.length < frames) sum = new int[frames];
            java.util.Arrays.fill(sum, 0, frames, 0);
            long deadline = android.os.SystemClock.elapsedRealtime()
                    + Math.min(60, Math.max(12, (frames * 1000L) / original.getSampleRate()));
            for (Input input : inputs)
                if (input.pcm.length < frames) input.pcm = java.util.Arrays.copyOf(input.pcm, frames);
            while (true) {
                boolean complete = true;
                for (Input input : inputs) {
                    if (input.pending >= frames) continue;
                    int read = input.record.read(input.pcm, input.pending, frames - input.pending,
                            AudioRecord.READ_NON_BLOCKING);
                    if (read < 0) throw new IllegalStateException("Split read failed " + read);
                    input.pending += read;
                    if (input.pending < frames) complete = false;
                }
                if (complete) break;
                if (android.os.SystemClock.elapsedRealtime() >= deadline) {
                    stock += frames;
                    return;
                }
                android.os.SystemClock.sleep(2);
            }
            replaced += frames;
            for (Input input : inputs) {
                Float level = ZSoundLevels.lookup(input.uid, 0);
                if (level == null) missingLevel += frames;
                if (level != null && level == 0f) gainZero += frames;
                input.gain.setTarget(level != null ? level : 1f);
                input.gain.apply(input.pcm, 0, frames);
                for (int i = 0; i < frames; ++i) sum[i] += input.pcm[i];
                input.pending -= frames;
                if (input.pending > 0)
                    System.arraycopy(input.pcm, frames, input.pcm, 0, input.pending);
            }
            for (int i = 0; i < frames; ++i) {
                int value = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, sum[i]));
                if (output instanceof byte[]) {
                    byte[] bytes = (byte[]) output;
                    bytes[offset + i * 2] = (byte) value;
                    bytes[offset + i * 2 + 1] = (byte) (value >> 8);
                } else ((short[]) output)[offset + i] = (short) value;
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            close();
            Log.w(TAG, "Returning stock recording audio", failure);
        }
    }

    private void clearInputs() {
        for (Input input : inputs) input.record.release();
        inputs.clear();
    }

    private synchronized void close() {
        if (closed) return;
        closed = true;
        clearInputs();
        try (java.io.PrintWriter out = new java.io.PrintWriter(report, "UTF-8")) {
            out.println("uids=" + capturedUids);
            out.println("replaced_frames=" + replaced + " fallback_frames=" + stock
                    + " zero_gain_source_frames=" + gainZero + " missing_level_source_frames=" + missingLevel);
        } catch (java.io.IOException failure) {
            Log.w(TAG, "Cannot write capture diagnostics", failure);
        }
    }

    private final class Input {
        final int uid;
        final AudioRecord record;
        final PcmGain gain;
        short[] pcm = new short[0];
        int pending;

        Input(int uid) {
            this.uid = uid;
            int rate = original.getSampleRate();
            gain = new PcmGain(rate, 1, 1f);
            AudioPlaybackCaptureConfiguration config = new AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUid(uid).addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build();
            record = new AudioRecord.Builder().setAudioPlaybackCaptureConfig(config)
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                    .setBufferSizeInBytes(Math.max(original.getBufferSizeInFrames() * 4, rate)).build();
            try {
                record.startRecording();
                if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                    throw new IllegalStateException("Split capture failed to start");
            } catch (RuntimeException failure) {
                record.release();
                throw failure;
            }
        }
    }
}
