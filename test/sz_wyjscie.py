"""Wyjście z apki: co zatrzymujemy, czego nie, powroty, zrywy, przycisk w powiadomieniu i zamrażarka. Trwa ok. 14 minut."""
import re, time
import szybko as s
H = 'pl.test.hog'


def alive(): return s.sh(f'pidof {H}')
def adj(): return int(s.sh(f'cat /proc/$(pidof {H})/oom_score_adj') or 1001) if alive() else 1001
def go(mode, **k):
    s.sh(f'am force-stop {H}; input keyevent WAKEUP; wm dismiss-keyguard')
    s.sh(f'am start -W -n {H}/.Tlo --es tryb {mode} ' + ' '.join(f'--ez {n} true' if v is True else f'--ei {n} {v}' for n, v in k.items())); time.sleep(4)
    if mode != 'okienko': s.sh('input keyevent HOME')
    time.sleep(4); return time.time()
def rows(cpu):
    for m in (5.0, 3.4, 1.7, 0.0): s.t('wpis', temu=m, app='com.android.settings', cpu=f'{H}={cpu}')
def run(cpu): rows(cpu); return s.t('przebieg')
def mem(file, key, value=None, kind='s'): return s.t('pamiec', plik=file, klucz=key, **({} if value is None else {'wartosc': value, 'typ': kind}))
def bursts(): return mem('zapobieganie', 'zrywy')
def until(f, sec):
    end = time.time() + sec
    while time.time() < end:
        if f(): return True
        time.sleep(1.5)
    return False
def wait_from(t, sec): time.sleep(max(0, t + sec - time.time()))


s.start(hog=True); s.sh(f'pm grant {s.P} android.permission.POST_NOTIFICATIONS; appops set {H} SCHEDULE_EXACT_ALARM allow; svc power stayon true')
print(mem('metody', 'wyjscie_tez', H))

# --- tego nie ruszamy ---
for mode, why in (('dane', 'wysyła'), ('dzwiek', 'gra'), ('gra', 'gra'), ('okienko', None)):
    go(mode); mem('metody', 'wyjscie_nie', ''); run(20); time.sleep(9); no = mem('metody', 'wyjscie_nie')
    s.check('zostaje: ' + mode, bool(alive()) and (why is None and H not in no or why is not None and f'|{why}' in no), no)

# --- zadanie systemowe ma stopień 250, „am kill" go nie rusza; świeżo opuszczona zostaje ---
t = go('zadanie', znak=True, pozniej=True); run(20); time.sleep(9); a = adj()
s.check('świeżo opuszczona zostaje', bool(alive()) and 200 <= a < 500, a)
wait_from(t, 128); run(20); s.check('po dwóch minutach zatrzymana', until(lambda: not alive(), 15))
s.check('nie oznaczona jako zatrzymana, powiadomienie zostaje', 'stopped=false' in s.sh(f'dumpsys package {H}') and s.sh(f"dumpsys notification --noredact | grep -c 'NotificationRecord.*{H}'") != '0')
until(lambda: 'nie działa' in mem('metody', 'wyjscie_log') or 'wstała' in mem('metody', 'wyjscie_log'), 80); print(s.t('report', id='wyjscie'))
s.check('raport: przed i po', re.search(rf'{H} \d\d% → 0%, po minucie 0%', s.t('report', id='wyjscie')) and '|po wyjściu: zatrzymana' in bursts(), bursts())

# --- wstaje sama: po trzech powrotach przestajemy i pytamy użytkownika ---
now = int(time.time() * 1000)
mem('metody', 'wyjscie_log', '\n'.join(f'{now - n * 600000}|{H}|900|40|0|0|nie działa|1|-1' for n in (1, 2)))
s.sh(f'am force-stop {H}; am start -W -n {H}/.Tlo --es tryb budzik; sleep 2; input keyevent HOME; am stop-app {H}'); until(alive, 30); time.sleep(1); run(20)
s.check('sama wstała i została zatrzymana trzeci raz', until(lambda: mem('metody', 'wyjscie_log').count('|1|') == 3, 15), mem('metody', 'wyjscie_log'))
time.sleep(66); until(alive, 30); time.sleep(1); run(20); time.sleep(8)
s.check('po trzech powrotach pytamy', 'wraca mimo zatrzymania' in s.t('tips', id='wyjscie'), s.t('tips', id='wyjscie'))
s.t('act', id='wyjscie', akcja='ogranicz ' + H); x = s.sh(f'cmd appops get {H} RUN_ANY_IN_BACKGROUND'); s.check('ograniczona po zgodzie', 'ignore' in x and s.t('tips', id='wyjscie') == '', x)
r = s.t('restore', id='wyjscie'); x = s.sh(f'cmd appops get {H} RUN_ANY_IN_BACKGROUND'); s.check('cofnięcie', r == 'true' and 'ignore' not in x, r + x)

# --- zryw zwykłej apki: usługa wstaje po „am kill", więc potem mocniejsze zatrzymanie ---
mem('metody', 'wyjscie_tez', '-'); mem('metody', 'wyjscie_log', ''); t = go('lepka', ile=60); wait_from(t, 125); run(60)
s.check('zryw zatrzymany', not alive() and re.search(rf'{H}\|60\|5\|zatrzymana, teraz 0%', bursts()), bursts())

# --- powiadomienie o apce, która gra w tle ---
mem('metody', 'wyjscie_tez', H); t = go('dzwiek', ile=60); wait_from(t, 66); a = adj(); run(60); s.check('gra, więc działa dalej, stopień 200', bool(alive()) and a == 200, a)
s.sh('cmd statusbar expand-notifications; sleep 2'); s.shot('wyjscie-pytanie'); s.sh('uiautomator dump /sdcard/u.xml >/dev/null 2>&1')
def button(): return re.search(r'text="Zatrzymaj"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', s.sh('uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml'), re.I)
b = button()
if not b: s.sh('input swipe 540 900 540 1500 300; sleep 1'); b = button(); s.shot('wyjscie-pytanie2')
s.check('powiadomienie z przyciskiem', b)
if b:
    x1, y1, x2, y2 = map(int, b.groups()); s.sh(f'input tap {(x1 + x2) // 2} {(y1 + y2) // 2}')
    s.check('„Zatrzymaj” działa', until(lambda: not alive(), 12)); time.sleep(7); s.check('i nie wstaje sama', not alive()); s.shot('wyjscie-wynik')
s.sh('cmd statusbar collapse')

# --- zamrażarka: mocno pracująca apka w pamięci ---
mem('metody', 'wyjscie_tez', '-'); go('zwykla', ile=60)
for a in ('com.android.settings/.Settings', f'{s.P}/.HomeActivity'): s.sh(f'am start -n {a}; sleep 2')
def thaw(): s.sh(f'am unfreeze --sticky {H}'); return adj() >= 900
until(thaw, 120); time.sleep(12); thaw(); s.t('przebieg'); end = time.time() + 64
while time.time() < end: thaw(); time.sleep(8)
s.t('przebieg'); x = mem('zapobieganie', 'mroz_log'); s.check('zamrożona, nie zabita', bool(alive()) and re.search(rf'\|{H}\|\d\d\.\d\|0', x), x)
r = s.report(); print('\n'.join(l for l in r.splitlines() if 'wyjscie' in l or 'Zryw' in l or 'Zamra' in l)[:3000]); s.check('raport działa', 'wyjscie_ile=' in r)
s.check('bez awarii', s.P not in s.sh('logcat -d -b crash'))
s.end()
