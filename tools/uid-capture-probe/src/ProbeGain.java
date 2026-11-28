package dev.zrecord.integration;

public final class ProbeGain {
    private final PcmGain gain;
    public ProbeGain(int rate, int channels, float initial) { gain = new PcmGain(rate, channels, initial); }
    public void setTarget(float level) { gain.setTarget(level); }
    public void applyLittleEndian(byte[] pcm, int offset, int size) { gain.applyLittleEndian(pcm, offset, size); }
}
