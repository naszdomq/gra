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
def tap(label):
    m=re.search(r'text="[^"]*'+re.escape(label)+r'[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',text())
    if not m: ck(False,'nie widać: '+label); return
    a=list(map(int,m.groups())); sh(f'input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}'); time.sleep(1)
def send(pkg,t): sh(f"am start -n {pkg}/pl.maciek.sluchacz.MainActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '{t}'")
def cpu(pkg):
    pid=sh('pidof '+pkg).strip(); f=lambda: sum(map(int,sh(f'cat /proc/{pid}/stat').rsplit(')',1)[1].split()[11:13]))
    a=f(); time.sleep(20); return (f()-a)/20  # 100 tyknięć/s => % rdzenia
P='pl.maciek.sluchacz.proba'
srv=subprocess.Popen([sys.executable,'-u','test/serwer.py'],stdout=open(W+'/serwer.txt','w'),stderr=subprocess.STDOUT)
sh('settings put global hide_error_dialogs 1'); sh('am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS'); time.sleep(20); sh('settings put global window_animation_scale 0'); sh('settings put system screen_off_timeout 600000'); sh('wm dismiss-keyguard')
subprocess.run(['adb','install','-r','proba.apk'],check=True); subprocess.run(['adb','install','-r','release.apk'],check=True)
subprocess.run(['adb','logcat','-c'])
sh(f'am start -n {P}/pl.maciek.sluchacz.MainActivity'); time.sleep(4); shot('1-start')
send(P,'Zobacz live https://www.tiktok.com/@radio_test/live?x=1'); ck(wait(playing,30),'gra po udostępnieniu linku'); time.sleep(3); shot('2-gra')
t=text(); ck('@radio_test' in t and '>Gra' in t.replace('text="Gra"','>Gra'),'widać nick i stan'); tap('Ulubiony'); shot('3-ulubiony')
ck('isForeground=true' in sh(f'dumpsys activity services {P}'),'usługa pierwszoplanowa (system jej nie usypia)')
n=sh('dumpsys notification --noredact'); ck(f'pkg={P}' in n,'powiadomienie z przyciskami istnieje')
sh('input swipe 540 5 540 1800 300'); time.sleep(3); shot('4-powiadomienie'); sh('cmd statusbar collapse'); time.sleep(1)
sh('input keyevent 26'); time.sleep(3); ck('mWakefulness=Asleep' in sh('dumpsys power') or 'Dozing' in sh('dumpsys power'),'ekran zgaszony')
print('procesor przy zgaszonym ekranie: %.1f%% rdzenia'%cpu(P)); time.sleep(50)
ck(playing(),'gra minutę po zgaszeniu, mimo zerwania'); ck('przerwa' in subprocess.run(['adb','logcat','-d','-s','System.out'],capture_output=True,text=True).stdout,'zerwanie faktycznie było')
af=sh('dumpsys audio'); ck(bool(re.search(r'state:started',af)),'system naprawdę odtwarza dźwięk')
sh('input keyevent 224'); sh('wm dismiss-keyguard'); time.sleep(1)
sh('input keyevent 127'); time.sleep(8); ck(not playing(),'pauza'); sh('input keyevent 126'); ck(wait(playing,20),'wznowienie po pauzie')
sh(f'am start -n {P}/pl.maciek.sluchacz.MainActivity'); time.sleep(2); tap('Stop'); time.sleep(2); ck(not playing(),'stop'); shot('5-stop')
tap('▶  @radio_test'); ck(wait(playing,20),'gra z ulubionych')
send(P,'offline'); time.sleep(5); ck('teraz nie nadaje' in text(),'komunikat o braku live'); shot('6-offline')
R='pl.maciek.sluchacz'; sh(f'am force-stop {P}')
sh(f'am start -n {R}/pl.maciek.sluchacz.MainActivity'); time.sleep(3); sh('input swipe 500 1500 500 500'); time.sleep(1); shot('7-dol'); tap('Zaloguj'); time.sleep(20); shot('8-logowanie')
if os.path.exists('zywy.txt'):
    u=open('zywy.txt').read(); send(R,u); ck(wait(playing,40),'PRAWDZIWY TikTok gra: @'+u); time.sleep(10); shot('9-prawdziwy')
    sh('input keyevent 26'); time.sleep(60); print('prawdziwy po minucie bez ekranu:',playing(),state())
srv.kill(); log=subprocess.run(['adb','logcat','-d'],capture_output=True,text=True).stdout
ck('FATAL EXCEPTION' not in log or 'maciek' not in log.split('FATAL EXCEPTION',1)[1][:600],'bez awarii')
open(W+'/logcat.txt','w').write('\n'.join(x for x in log.splitlines() if re.search('SLUCHACZ|AndroidRuntime|ExoPlayer|maciek',x))[-150000:])
print('BŁĘDY:',bad); sys.exit(bool(bad))
