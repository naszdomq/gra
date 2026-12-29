import subprocess, time, re, os, sys
W='wynik'; bad=[]
def sh(c): return subprocess.run(['adb','shell',c],capture_output=True,text=True).stdout
def shot(n): open(f'{W}/{n}.png','wb').write(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)
def ck(ok,n): print(('OK   ' if ok else 'BŁĄD ')+n,flush=True); ok or bad.append(n)
def state():
    d=sh('dumpsys media_session'); m=re.search(r'package=pl\.maciek\.sluchacz.*?state=PlaybackState \{state=(\w+)(?:\((\d)\))?, position=(\d+)',d,re.S); return m.groups() if m else None
def playing():
    s=state(); return bool(s and ('PLAYING' in s[0] or s[0]=='3'))
def wait(f,t):
    e=time.time()+t
    while time.time()<e:
        if f(): return True
        time.sleep(1)
    return False
def text(): sh('uiautomator dump /sdcard/u.xml'); return sh('cat /sdcard/u.xml')
def find(label):
    out=[]
    for m in re.finditer(r'<node [^>]*>',text()):
        n=m.group(0)
        if label in n.split('resource-id=')[0] or f'content-desc="{label}' in n: out.append(list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups())))
    return out
def tap(label,which=-1,scroll=0):
    for k in range(scroll+1):
        r=find(label)
        if r: break
        sh('input swipe 540 1700 540 900 300'); time.sleep(1)
    if not r: ck(False,'nie widać: '+label); return
    a=r[which]; sh(f'input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}'); time.sleep(1.5)
def top(): [sh('input swipe 540 700 540 1900 150') for _ in range(3)]; time.sleep(1)
def logi(): return subprocess.run(['adb','logcat','-d','-s','System.out'],capture_output=True,text=True).stdout
def send(pkg,t): sh(f"am start -n {pkg}/pl.maciek.sluchacz.MainActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '{t}'")
def cpu(pkg):
    pid=sh('pidof '+pkg).strip(); f=lambda: sum(map(int,sh(f'cat /proc/{pid}/stat').rsplit(')',1)[1].split()[11:13]))
    a=f(); time.sleep(20); return (f()-a)/20  # 100 tyknięć/s => % rdzenia
P='pl.maciek.sluchacz.proba'
srv=subprocess.Popen([sys.executable,'-u','test/serwer.py'],stdout=open(W+'/serwer.txt','w'),stderr=subprocess.STDOUT)
sh('settings put global hide_error_dialogs 1'); sh('am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS'); time.sleep(20); sh('settings put global window_animation_scale 0'); sh('settings put system screen_off_timeout 600000'); sh('wm dismiss-keyguard')
net=lambda:'1 received' in sh('ping -c1 -W2 10.0.2.2')
for _ in range(6):
    if wait(net,20): break
    sh('svc wifi disable'); time.sleep(3); sh('svc wifi enable')
print('sieć emulatora:',net())
subprocess.run(['adb','install','-r','proba.apk'],check=True); subprocess.run(['adb','install','-r','release.apk'],check=True)
subprocess.run(['adb','logcat','-c'])
GO=f'am start -n {P}/pl.maciek.sluchacz.MainActivity'
sh(GO); time.sleep(4); shot('1-start')
# podgląd przed włączeniem
send(P,'Zobacz live https://www.tiktok.com/@radio_test/live?x=1'); time.sleep(5)
t=text(); ck('Radio Nocne' in t and 'Spokojna muzyka' in t and '1667 ogląda' in t and 'od 2 godz.' in t,'podgląd: nick, tytuł, widzowie, czas'); ck(not playing(),'podgląd sam nie gra'); shot('2-podglad')
tap('Pokaż obraz'); ck(wait(lambda:'podgląd obrazu działa' in logi(),20),'podgląd obrazu'); time.sleep(2); shot('3-obraz')
tap('Do ulubionych'); tap('▶  Słuchaj'); ck(wait(playing,30),'gra po podglądzie'); time.sleep(3); shot('4-gra')
ck('Radio Nocne' in sh('dumpsys media_session'),'tytuł w systemie'); ck('isForeground=true' in sh(f'dumpsys activity services {P}'),'usługa pierwszoplanowa')
sh('input keyevent 26'); time.sleep(3); ck(any(x in sh('dumpsys power') for x in('Asleep','Dozing')),'ekran zgaszony')
print('procesor przy zgaszonym ekranie: %.1f%% rdzenia'%cpu(P)); time.sleep(50)
ck(playing(),'gra dalej mimo zerwania'); ck('przerwa' in logi(),'zerwanie faktycznie było'); ck(bool(re.search(r'state:started',sh('dumpsys audio'))),'system odtwarza dźwięk')
sh('input keyevent 224'); sh('wm dismiss-keyguard'); time.sleep(1); sh(GO); time.sleep(2); top()
tap('Pauza'); time.sleep(7); ck(not playing(),'pauza w aplikacji'); shot('5-pauza'); tap('Wznów'); ck(wait(playing,20),'wznowienie'); ck('od bieżącej chwili' in logi(),'wraca do teraz')
# drugi i trzeci ulubiony
for u in('spi','konczy'): send(P,u); time.sleep(4); tap('Do ulubionych',0); tap('Zamknij')
top(); shot('6-lista'); t=text(); sh('input swipe 540 1900 540 1300 300'); time.sleep(1); t+=text(); ck('Kasia Gotuje' in t and 'Teraz nie nadaje' in t,'lista pokazuje, kto nadaje'); ck(playing(),'przeglądanie nie przerywa słuchania')
# opcje
sh('input swipe 540 1900 540 500 300'); time.sleep(1); tap('Ustawienia',0,3); time.sleep(1); shot('7-ustawienia'); tap('Wyrównaj',scroll=2); tap('Po końcu',scroll=2); time.sleep(1); ck('wyrównanie głośności włączone' in logi(),'wyrównanie głośności'); shot('8-opcje'); ck(playing(),'gra z wyrównaniem')
# następny ze słuchawek pomija śpiocha
sh('input keyevent 87'); ck(wait(lambda:'nick: konczy' in logi() and playing(),20),'następny: przycisk na słuchawkach'); time.sleep(2); top(); shot('9-nastepny')
ck(wait(lambda:'zmiana' not in logi() and 'koniec live' in logi(),110),'koniec live\'a wykryty po odczekaniu'); ck(wait(lambda:'Radio Nocne' in sh('dumpsys media_session') and playing(),30),'sam przeszedł na następnego')
# minutnik: 15 „minut” trwa w teście 30 s
top(); tap('15 min'); time.sleep(1); ck('zostało' in text(),'minutnik odlicza'); shot('10-minutnik'); ck(wait(lambda:not playing(),45),'minutnik wyłączył'); time.sleep(2); ck('Minutnik wyłączył' in text(),'komunikat minutnika')
# przycisk play na słuchawkach, gdy aplikacja już śpi
sh('input keyevent 3'); time.sleep(8); sh(f'am kill {P}'); time.sleep(2); sh('input keyevent 126'); ck(wait(playing,25),'wznowienie ostatniego przyciskiem słuchawek'); time.sleep(3)
sh(GO); time.sleep(3); top(); tap('Stop'); time.sleep(2); ck(not playing(),'stop')
send(P,'spi'); time.sleep(4); ck('Teraz nie nadaje' in text(),'podgląd osoby offline'); shot('11-offline')
sh(f'am start -n {P}/pl.maciek.sluchacz.MainActivity -a pl.maciek.sluchacz.LISTEN --es target radio_test'); ck(wait(playing,20),'skrót z ikony')
R='pl.maciek.sluchacz'; sh(f'am force-stop {P}')
if os.path.exists('zywy.txt'):
    u=open('zywy.txt').read(); subprocess.run(['adb','logcat','-c']); send(R,u); time.sleep(10); shot('12-prawdziwy-podglad'); tap('Pokaż obraz'); ck(wait(lambda:'podgląd obrazu działa' in logi(),30),'PRAWDZIWY podgląd obrazu: @'+u); time.sleep(2); shot('13-prawdziwy-obraz')
    tap('▶  Słuchaj'); ck(wait(playing,40),'PRAWDZIWY TikTok gra: @'+u); time.sleep(8); shot('14-prawdziwy')
    sh('input keyevent 26'); time.sleep(5); g=[playing() or time.sleep(1.9) for _ in range(40) if not time.sleep(1.5)]; print('grał w %d z 40 sprawdzeń'%sum(x is True for x in g)); ck(sum(x is True for x in g)>=36,'PRAWDZIWY gra bez ekranu')
    sh('input keyevent 224'); sh('wm dismiss-keyguard'); time.sleep(1)
sh(f'am start -n {R}/pl.maciek.sluchacz.MainActivity'); time.sleep(2); tap('Przeglądaj',scroll=3); time.sleep(20); shot('15-przegladaj')
srv.kill(); log=subprocess.run(['adb','logcat','-d'],capture_output=True,text=True).stdout
ck('FATAL EXCEPTION' not in log or 'maciek' not in log.split('FATAL EXCEPTION',1)[1][:600],'bez awarii')
open(W+'/logcat.txt','w').write('\n'.join(x for x in log.splitlines() if re.search('SLUCHACZ|AndroidRuntime|ExoPlayer|maciek',x))[-150000:])
print('BŁĘDY:',bad); sys.exit(bool(bad))
