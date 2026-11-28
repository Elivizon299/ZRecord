package dev.zrecord.uidprobe;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.AudioTimestamp;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import java.io.File;
import dev.zrecord.integration.ProbeGain;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ProbeService extends Service {
    private static final String TAG = "ZRecordUidProbe";
    private static final int RATE = 48000;
    private static final int BYTES = RATE * 2 * 20;
    private final AtomicBoolean stop = new AtomicBoolean();
    private MediaProjection projection;
    static volatile boolean running;
    private SharedPreferences settings;

    private void status(String value) {
        settings.edit().putString("status", value).apply();
    }

    @Override public IBinder onBind(Intent ignored) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (projection != null) return START_NOT_STICKY;
        settings = getSharedPreferences("capture", MODE_PRIVATE);
        running = true;
        status("Захват двух источников…");
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("probe", "ZRecord UID Probe", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "probe")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("ZRecord пишет два источника").setOngoing(true).build(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        try {
            if (intent == null) throw new IllegalArgumentException("Missing capture consent");
            projection = getSystemService(MediaProjectionManager.class)
                    .getMediaProjection(-1, intent.getParcelableExtra("consent"));
            projection.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { stop.set(true); }
            }, new Handler(Looper.getMainLooper()));
            final int first = intent.getIntExtra("first", -1);
            final int second = intent.getIntExtra("second", -1);
            new Thread(() -> captureBoth(first, second), TAG).start();
        } catch (RuntimeException failure) {
            Log.e(TAG, "Projection failed", failure);
            stop.set(true);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void captureBoth(int first, int second) {
        CountDownLatch ready = new CountDownLatch(2);
        try {
            Thread a = new Thread(() -> capture(first, "gain_first", ready), "capture-" + first);
            Thread b = new Thread(() -> capture(second, "gain_second", ready), "capture-" + second);
            a.start();
            b.start();
            a.join();
            b.join();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            stop.set(true);
        } finally {
            stopSelf();
        }
    }

    private void capture(int uid, String gainKey, CountDownLatch ready) {
        AudioRecord record = null;
        boolean joined = false;
        try {
            AudioPlaybackCaptureConfiguration config = new AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUid(uid)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build();
            int buffer = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (buffer <= 0) throw new IllegalStateException("Unsupported capture format");
            record = new AudioRecord.Builder().setAudioPlaybackCaptureConfig(config)
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(Math.max(buffer, 4096)).build();
            ready.countDown();
            joined = true;
            ready.await();
            if (stop.get()) return;
            File file = new File(getFilesDir(), "uid-" + uid + ".pcm");
            File timing = new File(getFilesDir(), "uid-" + uid + ".timing.tsv");
            try (FileOutputStream out = new FileOutputStream(file);
                    PrintWriter stamps = new PrintWriter(timing, "UTF-8")) {
                stamps.println("frames_read	frame_position	monotonic_ns");
                AudioTimestamp stamp = new AudioTimestamp();
                ProbeGain gain = new ProbeGain(RATE, 1,
                        settings.getInt(gainKey, 100) * settings.getInt("gain_master", 100) / 10000f);
                int nextStamp = 0;
                record.startRecording();
                byte[] pcm = new byte[1920];
                int bytes = 0;
                long deadline = android.os.SystemClock.elapsedRealtime() + 24000;
                while (bytes < BYTES && !stop.get()
                        && android.os.SystemClock.elapsedRealtime() < deadline) {
                    int read = record.read(pcm, 0, Math.min(pcm.length, BYTES - bytes),
                            AudioRecord.READ_NON_BLOCKING);
                    if (read < 0) throw new IllegalStateException("AudioRecord read " + read);
                    if (read == 0) { Thread.sleep(5); continue; }
                    gain.setTarget(settings.getInt(gainKey, 100) * settings.getInt("gain_master", 100)
                            / 10000f);
                    gain.applyLittleEndian(pcm, 0, read);
                    out.write(pcm, 0, read);
                    bytes += read;
                    int frames = bytes / 2;
                    if (frames >= nextStamp && record.getTimestamp(stamp,
                            AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
                        stamps.println(frames + "	" + stamp.framePosition + "	" + stamp.nanoTime);
                        nextStamp = frames + RATE / 5;
                    }
                }
                if (stamps.checkError()) throw new IllegalStateException("Timing write failed");
                Log.i(TAG, "uid=" + uid + " bytes=" + bytes + " session=" + record.getAudioSessionId());
            }
        } catch (Exception failure) {
            stop.set(true);
            Log.e(TAG, "Capture failed uid=" + uid, failure);
        } finally {
            if (!joined) ready.countDown();
            if (record != null) record.release();
        }
    }

    @Override public void onDestroy() {
        running = false;
        boolean interrupted = stop.getAndSet(true);
        status(interrupted ? "Захват прерван. Подробности в журнале."
                : "Захват завершён. Дорожки сохранены.");
        if (projection != null) projection.stop();
        super.onDestroy();
    }
}
