"""Karty: prawdziwe parowanie w ustawieniach, Chrome z lokalnymi stronami, zgoda, „Ucisz” z powiadomienia, pamięć strony, zamknięcie."""
import http.server, json, os, re, subprocess, threading, time, urllib.request
import websocket
import szybko as s, lib
from lib import P

W = "<!doctype html><meta name=viewport content='width=device-width'><title>%s</title><style>@keyframes a{to{transform:rotate(360deg);filter:blur(5px)}}i{display:block;float:left;width:60px;height:60px;background:red;margin:4px%s}</style><button id=b onclick='klik=(window.klik||0)+1'>k</button>%s<div id=d></div><script>var n=0,m=0,L=[];for(let i=0;i<120;i++){let p=document.createElement('p');d.append(p);L.push(p)}function w(){n++;for(const p of L)p.textContent=Math.random().toString(36).repeat(4)};%s</script>"
PAGES = {
    '/petla': W % ('Tajny tytul', ';animation:a 2s linear infinite', '<i></i>' * 30, '(function f(){w();requestAnimationFrame(f)})();setInterval(()=>m++,100)'),
    '/zegar': W % ('Zegarowa', '', '', 'setInterval(w,16)'),
    '/spokoj': W % ('Spokojna', '', '', 'setInterval(()=>m++,100)')}


class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        b = PAGES.get(self.path.split('?')[0], 'nie ma').encode()
        self.send_response(200); self.send_header('Content-Type', 'text/html; charset=utf-8'); self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)
    def log_message(self, *a): pass


threading.Thread(target=http.server.ThreadingHTTPServer(('127.0.0.1', 8123), H).serve_forever, daemon=True).start()
C = 'com.android.chrome'


def go(page, app, host='127.0.0.1', sec=6):
    s.sh(f"am start -W -a android.intent.action.VIEW -d 'http://{host}:8123{page}' --es com.android.browser.application_id {app} {C}"); time.sleep(sec)


def cards():
    subprocess.run(['adb', 'forward', 'tcp:9222', 'localabstract:chrome_devtools_remote'], capture_output=True)
    try: return json.loads(urllib.request.urlopen('http://127.0.0.1:9222/json/list', timeout=8).read())
    except Exception as e: print('lista:', repr(e)[:80]); return []


def js(page, x):
    for _ in range(5):
        for c in cards():
            if page not in c['url']: continue
            try:
                w = websocket.create_connection(c['webSocketDebuggerUrl'].replace('localhost', '127.0.0.1'), timeout=4, suppress_origin=True)
                w.send(json.dumps({'id': 1, 'method': 'Runtime.evaluate', 'params': {'expression': x, 'returnByValue': True, 'userGesture': True}}))
                r = json.loads(w.recv()); w.close(); return r['result']['result'].get('value')
            except Exception: pass
        time.sleep(1)


def note():
    m = re.search(r'NotificationRecord\([^\n]*pkg=' + re.escape(P) + r'[^\n]*id=31.*?(?=NotificationRecord\(|\Z)', s.sh('dumpsys notification --noredact'), re.S)
    if not m: return ''
    return ' | '.join(re.findall(r'android\.(?:title|bigText)=String \((.*)\)', m.group(0)))


def wait(rx, sec, shot=None):
    end = time.time() + sec
    while time.time() < end:
        n = note()
        if re.search(rx, n): return n
        if shot and s.sh('settings get global adb_wifi_enabled') == '1': time.sleep(2); s.shot(shot); shot = None
        time.sleep(1)
    return ''


def hot():
    for m in (1.1, 0.0): s.t('wpis', app=C, cpu=C + '=150', temu=m)


def quiet(): return s.sh('settings get global adb_wifi_enabled') == '0' and 'wlaczone' not in s.t('pamiec', plik='link')


def button(rx):
    s.sh('cmd statusbar expand-notifications'); time.sleep(2)
    lib.tap(rx, tries=10, after=1); s.sh('cmd statusbar collapse')


os.makedirs('wynik', exist_ok=True)
for x in ('window_animation_scale', 'transition_animation_scale', 'animator_duration_scale'): s.sh(f'settings put global {x} 1')
s.sh('settings put global hide_error_dialogs 1; settings put global heads_up_notifications_enabled 0; settings put system screen_off_timeout 1800000; settings put global development_settings_enabled 1')
r = subprocess.run(['adb', 'install', '-r', '-g', s.APK], capture_output=True, text=True); assert 'Success' in r.stdout, r.stderr
s.sh(f'pm grant {P} android.permission.POST_NOTIFICATIONS')
subprocess.run(['adb', 'reverse', 'tcp:8123', 'tcp:8123'])
s.sh(f"settings put global debug_app {C}; echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line; am force-stop {C}")
lib.prefix = 'karty-'


def pair():
    """Parowanie w ustawieniach telefonu. Kreator apki pomijamy: Android 17 „user” nie mówi apce, że opcje programisty są włączone."""
    s.sh('svc wifi enable'); lib.wait(lambda: 'Wifi is connected' in s.sh('cmd wifi status'), 60, 'Wi-Fi')
    s.sh(f'am start -n {P}/.HomeActivity'); time.sleep(4); print('paruj', s.t('paruj')); s.sh('am start -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS'); time.sleep(3)
    lib.tap('^Wireless debugging$', tries=16, scroll=True, after=2)
    if 'Pair device with pairing code' not in lib.ui(): lib.tap('^(Use wireless debugging|OFF|Off)$', after=2)
    for _ in range(4):  # Android 17 pyta najpierw o samo debugowanie, potem o sieć
        if not re.search('Allow wireless debugging[?]', lib.ui()): break
        lib.tap('^OK$', after=2)
    if 'Always allow on this network' in lib.ui(): lib.tap('Always allow on this network'); lib.tap('^(Allow|ALLOW)$', after=2)
    lib.tap('^Pair device with pairing code$', scroll=True)
    code = lib.wait(lambda: re.search(r'text="(\d{6})"', lib.ui()), 20, 'kod').group(1); time.sleep(3)
    s.sh('cmd statusbar expand-notifications'); time.sleep(1); lib.tap('(?i)^wpisz kod$', tries=12, after=2); s.sh(f'input text {code}'); time.sleep(1); s.sh('input keyevent 66')
    lib.wait(lib.module, 60, 'moduł po parowaniu'); lib.wait(lambda: lib.adb_wifi() == '0' and 'net=wifi' in s.t('pamiec', plik='link'), 40, 'koniec łączenia'); time.sleep(2); s.sh('cmd statusbar collapse')


pair()
s.sh(f'am force-stop {P}; input keyevent HOME'); time.sleep(2); s.t('straznik'); time.sleep(4)
s.check('jest moduł', s.t('modul', polecenie='ping') .startswith('10.')); s.check('gniazda', True, s.t('modul', polecenie='karty|gniazda'))

go('/spokoj', 'a', sec=20); go('/petla', 'b', sec=8); print('chrome przed', s.cpu(4, 'chrome'))
hot(); s.t('look', id='karty'); time.sleep(2)
s.check('bez zgody tylko pyta', 'Zostaną w tym telefonie' in note() and 'karty_zgoda' in s.t('tips', id='karty') and 'opis' not in s.t('pamiec', plik='karty'), note())

hot(); s.t('act', id='karty', akcja='zgoda'); n = wait('Grzeje strona|Nie udało', 50, 'sprawdzanie')
s.check('nazywa grzejącą stronę', 'Grzeje strona: Tajny tytul' in n, n or s.t('pamiec', plik='karty')); s.check('debugowanie wyłączone po sprawdzeniu', quiet()); s.shot('grzeje')

button('^Ucisz$'); n = wait('Uciszona|nie pomogło|Nie ', 50); s.shot('uciszona')
s.check('ucisza z powiadomienia', 'Uciszona: Tajny tytul' in n, n or s.t('pamiec', plik='karty')); s.check('debugowanie wyłączone po uciszeniu', quiet()); print('chrome po', s.cpu(4, 'chrome'))
a = json.loads(js('/petla', "b.click(),JSON.stringify([n,m,klik,document.visibilityState])") or '[0,0,0,0]'); time.sleep(2); b = json.loads(js('/petla', 'JSON.stringify([n,m])') or '[1,0]')
s.check('strona żyje: ruch stoi, zegary i przyciski działają', a[0] == b[0] > 0 and b[1] > a[1] and a[2] == 1 and a[3] == 'visible', (a, b))  # zegarów nie ruszamy, gdy wystarczył impuls
js('/petla', "location.href='/spokoj?dalej'"); time.sleep(4); x = js('dalej', 'm'); time.sleep(1); s.check('następna strona w tej karcie działa', (js('dalej', 'm') or 0) > (x or 0) > 0, x)

js('dalej', "location.href='/petla'"); time.sleep(5); hot(); s.t('act', id='karty', akcja='zgoda')
end = time.time() + 60
while time.time() < end and 'którą pamiętam' not in s.t('pamiec', plik='chlodnik', klucz='log'): time.sleep(2)
log = s.t('pamiec', plik='chlodnik', klucz='log'); s.check('pamiętaną stronę ucisza sam', 'Uciszyłem stronę, którą pamiętam' in log, log[-300:])

go('/zegar', 'c', 'localhost'); hot(); s.t('act', id='karty', akcja='zgoda'); n = wait('Zegarowa|Nie udało', 60); s.check('druga strona', 'Grzeje strona: Zegarowa' in n, n or s.t('pamiec', plik='karty'))
button('^Ucisz$'); n = wait('Uciszona|nie pomogło|Nie ', 60); print('zegar:', n); s.check('ucisza stronę na zegarach i mówi, co to znaczy', 'Uciszona: Zegarowa' in n and 'nie odświeża się już sama' in n, n); js('/zegar', 'b.click()'); s.check('przycisk na niej działa', js('/zegar', 'klik') == 1)
k = len(cards()); button('^Zamknij kartę$'); n = wait('Karta zamknięta|Nie ', 50); left = [c['url'] for c in cards()]
s.check('zamyka tylko tę kartę', 'Karta zamknięta' in n and len(left) == k - 1 and not any('zegar' in u for u in left), (n, k, len(left)))

# Po restarcie przeglądarki stare karty są wyładowane. Sprawdzenie ich nie wczytuje, a wczytana później przez użytkownika nadal jest widziana.
s.sh(f'am force-stop {C}'); time.sleep(1); go('/spokoj', 'd', sec=35); sand = lambda: s.sh('ps -A | grep -c sandboxed_process'); old = sand()
ile = lambda: int(s.t('pamiec', plik='karty', klucz='ile')); pokaz = lambda: s.t('pamiec', plik='karty', klucz='pokaz'); i0 = ile(); hot(); s.t('act', id='karty', akcja='zgoda')
s.check('spokojna karta bez oskarżenia', ile() > i0 and 'nie grzeje' in pokaz(), pokaz()); s.check('nie wczytuje wyładowanych kart', int(sand()) <= int(old), (old, sand()))
hit = next((c for c in cards() if '/petla' in c['url']), None); print(urllib.request.urlopen('http://127.0.0.1:9222/json/activate/' + hit['id']).read()); time.sleep(8); hot(); s.t('act', id='karty', akcja='zgoda'); end = time.time() + 100
while time.time() < end and s.t('pamiec', plik='chlodnik', klucz='log').count('którą pamiętam') < 2: time.sleep(2)  # sprawdzenie mógł już zacząć strażnik
log = s.t('pamiec', plik='chlodnik', klucz='log'); s.check('widzi kartę wczytaną po restarcie', log.count('którą pamiętam') >= 2, pokaz() + ' | ' + s.t('report', id='karty')[-500:])
if s.check.bad: s.sh(f'run-as {P} kill -3 $(pidof {P})'); time.sleep(3); print(s.sh('logcat -d -s Chlodnik AndroidRuntime | tail -40'), '\n'.join(l for l in s.sh('dumpsys activity services ' + P).splitlines()[:5]))

r = s.t('report', id='karty'); print(r); every = r + s.t('pamiec', plik='chlodnik', klucz='log') + s.t('state', id='karty') + s.sh('logcat -d -s Chlodnik')
s.check('nazw stron nie ma poza ekranem', not re.search('Tajny|Zegarowa|127.0.0.1:8|localhost', every)); s.check('raport ma liczby', '→' in r and 'karta 1 widoczna' in r and 'karty_ile=' in r)
s.sh('svc wifi disable'); time.sleep(5); s.check('bez Wi-Fi czeka', 'Czeka na domowe Wi-Fi' in s.t('state', id='karty'), s.t('state', id='karty'))
s.t('undo', id='karty'); p = s.t('pamiec', plik='karty'); s.check('wyłączenie zapomina strony', 'strony=' not in p and 'Tajny' not in p, p); s.sh('svc wifi enable')
s.check('apka się nie wywróciła', P not in s.sh('logcat -d -b crash')); s.end()
