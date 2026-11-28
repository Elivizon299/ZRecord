"""Mix aligned, independently captured application tracks with ZSound-style levels."""
import argparse
import json
import math
import wave
from pathlib import Path

import numpy as np

from apply_master_volume import apply_master


def timeline(rows):
    points = [(float(row["seconds"]), float(row["level"])) for row in rows]
    if (not points or points[0][0] != 0
            or any(not math.isfinite(t) or not 0 <= level <= 100 for t, level in points)
            or any(a[0] >= b[0] for a, b in zip(points, points[1:]))):
        raise ValueError("Volume timelines must start at second 0 and use levels from 0 to 100.")
    return points


def mix(config, base, output):
    total = None
    params = None
    if not config["sources"]:
        raise ValueError("At least one source is required.")
    master = timeline(config.get("master", [{"seconds": 0, "level": 100}]))
    for name, source in config["sources"].items():
        path = (base / source["wav"]).resolve()
        if path == output.resolve():
            raise ValueError("Choose an output distinct from the source tracks.")
        with wave.open(str(path), "rb") as wav:
            current = wav.getparams()
            if current.sampwidth != 2 or not current.nframes or current.comptype != "NONE":
                raise ValueError(f"{name}: expected nonempty PCM16 WAV.")
            if params is None:
                params = current
                total = np.zeros((params.nframes, params.nchannels), dtype=np.float64)
            elif current[:5] != params[:5]:
                raise ValueError(f"{name}: source tracks must have identical layout and duration.")
            samples = np.frombuffer(wav.readframes(current.nframes), dtype="<i2")
            samples = samples.reshape(-1, current.nchannels)
            total += apply_master(samples, current.framerate, timeline(source["changes"]),
                                  100, quantize=False)
    total = apply_master(total, params.framerate, master, 100, quantize=False)
    pcm = np.rint(total).clip(-32768, 32767).astype("<i2")
    with wave.open(str(output), "wb") as wav:
        wav.setparams(params)
        wav.writeframes(pcm.tobytes())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("config", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    try:
        mix(json.loads(args.config.read_text(encoding="utf-8")), args.config.parent, args.output)
    except (ValueError, KeyError, OSError, wave.Error) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
