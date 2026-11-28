package dev.zrecord.integration;

import android.app.Application;
import android.content.Context;
import android.database.Cursor;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Process;
import android.util.Log;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements
        IXposedHookLoadPackage,
        IXposedHookZygoteInit {

    private static final String TAG = "ZRecord";
    private static final String TARGET =
        "com.android.ztescreenshot";

    private static volatile Context context;
    private static boolean installed;

    static {
        log("PROBE STATIC INITIALIZER");
    }

    public MainHook() {
        log("PROBE CONSTRUCTOR");
    }

    private static void log(String msg) {
        String line = "[v0.02]"
            + "[pid=" + Process.myPid() + "]"
            + "[uid=" + Process.myUid() + "] "
            + msg;

        try {
            Log.e(TAG, line);
        } catch (Throwable ignored) {}

        try {
            XposedBridge.log(TAG + ": " + line);
        } catch (Throwable ignored) {}
    }

    @Override
    public void initZygote(StartupParam param) {
        log("PROBE INIT_ZYGOTE path="
            + param.modulePath);
    }

    @Override
    public synchronized void handleLoadPackage(
            XC_LoadPackage.LoadPackageParam lp) {

        log("PROBE LOAD_PACKAGE"
            + " package=" + lp.packageName
            + " process=" + lp.processName
            + " first=" + lp.isFirstApplication);

        if (!TARGET.equals(lp.packageName)) {
            log("SKIP package=" + lp.packageName);
            return;
        }

        if (installed) return;

        log("TARGET MATCHED");

        int success = 0;

        try {
            XposedHelpers.findAndHookMethod(
                Application.class,
                "attach",
                Context.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(
                            MethodHookParam p) {
                        context = (Context) p.args[0];

                        log("APPLICATION ATTACHED "
                            + context.getPackageName());

                        new Thread(
                            MainHook::queryVolumes,
                            "ZRecord-Provider"
                        ).start();
                    }
                }
            );

            log("HOOK OK Application.attach");
            success++;

        } catch (Throwable e) {
            log("HOOK FAIL Application.attach " + e);
        }

        try {
            XposedBridge.hookAllConstructors(
                AudioRecord.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(
                            MethodHookParam p) {
                        if (!p.hasThrowable()) {
                            describe("CREATE",
                                (AudioRecord) p.thisObject);
                        }
                    }
                }
            );

            log("HOOK OK AudioRecord constructors");
            success++;

        } catch (Throwable e) {
            log("HOOK FAIL AudioRecord constructors " + e);
        }

        if (RecorderVolume.install(() -> context)) success++;
        if (hookAudio("startRecording")) success++;
        if (hookAudio("stop")) success++;
        if (hookAudio("release")) success++;

        try {
            XposedHelpers.findAndHookMethod(
                MediaRecorder.class,
                "setAudioSource",
                int.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(
                            MethodHookParam p) {
                        log("MEDIA_RECORDER source="
                            + p.args[0]);
                    }
                }
            );

            log("HOOK OK MediaRecorder.setAudioSource");
            success++;

        } catch (Throwable e) {
            log("HOOK FAIL MediaRecorder " + e);
        }

        installed = success > 0;

        log("INSTALL COMPLETE hooks=" + success);
    }

    private static boolean hookAudio(final String method) {
        try {
            int count = XposedBridge.hookAllMethods(
                AudioRecord.class,
                method,
                new XC_MethodHook() {

                    @Override
                    protected void beforeHookedMethod(
                            MethodHookParam p) {
                        if ("release".equals(method)) {
                            describe("RELEASE",
                                (AudioRecord) p.thisObject);
                        }
                    }

                    @Override
                    protected void afterHookedMethod(
                            MethodHookParam p) {

                        if (p.hasThrowable()) {
                            log(method + " FAILED "
                                + p.getThrowable());
                            return;
                        }

                        if (!"release".equals(method)) {
                            describe(method,
                                (AudioRecord) p.thisObject);
                        }

                        if ("startRecording".equals(method)) {
                            new Thread(
                                MainHook::queryVolumes,
                                "ZRecord-Provider"
                            ).start();
                        }
                    }
                }
            ).size();

            log("HOOK OK AudioRecord."
                + method + " count=" + count);

            return count > 0;

        } catch (Throwable e) {
            log("HOOK FAIL AudioRecord."
                + method + " " + e);
            return false;
        }
    }

    private static void describe(
            String event, AudioRecord r) {
        try {
            log(event
                + " source=" + r.getAudioSource()
                + " rate=" + r.getSampleRate()
                + " channels=" + r.getChannelCount()
                + " encoding=" + r.getAudioFormat()
                + " session=" + r.getAudioSessionId()
                + " state=" + r.getState()
                + " recording=" + r.getRecordingState());

        } catch (Throwable e) {
            log(event + " ERROR " + e);
        }
    }

    private static void queryVolumes() {

        Context ctx = context;

        if (ctx == null) {
            log("PROVIDER Context unavailable");
            return;
        }

        Uri uri = Uri.parse(
            "content://com.zte.zsound.provider.AppVolumeProvider");

        try (Cursor c = ctx.getContentResolver()
                .query(uri, null, null, null, null)) {

            if (c == null) {
                log("PROVIDER NULL CURSOR");
                return;
            }

            int pkg = c.getColumnIndexOrThrow("package_name");
            int uid = c.getColumnIndexOrThrow("uid");
            int vol = c.getColumnIndexOrThrow("volume");
            int dev = c.getColumnIndexOrThrow("device");

            log("PROVIDER OK rows=" + c.getCount());

            while (c.moveToNext()) {
                log("VOLUME package=" + c.getString(pkg)
                    + " uid=" + c.getInt(uid)
                    + " gain=" + c.getDouble(vol)
                    + " device=" + c.getInt(dev));
            }

        } catch (Throwable e) {
            log("PROVIDER FAILED " + e);
        }
    }
}
