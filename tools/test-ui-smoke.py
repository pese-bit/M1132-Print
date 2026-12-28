#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-2.0-or-later
import unittest

from ui_smoke import find_center, emulator_serial


class UiSmokeTest(unittest.TestCase):
    def test_only_emulator(self):
        self.assertEqual(emulator_serial("emulator-5554"), "emulator-5554")
        for device in ("", "phone", "localhost:5555", "emulator-5554-extra"):
            with self.assertRaises(ValueError):
                emulator_serial(device)

    def test_fresh_bounds_for_text_and_description(self):
        for key in ("text", "content-desc"):
            xml = (f'<hierarchy><node package="org.m1132print" {key}="Меню" '
                   'enabled="true" bounds="[10,22][33,48]"/></hierarchy>\nUI dumped')
            self.assertEqual(find_center(xml, "Меню"), (21, 35))
            self.assertIsNone(find_center(xml, "Мен"))

    def test_skip_invalid_targets(self):
        for package, enabled, bounds in (
                ("android", "true", "[1,2][3,4]"),
                ("org.m1132print", "false", "[1,2][3,4]"),
                ("org.m1132print", "true", "[1,2][1,4]"),
                ("org.m1132print", "true", "invalid")):
            xml = (f'<hierarchy><node package="{package}" text="Menu" '
                   f'enabled="{enabled}" bounds="{bounds}"/></hierarchy>')
            self.assertIsNone(find_center(xml, "Menu"))
        self.assertIsNone(find_center("ERROR: null root", "Menu"))


if __name__ == "__main__":
    unittest.main()
