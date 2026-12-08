#!/usr/bin/env python3
"""Small adb/uiautomator helper for manual-on-device MVP acceptance.

Examples:
  python device_ui.py --serial 8XLJ5HMBY9K7EY5T dump
  python device_ui.py --serial 8XLJ5HMBY9K7EY5T tap "text" "导入"
  python device_ui.py --serial 8XLJ5HMBY9K7EY5T shot artifacts/device.png
"""
from __future__ import annotations

import argparse
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

ADB = r"D:\dev\android-sdk\platform-tools\adb.exe"
REMOTE_XML = "/sdcard/window_dump.xml"


def adb(serial: str, *args: str, binary: bool = False):
    options = {"text": not binary, "capture_output": True, "check": True, "timeout": 45}
    if not binary:
        options.update({"encoding": "utf-8", "errors": "replace"})
    return subprocess.run([ADB, "-s", serial, *args], **options).stdout


def dump(serial: str) -> tuple[str, list[dict]]:
    adb(serial, "shell", "uiautomator", "dump", REMOTE_XML)
    raw = adb(serial, "shell", "cat", REMOTE_XML)
    root = ET.fromstring(raw)
    nodes = []
    for node in root.iter("node"):
        bounds = node.attrib.get("bounds", "")
        coords = [int(value) for value in re.findall(r"-?\d+", bounds)]
        if len(coords) != 4:
            continue
        nodes.append({
            "text": node.attrib.get("text", ""),
            "desc": node.attrib.get("content-desc", ""),
            "id": node.attrib.get("resource-id", ""),
            "class": node.attrib.get("class", ""),
            "clickable": node.attrib.get("clickable", "") == "true",
            "enabled": node.attrib.get("enabled", "") == "true",
            "bounds": coords,
        })
    return raw, nodes


def main() -> None:
    global ADB
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--adb", default=ADB)
    parser.add_argument("action", choices=["dump", "tap", "shot", "swipe", "wait"])
    parser.add_argument("values", nargs="*")
    args = parser.parse_args()
    ADB = args.adb
    if args.action == "dump":
        raw, nodes = dump(args.serial)
        print(raw if args.values and args.values[0] == "xml" else "")
        for index, node in enumerate(nodes):
            print(index, node)
    elif args.action == "tap":
        needle = " ".join(args.values)
        _, nodes = dump(args.serial)
        matches = [node for node in nodes if needle and (node["text"] == needle or needle in node["text"] or needle == node["desc"] or needle in node["id"])]
        exact = [node for node in matches if node["text"] == needle or node["desc"] == needle]
        if exact:
            matches = exact
        if not matches:
            raise SystemExit(f"No visible node contains: {needle}")
        # Compose exposes text as a child of a larger clickable Surface. Tap the
        # nearest clickable ancestor when the text itself has clickable=false.
        target = matches[0]
        if not target["clickable"]:
            tx1, ty1, tx2, ty2 = target["bounds"]
            ancestors = [node for node in nodes if node["clickable"] and node["bounds"][0] <= tx1 and node["bounds"][1] <= ty1 and node["bounds"][2] >= tx2 and node["bounds"][3] >= ty2]
            if ancestors:
                target = min(ancestors, key=lambda node: (node["bounds"][2] - node["bounds"][0]) * (node["bounds"][3] - node["bounds"][1]))
        x1, y1, x2, y2 = target["bounds"]
        adb(args.serial, "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
        print("Tapped:", matches[0])
        time.sleep(0.4)
    elif args.action == "shot":
        path = Path(args.values[0]).resolve()
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(adb(args.serial, "exec-out", "screencap", "-p", binary=True))
        print(path)
    elif args.action == "swipe":
        x1, y1, x2, y2 = (int(value) for value in args.values[:4])
        adb(args.serial, "shell", "input", "swipe", str(x1), str(y1), str(x2), str(y2), args.values[4] if len(args.values) > 4 else "350")
    elif args.action == "wait":
        needle = args.values[0]
        deadline = time.monotonic() + 30
        while time.monotonic() < deadline:
            _, nodes = dump(args.serial)
            if any(needle in node["text"] or needle == node["desc"] for node in nodes):
                print("Visible:", needle)
                return
            time.sleep(0.5)
        raise SystemExit(f"Timed out waiting for: {needle}")


if __name__ == "__main__":
    main()
