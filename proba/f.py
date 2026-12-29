import sys; sys.path.insert(0,'proba')
from cdp import *
U='http://127.0.0.1:8000/'
BASE='--disable-fre --no-first-run --no-default-browser-check'
def flags(f): sh("echo 'chrome %s' > /data/local/tmp/chrome-command-line; chmod 644 /data/local/tmp/chrome-command-line; am force-stop com.android.chrome"%f); time.sleep(2)
def open_(p,w=10): sh("am start -W -a android.intent.action.VIEW -d '%s' --es com.android.browser.application_id x%s com.android.chrome"%(U+p,p.split('.')[0])); time.sleep(w)
def tab(part):
    for i in range(12):
        forward(); l=list_tabs()
        if not isinstance(l,str):
            for t in l:
                if part in t['url'] and t['type']=='page': return Tab(t)
        time.sleep(3)
    print('brak karty',part,l); return None
def shot(n): subprocess.run('adb exec-out screencap -p > proba/out/%s.png'%n,shell=True)
def cpu2(sec=6):
    q="for p in $(pgrep -f com.android.chrome) $(pidof surfaceflinger); do echo $p' '$(cut -d')' -f2- /proc/$p/stat | awk '{print $12+$13}'); done"
    f=lambda: {l.split()[0]:int(l.split()[1]) for l in sh(q).splitlines() if len(l.split())==2}
    a=f(); t=time.time(); time.sleep(sec); b=f(); d=time.time()-t; n={}
    for l in sh('ps -A -o PID,NAME').splitlines()[1:]:
        x=l.split(); n[x[0]]=x[-1].replace('com.android.chrome','ch')[:30]
    return {n.get(k,k):round((v-a.get(k,v))/d) for k,v in b.items() if v-a.get(k,v)>d}
def cmdline():
    t=tab('spokoj'); t.call('Page.enable'); t.call('Page.navigate',url='chrome://version'); time.sleep(3); r=t.ev("(document.getElementById('command_line')||{}).innerText"); t.close(); return r
flags(BASE); open_('spokoj.html',25); sh('input keyevent BACK'); time.sleep(2)
def oko(x): sh('settings put secure enabled_accessibility_services "%s"; settings put secure accessibility_enabled %d'%(x,1 if x else 0) if x else 'settings delete secure enabled_accessibility_services; settings put secure accessibility_enabled 0'); time.sleep(4)
def all_cpu(sec=6):
    r=cpu2(sec); q="for p in $(pidof system_server) $(pidof pl.test.hog); do echo $p' '$(cut -d')' -f2- /proc/$p/stat | awk '{print $12+$13}'); done"
    f=lambda: {l.split()[0]:int(l.split()[1]) for l in sh(q).splitlines() if len(l.split())==2}
    a=f(); t=time.time(); time.sleep(sec); b=f(); d=time.time()-t; r['system+hog']=[round((v-a.get(k,v))/d) for k,v in b.items()]; return r
for page in ('szyfr','interwal','spokoj'):
    for name,x in (('bez',''),('lekkie','pl.test.hog/pl.test.hog.Oko$Lekkie'),('pełne','pl.test.hog/pl.test.hog.Oko'),('bez2','')):
        sh("settings put secure enabled_accessibility_services '%s'; settings put secure accessibility_enabled %d"%(x,1) if x else 'settings delete secure enabled_accessibility_services; settings put secure accessibility_enabled 0'); time.sleep(3)
        open_(page+'.html',8); print(page,name,all_cpu())
        if x and page=='szyfr': print('   ',[l.strip()[:260] for l in sh('dumpsys accessibility | grep -E "Service\\[label|eventTypes|isEnabled|touchExplor"').splitlines()][:4])
sh('settings delete secure enabled_accessibility_services; settings put secure accessibility_enabled 0')
print('--- co zostaje po uciszeniu zegarów')
import re
def tap(txt):
    sh('uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml'); m=re.search(r'text="%s[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"'%txt,x)
    if not m: return 'nie ma '+txt
    a=list(map(int,m.groups())); sh('input tap %d %d'%((a[0]+a[2])//2,(a[1]+a[3])//2)); return 'stuk'
open_('interwal.html',8); t=tab('interwal'); print('przed',cpu2()); print(t.call('Emulation.setVirtualTimePolicy',policy='pause')); time.sleep(1); print('sama pauza zegara',cpu2(),t.ev('window.n')); time.sleep(1); print(t.ev('window.n')); t.close(); time.sleep(2); print('po rozłączeniu',cpu2())
print(tap('klik')); time.sleep(1); t=tab('interwal'); print('klik działa?',t.ev('window.k'),'zegar',t.ev('window.n')); time.sleep(2); print('zegar',t.ev('window.n'),cpu2()); t.close()
open_('szyfr.html',8); t=tab('szyfr'); print('rAF przed',cpu2()); t.call('Emulation.setVirtualTimePolicy',policy='pause'); time.sleep(1); print('rAF przy pauzie zegara',cpu2(),t.ev('window.n')); t.close(); time.sleep(2); print('po rozłączeniu',cpu2())
open_('css.html',8); t=tab('css'); print('css przed',cpu2()); t.call('Emulation.setVirtualTimePolicy',policy='pause'); time.sleep(1); print('css przy pauzie zegara',cpu2()); t.call('Animation.enable'); t.call('Animation.setPlaybackRate',playbackRate=0); time.sleep(1); print('css tempo 0',cpu2()); t.close(); time.sleep(2); print('po rozłączeniu',cpu2())
open_('css.html',8); t=tab('css'); print('ukryj animacje arkuszem',t.call('Page.enable'),t.call('DOM.enable'),t.call('CSS.enable')); print('czy da się wstrzymać wszystkie animacje jednym stałym poleceniem:',t.ev("document.getAnimations().map(a=>a.pause()).length")); time.sleep(1); print('css po pauzie animacji',cpu2()); t.close(); time.sleep(2); print('po rozłączeniu',cpu2())
