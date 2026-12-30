"""Czy sam Chłodnik jest lekki: 5 minut spokoju, pół z ekranem, pół bez. Liczy procesor apki, modułu i jego poleceń oraz wybudzenia.
# czas: 7
"""
import re, time
import szybko as s
CPU, WAKE = 1.0, 20  # % jednego rdzenia średnio; przebudzenia wątków na sekundę


def read():
    """takty (razem z zakończonymi poleceniami modułu) i dobrowolne uśpienia wątków, czyli ile razy coś je budziło"""
    o = s.sh(f'for p in $(pidof {s.P}) $(pidof chlodnik_modul); do echo "cpu $p $(cut -d")" -f2- /proc/$p/stat | cut -d" " -f13-16)"; echo "ctx $p $(cat /proc/$p/task/*/status 2>/dev/null | awk "/^voluntary/{{n+=\\$2}}END{{print n+0}}")"; done')
    d = {}
    for l in o.splitlines():
        k, p, *n = l.split()
        if n and all(x.isdigit() for x in n): d[k, p] = sum(map(int, n))
    return d


def alarms(): return sum(int(n) for n in re.findall(r'(\d+) wakeups[^\n]*pl\.maciek\.chlodnik', s.sh('dumpsys alarm').replace(':\n', ' ')))


s.start(); s.sh('dumpsys battery unplug; dumpsys battery set -f temp 300; dumpsys deviceidle whitelist +' + s.P + '; input keyevent HOME'); time.sleep(45)
names = {p: s.sh(f'tr "\\0" " " </proc/{p}/cmdline')[:20] for _, p in read()}
al = alarms()
for part, key in (('ekran włączony', 'WAKEUP'), ('ekran zgaszony', 'SLEEP')):
    s.sh('input keyevent ' + key); time.sleep(5); a, t0 = read(), time.time()
    for i in range(8): s.sh(f'dumpsys battery set -f temp {300 + i % 3}'); time.sleep(18)
    b, dt = read(), time.time() - t0
    s.check(f'{part}: te same procesy', len(b) == 4 and a.keys() == b.keys(), names)
    cpu = {names[p]: round((v - a.get((k, p), v)) / dt, 2) for (k, p), v in b.items() if k == 'cpu'}
    ctx = {names[p]: round((v - a.get((k, p), v)) / dt, 1) for (k, p), v in b.items() if k == 'ctx'}
    s.check(f'{part}: procesor poniżej {CPU}% rdzenia', sum(cpu.values()) < CPU, f'{sum(cpu.values()):.2f}% {cpu}')
    s.check(f'{part}: przebudzeń wątków poniżej {WAKE} na sekundę', sum(ctx.values()) < WAKE, ctx)
s.sh('input keyevent WAKEUP')
s.check('nie budzi telefonu budzikami', alarms() - al <= 0, alarms() - al)
s.check('nie trzyma blokady uśpienia', s.P not in s.sh('dumpsys power | grep PARTIAL_WAKE_LOCK'))
s.end()
