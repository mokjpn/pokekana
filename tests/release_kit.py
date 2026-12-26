"""Exercise the local release command with no hardware or external calls."""
from hashlib import sha256
from pathlib import Path
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
VERSION = "pokekana-0.4.3-rc4"
TOOL = ROOT / "tools/release-kit.py"
BASIC = {"PB2": 4391, "AI2": 4115, "E5": 4400, "CHECK": 25, "VX4": 3399}
SIGNED = ROOT / "build/direct" / (VERSION + ".apk")
UNSIGNED = ROOT / "build/direct" / (VERSION + "-aligned-unsigned.apk")
REPORT = ROOT / "build/direct/verified.txt"


class KitTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tmp = Path(tmp.name)
        self.path = self.tmp / "test.zip"

    def cli(self, out, *opts, tool=TOOL, ok=True):
        before = out.read_bytes() if out.exists() else None
        proc = subprocess.run([sys.executable, "-B", str(tool), str(out), *map(str, opts)],
                              cwd=self.tmp, capture_output=True, timeout=60)
        if ok:
            self.assertEqual(proc.returncode, 0, proc.stderr)
            self.assertIn(sha256(out.read_bytes()).hexdigest().encode(), proc.stdout)
        else:
            self.assertNotEqual(proc.returncode, 0)
            self.assertEqual(out.read_bytes() if out.exists() else None, before)

    def test_basic(self):
        self.cli(self.path)
        copy = self.tmp / "other.zip"
        self.cli(copy)
        self.assertEqual(self.path.read_bytes(), copy.read_bytes())
        with ZipFile(copy) as z:
            self.assertIsNone(z.testzip())
            prefix = VERSION + "/"
            self.assertTrue(all(p.startswith(prefix) and ".." not in p for p in z.namelist()))
            data = {p[len(prefix):]: z.read(p) for p in z.namelist()}
            self.assertEqual(len(data), len(z.namelist()))
            self.assertFalse(any(n.endswith(".apk") for n in data))
            self.assertEqual(data["README.md"], (ROOT / "docs/START.md").read_bytes())
            manifest = data.pop("SHA256SUMS.txt").decode().splitlines()
            self.assertEqual(manifest, [sha256(b).hexdigest()+"  "+n for n, b in sorted(data.items())])
            for kind, size in BASIC.items():
                load = data["LOAD/" + kind + ".LOAD"]
                self.assertEqual(len(load), size)
                bas = b'10 PRINT "VX4"\r\n20 END\r\n' if kind == "CHECK" else data["terminal/" + kind + ".BAS"]
                self.assertEqual(load, bas + (b"" if kind == "PB2" else b"\x1a"))
                self.assertNotIn(b"\x1a", bas)
                self.assertIn(sha256(load).hexdigest(), (ROOT / "docs/TESTING.md").read_text("utf-8"))
                self.assertRegex(bas, rb"^(?:[0-9]+ [ -~]+\r\n)+\Z")
            for name in data:
                if name.endswith(".md"):
                    for path in re.findall(r"\]\(([^)]*)\)", data[name].decode()):
                        if not path.startswith("https://"):
                            self.assertIn(path.split("#")[0], data)

    def test_never_overwrite_or_embed_partial_approval(self):
        self.cli(self.path, "--signed-apk", SIGNED, ok=False)
        self.cli(self.path, "--unsigned-apk", UNSIGNED, ok=False)
        self.cli(self.tmp/"other.txt", ok=False)
        self.path.write_bytes(b"preexisting")
        self.cli(self.path, ok=False)

    def test_exclude_local_build_and_reject_edited_basic(self):
        tree = self.tmp/"tree"
        for p in ("tools/release-kit.py", "docs/START.md", "NOTICE.md", "PRIVACY.md", "LICENSE",
                  "app/src/main/assets", "terminal"):
            src, dest = ROOT/p, tree/p
            dest.parent.mkdir(parents=True, exist_ok=True)
            if src.is_dir():
                shutil.copytree(src, dest)
            else:
                shutil.copyfile(src, dest)
        marker = tree/"terminal"/"not-for-distribution.txt"
        marker.write_bytes(b"omitted")
        tool = tree/"tools/release-kit.py"
        self.cli(self.path, tool=tool)
        with ZipFile(self.path) as z:
            self.assertFalse(any(marker.name in name for name in z.namelist()))
        bas = tree/"terminal"/"VX4.BAS"
        bas.write_bytes(bas.read_bytes().replace(b"LINK OK", b"LINK XX", 1))
        self.cli(self.tmp/"wrong.zip", tool=tool, ok=False)
        bas.write_bytes(bas.read_bytes().replace(b"\r\n", b"\n"))
        self.cli(self.tmp/"wrong-lf.zip", tool=tool, ok=False)

    @unittest.skipUnless(SIGNED.exists() and UNSIGNED.exists() and REPORT.exists()
                         and (os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT")),
                         "optional local builds and Android SDK required")
    def test_apk(self):
        # Test fixture only. For an actual release obtain the pin independently.
        pin = re.search(r"Signer #1 certificate SHA-256 digest: (\w+)", REPORT.read_text()).group(1)
        sha = sha256(UNSIGNED.read_bytes()).hexdigest()
        args = ["--signed-apk", SIGNED, "--unsigned-apk", UNSIGNED, "--unsigned-sha256", sha,
                "--cert-sha256", pin]
        self.cli(self.path, *args)
        with ZipFile(self.path) as z:
            names = [p for p in z.namelist() if p.endswith(".apk")]
            self.assertEqual(len(names), 1)
            self.assertEqual(z.read(names[0]), SIGNED.read_bytes())
        for index, replacement in [(1, UNSIGNED), (5, "0"*64), (7, "0"*64)]:
            wrong = list(args)
            wrong[index] = replacement
            self.cli(self.tmp/"reject.zip", *wrong, ok=False)
        changed = self.tmp/"edited.apk"
        with ZipFile(UNSIGNED) as src, ZipFile(changed, "w") as dst:
            for n in src.namelist():
                dst.writestr(n, src.read(n) + (b"!" if n == "classes.dex" else b""))
        args[3] = changed
        args[5] = sha256(changed.read_bytes()).hexdigest()
        self.cli(self.tmp/"payload.zip", *args, ok=False)
        with ZipFile(changed, "a") as dst:
            dst.writestr("unlisted.txt", b"unexpected")
        args[5] = sha256(changed.read_bytes()).hexdigest()
        self.cli(self.tmp/"unexpected.zip", *args, ok=False)


if __name__ == "__main__":
    unittest.main(verbosity=2)
