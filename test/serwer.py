"""Udawany TikTok: live z obrazem, nadawany w tempie rzeczywistym."""
import http.server, json, time, socketserver
F = open('test/v.flv', 'rb').read(); ile = {}
tags, p = [], 13
while p < len(F):
    n = int.from_bytes(F[p+1:p+4], 'big'); ts = int.from_bytes(F[p+4:p+7], 'big'); tags.append((ts, F[p:p+n+15])); p += n + 15
NICK = {'radio_test': ('Radio Nocne', 'Spokojna muzyka do snu i rozmowy'), 'konczy': ('Kasia Gotuje', 'Pierogi na żywo, pytajcie śmiało!'), 'spi': ('Śpioch', ''),
        'zepsuty': ('Zepsuty Mikrofon', 'Tu dźwięk urywa się od razu'), 'moj': ('Maciek', 'Mój prywatny live')}
B = 'http://10.0.2.2:8099'
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, f, *a): print(time.strftime('%X'), f % a, flush=True)
    def out(self, b):
        self.send_response(200); self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_GET(self):
        q = self.path; konto = 'sessionid=' in (self.headers.get('Cookie') or '')
        if q.endswith('.jpg'): return self.out(open('test' + q, 'rb').read())
        if q.startswith('/flv'):
            if konto: print('WYCIEK: ciasteczko na serwer strumienia', flush=True)
            if 'only_audio' in q: return self.send_error(403)
            u = q.split('u=')[1].split('&')[0]
            self.send_response(200); self.end_headers(); self.wfile.write(F[:13]); t0 = time.time() - 2; loop = 0
            if u == 'zepsuty': self.wfile.write(b''.join(b for _, b in tags[:9])); return
            ile[u] = ile.get(u, 0) + 1
            koniec = 60 if u == 'radio_test' and ile[u] == 2 else 20 if u == 'konczy' else 1e9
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
        u = q.split('uniqueId=')[-1] if 'uniqueId=' in q else 'moj' if 'room_id=9' in q else ''
        if 'uniqueId=' in q and u == 'zakaz': return self.send_error(403)
        if 'uniqueId=' in q and u not in NICK: return self.out(b'{"statusCode":19881007,"message":"user_not_found"}')
        sd = json.dumps({'data': {'ld': {'main': {'flv': f'{B}/flv?u={u}&s=1', 'sdk_params': '{"vbitrate":500000,"VCodec":"h264"}'}}}})
        if '/webcast/room/info' in q:
            if u != 'moj' or not konto: return self.out(b'{"status_code":4003110,"data":{"prompts":"x"}}')
            return self.out(json.dumps({'status_code': 0, 'data': {'status': 2, 'title': NICK['moj'][1], 'user_count': 3, 'create_time': int(time.time()) - 300,
                'cover': {'url_list': [B + '/okladka.jpg']}, 'owner': {'nickname': 'Maciek'}, 'stream_url': {'live_core_sdk_data': {'pull_data': {'stream_data': sd}}}}}).encode())
        if '/live' in q and 'api-live' not in q: return self.out(b'<html></html>')
        off = u == 'spi' or (u == 'konczy' and 'konczy!' in ile); moj = u == 'moj'
        self.out(json.dumps({'statusCode': 0, 'message': '', 'data': {'user': {'roomId': '9' if moj else '7', 'secret': moj, 'nickname': NICK[u][0], 'avatarMedium': B + '/twarz.jpg'},
            'liveRoom': {'status': 4 if off else 2, 'title': '' if moj else NICK[u][1], 'coverUrl': '' if moj else B + '/okladka.jpg', 'startTime': 0 if moj else int(time.time()) - 8000,
            'liveRoomStats': {'userCount': 0 if moj else 1667}, 'streamData': {'pull_data': {'stream_data': '' if moj else sd}}}}}).encode())
class S(socketserver.ThreadingMixIn, http.server.HTTPServer): daemon_threads = True
S(('0.0.0.0', 8099), H).serve_forever()
