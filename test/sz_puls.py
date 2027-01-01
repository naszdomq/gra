"""Pulsowanie: grająca apka pracuje dużo mniej, dźwięk gra bez dziur, zapalenie ekranu kończy sprawę."""
import re, time, szybko as s
H = 'pl.test.hog'
s.start(hog=True)
s.t('pamiec', plik='metody', klucz='wyjscie_tez', wartosc=H); s.t('pamiec', plik='metody', klucz='puls_czekaj', typ='i', wartosc='6')
def sound():
    l = [x for x in s.sh('logcat -d -s DZWIEK:I | tail -3').splitlines() if 'DZWIEK' in x]; return list(map(int, l[-1].split('DZWIEK')[1].split(':')[1].split()))
def play(): s.sh(f'am force-stop {H}; am start -W -n {H}/.Tlo --es tryb dzwiek --ei ile 95; sleep 5; input keyevent 223; sleep 2')
def state(): return s.t('modul', polecenie='puls|stan')
play(); time.sleep(20); s.check('domyślnie nic nie robi', state().startswith('koniec')); u = s.sh(f'cmd package list packages -U {H}').split('uid:')[-1].split()[0]
print('ślad', s.t('modul', polecenie=f'puls|slad|{u}')); w0 = s.cpu(5, H); print('praca bez', w0)
s.sh('input keyevent 224; sleep 2'); s.check('włączanie', s.t('apply', id='puls').startswith('true')); play()
end = time.time() + 60
while time.time() < end and state() != 'trwa': time.sleep(2)
s.check('pulsuje', state() == 'trwa', state()); a = sound(); w1 = s.cpu(15, H); time.sleep(40); b = sound()
s.check('praca spadła co najmniej o połowę', sum(w1.values()) < sum(w0.values()) * .55, (w0, w1))
s.check('dźwięk bez dziur', b[2] == a[2] and (b[1] - a[1]) / 44.1 / (b[0] - a[0]) > .99, (a, b)); s.check('trwa dalej', state() == 'trwa')
s.sh('input keyevent 224'); time.sleep(3); s.check('ekran kończy pulsowanie', state().startswith('koniec') and s.sh(f'cmd activity isfrozen {H}').endswith('false'), state()); c = sound(); time.sleep(2); s.check('dalej gra', sound()[1] > c[1])
time.sleep(18); s.check('raport', '%' in s.t('report', id='puls'), s.t('report', id='puls'))
p = s.t('modul', polecenie=f'puls|powod|{H}'); s.check('powód zamknięcia czytelny', len(p) > 3 and 'BLAD' not in p, p)
play(); end = time.time() + 60
while time.time() < end and state() != 'trwa': time.sleep(2)
s.sh('pkill -9 -f chlodnik_modul'); time.sleep(25); s.check('po śmierci modułu apka obudzona i gra', s.sh(f'cmd activity isfrozen {H}').endswith('false') and s.sh(f'pidof {H}') != '')
s.end()
