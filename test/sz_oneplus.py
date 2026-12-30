"""Prąd obok baterii i rzeczy OnePlusa. Emulator nie ma ani klucza producenta, ani prawdziwego prądu, więc test je podstawia."""
import sys, time
import szybko as s
K = 'bypass_charge_state'
def key(k=K): return s.sh(f'settings get system {k}')
def bat(**k):
    for n, v in k.items(): s.sh(f'dumpsys battery set {n} {v}')
def pref(k, v=None): return s.t('pamiec', plik='metody', klucz=k, **({'wartosc': v} if v is not None else {}))
def drop(k): s.t('pamiec', plik='metody', klucz=k, typ='usun')
def look(): return s.t('look', id='omijanie')
def wait(f, sec):
    end = time.time() + sec
    while time.time() < end:
        if f(): return True
        time.sleep(2)
    return False
def fresh():
    """Nowy proces apki (bez pięciu minut przerwy) i nowe ładowanie; kabel wraca, gdy moduł już działa."""
    s.sh(f'dumpsys battery unplug; am force-stop {s.P}; sleep 1; input keyevent 224; am start -n {s.P}/.HomeActivity; sleep 4')
    s.module(); s.t('straznik'); time.sleep(2); look(); bat(ac=1, status=2)
def on():
    look()
    ok = wait(lambda: '|1|' in pref('omijanie_moje'), 90)
    if not ok: print('NIE WŁĄCZYŁO SIĘ', key(), pref('omijanie_blok'), s.sh('dumpsys battery | head -14; logcat -d -s Chlodnik | tail -8'))
    return ok
def must(): s.check('włączone przed próbą cofania', on() and key() == '1')
def off(what, sec=15): s.check('cofa: ' + what, wait(lambda: key() == '0', sec) and wait(lambda: pref('omijanie_moje') == 'null', 5), key() + ' ' + pref('omijanie_ostatnio'))

s.start()
s.sh('svc power stayon false; settings put system screen_off_timeout 1800000; input keyevent 224; wm dismiss-keyguard')
s.sh(f'settings delete system {K}; settings delete system bypass_charge_value')
s.check('bez klucza: nieobsługiwane', s.t('state', id='omijanie').startswith('UNSUPPORTED'), s.t('state', id='omijanie'))
s.sh(f'settings put system {K} 0')
bat(ac=1, status=2, level=60, temp=300)
pref('omijanie_proba', '-3100,-40')
look(); time.sleep(12); s.check('chłodny telefon: nic nie zmienia', key() == '0' and pref('omijanie_moje') == 'null')
bat(temp=360); s.sh('settings put system bypass_charge_value 80')
s.check('włącza i potwierdza prądem', on(), pref('omijanie_proby'))
s.check('klucz i próg na czas omijania', (key(), key('bypass_charge_value')) == ('1', '20'), key('bypass_charge_value'))
print(s.t('state', id='omijanie'))
s.sh('input keyevent 223'); off('zgaszony ekran'); s.check('stary próg wrócił', key('bypass_charge_value') == '80')
s.check('obietnica skreślona', 'bypass' not in s.sh('cat /data/local/tmp/chlodnik_cofnij 2>/dev/null'))
s.sh('settings delete system bypass_charge_value')

fresh(); s.check('bez progu włącza od razu', on(), pref('omijanie_moje')); s.sh('dumpsys battery unplug'); off('odłączony kabel')
fresh(); must(); bat(level=24); look(); off('bateria poniżej 25%'); bat(level=60)
fresh(); must(); s.sh(f'settings put system {K} 0'); look()
s.check('wyłączone w telefonie: nie walczy', wait(lambda: pref('omijanie_moje') == 'null', 10) and pref('omijanie_blok') == '-1', pref('omijanie_ostatnio'))
fresh(); must(); s.t('undo', id='omijanie'); off('wyłączona metoda'); s.t('apply', id='omijanie')
fresh(); must(); s.sh('pkill -9 -f chlodnik_modul'); s.check('cofa: śmierć modułu', wait(lambda: key() == '0', 30), key())
if 'dlugi' in sys.argv:
    fresh(); must(); s.sh(f'am force-stop {s.P}'); s.check('cofa: śmierć apki', wait(lambda: key() == '0', 320), key())

pref('omijanie_proba', '-3100,-2900'); drop('omijanie_proby')
for i, lvl in enumerate((40, 60, 80)):
    bat(level=lvl); fresh(); look(); n = i + 1
    s.check(f'nieudana próba {n}', wait(lambda: pref('omijanie_proby').count('|NIE') == n, 130) and key() == '0', pref('omijanie_proby'))
    look(); time.sleep(3)
s.check('po trzech wycofuje się', s.t('state', id='omijanie').startswith('UNSUPPORTED|Z tą ładowarką'), s.t('state', id='omijanie'))
s.check('podpowiedź z drogą ręczną', 'omijanie_recznie' in s.t('tips', id='omijanie'), s.t('tips', id='omijanie'))
bat(level=50); fresh(); look(); time.sleep(15); s.check('więcej nie próbuje', pref('omijanie_proby').count('|NIE') == 3 and key() == '0' and pref('omijanie_moje') == 'null')

print(s.t('report', id='omijanie')); r = s.t('report', id='telefon'); print(r)
s.check('raport telefonu', 'RAM ' in r and 'czujniki: ' in r and K in r, s.t('modul', polecenie='producent|pamiec'))
s.check('pamięć: widać wątki systemu', 'watki=0' not in s.t('modul', polecenie='producent|pamiec'))
root = s.sh('su 0 id') if 'uid=0' in s.sh('su 0 id') else ''
if root:  # tylko 37.0: podstawione rozszerzenie RAM. Emulator ma 4 GB, więc podpowiedź o 24 GB sprawdza test logiki
    boot = s.sh('settings get global boot_count')
    s.sh('su 0 setprop persist.sys.oplus.nandswap false'); pref('telefon_pamiec', f'{int(time.time()*1000)}|{boot}|100000|900000|1|17.3')
    s.check('przypomina o restarcie', 'telefon_restart' in s.t('tips', id='telefon'), s.t('tips', id='telefon'))
s.sh('dumpsys battery reset; settings delete system bypass_charge_state')
s.end()
