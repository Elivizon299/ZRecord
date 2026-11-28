# ZSound_RedMagic 0.03

The production module has no launcher or separate controls. It retains the 0.02 master gain and observes the OEM ZSound provider in the stock screen recorder process. Records are keyed by UID and output device. Malformed and out-of-range levels are ignored. No extra app permission, relay, ZSound hook or system edit is needed on this firmware: both OEM packages run under shared system UID 1000.

On NX809J, version 0.03 installed over 0.02 with the same signing certificate. After opening the stock recorder, ActivityManager showed its process connected to AppVolumeProvider, and the content service listed an observer registered from that same process. GainSmoke passed. The diagnostic UID Probe was disabled, preserving its local files.

Per-app levels are available to future pre-mix processing. They are not applied to source 80 because it contains the already mixed stream. A live A/B of the overall slider was previously verified for 0.02. This build does not claim per-app attenuation or a new live A/B.

The previous 0.02 APK remains available locally for rollback.
