package dev.zrecord.integration;

import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class ZygiskEntry {
    private static final String TAG = "ZSoundKsu";
    private static final List<Method> installed = new ArrayList<>();
    private static RecorderCore core;

    private static native Method hook(Method target, Callback listener, Method callback);
    private static native boolean unhook(Method target);
    private static native Application currentApplication();

    private ZygiskEntry() {}

    public static boolean install() {
        Thread startup = new Thread(() -> {
            long deadline = SystemClock.elapsedRealtime() + 15000;
            while (SystemClock.elapsedRealtime() < deadline) {
                Application application = currentApplication();
                Looper main = Looper.getMainLooper();
                if (application != null && main != null) {
                    new Handler(main).post(() -> attach(application));
                    return;
                }
                SystemClock.sleep(50);
            }
            Log.e(TAG, "Recorder application context not available");
        }, "ZSound-KernelSU");
        startup.setDaemon(true);
        startup.start();
        return true;
    }

    private static synchronized void attach(Context context) {
        if (core != null || !"com.android.ztescreenshot".equals(context.getPackageName())) return;
        int firstHook = installed.size();
        try {
            Class<?> capture = Class.forName(
                    "com.android.ztescreenshot.recordscreen.glrecord.ScreenCapture",
                    false, context.getClassLoader());
            Field record = capture.getDeclaredField("mAudioSystemRecord");
            Field projection = capture.getDeclaredField("mMediaProjection");
            record.setAccessible(true);
            projection.setAccessible(true);
            RecorderCore next = new RecorderCore(context);
            after(AudioRecord.class.getMethod("startRecording"),
                    (args, result) -> next.started((AudioRecord) args[0]));
            after(AudioRecord.class.getMethod("read", byte[].class, int.class, int.class),
                    (args, result) -> next.apply(args[0], args[1], (int) args[2], (int) result));
            after(AudioRecord.class.getMethod("read", short[].class, int.class, int.class),
                    (args, result) -> next.apply(args[0], args[1], (int) args[2], (int) result));
            after(AudioRecord.class.getMethod("stop"), (args, result) -> next.stopped(args[0]));
            after(AudioRecord.class.getMethod("release"), (args, result) -> next.stopped(args[0]));
            after(capture.getDeclaredMethod("initAudioSystemRecord",
                            int.class, int.class, int.class, int.class),
                    (args, result) -> {
                        if ((int) args[1] == 80 && Boolean.TRUE.equals(result))
                            PerAppRecording.attach((AudioRecord) record.get(args[0]),
                                    (MediaProjection) projection.get(args[0]), context);
                    });
            ZSoundLevels.observe(context);
            core = next;
            try (java.io.PrintWriter status = new java.io.PrintWriter(
                    new java.io.File(context.getFilesDir(), "zsound-ksu-ready.txt"), "UTF-8")) {
                status.println("audio hooks installed in PID " + android.os.Process.myPid());
            } catch (java.io.IOException failure) {
                Log.w(TAG, "Could not write readiness marker", failure);
            }
            Log.i(TAG, "Recorder audio hooks installed");
        } catch (ReflectiveOperationException | RuntimeException failure) {
            for (int i = installed.size() - 1; i >= firstHook; --i)
                unhook(installed.remove(i));
            try (java.io.PrintWriter status = new java.io.PrintWriter(
                    new java.io.File(context.getFilesDir(), "zsound-ksu-ready.txt"), "UTF-8")) {
                status.println("failed in PID " + android.os.Process.myPid() + ": " + failure);
            } catch (java.io.IOException unavailable) {
                failure.addSuppressed(unavailable);
            }
            Log.e(TAG, "Recorder audio hook installation failed", failure);
        }
    }

    private static void after(Method target, After callback) throws ReflectiveOperationException {
        Callback holder = new Callback(callback);
        Method backup = hook(target, holder, Callback.class.getDeclaredMethod("invoke", Object[].class));
        if (backup == null) throw new IllegalStateException("Cannot hook " + target.getName());
        backup.setAccessible(true);
        holder.backup = backup;
        installed.add(target);
    }

    @FunctionalInterface
    private interface After { void run(Object[] args, Object result) throws ReflectiveOperationException; }

    public static final class Callback {
        private final After after;
        private volatile Method backup;

        private Callback(After after) { this.after = after; }

        public Object invoke(Object[] arguments) throws Throwable {
            final Object result;
            try {
                result = backup.invoke(arguments[0], Arrays.copyOfRange(arguments, 1, arguments.length));
            } catch (InvocationTargetException wrapped) {
                throw wrapped.getCause();
            }
            try {
                after.run(arguments, result);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                Log.w(TAG, "Callback left stock audio unchanged", failure);
            }
            return result;
        }
    }
}
