"""Local regression pages. No device access, external services, or submitted fields."""
from http.server import ThreadingHTTPServer
from web230_lab import Demo

class Paging(Demo):
    failures = 0

    def do_GET(self):
        if self.path == '/b/3?page=3' and not Paging.failures:
            Paging.failures += 1
            print('chapter 3 page 3: simulated gateway timeout', flush=True)
            self.send_response(504)
            self.end_headers()
            return
        if self.path == '/booksite.html':
            self.path = '/b/3'
            # Serve the canonical URL after a redirect to keep relative links intact.
            self.send_response(302)
            self.send_header('Location', self.path)
            self.end_headers()
            return
        super().do_GET()

if __name__ == '__main__':
    ThreadingHTTPServer(('127.0.0.1', 18231), Paging).serve_forever()
