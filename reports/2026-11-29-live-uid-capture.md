# NX809J two-UID playback capture

On REDMAGICOS11.5.9_GB, the user approved a MediaProjection session while Mobile Legends (UID 10518) and VK (UID 10550) were playing. AudioPolicy reported both as active and eligible for playback capture. The probe opened separate Remote Submix AudioRecord sessions (2009 and 2017) with one matching UID each. Each stream yielded 960,000 mono PCM16 samples at 48 kHz.

Mobile Legends: -25.22 dBFS RMS, 98.76% nonzero. VK: -22.63 dBFS RMS, 99.35% nonzero. Zero-lag PCM correlation: -0.0027. A sample-level test of the offline mixer with these captured inputs verified that muting either track preserves every sample of the other. Capture isolation under deliberate source interruption, time alignment of the two tracks, and live integration with the screen/video encoder remain to be checked.

This is a proof of two nonidentical UID-filtered captures, limited to Android capture-eligible sources. The installed stock-recorder integration 0.02 was unchanged. User audio stays local.
