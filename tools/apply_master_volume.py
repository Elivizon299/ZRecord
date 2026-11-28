import argparse
import json
import math
import wave
from pathlib import Path

import numpy as np


def apply_master(samples, rate, changes, max_level, *, quantize=True):
    """Apply a common gain to all channels, ramping over 20 ms at each change."""
    points = [(round(t * rate), level / max_level) for t, level in changes]
    if points[-1][0] >= len(samples):
        raise ValueError("Last change must be within the recording.")
    gain = np.empty(len(samples), dtype=np.float32)
    ramp_frames = max(1, round(rate * 0.020))
    previous = points[0][1]
    for i, (start, target) in enumerate(points):
        end = points[i + 1][0] if i + 1 < len(points) else len(samples)
        count = min(end - start, ramp_frames)
        gain[start:start + count] = previous + (target - previous) * np.arange(count) / ramp_frames
        gain[start + count:end] = target
        if count:
            previous = target if end - start >= ramp_frames else gain[end - 1]
    scaled = samples * gain[:, None]
    return np.rint(scaled).astype("<i2") if quantize else scaled


def main():
    parser = argparse.ArgumentParser(description="Apply a measured master-volume timeline to a PCM16 recording.")
    parser.add_argument("input", type=Path)
    parser.add_argument("timeline", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    if args.input.resolve() == args.output.resolve():
        parser.error("Choose a separate output file.")
    config = json.loads(args.timeline.read_text(encoding="utf-8"))
    ceiling = float(config["max_level"])
    changes = [(float(row["seconds"]), float(row["level"])) for row in config["changes"]]
    if (not math.isfinite(ceiling) or ceiling <= 0 or not changes or changes[0][0] != 0
            or any(not math.isfinite(t) or not 0 <= level <= ceiling for t, level in changes)
            or any(a[0] >= b[0] for a, b in zip(changes, changes[1:]))):
        parser.error("Provide ordered volume levels starting at second 0, within [0, max_level].")
    with wave.open(str(args.input), "rb") as wav:
        params = wav.getparams()
        if params.sampwidth != 2 or not params.nframes:
            parser.error("Input must be nonempty PCM16 WAV.")
        samples = np.frombuffer(wav.readframes(params.nframes), dtype="<i2").reshape(-1, params.nchannels)
    with wave.open(str(args.output), "wb") as wav:
        wav.setparams(params)
        wav.writeframes(apply_master(samples, params.framerate, changes, ceiling).tobytes())


if __name__ == "__main__":
    main()
