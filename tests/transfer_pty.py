"""Observe all five kit payloads on isolated POSIX pseudo-terminal pairs, never hardware."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import os
from pathlib import Path
import select
import subprocess
import sys
import tempfile
import termios
import time
import tty
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
NAMES = ("PB2", "AI2", "E5", "CHECK", "VX4")


def check(ok, title):
    if not ok:
        raise RuntimeError(title)


def exercise(pair):
    name, src = pair
    text = (b'10 PRINT "VX4"\r\n20 END\r\n' if name == "CHECK"
            else (ROOT / "terminal" / (name + ".BAS")).read_bytes())
    expected = text + (b"" if name == "PB2" else b"\x1a")
    check(expected == src, name + ": kit mismatch")
    master, slave = os.openpty()
    try:
        tty.setraw(slave)
        attr = termios.tcgetattr(slave)
        attr[4] = attr[5] = termios.B300
        termios.tcsetattr(slave, termios.TCSANOW, attr)
        check(termios.tcgetattr(slave)[4:6] == [termios.B300]*2, name + ": speed")
        rx = bytearray()
        start = time.monotonic()
        for b in src:
            check(os.write(slave, bytes([b])) == 1, name + ": short write")
            time.sleep(0.041)
            if b == 10:
                time.sleep(0.160)
            while select.select([master], [], [], 0)[0]:
                chunk = os.read(master, 512)
                check(chunk, name + ": EOF")
                rx.extend(chunk)
        seconds = time.monotonic() - start
        check(seconds >= len(src)*0.041 + src.count(b'\n')*0.160, name + ": timing")
        check(rx == expected, name + ": stream mismatch")
        print("PASS", name, len(rx), "bytes", text.count(b"\r\n"), "lines",
              "%.2f s" % seconds, hashlib.sha256(rx).hexdigest(), flush=True)
    finally:
        os.close(master)
        os.close(slave)


def main():
    argparse.ArgumentParser(description=__doc__).parse_args()
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / "kit.zip"
        subprocess.run([sys.executable, "-B", str(ROOT/"tools/release-kit.py"), str(path)],
                       cwd=tmp, check=True, timeout=30)
        with ZipFile(path) as kit:
            pairs = [(n, kit.read("pokekana-0.4.3-rc5/LOAD/" + n + ".LOAD")) for n in NAMES]
    with ThreadPoolExecutor(max_workers=len(NAMES)) as pool:
        list(pool.map(exercise, pairs))


if __name__ == "__main__":
    main()
