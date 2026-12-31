import os
import subprocess
from pathlib import Path
import unittest

GUARD = Path(__file__).resolve().parents[1] / "package" / "customize.sh"
BASH = os.environ.get("BASH", r"C:\Program Files\Git\bin\bash.exe" if os.name == "nt" else "bash")
HARNESS = r'''
abort() { printf 'ABORT: %s\n' "$*"; exit 51; }
ui_print() { printf '%s\n' "$*"; }
getprop() {
    [ "$1" = "ro.build.version.sdk" ] || abort "Unexpected property read: $1"
    printf '%s\n' "$MOCK_SDK"
}
cmd() {
    [ "$1 $2 $3 $4 $5 $6" = "package list packages -s -U --user" ] || abort "Unexpected command"
    [ "$7" = 0 ] || abort "Unexpected Android user"
    case "$8" in
        com.android.ztescreenshot) printf '%s\n' "$MOCK_RECORDER" ;;
        com.zte.zsound) printf '%s\n' "$MOCK_ZSOUND" ;;
        *) abort "Unexpected package" ;;
    esac
}
dumpsys() {
    [ "$*" = "package com.zte.zsound" ] || abort "Unexpected dumpsys command"
    printf '%s\n' "$MOCK_PROVIDER"
}
. "$1"
'''

class CompatibilityTest(unittest.TestCase):
    def run_guard(self, **changes):
        env = dict(os.environ, ARCH="arm64", MOCK_SDK="36",
                   MOCK_RECORDER="package:com.android.ztescreenshot uid:1000",
                   MOCK_ZSOUND="package:com.zte.zsound uid:1000",
                   MOCK_PROVIDER="  [com.zte.zsound.provider.AppVolumeProvider]:")
        env.update(changes)
        return subprocess.run([BASH, "-c", HARNESS, "guard-test", GUARD.as_posix()],
                              env=env, capture_output=True, text=True, timeout=15)

    def test_valid(self):
        p=self.run_guard()
        self.assertEqual(p.returncode,0,p.stdout+p.stderr)
        self.assertIn("precheck passed",p.stdout)

    def test_names_and_versions_not_queried(self):
        for model, firmware, app_ver in [
            ("NX809J","REDMAGICOS11.5.9_GB","1.0"),
            ("RM10","OTHER_FW_10","99.9"),
            ("RM12","OTHER_FW_12","2.4")]:
            p=self.run_guard(MOCK_MODEL=model, MOCK_FIRMWARE=firmware, MOCK_ZSOUND_VERSION=app_ver)
            self.assertEqual(p.returncode,0,p.stdout+p.stderr)

    def test_reject_non_arm64(self):
        p=self.run_guard(ARCH="x86_64")
        self.assertEqual(p.returncode,51);self.assertIn("ARM64 required",p.stdout)

    def test_reject_untested_sdk(self):
        for sdk in ("35","37",""):
            p=self.run_guard(MOCK_SDK=sdk)
            self.assertEqual(p.returncode,51);self.assertIn("SDK 36",p.stdout)

    def test_missing_recorder(self):
        p=self.run_guard(MOCK_RECORDER="")
        self.assertEqual(p.returncode,51);self.assertIn("com.android.ztescreenshot",p.stdout)

    def test_wrong_recorder_uid(self):
        p=self.run_guard(MOCK_RECORDER="package:com.android.ztescreenshot uid:12345")
        self.assertEqual(p.returncode,51)

    def test_deceptive_package(self):
        p=self.run_guard(MOCK_RECORDER="package:com.android.ztescreenshot.fake uid:1000")
        self.assertEqual(p.returncode,51)

    def test_missing_zsound(self):
        p=self.run_guard(MOCK_ZSOUND="")
        self.assertEqual(p.returncode,51);self.assertIn("com.zte.zsound",p.stdout)

    def test_wrong_zsound_uid(self):
        p=self.run_guard(MOCK_ZSOUND="package:com.zte.zsound uid:10234")
        self.assertEqual(p.returncode,51)

    def test_missing_provider(self):
        p=self.run_guard(MOCK_PROVIDER="unrelated provider")
        self.assertEqual(p.returncode,51);self.assertIn("AppVolumeProvider not found",p.stdout)

if __name__ == "__main__":
    unittest.main(verbosity=2)
