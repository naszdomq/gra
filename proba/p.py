import sys,threading; sys.path.insert(0,'proba')
from cdp import *
IPH='IPH_DemoMode:chosen_feature/nic'
BASE='chrome --disable-fre --no-first-run --no-default-browser-check '
MY=BASE+'--force-prefers-reduced-motion --blink-settings=imageAnimationPolicy=1 --enable-features=CommandLineOnNonRooted,'+IPH
typ=sh('getprop ro.build.type'); print('typ',typ,sh('dumpsys package com.android.chrome | grep -m1 versionName'),flush=True)
def wrote(f): sh("echo '%s' > %s; chmod 644 %s"%(f,F,F))
def debug(v): sh('settings put global debug_app '+C if v else 'settings delete global debug_app')
def stop(): sh('am force-stop '+C); time.sleep(1)
def go(w=8): r=sh('am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p '+C); time.sleep(w); return r.replace('\n',' ')[:160]
LINE="logcat -d -v epoch | grep -i 'COMMAND-LINE FLAGS' | tail -3"
print('=== 1. ślad w logu i inotify'); wrote(MY); debug(1); stop(); sh('logcat -c')
p=subprocess.Popen(['adb','shell','timeout 25 inotifyd - %s:arw0; echo koniec $?'%F],stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True); time.sleep(1.5)
print(go(1)); 
for i in range(1,13): shot('pasek_%02d'%i); time.sleep(.6)
print('log:',sh(LINE)); print('pid',sh('pidof '+C)); print('inotify:',repr(p.communicate(timeout=60)[0][:300]))
print('stat pliku',sh('stat '+F).replace('\n',' | ')); print('montowanie',sh("mount | grep ' /data ' | cut -c1-300")); print('bufor logu',sh('logcat -g').replace('\n',' | '))
print('czas logcat --pid:',sh('time logcat -d --pid=$(pidof %s) -s cr_CommandLine:I'%C)[-700:])
open_('spokoj.html?nowa',2,'nowa'); shot('nowa_02'); time.sleep(4); shot('nowa_06'); time.sleep(4); shot('nowa_10'); time.sleep(5); shot('nowa_16')
print('=== 2. kiedy Chrome zapamiętuje, że ma czytać plik',flush=True)
if typ=='userdebug':
    X='/data/data/com.android.chrome/shared_prefs'
    for n in range(2):
        sh('rm '+F); debug(0); stop(); go(8); print('przed',sh("su 0 sh -c 'grep -rho \"CommandLineOnNonRooted[^>]*\" %s'"%X)[:200]); wrote(MY); debug(1); stop(); sh('logcat -c')
        sh("(i=0; while [ $i -lt 150 ]; do if su 0 grep -rqs 'CommandLineOnNonRooted\" value=\"true' %s; then date +%%s.%%N; break; fi; sleep 0.1; i=$((i+1)); done) > /data/local/tmp/kiedy.txt 2>&1 &"%X); go(9)
        print('log',sh(LINE)[:60],'| zapisane o',sh('cat /data/local/tmp/kiedy.txt'))
else:
    for T in (0,.5,1,2,3,5,8):
        sh('rm '+F); debug(0); stop(); go(7); wrote(MY); debug(1); stop(); sh('logcat -c')
        sh('am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p '+C+"; i=0; while [ $i -lt 100 ]; do logcat -d -s cr_CommandLine:I | grep -q FLAGS && break; sleep 0.1; i=$((i+1)); done; sleep %s; am force-stop %s"%(T,C))
        a=sh(LINE)[:40]; debug(0); sh('logcat -c'); go(5); b=sh(LINE); print('zabity po',T,'s od odczytu | 1. start',bool(a),'| 2. start bez debug_app czyta plik:','FLAGS' in b,flush=True)
print('=== 3. karty wracają?',flush=True); wrote(MY); debug(1)
def three():
    stop(); go(8)
    for n in (1,2,3): open_('spokoj.html?karta%d'%n,5,'k%d'%n)
def cards():
    forward(); l=list_tabs(); return l if isinstance(l,str) else sorted(x['url'].split('/')[-1] for x in l if x['type']=='page')
for how,wait in (('kill',3),('stop-app',3),('kill',.3),('force-stop',3)):
    three(); a=cards(); sh('input keyevent KEYCODE_HOME'); time.sleep(wait); m=sh('pidof '+C); adj=sh('cat /proc/%s/oom_score_adj'%m.split()[0]) if m else '?'
    r=sh('am %s %s'%(how,C)); time.sleep(1.5); left=sh('pidof '+C); g=go(10); print(how,wait,'| adj w tle',adj,'| odpowiedź',r,'| został proces',left,'| stopped',sh("dumpsys package %s | grep -m1 -oE 'stopped=[a-z]+'"%C),'| przed',a,'po',cards(),'| start',g[-60:],flush=True)
shot('karty')
print('=== 4. incognito',flush=True); r=sh('am start -W -n com.android.chrome/org.chromium.chrome.browser.incognito.IncognitoTabLauncher -a org.chromium.chrome.browser.incognito.OPEN_PRIVATE_TAB'); time.sleep(7); shot('incognito'); print(r.replace('\n',' ')[:300]); print('powiadomienia',sh('cmd notification list | grep chrome')); print(sh("dumpsys activity services %s | grep -E 'ServiceRecord|isForeground'"%C)[:1500])
sh('input keyevent KEYCODE_HOME'); time.sleep(3); print('adj z incognito w tle',sh('cat /proc/$(pidof %s)/oom_score_adj'%C),sh('am kill '+C),'po kill proces:',sh('sleep 1; pidof '+C)); go(8); print('powiadomienia po',sh('cmd notification list | grep chrome')); shot('incognito_po')
print('=== 5. dźwięk w tle',flush=True); wrote(MY+' --autoplay-policy=no-user-gesture-required'); stop(); open_('dzwiek.html',14); print('gra?',ev('dzwiek','[a.paused,a.currentTime].join()')); sh('input keyevent KEYCODE_HOME'); time.sleep(4); print('adj z dźwiękiem w tle',sh('cat /proc/$(pidof %s)/oom_score_adj'%C),'|',sh("dumpsys activity services %s | grep -E 'isForeground=true'"%C)[:300]); print('kill',sh('am kill '+C),'został',sh('sleep 1; pidof '+C)); 
print('=== 6. wbudowany filtr reklam',flush=True); wrote(BASE+'--enable-features='+IPH); stop(); open_('spokoj.html',12)
t=tab('spokoj'); t.call('Page.enable'); t.call('Page.navigate',url='chrome://components'); time.sleep(4)
print('składniki:',str(t.ev('document.body.innerText'))[:1500].replace('\n',' '))
print('klik',t.ev("(()=>{const b=document.getElementById('gcmjkmgdlgnkkcocmoeiminaijmmjnii')||[...document.querySelectorAll('button')].find(x=>x.id.includes('gcmjk'));if(b){b.click();return 'ok'}return 'brak przycisku'})()"))
for i in range(12):
    time.sleep(8); x=str(t.ev('document.body.innerText')); m=re.search(r'Subresource Filter Rules[^\n]*(?:\n[^\n]*){0,3}',x); print(i,m and m.group(0).replace('\n',' '),flush=True)
    if m and re.search(r'Version: (?!0\.0\.0\.0)\d',m.group(0)): break
t.close(); time.sleep(10)
def ads(n): open_('reklama.html?'+n,10); print(n,ev('reklama','JSON.stringify(wynik)')); shot('reklama_'+n)
ads('bez'); wrote(BASE+'--enable-features='+IPH+',SubresourceFilter:activation_state/enabled/activation_scope/all_sites/activation_priority/600'); stop(); open_('spokoj.html',14); ads('z_filtrem'); time.sleep(3); shot('reklama_z2')
