"""Lokalne AI na ekranie i TikTok słuchany w tle: AI hamowane od 37 stopni, muzyka gra bez dziur i nikt jej nie zatrzymuje."""
# czas: 6
import subprocess, time, szybko as s
H, G = 'pl.test.hog', 'pl.test.hog.gra'  # H udaje TikToka, G udaje PocketPal
s.start(hog=True); print(subprocess.run(['adb', 'install', '-r', '-g', 'hog/build/outputs/apk/gra/hog-gra.apk'], capture_output=True, text=True).stdout)
def p(k, v, t='s', f='metody'): s.t('pamiec', plik=f, klucz=k, typ=t, wartosc=str(v))
p('ai_tez', G); p('puls_od', 10, 'i'); p('wyjscie_tez', H); p('autogame', 'false', 'b', 'chlodnik'); s.sh('svc power stayon true; settings put system screen_off_timeout 1800000')
def cpu(n): return sum(v for k, v in s.cpu(6, n).items() if k.split()[0] == n)
def sound(): return list(map(int, [x for x in s.sh('logcat -d -s DZWIEK:I | tail -3').splitlines() if 'DZWIEK' in x][-1].split('DZWIEK')[1].split(':')[1].split()))
def puls(): return s.t('modul', polecenie='puls|stan')
def front(): return s.sh('dumpsys activity activities | grep -m1 ResumedActivity')[:120]
def dawka(): return s.t('modul', polecenie='dawka|stan')
def temp(t): s.sh(f'dumpsys battery set -f temp {t}'); time.sleep(1)
def rows(): [s.t('wpis', app=G, cpu=f'{G}=420,{H}=180', temu=m, temp=37.5) for m in (1.2, .1)]
def ai(): s.sh(f'am start -W -n {G}/pl.test.hog.Tlo --es tryb zwykla --ei ile 90')
temp(300); s.sh(f'am start -W -n {H}/.Tlo --es tryb dzwiek --ei ile 95'); time.sleep(4); ai(); time.sleep(4)
hp, gp = s.sh(f'pidof {H}'), s.sh(f'pidof {G}'); h0, g0 = cpu(H), cpu(G); print('przed', h0, g0, 'stopień', s.sh(f'cat /proc/{hp}/oom_score_adj'))
s.t('look', id='ai', ekran=True); time.sleep(8); s.check('bez zgody na Pulsowanie TikTok nietknięty', puls().startswith('koniec'), puls())
s.t('apply', id='puls'); s.t('look', id='ai', ekran=True); end = time.time() + 40
while time.time() < end and puls() != 'trwa': time.sleep(2)
s.check('TikTok w tle pulsuje przy włączonym ekranie', puls() == 'trwa', (puls(), front(), s.sh('dumpsys power | grep -m1 mWakefulness='))); a = sound(); h1 = cpu(H); time.sleep(20); b = sound()
s.check('pracuje mniej', h1 < max(h0 * .8, 45), (h0, h1)); s.check('gra bez dziur', b[2] == a[2] and (b[1] - a[1]) / 44.1 / (b[0] - a[0]) > .98, (a, b))
s.check('chłodny telefon: AI na pełnej szybkości', dawka().startswith('koniec'))
temp(385)
for _ in range(4):
    rows(); s.t('look', id='termostat', ekran=True)
    if dawka() == 'trwa': break
    time.sleep(3)
s.check('AI hamowane', dawka() == 'trwa', dawka()); g1 = cpu(G); s.check('AI pracuje mniej', g1 < max(g0 * .75, 60), (g0, g1))
a = sound(); time.sleep(25); b = sound(); s.check('obie naraz: dźwięk dalej bez dziur', b[2] == a[2] and (b[1] - a[1]) / 44.1 / (b[0] - a[0]) > .98, (a, b))
s.check('obie żyją', s.sh(f'pidof {H}') == hp and s.sh(f'pidof {G}') == gp)
s.t('apply', id='calosc'); [s.t('wpis', app=G, cpu=f'{G}=420,{H}=180', temu=m, temp=37.5) for m in (2.4, 1.3, .1)]; s.t('look', id='calosc', ekran=True); time.sleep(2)
s.check('łatka nie wycisza słuchanego TikToka', s.sh(f'pidof {H}') == hp)
s.sh(f'am start -W -n {H}/.Tlo --es tryb nic'); time.sleep(4); s.check('powrót do TikToka kończy pulsowanie', puls().startswith('koniec'), puls()); time.sleep(6); s.check('TikTok na ekranie żyje', s.sh(f'pidof {H}') == hp and s.sh(f'cmd activity isfrozen {H}').endswith('false'))
print(s.t('report', id='puls')); print(s.t('report', id='termostat'))
s.sh('dumpsys battery reset'); s.check('cofanie', s.t('undo', id='termostat').startswith('true') and dawka().startswith('koniec')); s.sh(f'pm uninstall {G}')
s.end()
