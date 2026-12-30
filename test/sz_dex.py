"""Przygotowanie kodu apek po aktualizacji: prawdziwa apka systemu, zgaszony ekran."""
import time, szybko as s
Y = 'com.google.android.youtube'
s.start()
def st(): return s.t('modul', polecenie=f'dex|stan|{Y}')
s.sh(f'cmd package compile -m verify -f {Y}', 200)
print('przed', st()); s.check('stan czytelny', 'verify' in st(), st())
for i in range(3): s.t('wpis', app=Y, cpu=Y + '=90', temu=float(3 - i))
s.t('modul', polecenie='dex|stan|android')
print(s.t('state', id='kompilacja'))
s.sh('dumpsys battery set temp 250; dumpsys battery set level 80; input keyevent 223'); time.sleep(3)
s.t('look', id='kompilacja', ekran=False); s.check('nie od razu po zgaszeniu', 'verify' in st())
time.sleep(122); s.t('look', id='kompilacja', ekran=False)
end = time.time() + 420
while time.time() < end and 'verify' in st(): time.sleep(8)
s.check('kod przygotowany', 'speed' in st(), st())
while time.time() < end and 'zmiana_' + Y not in s.t('pamiec', plik='dex'): time.sleep(5)
r = s.t('report', id='kompilacja'); s.check('raport', '→ speed' in r, r)
s.sh('input keyevent 224')
s.check('wyłączanie', s.t('undo', id='kompilacja').startswith('true') and s.t('state', id='kompilacja').startswith('OFF'))
s.check('włączanie', s.t('apply', id='kompilacja').startswith('true') and s.t('state', id='kompilacja').startswith('ON'), s.t('state', id='kompilacja'))
s.sh('dumpsys battery reset'); s.end()
