package dev.zrecord.integration;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.os.Handler;
import android.os.Looper;

final class RecorderCore {
    private final Handler main;
    private final AudioManager audio;
    private volatile Session active;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            Session session = active;
            if (session == null) return;
            session.target = readVolume();
            main.postDelayed(this, 100);
        }
    };

    RecorderCore(Context context) {
        main = new Handler(Looper.getMainLooper());
        audio = context.getSystemService(AudioManager.class);
    }

    void started(AudioRecord record) {
        if (record.getAudioSource() != 80 || record.getAudioFormat() != AudioFormat.ENCODING_PCM_16BIT)
            return;
        active = new Session(record, readVolume());
        main.removeCallbacks(poll);
        main.post(poll);
    }

    void stopped(Object record) {
        Session session = active;
        if (session == null || session.record != record) return;
        active = null;
        PerAppRecording.release(record);
        main.removeCallbacks(poll);
    }

    void apply(Object record, Object output, int offset, int count) {
        Session session = active;
        if (session == null || session.record != record || count <= 0) return;
        PerAppRecording.apply(record, output, offset, count);
        session.gain.setTarget(session.target);
        if (output instanceof byte[]) session.gain.applyLittleEndian((byte[]) output, offset, count);
        else session.gain.apply((short[]) output, offset, count);
    }

    private float readVolume() {
        if (audio == null) return 1f;
        try {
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
