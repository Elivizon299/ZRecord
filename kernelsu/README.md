# ZSound_RedMagic · KernelSU / Zygisk port

The stable Vector version is preserved at tag v0.04.2. This worktree separates the per-UID recording core from the package hook. The core, including PcmGain and ZSoundLevels, compiles with only Android SDK classes. The legacy Vector adapter remains buildable for comparison.

The ARM64 loader probe requires a Zygisk implementation such as ReZygisk. It scopes its post-specialization callback to com.android.ztescreenshot with the expected OEM system UID. No system overlay, ART hook, audio capture, boot script, or audio modification is present in the probe. The ZIP is a loader test, not an audio release.

Build the loader on Windows with:

    pwsh -File kernelsu/build-windows.ps1 -Ndk <Android-NDK-root> -Output <new-output-zip>

Next integration work: connect the existing attach/read/stop lifecycle to an ART hook backend without the Vector or LSPosed runtime, wire the master gain, verify the stock recorder on NX809J, and repeat the two-source test with only one implementation enabled.
