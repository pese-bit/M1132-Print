#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-2.0-or-later
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
tmp=$(mktemp -d "${TMPDIR:-/tmp}/m1132-repro.XXXXXXXX")
trap 'rm -rf "$tmp"' EXIT
for dir in a 'longer directory'; do
    mkdir "$tmp/$dir"
    cp -R "$root/native" "$tmp/$dir/"
    bash "$tmp/$dir/native/build_foo2xqx.sh"
done
for abi in arm64-v8a armeabi-v7a; do
    path="app/src/main/jniLibs/$abi/libfoo2xqx.so"
    cmp "$tmp/a/$path" "$tmp/longer directory/$path"
    if grep -aFq "$tmp" "$tmp/a/$path"; then
        echo "Absolute source path in $abi" >&2
        exit 1
    fi
    readelf -lW "$tmp/a/$path" | awk '$1=="LOAD"{n++; if ($NF!="0x4000") exit 1} END{if (!n) exit 1}'
    echo "PASS $abi: identical ELF, 16 KiB alignment"
done
