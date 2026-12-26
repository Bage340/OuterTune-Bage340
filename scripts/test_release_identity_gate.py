import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import textwrap
import unittest


class ReleaseIdentityGateTest(unittest.TestCase):
    def setUp(self):
        workflow = (Path(__file__).resolve().parents[1] / '.github/workflows/build_ot_pre_release.yml').read_text(encoding='utf-8')
        badging_start = workflow.index('            grep -q "package:')
        manifest_command = workflow.index('            "$AAPT" dump xmltree', badging_start)
        manifest_start = workflow.index('\n', manifest_command) + 1
        manifest_end = workflow.index('            cp "$APK"', manifest_start)
        self.gates = textwrap.dedent(workflow[badging_start:manifest_command]) + textwrap.dedent(workflow[manifest_start:manifest_end])
        self.bash = str(Path(os.environ.get('ProgramFiles', r'C:\Program Files')) / 'Git/bin/bash.exe') if os.name == 'nt' else shutil.which('bash')
        if not self.bash or not Path(self.bash).is_file():
            self.skipTest('Bash is required to execute the production CI gates')

    def run_gate(self, badging_suffix='', manifest=''):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'stable-badging.txt').write_text("package: name='com.dd3boh.outertune' versionCode='92' versionName='0.11.1'\n" + badging_suffix)
            (root / 'stable-manifest.txt').write_text(manifest)
            script = 'set -euo pipefail\nCHANNEL=stable\nPACKAGE=com.dd3boh.outertune\n' + self.gates + "printf 'ACCEPTED\\n'\n"
            return subprocess.run([self.bash, '-c', script], cwd=root, capture_output=True, text=True, timeout=10)

    def test_clean_release_is_accepted(self):
        result = self.run_gate()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('ACCEPTED', result.stdout)

    def test_false_manifest_flags_are_accepted(self):
        result = self.run_gate(manifest='A: android:debuggable=(type 0x12)0x0\nA: android:testOnly=(type 0x12)0x0\n')
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_debuggable_badging_is_rejected(self):
        self.assert_rejected(badging_suffix='application-debuggable\n')

    def test_test_only_badging_is_rejected(self):
        self.assert_rejected(badging_suffix='application-testOnly\n')

    def test_debuggable_manifest_is_rejected(self):
        self.assert_rejected(manifest='A: android:debuggable=(type 0x12)0xffffffff\n')

    def test_test_only_manifest_is_rejected(self):
        self.assert_rejected(manifest='A: android:testOnly=(type 0x12)0xffffffff\n')

    def assert_rejected(self, **kwargs):
        result = self.run_gate(**kwargs)
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn('ACCEPTED', result.stdout)


if __name__ == '__main__':
    unittest.main()
