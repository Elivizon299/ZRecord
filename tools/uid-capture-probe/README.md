# ZRecord UID Capture Probe

This diagnostic records two independent playback streams under one user-approved MediaProjection session. It records no screen frames. Output is private raw PCM16, mono, 48 kHz, up to 20 seconds per UID. Android can omit players that disallow playback capture.

Launch the installed debug probe with two distinct target UIDs:

```powershell
adb shell am start -n dev.zrecord.uidprobe/.ProbeActivity --ei first 10518 --ei second 10550
```

Start the capture with both sources audible, grant recording permission if prompted, and approve the Android MediaProjection prompt. Use clearly distinct signals to check isolation. After the service stops, the two raw files are available through `run-as dev.zrecord.uidprobe` at `files/uid-10518.pcm` and `files/uid-10550.pcm`. See logcat tag `ZRecordUidProbe` for audio session IDs and byte counts. Simultaneous startup does not prove sample alignment.
