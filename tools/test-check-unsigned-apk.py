#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-2.0-or-later
import importlib.util
import pathlib
import struct
import tempfile
import unittest
import zipfile

spec = importlib.util.spec_from_file_location('unsigned', pathlib.Path(__file__).with_name('check-unsigned-apk.py'))
unsigned = importlib.util.module_from_spec(spec)
spec.loader.exec_module(unsigned)


class UnsignedApkTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.path = pathlib.Path(self.temp.name) / 'test.apk'

    def make_zip(self, name='classes.dex'):
        with zipfile.ZipFile(self.path, 'w') as archive:
            archive.writestr(name, b'test')

    def test_unsigned(self):
        self.make_zip()
        unsigned.check(self.path)

    def test_license_bundle(self):
        for mode in ('missing', 'changed', 'valid'):
            with self.subTest(mode=mode), zipfile.ZipFile(self.path, 'w') as archive:
                for source in unsigned.LICENSES:
                    if mode == 'missing' and source.name == 'COPYING':
                        continue
                    data = source.read_bytes()
                    if mode == 'changed' and source.name == 'LICENSE':
                        data = data[:-1]
                    archive.writestr('assets/licenses/' + source.name, data)
            if mode == 'valid':
                unsigned.check_licenses(self.path)
            else:
                with self.assertRaises(ValueError):
                    unsigned.check_licenses(self.path)

    def test_jar_signature(self):
        self.make_zip('META-INF/CERT.RSA')
        with self.assertRaises(ValueError):
            unsigned.check(self.path)

    def test_signing_block(self):
        self.make_zip()
        data = self.path.read_bytes()
        eocd = data.rfind(b'PK\x05\x06')
        offset = struct.unpack_from('<I', data, eocd + 16)[0]
        block = struct.pack('<Q', 24) + struct.pack('<Q', 24) + b'APK Sig Block 42'
        changed = bytearray(data[:offset] + block + data[offset:])
        struct.pack_into('<I', changed, eocd + len(block) + 16, offset + len(block))
        self.path.write_bytes(changed)
        with self.assertRaises(ValueError):
            unsigned.check(self.path)

    def test_corrupt(self):
        self.path.write_bytes(b'not an apk')
        with self.assertRaises(zipfile.BadZipFile):
            unsigned.check(self.path)


if __name__ == '__main__':
    unittest.main()
