"""Łatka na cały telefon: animacje stoją, wracają po zdjęciu, niewidoczna apka znika, widoczna zostaje."""
import time, szybko as s
Y = 'com.google.android.youtube'
s.start()
A = lambda: s.sh('settings get global animator_duration_scale')
s.check('domyślnie wyłączona', A() == '1' and s.t('state', id='calosc').startswith('OFF'), s.t('state', id='calosc'))
s.check('zakładanie', s.t('apply', id='calosc').startswith('true') and A() == '0', A())
s.t('restore', id='calosc'); s.t('look', id='calosc'); s.check('strażnik zakłada ponownie', A() == '0')
s.t('pamiec', plik='metody', klucz='wyjscie_tez', wartosc=Y)
def rows(app, cpu, screen=True):
    for i in range(3): s.t('wpis', app=app, cpu=f'{Y}={cpu}', ekran=screen)
s.sh(f'monkey -p {Y} 1; sleep 8'); alive = lambda: s.sh(f'pidof {Y}') != ''
rows('com.android.settings', 190); s.t('look', id='calosc'); s.check('widoczna zostaje', alive())
s.sh('input keyevent HOME; sleep 5'); s.check('apka żyje w tle', alive())
rows('com.android.settings', 190, False); s.t('look', id='calosc'); s.check('zgaszony ekran: gra dalej', alive())
rows('com.android.settings', 20); s.t('look', id='calosc'); s.check('spokojna zostaje', alive())
rows('com.android.settings', 190); s.t('look', id='calosc'); time.sleep(2); s.check('niewidoczna i gorąca zatrzymana', not alive())
s.check('raport', 'zatrzymane niewidoczne apki: 1' in s.t('report', id='calosc'), s.t('report', id='calosc'))
s.check('zdejmowanie', s.t('undo', id='calosc').startswith('true') and A() == '1', A())
s.end()
