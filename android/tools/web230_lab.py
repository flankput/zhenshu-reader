from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import time

class Demo(BaseHTTPRequestHandler):
    failed = False
    def log_message(self,*args): pass
    def do_GET(self):
        path=self.path.split('?')[0]
        code=200
        html="""<title>Lab</title><button onclick="this.innerText='OK'">Test</button>
        <button onclick="if(!i.value){s.innerText='Required';return}this.disabled=true;fetch('/sms').then(r=>{if(!r.ok){s.innerText='Retry';this.disabled=false;return}let n=60;s.innerText='60s';let t=setInterval(()=>{s.innerText=--n+'s';if(!n){clearInterval(t);this.disabled=false}},1000)},()=>{s.innerText='Retry';this.disabled=false})">SMS</button>
        <input id=i size=4><b id=s></b><p><a target=_blank href=/window>Window</a> · <a href=/redirect>Redirect</a></p>
        <p><a href=/b/3>Book</a> · <a href=/dyn>Dynamic</a></p>
        <p><a href=https://the-internet.herokuapp.com/login>Login</a> · <a href=https://the-internet.herokuapp.com/windows>Windows</a> · <a href=https://the-internet.herokuapp.com/dynamic_loading/2>Delay</a></p>
        <p><a href=https://www.17k.com/>17K</a> · <a href=https://zh.wikisource.org/wiki/西遊記/第001回>Wiki</a> · <a href=https://www.sudugu520.com/>Sudugu</a></p>
        <p><a href=https://the-internet.herokuapp.com/secure>Check demo session</a></p>
        <script>setTimeout(()=>open('/ad'),1000)</script>"""
        if path=='/redirect':
            self.send_response(302);self.send_header('Location','/again');self.end_headers();return
        if path=='/sms':
            print('sms request',flush=True)
            if not Demo.failed:code=503;Demo.failed=True
        if path=='/ad':print('popup',flush=True)
        if path=='/window':html='<h1>Opened</h1>'
        if path=='/toc':html=''.join(f'<p><a href=/b/{n}>第{n}章 清晨</a></p>' for n in range(1,16))
        if path.startswith('/b/') or path=='/dyn':
            n=int(path.split('/')[-1]) if path!='/dyn' else 3
            page=int(self.path[-1]) if '?' in self.path else 1
            if page==2:time.sleep(1.5)
            print('chapter',n,page,flush=True)
            html=f'<title>第{n}章 清晨 - 山海测试</title><h1 id=t>第{n}章 清晨</h1><article id=content>'+''.join(f'<p>晨光映在水面，旅人收起行囊，沿着河畔的小路继续向北走去。远山渐渐清晰。{n}-{page}-{i}</p>' for i in range(16))+'</article>'
            if path=='/dyn':html+="""<button onclick="t.innerText='第'+(++n)+'章 清晨';content.innerHTML='<p>新的旅程'+n+'</p>'+orig">下一章</button><script>let n=3,orig=content.innerHTML</script>"""
            else:html+=f'<a href=/toc>目录</a><a href=/b/{n-1}>上一章</a>'+ (f'<a href="?page={page+1}">下一页</a>' if n==3 and page<3 else f'<a href=/b/{n+1}>下一章</a>')
        self.send_response(code);self.send_header('Content-Type','text/html;charset=utf-8');self.end_headers()
        self.wfile.write(('<meta name=viewport content="width=device-width"><style>body,button,input{font-size:22px}a{line-height:2}</style>'+html).encode())
if __name__=='__main__':
    ThreadingHTTPServer(('127.0.0.1',18222),Demo).serve_forever()

