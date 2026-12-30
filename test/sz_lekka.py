"""Lekka przeglądarka (skala animacji na chwilę) i Lekki Chrome (plik z flagami) na prawdziwym Chrome."""
import functools, http.server, os, re, subprocess, tempfile, threading, time
import szybko as s
C, F = 'com.android.chrome', '/data/local/tmp/chrome-command-line'
D = tempfile.mkdtemp()
CSS = '@keyframes a{to{transform:rotate(360deg);filter:blur(6px) hue-rotate(180deg)}}div{width:60px;height:60px;float:left;margin:8px;background:linear-gradient(red,blue);animation:a 2s linear infinite}'
def page(n, css): open(f'{D}/{n}.html', 'w').write(f'<!doctype html><title>{n}</title><meta name=viewport content="width=device-width"><style>{css}</style><body><script>for(let i=0;i<80;i++)document.body.append(document.createElement("div"))</script>')
page('css', CSS + '@media(prefers-reduced-motion:reduce){div{animation:none}}'); page('uparta', CSS)
class H(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *a): pass
threading.Thread(target=http.server.ThreadingHTTPServer(('127.0.0.1', 8123), functools.partial(H, directory=D)).serve_forever, daemon=True).start()
subprocess.run(['adb', 'reverse', 'tcp:8123', 'tcp:8123'])

def scale(): return s.sh('settings get global animator_duration_scale')
def web(n, w=7): s.sh(f"am start -W -a android.intent.action.VIEW -d http://127.0.0.1:8123/{n}.html --es com.android.browser.application_id x {C}"); time.sleep(w)
def home(): s.sh('input keyevent KEYCODE_HOME'); time.sleep(3)
def load(): return sum(s.cpu(4, 'chrome:privileged').values())  # sam proces rysowania stron, bo dymki podpowiedzi obciążają główny
def until(fn, sec):
    end = time.time() + sec
    while time.time() < end:
        if fn(): return True
        time.sleep(.4)
    return False
def heat():
    for m in (1.0, .05): s.t('wpis', app=C, cpu=C + '=150', temu=m)
    s.t('look', id='lekka')
def pref(k, v=None, typ='s'): return s.t('pamiec', plik='metody', klucz=k, typ=typ, **({'wartosc': v} if v is not None else {}))
def go(): s.sh(f'am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p {C}'); time.sleep(9)
def stan(): return s.t('modul', polecenie='web|stan')
def lines(): return s.sh('logcat -d -s cr_CommandLine:I').count('chrome-command-line')

s.start()
user = s.sh('getprop ro.build.type') == 'user'
s.sh(f'rm -f {F}; pm grant {C} android.permission.POST_NOTIFICATIONS; settings put system screen_off_timeout 1800000')
# wiersze skrzynki muszą iść po kolei, więc stare wpisy najpierw
s.sh(f'run-as {s.P} rm -f files/zapis.csv')
s.t('wpis', app=C, cpu=C + '=180', temp=39.0, temu=300.0); s.check('jedna gorąca chwila to za mało', 'chrome_goraco' not in s.t('tips', id='chrome'))
s.t('wpis', app=C, cpu=C + '=180', temp=39.0, temu=30.0); r = s.t('tips', id='chrome'); s.check('podpowiedź po dwóch gorących chwilach', 'chrome_goraco' in r, r)
web('css', 12)
for _ in range(8):  # ekran powitalny Chrome
    x = s.sh('uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml')
    m = re.search(r'text="(Stay signed out|Use without an account|No thanks|Got it|Accept &amp; continue|Skip|More)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
    if not m: break
    a = [int(v) for v in m.groups()[1:]]; s.sh(f'input tap {(a[0] + a[2]) // 2} {(a[1] + a[3]) // 2}'); time.sleep(4)
web('css'); s.shot('lekka-strona'); s.check('strona otwarta', '127.0.0.1' in s.sh('uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml'))

# --- A ---
a = load(); s.check('strona testowa grzeje', a > 40, a); heat()
s.check('animacje wstrzymane', until(lambda: scale() == '0', 15)); time.sleep(9); b = load(); r = s.t('report', id='lekka')
s.check('strona ucichła bez odświeżania i metoda to zmierzyła', scale() == '0' and b < a * .5 and 'pomogło 1' in r, f'{a} -> {b} | {r}')
home(); s.check('po wyjściu z przeglądarki wraca', until(lambda: scale() == '1', 14), scale())
web('css', 5); c = load(); s.check('animacje strony wróciły', c > a * .4, c)
heat(); until(lambda: scale() == '0', 15); time.sleep(5); s.sh('input keyevent KEYCODE_SLEEP')
s.check('zgaszenie ekranu cofa od razu', until(lambda: scale() == '1', 5), scale()); s.sh('input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard'); time.sleep(3)
s.sh('settings put global animator_duration_scale 0.5'); web('css', 4); heat(); time.sleep(8); s.check('własna skala użytkownika zostaje', scale() == '0.5', s.t('state', id='lekka')); s.sh('settings put global animator_duration_scale 1')
web('uparta'); heat(); z = until(lambda: scale() == '0', 15); s.check('uparta strona: próba i od razu cofnięcie', z and until(lambda: scale() == '1', 12)); time.sleep(1)
r = s.t('report', id='lekka'); s.check('porażka w raporcie', 'NIE ZADZIAŁAŁO' in r and 'lekka_nie=1' in r, r)
heat(); s.check('po porażce przerwa', not until(lambda: scale() == '0', 8))

# --- B ---
s.sh(f"echo 'chrome --cudza' > {F}"); r = s.t('apply', id='chrome'); s.check('cudzy plik nietknięty', r.startswith('false') and s.sh(f'cat {F}') == 'chrome --cudza', r); s.sh(f'rm {F}')
s.sh('settings put global debug_app pl.test.stara'); web('css', 4)
r = s.t('apply', id='chrome'); s.check('nie zamyka Chrome z ekranu', r.startswith('false') and 'na ekranie' in r and not s.sh(f'ls {F} 2>/dev/null'), r)
s.sh('am start -n com.android.chrome/org.chromium.chrome.browser.incognito.IncognitoTabLauncher -a org.chromium.chrome.browser.incognito.OPEN_PRIVATE_TAB'); time.sleep(5); home()
r = s.t('apply', id='chrome'); s.check('najpierw pyta o karty incognito', r.startswith('false') and 'incognito' in r, r)
s.sh('logcat -c'); t0 = time.time(); r = s.t('apply', id='chrome'); s.check('łatka założona', r.startswith('true') and 'chlodnik --force' in s.sh(f'cat {F}'), f'{r} {time.time() - t0:.0f} s'); s.shot('chrome-po')
s.check('Chrome wczytał plik, ustawienia wróciły', lines() == 1 and s.sh('settings get global debug_app; settings get global adb_enabled').split() == ['pl.test.stara', '1'] and 'chrome' not in s.sh('cat /data/local/tmp/chlodnik_cofnij 2>/dev/null'), stan())
print(s.t('state', id='chrome'), '|', s.t('report', id='chrome'))
s.sh(f'settings delete global debug_app; am force-stop {C}; logcat -c'); go(); pref('chrome_spr', '1', 'l'); s.t('look', id='chrome')
r = s.t('report', id='chrome'); s.check('działa po zwykłym starcie', lines() == 1 and 'potwierdzona' in r, f'{stan()} | {r}')
web('css'); d = load(); s.check('strona spokojna dzięki łatce', d < 20, d)
heat(); s.check('przy łatce skala animacji zostaje', not until(lambda: scale() == '0', 6))
s.sh(f'rm {F}'); pref('chrome_spr', '1', 'l'); s.t('look', id='chrome'); s.check('zniknięty plik wraca', 'chlodnik --force' in s.sh(f'cat {F}'))
r = s.t('undo', id='chrome'); s.check('cofnięcie kasuje plik', r.startswith('true') and not s.sh(f'ls {F} 2>/dev/null'), r); s.check('po cofnięciu nie namawia', not s.t('tips', id='chrome'))
s.sh(f'am force-stop {C}'); go(); s.t('modul', polecenie='web|napraw'); s.sh(f'am force-stop {C}; logcat -c'); go(); r = stan(); print('Chrome, który zapomniał o pliku:', r)
s.check('moduł widzi, że Chrome nie czyta pliku', not user or r.startswith('nasz nie'), r); s.sh(f'rm -f {F}')

# moduł ginie w połowie zakładania
s.sh('settings put global debug_app pl.test.stara'); home()
w = threading.Thread(target=lambda: s.t('apply', id='chrome')); w.start(); k = until(lambda: s.sh('settings get global debug_app') == C, 20); s.sh('pkill -9 -f chlodnik_modul')
s.check('po śmierci modułu wszystko po staremu', k and until(lambda: s.sh('settings get global debug_app') == 'pl.test.stara' and not s.sh(f'ls {F} 2>/dev/null'), 30), s.sh(f'settings get global debug_app; ls {F}')); w.join()
s.sh('settings delete global debug_app'); s.module()
s.check('apka nie zginęła', s.P in s.sh('ps -A -o NAME'))
s.end()
