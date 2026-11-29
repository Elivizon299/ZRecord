package dev.zrecord.integration;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

import java.util.function.Supplier;

final class RecorderVolume {
    private static final String TAG = "ZRecordVolume";
    // OEM playback loopback source observed in the stock recorder.
    private static final int SYSTEM_RECORD = 80;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Supplier<Context> context;
    private volatile Session active;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            Session session = active;
            if (session == null) return;
            float next = readVolume();
            if (next != session.target) {
                session.target = next;
                Log.i(TAG, "master_gain=" + next);
            }
            main.postDelayed(this, 100);
        }
    };

    private RecorderVolume(Supplier<Context> context) {
        this.context = context;
    }

    static boolean install(Supplier<Context> context) {
        RecorderVolume volume = new RecorderVolume(context);
        try {
            XC_MethodHook read = new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam call) {
                    if (call.hasThrowable()) return;
                    Session session = volume.active;
                    if (session == null || session.record != call.thisObject) return;
                    int count = (Integer) call.getResult();
                    if (count <= 0) return;
                    int offset = (Integer) call.args[1];
                    PerAppRecording.apply(call.thisObject, call.args[0], offset, count);
                    session.gain.setTarget(session.target);
                    if (call.args[0] instanceof byte[])
                        session.gain.applyLittleEndian((byte[]) call.args[0], offset, count);
                    else
                        session.gain.apply((short[]) call.args[0], offset, count);
                }
            };
            XposedHelpers.findAndHookMethod(AudioRecord.class, "read", byte[].class, int.class, int.class, read);
            XposedHelpers.findAndHookMethod(AudioRecord.class, "read", short[].class, int.class, int.class, read);
            XC_MethodHook stop = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    if (volume.active != null && volume.active.record == call.thisObject) {
                        volume.active = null;
                        PerAppRecording.release(call.thisObject);
                        volume.main.removeCallbacks(volume.poll);
                    }
                }
            };
            XposedHelpers.findAndHookMethod(AudioRecord.class, "stop", stop);
            XposedHelpers.findAndHookMethod(AudioRecord.class, "release", stop);
            XposedHelpers.findAndHookMethod(AudioRecord.class, "startRecording", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam call) {
                    if (call.hasThrowable()) return;
                    AudioRecord record = (AudioRecord) call.thisObject;
                    if (record.getAudioSource() != SYSTEM_RECORD || record.getAudioFormat() != AudioFormat.ENCODING_PCM_16BIT) return;
                    volume.active = new Session(record, volume.readVolume());
                    volume.main.removeCallbacks(volume.poll);
                    volume.main.post(volume.poll);
                    Log.i(TAG, "source=80 master_gain=" + volume.active.target);
                }
            });
            Log.i(TAG, "Internal recording volume hooks installed");
            return true;
        } catch (RuntimeException | LinkageError error) {
            Log.e(TAG, "Cannot install recording volume hooks", error);
            return false;
        }
    }

    private float readVolume() {
        Context ctx = context.get();
        if (ctx == null) return 1f;
        try {
            AudioManager audio = ctx.getSystemService(AudioManager.class);
            if (audio == null) return 1f;
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            if (max <= 0) return 1f;
            if (audio.isStreamMute(AudioManager.STREAM_MUSIC)) return 0f;
            int level = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            return Math.max(0f, Math.min(1f, (float) level / max));
        } catch (RuntimeException denied) {
            return 1f;
        }
    }

    private static final class Session {
        final AudioRecord record;
        final PcmGain gain;
        volatile float target;

        Session(AudioRecord record, float target) {
            this.record = record;
            this.target = target;
            gain = new PcmGain(record.getSampleRate(), record.getChannelCount(), target);
        }
    }
}
