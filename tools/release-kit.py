#!/usr/bin/env python3
"""Make a local, allow-listed transfer kit. No USB, signing, network or publishing."""
import argparse
import hashlib
import io
import os
from pathlib import Path
import re
import stat
import subprocess
import sys
import tempfile
from zipfile import ZIP_DEFLATED, ZIP_STORED, BadZipFile, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parents[1]
VERSION = "0.4.3-rc5"
NAME = "pokekana-" + VERSION
PACKAGE = "dev.kanalink.pocket.direct"
CODE = 13
ASSETS = "app/src/main/assets/"
LICENSES = ("usb-serial-MIT.txt", "usb-serial-NOTICE.txt", "Apache-2.0.txt")
SOURCES = {"PB2": (142, 4391), "AI2": (134, 4114), "E5": (145, 4399), "VX4": (102, 3398)}
# Digests include the per-model terminator. Keep synchronized with docs/TESTING.md.
WIRE = {
    "PB2": "a8fe350e5e9536d5fc40639b67ba85ae40f1a2d0851ad29194dd5d645934a101",
    "AI2": "3142df74b18ba17a0b4040b72e6a2dac7fae1af5d8cee968fb66f082bcef8e8c",
    "E5": "778dee06f85c3d6e4602062ac2310638bef7458de8ca445553a42ea0f8b935f1",
    "CHECK": "faa76d4791ebc5217777774052f312bd1e04aaba40bc6f0bb528a00b45d3e04f",
    "VX4": "e4a28b5970b310cb78c6e6932de3c48ba66c95235000cbb68f7a4e512eef0894",
}


def require(ok, message):
    if not ok:
        raise ValueError(message)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def read(path, limit=512*1024):
    require(not path.is_symlink() and path.is_file(), "Expected a regular file: " + path.name)
    with path.open("rb") as f:
        data = f.read(limit+1)
    require(0 < len(data) <= limit, "Unexpected file size: " + path.name)
    return data


def source(name):
    path = ROOT / name
    require(path.resolve() == path, "Refusing symlink: " + name)
    return read(path)


def kit_files():
    files = {p: source(p) for p in ("LICENSE", "NOTICE.md", "PRIVACY.md", "terminal/SHA256SUMS.txt")}
    files.update({ASSETS + p: source(ASSETS + p) for p in LICENSES})
    files["README.md"] = source("docs/START.md")
    require(VERSION.encode() in files["README.md"], "Guide version mismatch")
    manifests = []
    for name, (lines, n) in SOURCES.items():
        path = "terminal/" + name + ".BAS"
        bas = source(path)
        require(len(bas) == n and bas.count(b"\r\n") == lines
                and re.fullmatch(rb"(?:[0-9]+ [ -~]+\r\n)+", bas), "Bad BASIC source: " + name)
        files[path] = bas
        manifests.append(digest(bas) + "  " + name + ".BAS")
        files["LOAD/" + name + ".LOAD"] = bas + (b"" if name == "PB2" else b"\x1a")
    require(files["terminal/SHA256SUMS.txt"] == ("\n".join(manifests)+"\n").encode(), "BASIC hash mismatch")
    files["LOAD/CHECK.LOAD"] = b'10 PRINT "VX4"\r\n20 END\r\n\x1a'
    for name, checksum in WIRE.items():
        require(digest(files["LOAD/" + name + ".LOAD"]) == checksum, "Wrong transfer bytes: " + name)
    return files


def apk_entries(data):
    expected = {"AndroidManifest.xml", "classes.dex", "resources.arsc", "res/drawable/ic_pocket.xml",
                "assets/pokekana-MIT.txt", "assets/PRIVACY.md"} | {"assets/" + n for n in LICENSES}
    with ZipFile(io.BytesIO(data)) as apk:
        require(len(apk.namelist()) == len(expected) and set(apk.namelist()) == expected
                and not apk.comment, "Unexpected APK entries. Use v2/v3 signing without v1.")
        require(sum(z.file_size for z in apk.infolist()) < 8*1024*1024, "APK payload too large")
        return {n: apk.read(n) for n in expected}


def approved_apk(args, files):
    pin = args.cert_sha256.lower().replace(":", "")
    require(re.fullmatch("[0-9a-f]{64}", pin), "Expected a SHA-256 certificate fingerprint")
    sdk = os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT")
    require(sdk and Path(sdk).is_absolute(), "Set ANDROID_HOME to the SDK directory")
    tools = Path(sdk) / "build-tools" / "35.0.0"
    signed, unsigned = (read(p, 4*1024*1024) for p in (args.signed_apk, args.unsigned_apk))
    require(digest(unsigned) == args.unsigned_sha256.lower(), "Unexpected unsigned APK digest")
    raw = apk_entries(unsigned)
    require(apk_entries(signed) == raw, "APK payload mismatch")
    require(raw["assets/PRIVACY.md"] == files["PRIVACY.md"], "Privacy notice mismatch")
    require(raw["assets/pokekana-MIT.txt"] == files["LICENSE"]
            and all(raw["assets/" + p] == files[ASSETS + p] for p in LICENSES), "License mismatch")
    # Check the same snapshot that will be archived, even if input files are later changed.
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / "candidate.apk"
        path.write_bytes(signed)

        def run(tool, *params):
            result = subprocess.run([str(tools/tool), *params, str(path)], timeout=30,
                                    stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False)
            require(result.returncode == 0, tool + " verification failed")
            return result.stdout.decode("utf-8", "replace")

        run("zipalign", "-c", "-p", "4")
        verify = run("apksigner", "verify", "--verbose", "--print-certs")
        fingerprints = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([a-f0-9A-F]{64})$", verify, re.M)
        require([s.lower() for s in fingerprints] == [pin], "Unexpected signer")
        require(re.search(r"^Verified using v[23] scheme .*: true$", verify, re.M), "v2/v3 signature required")
        badging = run("aapt2", "dump", "badging")
        require(badging.startswith(f"package: name='{PACKAGE}' versionCode='{CODE}' versionName='{VERSION}' "),
                "Wrong package or version")
        require(re.findall(r"^uses-permission[^:]*: name='([^']+)'", badging, re.M)
                == ["android.permission.INTERNET"], "Unexpected permissions")
        require("launchable-activity: name='dev.kanalink.pocket.MainActivity'" in badging, "Wrong launcher")
    return signed


def bundle(files):
    files = dict(files)
    files["SHA256SUMS.txt"] = "".join(digest(v)+"  "+n+"\n" for n, v in sorted(files.items())).encode()
    buf = io.BytesIO()
    with ZipFile(buf, "w") as z:
        for name, data in sorted(files.items()):
            entry = ZipInfo(NAME + "/" + name, (2000, 1, 1, 0, 0, 0))
            entry.create_system = 3
            entry.external_attr = (stat.S_IFREG | 0o644) << 16
            method = ZIP_STORED if name.endswith(".apk") else ZIP_DEFLATED
            z.writestr(entry, data, compress_type=method, compresslevel=9)
    return buf.getvalue()


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("output", type=Path, help="New .zip file, existing files are never replaced")
    ap.add_argument("--signed-apk", type=Path)
    ap.add_argument("--unsigned-apk", type=Path)
    ap.add_argument("--unsigned-sha256", help="Digest of the approved aligned unsigned APK")
    ap.add_argument("--cert-sha256", help="Previously confirmed public SHA-256 certificate fingerprint")
    args = ap.parse_args()
    opts = (args.signed_apk, args.unsigned_apk, args.unsigned_sha256, args.cert_sha256)
    if any(o is not None for o in opts) and not all(opts):
        ap.error("Use all four APK verification options together")
    if args.output.suffix.lower() != ".zip":
        ap.error("Expected .zip destination")
    try:
        files = kit_files()
        if args.signed_apk:
            files["APK/" + NAME + ".apk"] = approved_apk(args, files)
        blob = bundle(files)
        with args.output.open("xb") as f:
            f.write(blob)
        print("BASIC + verified APK" if args.signed_apk else "BASIC only, no APK")
        print(digest(blob), " ", args.output.name, sep="")
    except (OSError, BadZipFile, ValueError, subprocess.TimeoutExpired) as e:
        sys.exit("No release produced: " + str(e))


if __name__ == "__main__":
    main()
