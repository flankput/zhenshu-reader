#!/usr/bin/env python3
"""Guarded UI driver: exact text/description taps with postcondition waits."""
import os, sys, time
from pathlib import Path
sys.path.insert(0, str(Path(__file__).parent))
from device_ui import dump, adb

SERIAL = os.environ.get("ADB_SERIAL", "").strip()
if not SERIAL:
    raise SystemExit("Please set ADB_SERIAL environment variable (e.g. from `adb devices`).")

def find(needle, key="text"):
    _, nodes = dump(SERIAL)
    return [n for n in nodes if n[key] == needle and n["enabled"]]

def tap(needle, key="text", timeout=10):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        matches = find(needle, key)
        if matches:
            n = matches[0]
            if not n["clickable"]:
                _, nodes = dump(SERIAL)
                ancestors = [a for a in nodes if a["clickable"] and a["enabled"] and a["bounds"][0] <= n["bounds"][0] and a["bounds"][1] <= n["bounds"][1] and a["bounds"][2] >= n["bounds"][2] and a["bounds"][3] >= n["bounds"][3]]
                if ancestors:
                    n = min(ancestors, key=lambda a: (a["bounds"][2]-a["bounds"][0])*(a["bounds"][3]-a["bounds"][1]))
            x1,y1,x2,y2 = n["bounds"]
            adb(SERIAL,"shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
            time.sleep(.5)
            print("TAP",key,repr(needle))
            return
        time.sleep(.25)
    raise SystemExit(f"TIMEOUT {key}={needle!r}")

def wait(needle, key="text", timeout=15):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        if find(needle,key): print("OK",key,repr(needle)); return
        time.sleep(.3)
    _,nodes=dump(SERIAL)
    raise SystemExit(f"WAIT FAILED {needle!r}: "+repr([(n['text'],n['desc'],n['id']) for n in nodes if n['text'] or n['desc']][-25:]))

def summary():
    _,nodes=dump(SERIAL)
    print("SCREEN",[(n['text'],n['desc'],n['id']) for n in nodes if n['text'] or n['desc']])

if __name__ == "__main__":
    wait("我的书架")
    tap("导入")
    wait("ZIP 图片包")
    tap("ZIP 图片包")
    wait("显示根目录","desc")
    tap("显示根目录","desc")
    tap("下载内容")
    wait("yueye-mvp")
    tap("yueye-mvp")
    wait("illustrated-book.zip")
    tap("illustrated-book.zip")
    wait("我的书架",timeout=30)
    summary()
    adb(SERIAL,"shell","run-as","com.yueye.reader","find","files","-maxdepth","3","-type","f")
