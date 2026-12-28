#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-2.0-or-later
"""Reject APKs containing JAR signature files or an APK Signing Block."""
import struct
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LICENSES = [ROOT / name for name in (
    'LICENSE', 'THIRD_PARTY_NOTICES.md', 'native/src/COPYING', 'native/src/SOURCE.txt',
    'licenses/Apache-2.0.txt', 'licenses/GPL-3.0.txt', 'licenses/runtime.txt')]


def check_licenses(path):
    with zipfile.ZipFile(path) as apk:
        for source in LICENSES:
            name = 'assets/licenses/' + source.name
            data = source.read_bytes()
            if not data or apk.namelist().count(name) != 1 or apk.read(name) != data:
                raise ValueError(f'Missing, duplicate or changed license material: {name}')


def check(path):
    with zipfile.ZipFile(path) as apk, open(path, 'rb') as raw:
        if apk.testzip() is not None:
            raise ValueError('corrupt ZIP entry')
        for name in apk.namelist():
            upper = name.upper()
            if upper.startswith('META-INF/') and '/' not in upper[9:]:
                leaf = upper[9:]
                if leaf.endswith(('.SF', '.RSA', '.DSA', '.EC')) or leaf.startswith('SIG-'):
                    raise ValueError('JAR signature found')
        offset = apk.start_dir
        if offset >= 24:
            raw.seek(offset - 24)
            footer = raw.read(24)
            if footer[8:] == b'APK Sig Block 42':
                raise ValueError('APK Signing Block found')


if __name__ == '__main__':
    try:
        check(sys.argv[1])
        check_licenses(sys.argv[1])
    except (OSError, ValueError, zipfile.BadZipFile, IndexError, struct.error) as error:
        print(f'Ошибка проверки APK или лицензий: {error}', file=sys.stderr)
        sys.exit(1)
