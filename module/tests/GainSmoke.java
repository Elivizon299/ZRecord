package dev.zrecord.integration;
import java.util.Arrays;

public class GainSmoke {
    public static void main(String[] args) {
        short[] pcm = new short[1200];
        Arrays.fill(pcm, (short)-20000);
        PcmGain gain = new PcmGain(48000, 1, 1f);
        gain.setTarget(0);
        gain.apply(pcm, 1, 1198);
        if (pcm[0] != -20000 || pcm[960] != 0 || pcm[1198] != 0 || pcm[1199] != -20000)
            throw new AssertionError("Mute ramp or bounds");
        gain.setTarget(1f);
        byte[] bytes = new byte[2400];
        for (int i = 0; i < bytes.length; i += 2) {
            bytes[i] = (byte)0xe0;
            bytes[i + 1] = (byte)0xb1;
        }
        gain.applyLittleEndian(bytes, 0, bytes.length);
        if (bytes[0] == (byte)0xe0 || bytes[2398] != (byte)0xe0 || bytes[2399] != (byte)0xb1)
            throw new AssertionError("Byte PCM restore");
        System.out.println("PASS: short PCM mute, byte PCM restore, bounded processing");
    }
}
