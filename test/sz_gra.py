"""Gra: Chłodnik niczego nie zmienia ani nie mierzy, klatki tylko na życzenie, tajne menu."""
import re, time, szybko as s
G = 'com.android.chrome'  # udaje grę: rysuje bez przerwy
s.start()
s.check('spis poleceń bez pakietu', 'BLAD' in s.t('modul', polecenie='gra|minuta|zly pakiet'))
s.t('pamiec', plik='metody', klucz='gra_mierz', typ='b', wartosc='true')
s.sh('am start -a android.settings.SETTINGS; sleep 3')
for x in ('chwilowe|animator_duration_scale|0|1',): s.t('modul', polecenie=x)
s.t('chwilowe', klucz='animator_duration_scale', wartosc='0')
s.t('gra', gra='com.android.settings'); time.sleep(6)
s.check('zmiany chwilowe cofnięte przed grą', s.sh('settings get global animator_duration_scale') == '1')
seen = s.file('zapis.csv').count('\n')
s.check('gra na wierzchu', s.t('modul', polecenie='gra|wierzch|com.android.settings') == '0')
end = time.time() + 330
while time.time() < end: s.sh('for i in 1 2 3 4 5 6 7 8; do input swipe 500 1500 500 700 250; input swipe 500 700 500 1500 250; done')
s.check('w grze strażnik milczy', s.file('zapis.csv').count('\n') == seen, seen)
s.t('gra', gra='stop'); time.sleep(8)
m = s.t('pamiec', plik='metody', klucz='gra_minuty'); fps = [int(x.split(';')[0]) for x in m.split('\n') if ';' in x]
s.check('klatki zmierzone', len(fps) >= 4 and max(fps) > 10, m)
s.check('wynik w raporcie', 'Klatki na sekundę' in s.t('report', id='gra'), s.t('report', id='gra'))
s.check('pomiar wyłączony', 'chlodnik_cofnij' not in s.sh('ls /data/local/tmp'))
s.sh(f'am start -n {s.P}/.HomeActivity; sleep 4'); s.sh('uiautomator dump /sdcard/u.xml'); u = s.sh('cat /sdcard/u.xml')
b = re.search(r'text="\d+,\d°"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', u)
if b:
    x, y = (int(b[1]) + int(b[3])) // 2, (int(b[2]) + int(b[4])) // 2; s.sh(f'input swipe {x} {y} {x} {y} 1200; sleep 2')
s.sh('uiautomator dump /sdcard/u.xml'); u = s.sh('cat /sdcard/u.xml'); s.shot('tajne-menu')
s.check('tajne menu się otwiera', 'Tajne menu' in u and 'Graj na czysto' in u, bool(b))
s.end()
