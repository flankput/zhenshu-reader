"""Emulator only. On 找书, put 本地验证 (http://10.0.2.2:18222/) in the visible favorites.
Run python find_browser_smoke.py emulator-5582 with adb on PATH.
"""
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import device_ui


class Pages(BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200)
        self.send_header("Content-Type", "text/html")
        self.end_headers()
        self.wfile.write(('<meta name="viewport" content="width=device-width">'
                          f'<title>Test {self.path}</title><h1>Test {self.path}</h1>'
                          f'<h2><a style="display:block" href="{self.path}next/">Next</a></h2>'
                          + ''.join(f'<p>Row {i}</p>' for i in range(80))).encode())


def smoke(serial):
    device_ui.ADB = "adb"

    def shell(*args):
        return device_ui.adb(serial, "shell", *args)

    if not serial.startswith("emulator-") or shell("getprop", "ro.kernel.qemu").strip() != "1":
        raise SystemExit("Requires an isolated emulator")

    def visible(text):
        for node in device_ui.dump(serial)[1]:
            x, y, right, bottom = node["bounds"]
            if text in (node["text"], node["desc"]) and right > x and bottom > y:
                print("Visible", text, node["bounds"], flush=True)
                return str((x + right) // 2), str((y + bottom) // 2)
        raise AssertionError("Not visible: " + text)

    def tap(text):
        shell("input", "tap", *visible(text))
        time.sleep(0.6)

    with ThreadingHTTPServer(("127.0.0.1", 18222), Pages) as server:
        threading.Thread(target=server.serve_forever, daemon=True).start()
        try:
            tap("本地验证")
            visible("关闭内置浏览器")
            tap("Next")
            tap("Next")
            visible("Test /next/next/")
            x, top = visible("Row 0")
            shell("input", "swipe", x, str(int(top) + 300), x, top, "500")
            time.sleep(1)
            visible("Row 14")
            for title in ("Test /next/", "Test /", "常用网站"):
                shell("input", "keyevent", "4")
                time.sleep(0.6)
                visible(title)
            tap("本地验证")
            tap("Next")
            tap("关闭内置浏览器")
            visible("常用网站")
        finally:
            server.shutdown()


if __name__ == "__main__":
    smoke(sys.argv[1])
