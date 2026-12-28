#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-2.0-or-later
"""Exercise a fresh debug install on an English Android emulator without USB."""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "org.m1132print"


def emulator_serial(serial):
    if not re.fullmatch(r"emulator-[0-9]+", serial):
        raise ValueError("Set ANDROID_SERIAL to a disposable emulator (emulator-PORT)")
    return serial


def adb(*args):
    serial = emulator_serial(os.environ.get("ANDROID_SERIAL", ""))
    return subprocess.check_output(
        ["adb", "-s", serial, *args], encoding="utf-8", timeout=60)


def find_center(dump, label):
    try:
        root = ET.fromstring(dump.split("</hierarchy>", 1)[0] + "</hierarchy>")
    except ET.ParseError:
        return None
    for node in root.iter("node"):
        if node.get("package") != PACKAGE or node.get("enabled") != "true":
            continue
        if label not in (node.get("text"), node.get("content-desc")):
            continue
        bounds = re.fullmatch(r"\[(\d+),(\d+)]\[(\d+),(\d+)]", node.get("bounds", ""))
        if bounds:
            left, top, right, bottom = map(int, bounds.groups())
            if left < right and top < bottom:
                return (left + right) // 2, (top + bottom) // 2
    return None


def expect(label, tap=False):
    deadline = time.monotonic() + 40
    while time.monotonic() < deadline:
        point = find_center(adb("exec-out", "uiautomator", "dump", "/dev/tty"), label)
        if point:
            if tap:
                adb("shell", "input", "tap", *map(str, point))
            print("PASS", label, flush=True)
            return
    raise TimeoutError(f"Missing enabled app control: {label}")


def launch():
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.MainActivity")


def main(apk):
    if adb("shell", "getprop", "ro.kernel.qemu").strip() != "1":
        raise RuntimeError("Only a disposable Android emulator is supported")
    if adb("shell", "pm", "list", "packages", PACKAGE).strip():
        raise RuntimeError("Expected a fresh emulator without M1132 Print")
    if "Success" not in adb("install", "-t", apk):
        raise RuntimeError("Debug APK installation failed")
    launch()
    expect("Choose files")
    expect("Print history", tap=True)
    expect("No jobs yet")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    expect("Menu", tap=True)
    expect("Language", tap=True)
    expect("Русский", tap=True)
    expect("Выбрать файлы")
    adb("shell", "am", "force-stop", PACKAGE)
    launch()
    expect("Что напечатаем?")
    expect("История печати", tap=True)
    expect("Пока нет заданий")


if __name__ == "__main__":
    main(sys.argv[1])
