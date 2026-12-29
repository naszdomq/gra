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
def send(pkg,t): sh(f"am start -n {pkg}/pl.maciek.sluchacz.ShareActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '{t}'")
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
def ek(u): tap(u,-1)
sh(f'dumpsys deviceidle whitelist +{P}'); sh('dumpsys deviceidle whitelist +pl.maciek.sluchacz')
sh(GO); time.sleep(4); shot('1-start'); ck('Kogo chcesz' in text(),'pierwszy ekran podpowiada, co zrobić')
tap('Szukaj'); time.sleep(1); shot('2-szukaj')
# literówka: komunikat i tekst do poprawy zostaje
tap('Nick lub link',0); sh('input text radio_tset'); tap('Sprawdź'); time.sleep(3); ck('Nie ma takiego nicku' in text(),'literówka: jasny komunikat'); sh('input keyevent 4'); time.sleep(2); ck('radio_tset' in text(),'literówka: tekst zostaje')
# udostępnienie linku
send(P,'Zobacz live https://www.tiktok.com/@radio_test/live?x=1'); time.sleep(5)
t=text(); ck('Radio Nocne' in t and 'Spokojna muzyka' in t and '1667 widzów' in t and 'od 2 godzin' in t,'podgląd: nick, tytuł, widzowie, czas'); ck(not playing(),'podgląd sam nie gra'); shot('3-podglad')
tap('Pokaż obraz'); ck(wait(lambda:'podgląd obrazu działa' in logi(),20),'podgląd obrazu'); time.sleep(2); shot('4-obraz')
tap('Dodaj do ulubionych'); t0=time.time(); ek('Słuchaj'); ck(wait(playing,30),'gra po podglądzie'); print('od kliknięcia do dźwięku: %.1f s'%(time.time()-t0)); time.sleep(2); shot('5-gra-start')
tap('Start',-1); time.sleep(1); shot('6-lista'); ck('Radio Nocne' in sh('dumpsys media_session'),'tytuł w systemie'); ck('isForeground=true' in sh(f'dumpsys activity services {P}'),'usługa pierwszoplanowa')
sh('input keyevent 26'); time.sleep(3); ck(any(x in sh('dumpsys power') for x in('Asleep','Dozing')),'ekran zgaszony'); sh('dumpsys deviceidle force-idle')
print('procesor przy zgaszonym ekranie: %.1f%% rdzenia'%cpu(P)); time.sleep(50)
ck(playing(),'gra dalej mimo zerwania i głębokiego uśpienia'); ck('przerwa' in logi(),'zerwanie faktycznie było'); ck(bool(re.search(r'state:started',sh('dumpsys audio'))),'system odtwarza dźwięk')
sh('dumpsys deviceidle unforce'); sh('input keyevent 224'); sh('wm dismiss-keyguard'); time.sleep(1); sh(GO); time.sleep(2)
# duży odtwarzacz
tap('Radio Nocne',-1); time.sleep(2); t=text(); ck('Teraz gra' in t and 'Minutnik snu' in t,'duży odtwarzacz'); shot('7-teraz-gra')
duzy=lambda l:max(find(l),key=lambda r:(r[2]-r[0])*(r[3]-r[1]),default=None)
def kl(l):
    r=duzy(l); ck(bool(r),'duży przycisk '+l)
    if r: print(l,r); sh(f'input tap {(r[0]+r[2])//2} {(r[1]+r[3])//2}'); time.sleep(1.5)
kl('Pauza'); time.sleep(7); ck(not playing(),'pauza'); shot('19-pauza'); kl('Wznów'); ck(wait(playing,20),'wznowienie'); ck('od bieżącej chwili' in logi(),'wraca do teraz')
sh('input keyevent 4'); time.sleep(1); ck('Teraz gra' not in text() and playing(),'wstecz zwija odtwarzacz, dźwięk gra'); tap('Pauza'); time.sleep(2); ck(not playing(),'pauza w małym odtwarzaczu'); tap('Wznów'); ck(wait(playing,15),'wznowienie w małym')
for u in('spi','konczy'): send(P,u); time.sleep(4); tap('Dodaj do ulubionych',0); tap('Zamknij podgląd'); time.sleep(1)
shot('8-ulubieni'); t=text(); ck('Kasia Gotuje' in t and 'Teraz nie nadają' in t,'lista pokazuje, kto nadaje'); ck(playing(),'przeglądanie nie przerywa słuchania')
# ustawienia
tap('Ustawienia',-1); time.sleep(1); shot('9-ustawienia'); tap('Wyrównaj'); tap('Po końcu'); time.sleep(1); ck('wyrównanie głośności włączone' in logi(),'wyrównanie głośności'); ck(playing(),'gra z wyrównaniem')
# następny ze słuchawek pomija śpiocha
sh('input keyevent 87'); ck(wait(lambda:'Kasia Gotuje' in sh('dumpsys media_session') and playing(),25),'następny: przycisk na słuchawkach')
ck(wait(lambda:"koniec live" in logi(),110),"koniec live'a wykryty po odczekaniu"); ck(wait(lambda:'Radio Nocne' in sh('dumpsys media_session') and playing(),30),'sam przeszedł na następnego')
# minutnik: 15 „minut” trwa w teście 30 s
tap('Radio Nocne',-1); time.sleep(2); tap('Wyłącz za 15'); time.sleep(1); ck('Ucichnie za' in text(),'minutnik odlicza'); shot('10-minutnik'); ck(wait(lambda:not playing(),45),'minutnik wyłączył'); time.sleep(2); ck('Minutnik wyłączył' in text(),'komunikat minutnika')
# play na słuchawkach, gdy aplikacja już śpi
sh('input keyevent 3'); time.sleep(8); sh(f'am kill {P}'); time.sleep(2); sh('input keyevent 126'); ck(wait(playing,25),'wznowienie ostatniego przyciskiem słuchawek'); time.sleep(3)
sh(GO); time.sleep(3); tap('Stop'); time.sleep(2); ck(not playing(),'stop')
# wieczne ładowanie: źródło daje ułamek dźwięku i milknie
send(P,'zepsuty'); time.sleep(4); t0=time.time(); ek('Słuchaj'); time.sleep(3); shot('11-laduje'); ck(wait(lambda:'nie oddaje dźwięku' in text(),45),'zepsuty live kończy się jasnym komunikatem'); print('po %.0f s (w prawdziwej wersji limit to ok. 40 s)'%(time.time()-t0)); shot('12-blad'); ck('Ponów' in text(),'jest przycisk Ponów'); tap('Zamknij komunikat')
# TikTok odmawia: jasny powód, czysty arkusz i droga przez stronę
send(P,'https://www.tiktok.com/@zakaz/live'); time.sleep(6); t=text(); shot('26-odmowa'); ck('kod 403' in t and 'Spróbuj ponownie' in t and 'Otwórz na TikToku' in t,'odmowa TikToka: powód i wyjście'); tap('Zamknij podgląd'); time.sleep(1)
# mój live: prywatny
tap('Mój live',-1); time.sleep(1); shot('13-moj-start'); tap('Twój nick'); sh('input text moj'); tap('Zapisz'); time.sleep(4); shot('14-moj-bez-konta'); tap('Pokaż podgląd'); time.sleep(4); t=text(); ck('Zaloguj się' in t and 'ograniczeni' in t,'prywatny bez konta: prosi o logowanie'); shot('15-moj-zablokowany'); tap('Zamknij podgląd'); time.sleep(1)
sh(f"am start -n {P}/pl.maciek.sluchacz.MainActivity -a pl.maciek.sluchacz.LOOK --es target zaloguj_mnie"); time.sleep(4); tap('Zamknij podgląd'); time.sleep(1)
subprocess.run(['adb','logcat','-c']); tap('Pokaż podgląd'); ck(wait(lambda:'podgląd obrazu działa' in logi(),25),'prywatny z kontem: obraz sam się włącza'); time.sleep(2); t=text(); ck('Mój prywatny live' in t and '3 widzów' in t,'prywatny z kontem: tytuł i widzowie'); shot('16-moj-podglad')
tap('Słuchaj'); ck(wait(playing,25),'prywatny z kontem: gra dźwięk'); ck('WYCIEK' not in open(W+'/serwer.txt').read(),'sesja nie trafia na serwer strumienia')
sh('input keyevent 26'); time.sleep(15); ck(playing(),'prywatny gra bez ekranu'); sh('input keyevent 224'); sh('wm dismiss-keyguard'); time.sleep(1); sh(GO); time.sleep(2); tap('Stop',-1)
# obrót i ciemny motyw nie gubią ekranu
sh('settings put system accelerometer_rotation 0'); sh('settings put system user_rotation 1'); time.sleep(3); shot('17-poziomo'); ck('Mój live' in text(),'obrót'); sh('settings put system user_rotation 0'); time.sleep(2)
sh('settings put system font_scale 1.3'); time.sleep(3); sh(GO); time.sleep(2); shot('18-duza-czcionka'); sh('settings put system font_scale 1.0'); time.sleep(2)
R='pl.maciek.sluchacz'; sh(f'am force-stop {P}')
sh(f'am start -n {R}/pl.maciek.sluchacz.MainActivity'); time.sleep(3)
u=open('zywy.txt').read() if os.path.exists('zywy.txt') else ''
if u:
    subprocess.run(['adb','logcat','-c']); send(R,u); time.sleep(9); shot('20-prawdziwy-podglad'); tap('Pokaż obraz'); time.sleep(8); ck('Ukryj obraz' in text(),'PRAWDZIWY podgląd obrazu: @'+u); shot('21-prawdziwy-obraz')
    t0=time.time(); tap('Słuchaj'); ck(wait(playing,45),'PRAWDZIWY TikTok gra: @'+u); print('od kliknięcia do dźwięku: %.1f s'%(time.time()-t0)); time.sleep(5); tap('Szukaj'); shot('22-prawdziwy')
    sh('input keyevent 26'); time.sleep(5); g=[]
    for _ in range(60): time.sleep(1.5); g.append(playing())
    print('grał w %d z 60 sprawdzeń'%sum(g)); ck(sum(g)>=54,'PRAWDZIWY gra bez ekranu'); sh('input keyevent 224'); sh('wm dismiss-keyguard'); time.sleep(1)
    sh(f'am start -n {R}/pl.maciek.sluchacz.MainActivity'); time.sleep(2); tap('Stop',-1); time.sleep(1)
tap('Szukaj',-1); tap('Przeglądaj'); time.sleep(22); shot('23-przegladaj')
# wybór live'a na stronie: aplikacja ma sama otworzyć podgląd
sh('input tap 560 1500'); time.sleep(3); sh('input tap 560 1500'); time.sleep(10); shot('24-wybrany'); print('po wyborze na stronie:', 'podgląd' if 'Zamknij podgląd' in text() else 'strona')
sh('input keyevent 4'); sh('input keyevent 4'); time.sleep(1); sh(f'am start -n {R}/pl.maciek.sluchacz.MainActivity'); time.sleep(2); tap('Ustawienia',-1); tap('Zaloguj się',scroll=6); time.sleep(15); shot('25-logowanie')
srv.kill(); log=subprocess.run(['adb','logcat','-d'],capture_output=True,text=True).stdout
ck('FATAL EXCEPTION' not in log or 'maciek' not in log.split('FATAL EXCEPTION',1)[1][:600],'bez awarii')
open(W+'/logcat.txt','w').write('\n'.join(x for x in log.splitlines() if re.search('SLUCHACZ|AndroidRuntime|ExoPlayer|maciek',x))[-150000:])
print('BŁĘDY:',bad); sys.exit(bool(bad))
