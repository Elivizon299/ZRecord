# Per-application gains before the recording mix

The current 0.02 module receives a single OEM playback mix. It can change the overall level but cannot recover independent application audio from that signal.

The offline mixer accepts synchronized PCM16 WAV files and control timelines in percent. Example configuration:

```json
{
  "sources": {
    "game": {"wav": "game.wav", "changes": [{"seconds": 0, "level": 100}, {"seconds": 3, "level": 0}]},
    "music": {"wav": "music.wav", "changes": [{"seconds": 0, "level": 100}]}
  },
  "master": [{"seconds": 0, "level": 100}, {"seconds": 6, "level": 50}]
}
```

Run `python tools/mix_app_tracks.py config.json mix.wav` with NumPy installed. Tracks must already share their start time, sample rate, channel count and frame count. Source gains are applied before summation, master gain afterwards, and saturation only at the final PCM16 conversion. Volume changes use the same 20 ms ramp as the master-volume tool.

The two-tone fixture verified four steady states sample for sample: both sources, game muted with music unchanged, music at half overall level, and both muted. The installed ZRecord module does not use the offline mixer.

For live capture, a separate MediaProjection input for each UID is a candidate only for Android-permitted playback. Full coverage in the stock recorder requires access to sources before the OEM loopback mix.
