# ZSound_RedMagic v0.4.5 — compatibility test (KernelSU)

Experimental pre-release. It replaces the exact NX809J and REDMAGICOS11.5.9_GB installer checks with a capability precheck. It does not claim universal device compatibility.

- ARM64 is required, because the distributed native library is arm64-v8a only.
- Android 16 (SDK 36) is required initially; the ART backend was validated on SDK 36. Other SDK levels need separate tests.
- Both stock system packages (com.android.ztescreenshot and com.zte.zsound) must be present for user 0 with system UID 1000.
- The ZSound AppVolumeProvider authority must be present. No APK versionName/versionCode, product model, or firmware display ID is checked.
- The original v0.4.3 DEX and native payloads remain byte-for-byte unchanged. Runtime checks still determine whether the actual OEM classes, methods, provider schema and ART backend are compatible. Passing the installer does not establish successful audio capture.

Install only after saving a backup. Use KernelSU/ReZygisk, disable the older ZSound bridge to avoid double processing, and install the ZIP. Reboot to activate. Rollback: disable/remove the module in KernelSU and reboot.

Known hardware baseline: NX809J, REDMAGICOS11.5.9_GB, Android 16; v0.4.5 installer was tested offline and its required system-package signals were observed read-only on that device. A complete install and recording session with v0.4.5 and other devices/firmwares is not yet validated.

Run the installer contract tests with `python kernelsu/tests/test_customize.py` (Bash required). The previous validated stable release remains v0.4.3.
