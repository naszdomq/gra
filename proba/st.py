import sys, time, subprocess; sys.path.insert(0, 'test')
import szybko as s
H, G = 'pl.test.hog', 'pl.test.hog.gra'
s.start(hog=True); subprocess.run(['adb', 'install', '-r', '-g', 'hog/build/outputs/apk/gra/hog-gra.apk'], capture_output=True)
s.sh('svc power stayon true; settings put system screen_off_timeout 1800000')
for x in ('ai', 'puls', 'calosc', 'wyjscie', 'termostat'): s.t('undo', id=x)
s.t('pamiec', plik='chlodnik', klucz='autofix', typ='b', wartosc='false'); s.t('pamiec', plik='chlodnik', klucz='autogame', typ='b', wartosc='false')
kills = 0; t0 = time.time(); ms = 330
def begin():
    s.sh(f'am start -W -n {H}/.Tlo --es tryb dzwiek --ei ile 95'); time.sleep(3); s.sh(f'am start -W -n {G}/pl.test.hog.Tlo --es tryb zwykla --ei ile 90'); time.sleep(3); return s.sh(f'pidof {H}'), time.time()
pid, a = begin(); n = 0
while time.time() - t0 < 1000:
    s.t('modul', polecenie=f'puls|start|{pid}|{H}|{ms}'); time.sleep(5); n += 1
    if n % 10 == 1: print('dawka', s.t('modul', polecenie=f'dawka|start|{G}|1000')) if n < 12 else s.t('modul', polecenie=f'dawka|start|{G}|1000')
    if n % 4 == 0: s.sh('dumpsys media_session >/dev/null; dumpsys power > /dev/null')
    if s.sh(f'pidof {H}') != pid:
        kills += 1; print('ZABITA po', round(time.time() - a), 's', s.sh('logcat -b events -d | grep -E "am_kill|am_proc_died" | grep "pl.test.hog,"  | tail -3'), s.sh('logcat -d | grep -iE "frozen|binder traffic|sync trans|Killing .*pl.test.hog/" | tail -6'), flush=True)
        s.t('modul', polecenie='puls|stop'); pid, a = begin()
print('koniec, zabić:', kills, 'ostatnia żyła', round(time.time() - a))
print("powód:", s.t("modul", polecenie=f"puls|powod|{H}"), "AI żyje:", s.sh(f"pidof {G}"))
print(s.sh('dumpsys activity exit-info pl.test.hog | grep -E "reason|description|timestamp" | head -20'))
