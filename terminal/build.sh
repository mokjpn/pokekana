#!/usr/bin/env bash
# Build only. No USB access. Run the resulting tool with --check before use.
set -euo pipefail
umask 077
export LC_ALL=C
cd "$(dirname "$0")"
case "${1:-}" in
  PB2) stem=pb2 ;;
  AI2) stem=ai2 ;;
  E5) stem=e5 ;;
  *) echo "Usage: $0 PB2|AI2|E5" >&2; exit 2 ;;
esac
shasum -a 256 -c SHA256SUMS.txt
mkdir -p ../build/transfer
stage="$(mktemp -d "../build/transfer/$stem.XXXXXXXX")"
target="../build/transfer/${stem}tx"
prefix="${LIBUSB_PREFIX:-}"
if [[ -z "$prefix" && -f /opt/homebrew/include/libusb-1.0/libusb.h ]]; then prefix=/opt/homebrew; fi
if [[ -z "$prefix" && -f /usr/local/include/libusb-1.0/libusb.h ]]; then prefix=/usr/local; fi
flags=()
if [[ -n "$prefix" ]]; then
    flags=(-I"$prefix/include/libusb-1.0" -L"$prefix/lib" -lusb-1.0)
else
    read -ra flags <<< "$(pkg-config --cflags --libs libusb-1.0)"
fi
od -An -v -tu1 "$1.BAS" | awk '{for(i=1;i<=NF;i++) printf "%d,", $i; print ""}' > "$stage/${stem}data.h"
"${CC:-cc}" -std=c11 -Wall -Wextra -Werror -D_DARWIN_C_SOURCE -D_DEFAULT_SOURCE \
    -D"$1" -I"$stage" send.c "${flags[@]}" -o "$stage/program"
cat "$1.BAS" > "$stage/expected"
if [[ "$1" == AI2 || "$1" == E5 ]]; then printf '\032' >> "$stage/expected"; fi
"$stage/program" --test | cmp - "$stage/expected"
# Replace only a build output, never an arbitrary path or a selected device.
if [[ -L "$target" || -d "$target" ]]; then echo "Unsafe output: $target" >&2; exit 1; fi
mv -f "$stage/program" "$target"
unlink "$stage/expected"
unlink "$stage/${stem}data.h"
rmdir "$stage"
echo "OK: build/transfer/${stem}tx ($1.BAS). No serial data sent."
