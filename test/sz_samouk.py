"""Samouk baterii: na zmianę próbuje sztuczek, mierzy, a zapalenie ekranu od razu oddaje internet."""
# czas: 9
import time, szybko as s
H = 'pl.test.hog'
s.start(hog=True)
def p(k, v, t='i'): return s.t('pamiec', plik='metody', klucz=k, typ=t, wartosc=str(v))
def chain(): return s.sh('cmd connectivity get-chain3-enabled')
def net():
    l = [x for x in s.sh('logcat -d -s HOGNET:I | tail -4').splitlines() if 'HOGNET' in x]; return [('ok ' in x) for x in l]
def bat(mah): s.sh(f'dumpsys battery unplug; dumpsys battery set counter {mah * 1000}')
def look(): return s.t('look', id='samouk', ekran=False)
def end(): return s.t('report', id='samouk')
p('wyjscie_tez', H, 's'); p('samouk_okno', 40); p('samouk_czekaj', 1); p('samouk_cisza', 25); p('samouk_otwarte', 10)
s.sh(f'am start -n {H}/.Hog; sleep 2; am start-foreground-service -n {H}/.Net; sleep 1; input keyevent 3; sleep 6'); print('sieć', net())
s.check('test ma internet', any(net()), s.sh('logcat -d -s HOGNET:I | tail -5'))
s.sh('input keyevent 223'); bat(5000); look(); time.sleep(3); look(); s.check('domyślnie wyłączony obieg nie działa sam', s.t('pamiec', plik='metody', klucz='samouk') in ('null', 'None'))
s.sh('input keyevent 224; sleep 3'); s.check('włączanie', s.t('apply', id='samouk').startswith('true'))
s.sh('input keyevent 223; sleep 4')
charge, seen, slept, closed = 5000, 0, [], None
for i in range(5):
    bat(charge); look(); time.sleep(2); look(); time.sleep(6)
    c, d = chain(), s.sh('cmd deviceidle get deep'); print('okno', i, c, d, net(), flush=True)
    if 'enabled' in c:
        seen += 1
        if closed is None: closed = net(); time.sleep(22); opened = net()
    slept.append(d); time.sleep(36); charge -= 20; bat(charge)
    look(); print(end().replace('\n', ' | '), flush=True)
s.check('zebrał co najmniej 4 okna', sum(int(l.split(': ')[1].split()[0]) for l in end().splitlines() if 'mAh/h,' in l) >= 4, end())
s.check('internet w paczkach był próbowany', seen > 0); s.check('w ciszy apka nie ma internetu', closed is not None and not any(closed[-2:]), closed); s.check('w przerwie ma', closed is not None and any(opened), locals().get('opened'))
s.check('głęboki sen bez wymuszania', 'IDLE' in slept and s.sh('cmd deviceidle get force') == 'false', slept)
# okno z blokadą i zapalenie ekranu
for i in range(6):
    if 'enabled' in chain(): break
    s.sh('input keyevent 224; sleep 2; input keyevent 223; sleep 3'); p('samouk_ile', i); bat(charge); look(); time.sleep(2); look(); time.sleep(5)
s.check('blokada znów działa', 'enabled' in chain()); s.sh('input keyevent 224'); time.sleep(3)
s.check('ekran od razu oddaje internet', 'disabled' in chain()); time.sleep(5); s.check('apka łączy się', any(net()[-2:]), net()); s.check('ekran kończy sen', s.sh('cmd deviceidle get deep') == 'ACTIVE')
# nagła śmierć apki w ciszy
for i in range(6):
    s.sh('input keyevent 223; sleep 3'); p('samouk_ile', i); bat(charge); look(); time.sleep(2); look(); time.sleep(5)
    if 'enabled' in chain(): break
    s.sh('input keyevent 224; sleep 2')
s.check('blokada przed awarią', 'enabled' in chain()); s.sh('pkill -9 -f chlodnik_modul'); time.sleep(20); s.check('po śmierci modułu internet wrócił', 'disabled' in chain())
s.sh('input keyevent 224; dumpsys battery reset'); s.check('wyłączanie', s.t('undo', id='samouk').startswith('true'))
s.end()
