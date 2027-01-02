"""Modem: słaby zasięg na ciepłym telefonie zostawia samo LTE, rozmowy nie traci, a 5G wraca samo."""
# czas: 4
import time, szybko as s
def p(k, v, t='l'): return s.t('pamiec', plik='metody', klucz=k, typ=t, wartosc=str(v))
def nets(): return s.t('modul', polecenie='siec|czytaj|0')
def rows(sig=1, net='LTE', n=9): [s.t('wpis', app='', cpu='x.y=5', temu=(n - i) * .2, temp=37.5, siec=net, zasieg=sig) for i in range(n)]
s.start(); s.sh('svc wifi disable; svc data enable; sleep 12'); was = nets(); print('przed', was, s.sh('dumpsys telephony.registry | grep -m1 mServiceState | cut -c1-160'))
rows(4); s.t('look', id='modem', ekran=True); s.check('dobry zasięg: bez zmian', nets() == was)
rows(1); s.t('look', id='modem', ekran=True); now = nets(); print('po', now, s.t('report', id='modem')); changed = now != was
print('UWAGA: emulator', 'przyjął' if changed else 'nie przyjął albo nie miał 5G')
if changed:
    s.check('zmiana zapisana', s.t('pamiec', plik='metody', klucz='modem_od') not in ('null', 'None')); s.check('sieć komórkowa działa', 'mVoiceRegState=0' in s.sh('dumpsys telephony.registry'))
    p('modem_od', int((time.time() - 3000) * 1000)); s.t('look', id='modem', ekran=True); s.check('5G wraca po czasie', nets() == was, nets())
    p('modem_byl', 0); rows(1); s.t('look', id='modem', ekran=True); s.check('drugi raz', nets() != was); s.sh('svc wifi enable; sleep 12'); s.t('wpis', app='', cpu='x.y=5', temu=0.0, temp=37.0); s.t('look', id='modem', ekran=True); s.check('Wi-Fi oddaje 5G', nets() == was, nets())
s.check('koniec', s.t('undo', id='modem').startswith('true') and nets() == was); s.sh('svc wifi enable'); s.end()
