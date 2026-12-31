"""Całkowite wyłączenie: zmiany na chwilę cofnięte, nic nie działa w tle, także bez modułu i po restarcie telefonu."""
# czas: 5
import time, szybko as s
def pid(): return s.sh(f'pidof {s.P}')
def mod(): return 'chlodnik_modul' in s.sh('ps -A')
s.start(); s.check('włączona łatka', s.t('apply', id='calosc').startswith('true')); s.check('działa', bool(pid()) and mod())
s.t('wylacz'); end = time.time() + 40
while time.time() < end and (pid() or mod()): time.sleep(1)
s.check('apka i moduł zakończone', not pid() and not mod(), (pid(), mod())); s.check('zmiany cofnięte', not s.wrong(), s.wrong())
s.check('brak powiadomień', s.P not in s.sh('dumpsys notification --noredact | grep NotificationRecord')); s.check('Android jej nie obudzi', 'stopped=true' in s.sh(f'dumpsys package {s.P}'))
s.reboot(); time.sleep(75); s.check('po restarcie cisza', not pid() and not mod(), pid())
s.sh(f'input keyevent 224; wm dismiss-keyguard; am start -n {s.P}/.HomeActivity'); time.sleep(8)
s.check('otwarcie przywraca pilnowanie', 'WatchService' in s.sh(f'dumpsys activity services {s.P}'))
# bez modułu, czyli po restarcie i bez Wi-Fi
s.t('wylacz'); end = time.time() + 40
while time.time() < end and pid(): time.sleep(1)
s.check('bez modułu też się kończy', not pid(), pid()); time.sleep(45); s.check('i nie wraca', not pid(), pid())
s.reboot(); time.sleep(75); s.check('po restarcie nie wraca', not pid() and 'ServiceRecord' not in s.sh(f'dumpsys activity services {s.P}'), pid())
s.end()
