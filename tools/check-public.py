"""Compare a trusted, clean checkout with its local source export and BASIC-only kit.

Read-only with respect to the checkout. No device, credential or network access.
Run a separate secret scan and review the diff before using this check.
"""
from hashlib import sha256
from io import BytesIO
from pathlib import Path
import argparse
import posixpath
import re
import runpy
import stat
import subprocess
import sys
from urllib.parse import urlsplit
from xml.etree import ElementTree
from zipfile import ZipFile, BadZipFile

ROOT = Path(__file__).resolve().parents[1]
ASSETS = "app/src/main/assets/"
# Independent pins: update only after reviewing the new upstream texts or image.
PINS = {
    "LICENSE": "dff03cddc8aa1a800c31e6a6f2c51d6f48ace9217208c367282c978382e86dd5",
    ASSETS + "usb-serial-MIT.txt": "6f467d3d79c5d31734881fb83e082e84512bde05d3f7893e0e8373fd0d2b5d2c",
    ASSETS + "usb-serial-NOTICE.txt": "c7469d6dfd7f3edf3106a5437e5fbb65feaba20eccc868ff584d463311c38823",
    ASSETS + "Apache-2.0.txt": "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30",
    "docs/vx4-preview.png": "1e2ebfbc0d7cd6a3289f89f8aeebba2e7bd89fe569a1cf16d02585d00b60b5bf",
}
SOURCES = re.compile(
    r"(?:\.gitignore|\.gitattributes|(?:README|CHANGELOG|NOTICE|SECURITY|PRIVACY)\.md|"
    r"docs/(?:BUILD|DEMO|E500|K2|PACKAGE|RELEASE|START|TESTING|USAGE|VX4)\.md|"
    r"app/src/main/(?:AndroidManifest\.xml|res/(?:drawable/ic_pocket|values/styles)\.xml|"
    r"java/dev/kanalink/pocket/(?:(?:core|usb)/)?[A-Z][A-Za-z0-9]*\.java)|"
    r"terminal/(?:(?:PB2|AI2|E5|VX4)\.BAS|README\.md|SHA256SUMS\.txt|build\.sh|send\.c)|"
    r"tests/(?:[A-Z][A-Za-z0-9]*\.java|[a-z0-9_]+\.py|ui-pom\.xml)|tools/[a-z0-9-]+\.(?:sh|py))"
)
IGNORED = (
    "build/file", ".env", "signing/file", "archive.p12", "release.jks", "private.auth",
    "auth.pass", "device.db-wal", "output.apk", "usb.aar", "raw.log", "payload.LOAD",
    "capture.har", "manual.pdf", "sample.ROM", "source.zip", "recording.mp4",
)


def require(ok, why):
    if not ok:
        raise ValueError(why)


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT)


def tracked():
    require(not git("status", "--porcelain=v1", "--untracked-files=all"),
            "Commit/review local changes and untracked paths before exporting")
    for name in IGNORED:
        require(git("check-ignore", "--no-index", name).strip() == name.encode(),
                "Check ignore rules")
    files = {}
    for entry in git("ls-tree", "-r", "-z", "HEAD").split(b"\0"):
        if not entry:
            continue
        head, raw = entry.split(b"\t", 1)
        name = raw.decode("ascii")
        mode, kind, blob = head.split()
        require(kind == b"blob" and mode in (b"100644", b"100755"), "Special file in Git")
        require(name in PINS or SOURCES.fullmatch(name), "Unreviewed path in Git tree")
        data = git("cat-file", "blob", blob)
        require(0 < len(data) <= 512 * 1024, "Unexpected file size")
        require(not (ROOT / name).is_symlink() and (ROOT / name).read_bytes() == data,
                "Git blob and worktree differ")
        if name in PINS:
            require(sha256(data).hexdigest() == PINS[name], "Review license or preview change")
        if not name.endswith(".png"):
            text = data.decode("utf-8")
            require(not re.search(r"[\x00-\x08\x0b\x0c\x0e-\x1f\u202a-\u202e\u2066-\u2069\ufeff]", text),
                    "Binary or unexpected text controls")
            if not name.endswith(".BAS"):
                require("\r" not in text, "Unexpected line endings")
        files[name] = data
    require(PINS.keys() <= files.keys(), "Missing license or preview")
    require(len(files) == len({n.casefold() for n in files}), "Case collision")
    return files


def links(files):
    count = 0
    for name, data in files.items():
        if not name.endswith(".md"):
            continue
        text = data.decode("utf-8")
        require(text.count("\x60" * 3) % 2 == 0, "Unbalanced Markdown fence")
        for ref in re.findall(r'(?:\]\(|src=")([^)"]+)', text):
            url = urlsplit(ref)
            if url.scheme == "https" and url.hostname and url.username is None:
                continue
            require(not url.scheme and not url.netloc and not url.path.startswith("/"), "Unsafe link")
            path = posixpath.normpath(posixpath.join(posixpath.dirname(name), url.path)) if url.path else name
            require(path in files, "Broken local link in " + name)
            if url.fragment:
                headings = re.findall(r"^#{1,6} (.+)$", files[path].decode(), re.M)
                ids = {re.sub(r"[^\w -]", "", h.lower()).replace(" ", "-") for h in headings}
                require(url.fragment in ids, "Missing heading in " + path)
            count += 1
    return count


def archive(blob, prefix, files, comment):
    with ZipFile(BytesIO(blob)) as z:
        require(z.comment == comment, "Unexpected ZIP provenance")
        seen = set()
        for entry in z.infolist():
            path = entry.filename
            require(path.startswith(prefix) and path not in seen, "Bad ZIP path or duplicate")
            seen.add(path)
            name = path[len(prefix):]
            require(not stat.S_ISLNK(entry.external_attr >> 16), "Symlink in ZIP")
            if entry.is_dir():
                require(not name or any(k.startswith(name) for k in files), "Unexpected directory")
                continue
            require(name in files and entry.file_size == len(files[name]), "Unexpected ZIP entry")
            require(z.read(entry) == files[name], "Unexpected file content in ZIP")
        require(all(prefix + n in seen for n in files), "ZIP missing files")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, help="Source ZIP from git archive HEAD")
    parser.add_argument("--kit", type=Path, help="BASIC-only ZIP from release-kit.py")
    args = parser.parse_args()
    files = tracked()
    kit = runpy.run_path(str(ROOT / "tools/release-kit.py"))
    manifest = ElementTree.fromstring(files["app/src/main/AndroidManifest.xml"])
    key = "{http://schemas.android.com/apk/res/android}"
    require(manifest.get("package") == kit["PACKAGE"]
            and manifest.get(key + "versionCode") == str(kit["CODE"])
            and manifest.get(key + "versionName") == kit["VERSION"], "Manifest and kit version mismatch")
    require([p.get(key + "name") for p in manifest.findall("uses-permission")]
            == ["android.permission.INTERNET"], "Review permission change")
    require(set(kit["SOURCES"]) == {"PB2", "AI2", "E5", "VX4"}, "Review device change")
    prefix = kit["NAME"] + "/"
    head = git("rev-parse", "HEAD").strip()
    payload = kit["kit_files"]()
    payload["SHA256SUMS.txt"] = "".join(sha256(v).hexdigest() + "  " + n + "\n"
                                      for n, v in sorted(payload.items())).encode()
    print("HEAD", head.decode(), "files", len(files), "kit", len(payload),
          "local links", links(files), "+", links(payload))
    for path, kind, items, comment in [(args.source, "source", files, head),
                                        (args.kit, "kit", payload, b"")]:
        if path is None:
            continue
        require(not path.is_symlink() and 0 < path.stat().st_size < 4 * 1024 * 1024, "Invalid ZIP")
        data = path.read_bytes()
        archive(data, prefix, items, comment)
        expected = (git("archive", "--format=zip", "--prefix=" + prefix, "HEAD")
                    if kind == "source" else kit["bundle"](kit["kit_files"]()))
        require(data == expected, "ZIP bytes differ from local re-export")
        print(kind, sha256(data).hexdigest(), len(data), "bytes")
    print("PASS public source and BASIC preflight")


if __name__ == "__main__":
    try:
        main()
    except (BadZipFile, KeyError, OSError, ValueError, ElementTree.ParseError,
            subprocess.CalledProcessError) as exc:
        sys.exit("Preflight failed: " + str(exc))
