import subprocess, time, re
O='proba/out/'; H='pl.test.hog'
def sh(c,t=90):
    try:
        r=subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=t,errors='replace'); return (r.stdout+r.stderr).strip()
    except subprocess.TimeoutExpired: return 'CZAS '+c[:60]
def save(n,s): open(O+n+'.txt','w').write(s)
def slim(s): return '\n'.join(l for l in s.splitlines() if 'ms=' not in l and 'histogram' not in l)
def ticks(): return {k:int(v or 0) for k,v in (l.split('=') for l in sh("for n in surfaceflinger android.hardware.graphics.composer3-service.ranchu system_server com.android.systemui pl.test.hog; do p=$(pidof $n); [ -n \"$p\" ] && echo $n=$(cut -d')' -f2- /proc/${p%% *}/stat | awk '{print $12+$13}'); done").splitlines() if '=' in l)}
def act(): return re.findall(r'last\w*ActivityTime\w*=\S+ \([^)]*\)|mLastInteractivePowerHintTime=.*',sh('dumpsys power'))
def scene(n,sec=10,stats=True):
    if stats: sh('dumpsys SurfaceFlinger --timestats -clear -enable')
    a,t0=ticks(),time.time(); time.sleep(sec); b,d=ticks(),time.time()-t0
    print('== %s | procent: %s'%(n,{k.split('.')[-1]:round((v-a.get(k,v))/d,1) for k,v in b.items()}),flush=True)
    if stats:
        r=sh('dumpsys SurfaceFlinger --timestats -disable -dump -maxlayers 40 -clear'); save('ts-'+n,slim(r))
        g=dict(re.findall(r'(\w+) = (\d+)',r.split('displayRefreshRate')[0])); print('   klatki',g.get('totalFrames'),'przez',g.get('displayOnTime'),'ms, client',g.get('clientCompositionFrames'),'reuse',g.get('clientCompositionReusedFrames'),'zmiany strat',g.get('compositionStrategyChanges'),'przelaczen hz',g.get('refreshRateSwitches'))
        for m in re.finditer(r'uid = (\d+)\nlayerName = (.*)\npackageName = (.*)\ngameMode = \w+\ntotalFrames = (\d+)\ndroppedFrames = (\d+)[\s\S]*?totalTimelineFrames = (\d+)',r): print('   ',m.groups())
    h=sh('dumpsys SurfaceFlinger --hwclayers'); save('hwc-'+n,h)
    print('   widoczne:',[ (x[0].strip(),x[1].split('|')[1].strip(),x[1].split('|')[2].strip(),x[1].split('|')[4].strip()) for x in re.findall(r'\n (\S.*)\n( +\d+ \|.*)',h)])
    print('   dotyk:',act(),flush=True)
def home(): sh('input keyevent HOME; sleep 2')
def rys(c): return sh('am start-foreground-service -n %s/.Rysuj %s 2>&1 | tail -1; true'%(H,c)) if False else sh('am startservice -n %s/.Rysuj %s 2>&1 | tail -1'%(H,c))
print('typ',sh('getprop ro.build.type; getprop ro.build.version.release_or_codename; getprop ro.build.version.sdk_full; id'))
print('--- przełączniki, odczyt'); 
for c in ('service call SurfaceFlinger 1010','service call SurfaceFlinger 1034 i32 2','service call SurfaceFlinger 1043 i32 2','which sfdo','sfdo --help','service list | grep -iE "surface|composer"','settings get system min_refresh_rate; settings get system peak_refresh_rate; settings get system pointer_location; settings get system show_touches; settings get global stay_on_while_plugged_in; settings get secure show_refresh_rate_enabled',
          'getprop | grep -E "debug\\.(hwui|layout|sf|egl|graphics)|persist\\.sys\\.strict|sys\\.trace|persist\\.traced"','setprop debug.hwui.profile visual_bars; getprop debug.hwui.profile; setprop debug.hwui.profile ""; echo "[$(getprop debug.hwui.profile)]"','setprop debug.layout true; getprop debug.layout; setprop debug.layout false',
          'dumpsys SurfaceFlinger | grep -iE "h/w composer|stats pool|being tracked|peak-refresh|caching|tracing"','dumpsys SurfaceFlinger --timestats -dump -maxlayers 1 | head -4'): print('#',c[:90],'\n  ',sh(c)[:900].replace('\n','\n   '),flush=True)
print('--- koszt odczytów (10 razy)')
pid=sh('pidof surfaceflinger')
for c in ('SurfaceFlinger','SurfaceFlinger --frontend','SurfaceFlinger --hwclayers','SurfaceFlinger --scheduler','SurfaceFlinger --displays','SurfaceFlinger --display-id','SurfaceFlinger --timestats -dump -maxlayers 40','SurfaceFlinger --list','SurfaceFlinger --latency','power','window windows','activity activities'):
    r=sh("s=$(cut -d')' -f2- /proc/%s/stat | awk '{print $12+$13}'); t=$(date +%%s%%N); for i in 1 2 3 4 5 6 7 8 9 10; do dumpsys %s > /data/local/tmp/d; done; u=$(date +%%s%%N); e=$(cut -d')' -f2- /proc/%s/stat | awk '{print $12+$13}'); echo $(( (u-t)/10000000 ))ms na raz, SF $((e-s)) ms na raz, $(wc -c < /data/local/tmp/d) bajtow"%(pid,c,pid)); print('  ',c,'->',r,flush=True)
save('scheduler',sh('dumpsys SurfaceFlinger --scheduler')); save('displays',sh('dumpsys SurfaceFlinger --displays')); save('displayid',sh('dumpsys SurfaceFlinger --display-id'))
home(); scene('pulpit',12)
print('--- dotyk'); sh('input tap 500 1200'); print(act()); time.sleep(3); print(act())
print('nakładka',sh('appops set %s SYSTEM_ALERT_WINDOW allow; appops get %s SYSTEM_ALERT_WINDOW'%(H,H)))
home(); print(rys('--es co nakladka')); time.sleep(3); scene('nakladka60'); scene('nakladka60-bez-pomiaru',10,False); save('front-nakladka',sh('dumpsys SurfaceFlinger --frontend | grep -B1 -A3 "Nak"')); save('okna-nakladka',sh('dumpsys window windows | grep -A14 "Nak"'))
print('odebranie zgody:',sh('appops set %s SYSTEM_ALERT_WINDOW ignore; appops get %s SYSTEM_ALERT_WINDOW'%(H,H))); time.sleep(2); scene('nakladka-odebrana',8)
print('oddanie:',sh('appops set %s SYSTEM_ALERT_WINDOW allow; appops get %s SYSTEM_ALERT_WINDOW'%(H,H))); time.sleep(2); scene('nakladka-oddana',8)
print(rys('--es co nakladka --ef alfa 0')); time.sleep(2); scene('nakladka-przezroczysta',8); save('front-przezroczysta',sh('dumpsys SurfaceFlinger --frontend | grep -B1 -A3 "Nak"'))
print(rys('--es co nakladka --ei bok 1')); time.sleep(2); scene('nakladka-1px',8)
print(rys('--es co nakladka --ei fps 5')); time.sleep(2); scene('nakladka-5fps',8)
rys('--es co stop'); print(rys('--es co ikona')); time.sleep(4); scene('ikona',10); save('powiadomienia',sh('cmd notification list; dumpsys notification --noredact | grep -E "NotificationRecord|icon=|flags=" | head -40'))
k=[x for x in sh('cmd notification list').splitlines() if H in x]; print('klucz',k, 'drzemka:',sh("cmd notification snooze --for 600000 '%s'"%k[0]) if k else ''); time.sleep(3); scene('ikona-drzemka',8); print('budzenie',sh("cmd notification unsnooze '%s'"%k[0]) if k else '')
print(rys('--es co zegar')); time.sleep(3); scene('zegar',10); rys('--es co stop')
apk=sh('pm path '+H).split(':')[1].strip(); print('tapeta',sh('CLASSPATH=%s app_process / %s.Powloka tapeta %s/.Tapeta'%(apk,H,H))); time.sleep(4); home(); scene('tapeta-pulpit',10)
sh('am start -W -a android.settings.SETTINGS'); time.sleep(4); scene('tapeta-zaslonieta',10); rys('--es co tapeta --ez zawsze true'); home(); sh('am start -W -a android.settings.SETTINGS'); time.sleep(4); scene('tapeta-uparta',10)
save('tapeta',sh('dumpsys wallpaper')); rys('--es co tapeta --ez zawsze false'); print(sh('CLASSPATH=%s app_process / %s.Powloka tapeta'%(apk,H)))
home(); sh('am start -n %s/.Ruszaj --ez pip true'%H); time.sleep(5); home(); scene('okienko',10); save('okna-pip',sh('dumpsys activity activities | grep -E "mode=pinned|mode=freeform"')); sh('am force-stop '+H)
sh('am start -W -n %s/.Ruszaj'%H); time.sleep(3); scene('apka-rysuje',10); sh('am force-stop '+H); sh('am start -W -n %s/.Ruszaj --ez wideo true'%H); time.sleep(3); scene('apka-wideo',10); sh('am force-stop '+H)
def web(p,w): sh("am start -W -a android.intent.action.VIEW -d 'http://127.0.0.1:8000/%s' com.android.chrome"%p); time.sleep(w)
web('spokoj.html',25); scene('chrome-spokoj',12); web('tekst.html',8); scene('chrome-tekst',10); web('css.html',8); scene('chrome-css',10); subprocess.run('adb exec-out screencap -p > proba/out/chrome.png',shell=True); sh('am force-stop com.android.chrome')
print('--- Opcje programisty na ekranie'); sh('settings put global development_settings_enabled 1; am start -W -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS'); time.sleep(3)
def find(rx,n=40):
    for i in range(n):
        x=sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml')
        for t,b in re.findall(r' text="([^"]*)"[^>]*? bounds="([^"]*)"',x):
            if re.search(rx,t): return [int(v) for v in re.findall(r'\d+',b)]
        sh('input swipe 500 1800 500 700 350'); time.sleep(.5)
for rx in ('^Show surface updates$','^Show refresh rate$','^Disable HW overlays$'):
    b=find(rx); print(rx,b)
    if b:
        sh('input tap %d %d'%((b[0]+b[2])//2,(b[1]+b[3])//2)); time.sleep(2); print('  1010:',sh('service call SurfaceFlinger 1010'),'\n  1034:',sh('service call SurfaceFlinger 1034 i32 2'),'\n  dump:',sh('dumpsys SurfaceFlinger | grep -iE "h/w composer (en|dis)|RefreshRateOverlay"'),'\n  warstwy:',re.findall(r'\| +(DEVICE|CLIENT|\w+) +\| +\d+ \|',sh('dumpsys SurfaceFlinger --hwclayers')),'\n  nazwy:',re.findall(r'\n (\S.*)\n +\d+ \|',sh('dumpsys SurfaceFlinger --hwclayers')))
        subprocess.run('adb exec-out screencap -p > proba/out/opcja-%s.png'%re.sub(r'\W','',rx),shell=True); scene('opcja-'+re.sub(r'\W','',rx),6); sh('input tap %d %d'%((b[0]+b[2])//2,(b[1]+b[3])//2)); time.sleep(1); print('  po wyłączeniu:',sh('dumpsys SurfaceFlinger | grep -iE "h/w composer (en|dis)"'))
