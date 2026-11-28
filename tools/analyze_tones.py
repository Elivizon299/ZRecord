import argparse
import math
import wave

import numpy as np


def tone_dbfs(samples, rate, hz):
    window = np.hanning(len(samples))
    phase = np.exp(-2j * np.pi * hz * np.arange(len(samples)) / rate)
    peak = 2 * np.abs((window * phase) @ samples) / window.sum()
    return 20 * math.log10(max(peak, 1e-12))


def main():
    parser = argparse.ArgumentParser(description="Measure the two ZRecord probe tones in PCM WAV.")
    parser.add_argument("wav")
    parser.add_argument("--start", type=float, default=0)
    args = parser.parse_args()
    with wave.open(args.wav, "rb") as wav:
        rate = wav.getframerate()
        channels = wav.getnchannels()
        if wav.getsampwidth() != 2 or args.start < 0:
            parser.error("Use PCM16 WAV and a nonnegative start offset.")
        wav.setpos(round(args.start * rate))
        for second in range((wav.getnframes() - wav.tell()) // rate):
            block = np.frombuffer(wav.readframes(rate), dtype="<i2")
            block = block.reshape(-1, channels).astype(float) / 32768
            values = [max(tone_dbfs(c, rate, hz) for c in block.T) for hz in (437, 997)]
            print(f"{args.start + second:7.2f}s  437 Hz {values[0]:7.2f} dBFS  997 Hz {values[1]:7.2f} dBFS")


if __name__ == "__main__":
    main()
