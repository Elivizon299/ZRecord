package dev.zrecord.integration;

import android.content.Context;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

final class ZSoundLevels {
    private static final String TAG = "ZRecord";
    private static final Uri URI =
            Uri.parse("content://com.zte.zsound.provider.AppVolumeProvider");
    private static final String[] COLUMNS = {"uid", "device", "volume"};
    private static boolean observing;
    private static volatile Map<Long, Float> snapshot = Collections.emptyMap();

    static synchronized void observe(Context context) {
        if (observing) return;
        observing = true;
        HandlerThread worker = new HandlerThread("ZRecord-ZSound");
        worker.start();
        Handler handler = new Handler(worker.getLooper());
        handler.post(() -> {
            try {
                context.getContentResolver().registerContentObserver(URI, false,
                        new ContentObserver(handler) {
                            @Override public void onChange(boolean selfChange) { refresh(context); }
                        });
            } catch (RuntimeException failure) {
                Log.w(TAG, "zsound_observer_unavailable", failure);
            }
            refresh(context);
        });
    }

    static Float lookup(int uid, int device) { return snapshot.get(key(uid, device)); }

    private static long key(int uid, int device) {
        return ((long) uid << 32) | (device & 0xffffffffL);
    }

    private static void refresh(Context context) {
        Map<Long, Float> result = new HashMap<>();
        try (Cursor cursor = context.getContentResolver().query(URI, COLUMNS, null, null, null)) {
            if (cursor == null) throw new IllegalStateException("No ZSound cursor");
            int uid = cursor.getColumnIndexOrThrow("uid");
            int device = cursor.getColumnIndexOrThrow("device");
            int volume = cursor.getColumnIndexOrThrow("volume");
            while (cursor.moveToNext()) {
                if (cursor.isNull(uid) || cursor.isNull(device) || cursor.isNull(volume)) continue;
                int app = cursor.getInt(uid);
                float value = cursor.getFloat(volume);
                if (app > 0 && Float.isFinite(value) && value >= 0f && value <= 1f)
                    result.put(key(app, cursor.getInt(device)), value);
            }
            snapshot = Collections.unmodifiableMap(result);
            Log.i(TAG, "zsound_levels_loaded rows=" + result.size());
        } catch (RuntimeException failure) {
            snapshot = Collections.emptyMap();
            Log.w(TAG, "zsound_levels_unavailable", failure);
        }
    }
}
