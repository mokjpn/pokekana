"""Offline rejection checks for the source and BASIC-only packaging controls."""
from io import BytesIO
from pathlib import Path
import runpy
import stat
import unittest
from zipfile import ZipInfo, ZipFile

ROOT = Path(__file__).resolve().parents[1]
review = runpy.run_path(str(ROOT / "tools/check-public.py"))
kit = runpy.run_path(str(ROOT / "tools/release-kit.py"))
PREFIX = kit["NAME"] + "/"
FILES = {"file.md": b"text\n"}


def sample(extra=None, data=b"text\n"):
    out = BytesIO()
    with ZipFile(out, "w") as z:
        z.writestr(PREFIX + "file.md", data)
        if extra is not None:
            z.writestr(extra, b"sample")
    return out.getvalue()


class ExportTest(unittest.TestCase):
    def check_archive(self, data, files=FILES, comment=b""):
        review["archive"](data, PREFIX, files, comment)

    def test_normal_and_mismatched_entries(self):
        self.check_archive(sample())
        for data in (sample(data=b"edit\n"), sample(PREFIX + "other.apk"),
                     sample(PREFIX + "../note"), sample("unrelated/")):
            with self.assertRaises(ValueError):
                self.check_archive(data)
        with self.assertRaises(ValueError):
            self.check_archive(sample(), {**FILES, "absent": b"x"})
        with self.assertRaises(ValueError):
            self.check_archive(sample(), comment=b"different-commit")

    def test_no_symlink(self):
        path = ZipInfo(PREFIX + "link")
        path.external_attr = (stat.S_IFLNK | 0o777) << 16
        with self.assertRaises(ValueError):
            self.check_archive(sample(path), {**FILES, "link": b"sample"})

    def test_path_review(self):
        for name in ("app/release.apk", "manual.pdf", "docs/screen.png", "notes.txt",
                     "private.auth", "terminal/other.BAS", "tests/run.log", "old.sqlite",
                     "terminal/vx4.LOAD", "signing/app.p12", "build/deps/usb.aar"):
            self.assertFalse(review["SOURCES"].fullmatch(name))
            self.assertNotIn(name, review["PINS"])
        self.assertEqual(set(kit["SOURCES"]), {"PB2", "AI2", "VX4", "E5"})

    def test_links_and_kit_licenses(self):
        files = kit["kit_files"]()
        self.assertEqual(len(files), 17)
        self.assertGreaterEqual(review["links"](files), 4)
        for name, digest in review["PINS"].items():
            if not name.endswith(".png"):
                self.assertEqual(kit["digest"](files[name]), digest)
        for path in ("../README.md", "docs/private.md", "README.md#missing", "file:///invalid"):
            with self.assertRaises(ValueError):
                review["links"]({"README.md": ("[test](" + path + ")").encode()})


if __name__ == "__main__":
    unittest.main(verbosity=2)
