"""Udawany TikTok: live z obrazem, nadawany w tempie rzeczywistym."""
import http.server, json, time, struct, socketserver
F = open('test/v.flv', 'rb').read(); drop = {'n': 0}
tags, p = [], 13
while p < len(F):
    n = int.from_bytes(F[p+1:p+4], 'big'); ts = int.from_bytes(F[p+4:p+7], 'big'); tags.append((ts, F[p:p+n+15])); p += n + 15
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, f, *a): print(time.strftime('%X'), f % a, flush=True)
    def do_GET(self):
        if self.path.startswith('/flv'):
            if 'only_audio' in self.path: self.send_error(403); return
            self.send_response(200); self.end_headers(); self.wfile.write(F[:13]); t0 = time.time() - 2; loop = 0
            drop['n'] += 1; koniec = 45 if drop['n'] == 1 else 1e9   # pierwsze połączenie zrywa się po 45 s
            while True:
                for ts, b in tags:
                    d = t0 + loop * 6 + ts / 1000 - time.time()
                    if d > 0: time.sleep(d)
                    if time.time() - t0 > koniec: print('zrywam', flush=True); return
                    self.wfile.write(b)
                loop += 1
        nick = self.path.split('uniqueId=')[-1] if 'uniqueId=' in self.path else ''
        sd = json.dumps({'data': {'ld': {'main': {'flv': 'http://10.0.2.2:8099/flv?s=1', 'sdk_params': '{"vbitrate":500000}'}}}})
        b = json.dumps({'statusCode': 0, 'message': '', 'data': {'user': {'roomId': '7'}, 'liveRoom': {'status': 4 if nick == 'offline' else 2, 'streamData': {'pull_data': {'stream_data': sd}}}}}).encode()
        self.send_response(200); self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)
class S(socketserver.ThreadingMixIn, http.server.HTTPServer): daemon_threads = True
S(('0.0.0.0', 8099), H).serve_forever()
