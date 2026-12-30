"""Rentgen: które wątki pracują, dokładność wobec top -H, koszt, zdjęcia w trzech stanach, raport bez adresów."""
import re, time
from concurrent.futures import ThreadPoolExecutor
import szybko as s
H = 'pl.test.hog'


def watki(name, ms=2000):
    out = s.t('modul', polecenie=f'watki|{name}|{ms}')
    rows = [l.split('\t') for l in out.splitlines()]
    if not rows or rows[0][0] != '@': return None, {}
    h = rows[0]
    return dict(cpu=float(h[6]), ile=int(h[7]), procesy=int(h[8]), adj=int(h[9]), koszt=float(h[10] or 0), txt=out), {r[2]: dict(proc=r[1], cpu=float(r[3]), core=int(r[5]), waits=int(r[8])) for r in rows[1:]}


def go(co, idle=0, push=None):
    s.sh(f'am force-stop {H}; sleep 1; am start -W -n {H}/.Watki --es co {s.q(co)} --ei spiace {idle}' + (f' --es push {s.q(push)}' if push else '')); time.sleep(6)


def top():
    """Drugi odczyt top -H dla apki, wątek -> %."""
    n, d = 0, {}
    for l in s.sh(f"top -H -b -q -n 2 -d 3 -m 20 -s 1 -o %CPU,CMD -p $(pidof {H})").splitlines():
        m = re.match(r'\s*([\d.]+)\s+(\S.*?)\s*$', l)
        if not m: continue
        if m.group(2) in d and n == 0 and len(d) > 3: n, d = 1, {}
        d[m.group(2)] = float(m.group(1))
    return d


s.start(hog=True)
s.sh('input keyevent 224; wm dismiss-keyguard')
go('bytevc1_dec_0=100,polowa (a) b=50,www.sekret.com=20', 380, 'pushowy=30')
for i in range(3): h, w = watki(H)
print(h['txt'][:900] if h else 'BRAK')
s.check('nazwa z nawiasami i osobny proces', 'polowa (a) b' in w and w.get('pushowy', {}).get('proc') == H + ':push' and h['procesy'] == 2)
s.check('adres serwera ukryty', '(adres)' in w and 'sekret' not in h['txt'])
s.check('liczba wątków i koszt poniżej 60 ms', h['ile'] >= 400 and 0 < h['koszt'] < 60, f"{h['ile']} wątków, {h['koszt']} ms")
s.check('rdzeń znany', w['bytevc1_dec_0']['core'] in range(16), w['bytevc1_dec_0'])
for n in ('system_server', 'surfaceflinger', 'audioserver', 'media-swcodec', 'jądro systemu'):
    h2, w2 = watki(n, 1000); s.check('proces systemu: ' + n, h2 and h2['ile'] > 0, h2 and (h2['ile'], h2['koszt'], list(w2)[:4]))
s.check('złe argumenty odrzucone', all('@\t' not in s.t('modul', polecenie=p) for p in ('watki|a;id|2000', 'watki|a.b|99999', 'watki|../x|2000')))

# zdjęcia: na ekranie, niewidoczna, ekran zgaszony
s.sh(f'run-as {s.P} rm -f files/rentgen.txt')
s.t('wpis', app=H, cpu=H + '=170'); s.t('look', id='rentgen')
r = s.t('report', id='rentgen'); print(r); s.check('zdjęcie na ekranie', 'na ekranie' in r and 'bytevc1_dec_0' in r and 'obraz wideo' in r)
s.t('look', id='rentgen'); s.check('drugie zdjęcie dopiero po 20 minutach', s.file('rentgen.txt').count('@\t') == 1)
s.sh('input keyevent HOME'); time.sleep(3)
s.t('wpis', app='', cpu=H + '=60'); s.t('look', id='rentgen')
r = s.t('report', id='rentgen'); s.check('zdjęcie niewidocznej', 'niewidoczna' in r, r[:300])
s.t('wpis', app=H, cpu=H + '=30'); s.t('look', id='rentgen'); s.check('słaba praca bez zdjęcia', s.file('rentgen.txt').count('@\t') == 2)
s.sh('input keyevent 223'); time.sleep(100)
r = s.t('report', id='rentgen'); print(r); s.check('zdjęcie 90 s po zgaszeniu ekranu', 'ekran zgaszony' in r)
s.check('raport bez adresów i krótki', 'sekret' not in r and all(len(l) <= 400 for l in r.splitlines()))

# dokładność: dopiero teraz, bo zaraz po starcie emulator sam zabiera wątkom procesor; oba pomiary w tej samej chwili
with ThreadPoolExecutor() as p:
    a = p.submit(top); time.sleep(0.5); h, w = watki(H, 3000); t = a.result()
print('top -H:', {k: v for k, v in t.items() if v > 2}, '| rentgen:', {k: v['cpu'] for k, v in w.items()})
s.check('wątek na pełnych obrotach', w.get('bytevc1_dec_0', {}).get('cpu', 0) >= 95, w.get('bytevc1_dec_0'))
for n in ('bytevc1_dec_0', 'polowa (a) b'): s.check(f'zgodność z top -H: {n}', n in w and n in t and abs(w[n]['cpu'] - t[n]) <= 5, f"{w.get(n, {}).get('cpu')} i {t.get(n)}")
s.sh('input keyevent 224; wm dismiss-keyguard'); s.sh(f'am force-stop {H}')
s.end()
