"""Udawany TikTok: live z obrazem, nadawany w tempie rzeczywistym."""
import http.server, json, time, socketserver
F = open('test/v.flv', 'rb').read(); ile = {}
tags, p = [], 13
while p < len(F):
    n = int.from_bytes(F[p+1:p+4], 'big'); ts = int.from_bytes(F[p+4:p+7], 'big'); tags.append((ts, F[p:p+n+15])); p += n + 15
NICK = {'radio_test': ('Radio Nocne', 'Spokojna muzyka do snu i rozmowy'), 'konczy': ('Kasia Gotuje', 'Pierogi na żywo, pytajcie śmiało!'), 'spi': ('Śpioch', '')}
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, f, *a): print(time.strftime('%X'), f % a, flush=True)
    def out(self, b):
        self.send_response(200); self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_GET(self):
        q = self.path
        if q.endswith('.jpg'): return self.out(open('test' + q, 'rb').read())
        if q.startswith('/flv'):
            if 'only_audio' in q: return self.send_error(403)
            u = q.split('u=')[1].split('&')[0]
            self.send_response(200); self.end_headers(); self.wfile.write(F[:13]); t0 = time.time() - 2; loop = 0
            if 'obraz' not in self.headers.get('User-Agent', '') : ile[u] = ile.get(u, 0) + 1
            koniec = 60 if u == 'radio_test' and ile[u] == 2 else 20 if u == 'konczy' and ile[u] >= 2 else 1e9
            try:
                while True:
                    for ts, b in tags:
                        d = t0 + loop * 6 + ts / 1000 - time.time()
                        if d > 0: time.sleep(d)
                        if time.time() - t0 > koniec: ile[u + '!'] = 1; print('zrywam', u, flush=True); return
                        t = ts + loop * 6000
                        self.wfile.write(b[:4] + (t & 0xffffff).to_bytes(3, 'big') + bytes([t >> 24]) + b[8:])
                    loop += 1
            except OSError: return
        u = q.split('uniqueId=')[-1] if 'uniqueId=' in q else ''
        off = u not in NICK or u == 'spi' or (u == 'konczy' and 'konczy!' in ile)
        B = 'http://10.0.2.2:8099'
        sd = json.dumps({'data': {'ld': {'main': {'flv': f'{B}/flv?u={u}&s=1', 'sdk_params': '{"vbitrate":500000,"VCodec":"h264"}'}}}})
        self.out(json.dumps({'statusCode': 0, 'message': '', 'data': {'user': {'roomId': '7', 'nickname': NICK.get(u, (u,))[0], 'avatarMedium': B + '/twarz.jpg'},
            'liveRoom': {'status': 4 if off else 2, 'title': NICK.get(u, ('', ''))[1], 'coverUrl': B + '/okladka.jpg', 'startTime': int(time.time()) - 8000,
            'liveRoomStats': {'userCount': 1667}, 'streamData': {'pull_data': {'stream_data': sd}}}}}).encode())
class S(socketserver.ThreadingMixIn, http.server.HTTPServer): daemon_threads = True
S(('0.0.0.0', 8099), H).serve_forever()
