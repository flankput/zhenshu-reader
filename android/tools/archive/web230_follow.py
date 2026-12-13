"""Serve the same synthetic book with one more chapter. Log counts only."""
from http.server import ThreadingHTTPServer
from web230_lab import Demo

class Update(Demo):
    def do_GET(self):
        if self.path == '/toc':
            print('directory request', flush=True)
            self.send_response(200)
            self.send_header('Content-Type', 'text/html;charset=utf-8')
            self.end_headers()
            html = ''.join(f'<p><a href=/b/{n}>第{n}章 清晨</a></p>' for n in range(1, 17))
            self.wfile.write(html.encode())
            return
        super().do_GET()

if __name__ == '__main__':
    ThreadingHTTPServer(('127.0.0.1', 18232), Update).serve_forever()
