import sys; sys.path.insert(0,'proba')
from cdp import *
IPH='IPH_DemoMode:chosen_feature/nic'
BASE='chrome --disable-fre --no-first-run --no-default-browser-check '
print('typ',sh('getprop ro.build.type'),sh('dumpsys package com.android.chrome | grep -m1 versionName'))
def film(): return ev('film','(()=>{const v=document.querySelector("video"),q=v.getVideoPlaybackQuality();return [v.currentTime.toFixed(1),v.paused,q.totalVideoFrames,q.droppedVideoFrames].join("/")})()')
def seria(name,pages,ab=True):
    for p in pages:
        open_(p+'.html',9); shot('%s_%s'%(name,p)); a=cpu(); x=''
        if p=='film': x=' film '+str(film())
        if ab:
            scale(0); time.sleep(1.5); b=cpu(); 
            if p=='film': x+=' po A '+str(film())
            scale(1); time.sleep(1.5); c=cpu(4)
            print('%-10s %-10s | bez A: %s | z A: %s | powrót: %s%s'%(name,p,a,b,c,x),flush=True)
        else: print('%-10s %-10s | %s%s'%(name,p,a,x),flush=True)
ALL=['spokoj','szyfr','interwal','css','cssuparty','gif','film','mix']
flags(BASE+'--enable-features='+IPH); open_('spokoj.html',25); shot('start'); seria('zwykly',ALL)
# przewijanie i zdarzenia na żywo
open_('dlugi.html',7)
for s in (1,0,1,0):
    scale(s); time.sleep(1.2); w=[]
    for i in range(3):
        ev('dlugi','scrollTo(0,0)'); time.sleep(.4); sh('input swipe 540 1700 540 900 120'); time.sleep(2.5); w.append(round(ev('dlugi','scrollY') or 0))
    g=ev('dlugi','new Promise(r=>{scrollTo(0,0);scrollTo({top:4000,behavior:"smooth"});const o=[];let n=0;const i=setInterval(()=>{o.push(Math.round(scrollY));if(++n>7){clearInterval(i);r(o.join(","))}},80)})',True)
    print('przewijanie skala',s,'| rzut palcem',w,'| płynne ze skryptu',g,'| media',ev('dlugi',"matchMedia('(prefers-reduced-motion: reduce)').matches"),flush=True)
print('zmiany na żywo',ev('dlugi','JSON.stringify(zmiany)')); scale(1)
flags(BASE+'--force-prefers-reduced-motion --blink-settings=imageAnimationPolicy=1 --enable-features=CommandLineOnNonRooted,'+IPH); open_('spokoj.html',22); seria('B1',ALL)
flags(BASE+'--force-prefers-reduced-motion --blink-settings=imageAnimationPolicy=2 --enable-features=CommandLineOnNonRooted,'+IPH); open_('spokoj.html',22); seria('B2',['gif','film','mix'],False)
# dymek podpowiedzi Chrome bez trybu demo
flags(BASE); open_('spokoj.html',25); open_('spokoj.html?2',10,'y'); shot('dymek'); a=cpu(); scale(0); time.sleep(1.5); b=cpu(); scale(1); shot('dymek2'); print('dymek podpowiedzi: skala 1',a,'skala 0',b)
