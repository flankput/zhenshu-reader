from web230_lab import Demo
from http.server import ThreadingHTTPServer

class Cases(Demo):
    def do_GET(self):
        if self.path=='/b/5' and 'lab_access=yes' not in self.headers.get('Cookie',''):
            self.send_response(200)
            self.send_header('Content-Type','text/html;charset=utf-8')
            self.end_headers()
            self.wfile.write("""<meta name=viewport content="width=device-width"><h1>请先登录</h1><button style="font-size:24px" onclick="document.cookie='lab_access=yes;path=/';location.reload()">模拟验证</button>""".encode())
            return
        super().do_GET()
ThreadingHTTPServer(('127.0.0.1',18230),Cases).serve_forever()
