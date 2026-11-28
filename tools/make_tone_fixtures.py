import wave
import numpy as np
from pathlib import Path
out = Path("work/zrecord-tone-test")
out.mkdir(exist_ok=True)
rate = 48000
t = np.arange(rate) / rate
a, b = (0.1 * np.sin(2 * np.pi * hz * t) for hz in (437, 997))
def write(name, pcm):
    with wave.open(str(out / name), "wb") as f:
        f.setparams((1, 2, rate, 0, "NONE", "not compressed"))
        f.writeframes(np.rint(pcm * 32767).astype("<i2").tobytes())
write("tone-437.wav", np.tile(a, 15))
write("tone-997.wav", np.tile(b, 15))
write("reference.wav", np.concatenate((a+b, a*0.2+b, (a*0.2+b)*0.5, a*0)))
