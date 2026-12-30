import subprocess, time
import szybko as s
K='bypass_charge_state'
s.start(); s.sh(f'input keyevent 224; wm dismiss-keyguard; settings put system {K} 0')
for x in ('ac 1','status 2','level 60','temp 360'): s.sh('dumpsys battery set '+x)
for k in ('omijanie_proby','omijanie_blok'): s.t('pamiec',plik='metody',klucz=k,typ='usun')
s.t('pamiec',plik='metody',klucz='omijanie_proba',wartosc='-3100,-40'); s.t('look',id='omijanie'); time.sleep(60)
print('przed', s.sh(f'settings get system {K}'))
s.sh('svc power reboot',30); time.sleep(25); subprocess.run(['adb','wait-for-device'],timeout=200)
for _ in range(60):
    if s.sh('getprop sys.boot_completed')=='1': break
    time.sleep(3)
time.sleep(5); s.check('cofa: restart telefonu', s.sh(f'settings get system {K}')=='0', s.sh(f'settings get system {K}')); s.end()
