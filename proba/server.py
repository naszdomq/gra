import http.server,os,re,sys
os.chdir(sys.argv[1])
class H(http.server.SimpleHTTPRequestHandler):
    def log_message(s,*a): pass
    def end_headers(s):
        s.send_header('Access-Control-Allow-Origin','*'); s.send_header('Accept-Ranges','bytes'); super().end_headers()
    def do_GET(s):
        p=s.translate_path(s.path); r=re.match(r'bytes=(\d+)-(\d*)',s.headers.get('Range') or '')
        if s.path.split('?')[0].endswith('.js'):
            b=b'window.zaladowano=1;'; s.send_response(200); s.send_header('Content-Type','text/javascript'); s.send_header('Content-Length',str(len(b))); s.end_headers(); s.wfile.write(b); return
        if r and os.path.isfile(p):
            n=os.path.getsize(p); a=int(r[1]); e=min(int(r[2]) if r[2] else n-1,n-1)
            s.send_response(206); s.send_header('Content-Type',s.guess_type(p)); s.send_header('Content-Range','bytes %d-%d/%d'%(a,e,n)); s.send_header('Content-Length',str(e-a+1)); s.end_headers()
            with open(p,'rb') as f: f.seek(a); s.wfile.write(f.read(e-a+1))
            return
        try: super().do_GET()
        except (BrokenPipeError,ConnectionResetError): pass
http.server.ThreadingHTTPServer(('0.0.0.0',8000),H).serve_forever()
