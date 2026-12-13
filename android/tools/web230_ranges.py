"""Local fixture for range downloads, layout changes and cookies. No visit logs."""
from http.server import ThreadingHTTPServer
from web230_lab import Demo
import re

class Ranges(Demo):
    def do_GET(self):
        path = self.path.split('?')[0]
        match = re.fullmatch(r'/range/(\d+)', path)
        if path == '/contents':
            html = ''.join(f'<p><a href="/range/{n}">第{n}章 风帆</a></p>' for n in range(1,131))
            print('catalog', flush=True)
        elif match:
            n = int(match[1])
            print('chapter', n, flush=True)
            html = f'<title>第{n}章 风帆 - 航程测试</title><h1>第{n}章 风帆</h1><article id="content">'
            html += ''.join(f'<p>第{n}段航程，水鸟从船舷飞过，风帆向远方的灯塔缓缓移动。第{i}次观测。</p>' for i in range(10))
            html += '</article><a href="/contents">目录</a>'
        elif path in ('/session','/session2'):
            html = '<h1>Session ' + ('retained' if 'lab230=yes' in self.headers.get('Cookie','') else 'new') + '</h1>'
        elif path.startswith('/layout'):
            tag = 'main' if path.endswith('2') else 'article'
            html = f'<title>第1章 排版 - 改版测试</title><h1>第1章 排版</h1><{tag} id="{tag}">' + ('<p>玻璃窗里透出灯光，码头上渐渐安静了下来。</p>' * 20) + f'</{tag}>'
        elif path == '/lab' or path in ['/sms','/ad','/dyn','/window','/redirect']:
            return super().do_GET()
        else:
            html = '''<title>R2</title><p><a href="https://www.sudugu520.com/14/86.html">Sudugu first</a></p>
            <p><a href="/range/1">Range</a> · <a href="/session">Session</a></p>
            <p><a href="/layout1">Layout1</a> · <a href="/layout2">Layout2</a></p>
            <p><a href="/lab">Lab</a></p>
            <p><a href="/session2">Persistent</a></p>
            <p><a href="https://www.sudugu520.com/14/40038.html">Boundary</a></p>'''
        self.send_response(200)
        self.send_header('Content-Type','text/html;charset=utf-8')
        if path in ('/session','/session2'):
            self.send_header('Set-Cookie',f'lab230=yes; Max-Age=3600; Path={path}; HttpOnly')
        self.end_headers()
        self.wfile.write(html.encode())

if __name__ == '__main__':
    ThreadingHTTPServer(('127.0.0.1',18233), Ranges).serve_forever()
