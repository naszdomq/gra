"""Kilka szybkich testów w jednym emulatorze: python3 test/zestaw.py ETYKIETA sz_a.py sz_b.py …

Awaria jednego nie zatrzymuje reszty. Po każdym apka jest odinstalowana, a telefon musi sam wrócić do normy,
więc wychodzi na jaw także to, czego sam test nie sprawdza. Bez argumentu z plikami: podział na grupy (JSON dla GitHuba).
"""
import glob, json, os, re, subprocess, sys, time
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))


def minutes(f):
    m = re.search(r'^# czas: (\d+)', open(f, encoding='utf-8').read(), re.M)
    return int(m.group(1)) if m else 3


def groups(limit=9):
    """Najdłuższe najpierw, każdy do pierwszej grupy, w której się zmieści."""
    out = []
    for f in sorted(glob.glob('test/sz_*.py'), key=lambda f: (-minutes(f), f)):
        g = next((g for g in out if g[0] + minutes(f) <= limit), None)
        if not g: out.append(g := [0, []])
        g[0] += minutes(f); g[1].append(os.path.basename(f))
    return [{'nr': i + 1, 'pliki': ' '.join(g[1])} for i, g in enumerate(out)]


def run(label, files):
    import szybko as s
    bad = []
    for f in files:
        n = f'{f[:-3]}-{label}'; t0 = time.time()
        s.sh('for k in window_animation_scale transition_animation_scale animator_duration_scale; do settings put global $k 1; done; input keyevent WAKEUP; logcat -c')
        with open(f'wynik/test-{n}.txt', 'w') as o:
            try: r = subprocess.run([sys.executable, '-u', 'test/' + f], stdout=o, stderr=subprocess.STDOUT, timeout=(minutes('test/' + f) * 2 + 4) * 60).returncode
            except subprocess.TimeoutExpired: r = 'za długo'
            s.sh(f'pm uninstall {s.P}'); t1 = time.time()
            while s.wrong() and time.time() - t1 < 50: time.sleep(3)
            left = s.wrong()
            if left: print('ŚLADY PO ODINSTALOWANIU:', left, file=o); s.clean()
            print('w /data/local/tmp:', s.sh('ls /data/local/tmp').split(), file=o)
        with open(f'wynik/logcat-{n}.txt', 'w') as o: o.write('\n'.join([l for l in s.sh('logcat -d').splitlines() if re.search('(?i)chlodnik|AndroidRuntime', l)][-300:]))
        ok = r == 0 and not left
        print(f'{"OK " if ok else "ZLE"} {n} kod {r}, {time.time() - t0:.0f} s' + (f', ślady {left}' if left else ''), flush=True)
        if not ok:
            bad.append(n); print(''.join('    ' + l for l in open(f'wynik/test-{n}.txt', encoding='utf-8').readlines()[-12:])[-3000:], flush=True)
        s.sh('pkill -f [c]hlodnik_modul; am force-stop pl.test.hog; dumpsys battery reset; input keyevent WAKEUP; input keyevent HOME')
    return bad


if __name__ == '__main__':
    if len(sys.argv) < 3: print(json.dumps(groups()))
    else:
        os.makedirs('wynik', exist_ok=True)
        sys.exit(1 if run(sys.argv[1], sys.argv[2:]) else 0)
