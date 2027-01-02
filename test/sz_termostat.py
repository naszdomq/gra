"""Termostat: chłodny takt przy ciężkiej pracy, w grze nic, przy 42° ostrzeżenie, a przy 43° zatrzymanie winnej apki z ekranu."""
# czas: 7
import time, szybko as s
H = 'pl.test.hog'
def temp(t): s.sh(f'dumpsys battery set -f temp {t}'); time.sleep(1)
def look(): return s.t('look', id='termostat', ekran=True)
def rows(app=H): [s.t('wpis', app=app, cpu=f'{H}=560', temu=m, temp=40.0) for m in (1.2, .1)]
def rep(): return s.t('report', id='termostat')
def undo(): return s.sh('cat /data/local/tmp/chlodnik_cofnij')
s.start(hog=True); temp(300); look(); s.check('chłodny telefon: nic', 'service call power' not in undo())
print('wprost', s.t('modul', polecenie='takt|wlacz')); s.check('cofnięcie zapisane', 'service call power' in undo(), undo())
s.check('polecenie cofnięcia działa', 'Result: Parcel' in s.sh([l for l in undo().splitlines() if 'service call power' in l][0].split('{ ')[1].split(' >/dev')[0])); s.check('koniec', s.t('modul', polecenie='takt|koniec') == 'ok' and 'service call power' not in undo())
print('próba', s.t('modul', polecenie='takt|proba')); s.t('modul', polecenie='takt|koniec')
s.sh(f'am start -W -n {H}/.Tlo --es tryb zwykla --ei ile 90'); rows(); s.check('look przechodzi', look() == 'ok'); print(rep()); s.check('zmierzył albo odrzucił', 'próba (' in rep(), rep())
def pid(): return s.sh(f'pidof {H}')
def dose(): return s.t('modul', polecenie='dawka|stan')
temp(390); w0 = s.cpu(6, H); one = pid()
for _ in range(4):
    rows(); look()
    if dose() == 'trwa': break
    time.sleep(3)
s.check('hamuje od 38 stopni', dose() == 'trwa', dose()); s.check('mówi o tym', 'Hamuję' in s.sh('dumpsys notification --noredact'))
w1 = s.cpu(12, H); print('praca', w0, w1); s.check('praca wyraźnie spadła', sum(w1.values()) < max(sum(w0.values()) * .78, 60), (w0, w1))
for i in range(45):  # próbna apka zajmuje jeden rdzeń, więc prawdziwy wpis kończy hamowanie; wznawiamy
    s.sh(f'input tap 500 {900 + i * 10}'); time.sleep(.7)
    if i % 5 == 4 and dose() != 'trwa': rows(); look()
rows(); look()
s.check('apka na ekranie przeżyła dotykanie', pid() == one and dose() == 'trwa', (one, pid(), dose())); s.check('bez zawieszki', "isn't responding" not in s.sh('dumpsys window | grep -i "not responding\\|isn.t responding"'))
rows(); look(); s.check('nadal ta sama', pid() == one); temp(360); look(); time.sleep(2); s.check('po ostygnięciu pełna szybkość', dose().startswith('koniec') and s.sh(f'cmd activity isfrozen {H}').endswith('false'), dose())
temp(420)
for _ in range(4):  # prawdziwy wpis strażnika potrafi wejść między sztuczne
    rows(); look(); n = s.sh('dumpsys notification --noredact')
    if 'grzeje telefon' in n: break
    time.sleep(3)
s.check('ostrzega przy 42', 'grzeje telefon' in n and 'Nie zatrzymuj' in n); s.check('jeszcze działa', s.sh(f'pidof {H}') != '')
temp(435); rows(); look(); s.check('daje minutę', s.sh(f'pidof {H}') != ''); time.sleep(50); rows(); look(); time.sleep(2)
s.check('przy 43 zatrzymana', s.sh(f'pidof {H}') == '' and 'Zatrzymałem' in s.sh('dumpsys notification --noredact')); s.check('w raporcie', 'razy: 1' in rep(), rep())
s.sh(f'am start -W -n {H}/.Tlo --es tryb zwykla --ei ile 90'); rows(); look(); s.t('pamiec', plik='metody', klucz='bezp_nie_' + H, typ='l', wartosc=str(int(time.time() * 1000))); time.sleep(52); rows(); look(); time.sleep(2)
s.check('„Nie zatrzymuj" szanowane', s.sh(f'pidof {H}') != '')
s.check('wyłączanie', s.t('undo', id='termostat').startswith('true') and 'service call power' not in undo()); s.sh(f'am force-stop {H}; dumpsys battery reset')
s.end()
