"""Wersja 10: przygotowanie przed grą cofa się samo, modem umie zostawić LTE i oddać 5G, raport mówi o prognozie, pewności i własnym zużyciu."""
# czas: 5
import time, szybko as s
G = 'com.android.settings'
def sync(): return s.sh("dumpsys content | grep -m1 -iE 'auto sync'")
def p(k, v=None, t='s', f='metody'): return s.t('pamiec', plik=f, klucz=k, typ=t, **({} if v is None else {'wartosc': str(v)}))
s.start(hog=True); print('synchronizacja', sync())
s.check('nie udajemy stanu cieplnego', 'BLAD' in s.t('modul', polecenie='tw|goraczka|on') and 'IsStatusOverride: false' in s.sh('dumpsys thermalservice'))
# gra pierwsza: z przygotowaniem
s.sh(f'am start -a android.settings.SETTINGS; sleep 2'); before = sync(); s.t('gra', gra=G); time.sleep(12)
s.check('synchronizacja wstrzymana', 'false' in sync(), (before, sync())); s.t('gra', gra='stop'); time.sleep(10); s.check('synchronizacja wróciła', sync() == before and 'true' in sync(), sync())
# śmierć apki w trakcie gry nie zostawia zmiany
s.t('gra', gra=G); time.sleep(12); off = sync(); s.sh(f'am force-stop {s.P}; sleep 2; am start -n {s.P}/.HomeActivity; sleep 12'); s.check('po awarii wraca', 'false' in off and 'true' in sync(), (off, sync())); s.module()
t = int(time.time()); p('gra_proby', '\n'.join([f'{t};{i % 2};0;0;g;32.0;{5 - 2 * (i % 2) + i * .05:.2f};20.0' for i in range(8)])); r = s.t('report', id='gra'); s.check('werdykt z dowodem', 'pomaga, zostaje' in r, r)
# modem
nr = s.t('modul', polecenie='siec|czytaj|0'); print('sieć', nr)
for i in range(8): s.t('wpis', app='', cpu='x.y=5', temu=(8 - i) * 1.0, temp=37.0)
s.t('look', id='modem', ekran=True); s.check('Wi-Fi: modem nietknięty', p('modem_od') in ('null', 'None')); print(s.t('report', id='modem'))
# raport
s.sh(f'rm -f /data/local/tmp/x'); s.t('raport'); time.sleep(75); txt = s.file('raport.txt'); print(txt[:3500])
for x in ('Prognoza: ', 'Przyczyny z 7 dni: ', 'Własne zużycie: ', 'modem: samo LTE'): s.check(x, x in txt)
s.check('moduł mówi, ile pracuje', len(s.t('modul', polecenie='raport|wlasne').split()) == 2, s.t('modul', polecenie='raport|wlasne'))
s.check('koniec', s.t('undo', id='modem').startswith('true')); s.end()
