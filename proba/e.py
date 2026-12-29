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
print('typ',sh('getprop ro.build.type'),sh('dumpsys package com.android.chrome | grep -m1 versionName'))
flags(BASE); open_('spokoj.html',22); print('bez łatki, linia:',cmdline())
R={}
for name,f in (('zwykly',''),('ruch','--force-prefers-reduced-motion'),('gif','--blink-settings=imageAnimationPolicy=2'),('gif1','--blink-settings=imageAnimationPolicy=1')):
    flags(BASE+' '+f); open_('css.html',18); t=tab('css'); red=t and t.ev("matchMedia('(prefers-reduced-motion: reduce)').matches"); t and t.close(); a=cpu2(); open_('gif.html',8); b=cpu2(); shot('gif_'+name); print(name,'| reduced',red,'| css',a,'| gif',b)
print('--- samodzielne trwanie łatki bez debug_app i bez usb debugging')
flags(BASE+' --force-prefers-reduced-motion --enable-features=CommandLineOnNonRooted'); open_('css.html',18); t=tab('css'); print('start 1',t.ev("matchMedia('(prefers-reduced-motion: reduce)').matches")); t.close()
sh('settings delete global debug_app; am force-stop com.android.chrome'); time.sleep(2); open_('css.html',18); t=tab('css'); print('start 2 bez debug_app',t.ev("matchMedia('(prefers-reduced-motion: reduce)').matches")); t.close()
sh('am force-stop com.android.chrome'); time.sleep(2); open_('css.html',18); t=tab('css'); print('start 3',t.ev("matchMedia('(prefers-reduced-motion: reduce)').matches")); t.close()
print('ps z flagami:',sh("ps -A -o PID,NAME,ARGS | grep -i chrome | head -5"))
sh('rm /data/local/tmp/chrome-command-line; am force-stop com.android.chrome'); time.sleep(2); sh("am start -W -a android.intent.action.VIEW -d '%scss.html' com.android.chrome"%U); time.sleep(15); shot('po_usunieciu')
print('--- cofanie: plik z samym disable-fre, bez debug_app'); flags(BASE); open_('css.html',18); t=tab('css'); print('po cofnięciu',t and t.ev("matchMedia('(prefers-reduced-motion: reduce)').matches")); t and t.close()
print('--- uciszanie strony impulsem'); sh('settings put global debug_app com.android.chrome'); flags(BASE)
for page in ('szyfr','interwal','css'):
    open_(page+'.html',18 if page=='szyfr' else 8); print(page,'przed',cpu2()); t=tab(page); t.call('Emulation.setScriptExecutionDisabled',value=True); time.sleep(.4); t.call('Emulation.setScriptExecutionDisabled',value=False); n1=t.ev('window.n'); time.sleep(2); n2=t.ev('window.n'); print(page,'po impulsie',cpu2(),'licznik',n1,n2,'widoczna',t.ev('document.visibilityState')); t.close()
open_('interwal.html',8); t=tab('interwal'); t.call('Emulation.setScriptExecutionDisabled',value=True); time.sleep(2); print('interwal skrypty stale wyłączone',cpu2()); print('czas zegarów: ',t.call('Emulation.setVirtualTimePolicy',policy='pause')); time.sleep(1); print(cpu2()); t.close(); time.sleep(2); print('po rozłączeniu',cpu2())
