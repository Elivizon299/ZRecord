package dev.zrecord.integration;

final class PcmGain {
    private final int transitionSamples;
    private float current, target, step;
    private int remaining;

    PcmGain(int sampleRate, int channels, float initial) {
        transitionSamples = Math.max(1, sampleRate / 50 * channels);
        current = target = initial;
    }

    void setTarget(float gain) {
        if (target == gain) return;
        target = gain;
        remaining = transitionSamples;
        step = (target - current) / remaining;
    }

    private short scale(short sample) {
        if (remaining > 0) {
            current += step;
            if (--remaining == 0) current = target;
        }
        return (short) Math.round(sample * current);
    }

    void apply(short[] pcm, int offset, int samples) {
        for (int i = offset, end = offset + samples; i < end; ++i)
            pcm[i] = scale(pcm[i]);
    }

    void applyLittleEndian(byte[] pcm, int offset, int bytes) {
        for (int i = offset, end = offset + bytes - 1; i < end; i += 2) {
            short sample = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8));
            short result = scale(sample);
            pcm[i] = (byte) result;
            pcm[i + 1] = (byte) (result >> 8);
        }
    }
}
