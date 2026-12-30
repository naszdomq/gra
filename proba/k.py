import sys; sys.path.insert(0,'proba')
from cdp import *
U='http://127.0.0.1:8000/'
def go(p,app,w=6): sh("am start -W -a android.intent.action.VIEW -d '%s' --es com.android.browser.application_id x%s com.android.chrome"%(U+p,app)); time.sleep(w)
def tab(part):
    for i in range(8):
        forward(); l=list_tabs()
        if not isinstance(l,str):
            for t in l:
                if part in t['url'] and t['type']=='page':
                    try:
                        x=Tab(t); x.ws.settimeout(4); x.ev('1'); return x
                    except Exception as e: print('ponawiam',part,repr(e)[:60])
        time.sleep(1.5)
    raise SystemExit('brak karty '+part+str(l)[:300])
def J(t,x):
    try: r=t.call('Runtime.evaluate',expression=x,returnByValue=True,userGesture=True); return r.get('result',{}).get('value',str(r)[:150])
    except Exception as e: return 'BRAK '+repr(e)[:50]
def imp(t,ms=1200): t.call('Emulation.setScriptExecutionDisabled',value=True); time.sleep(ms/1000); t.call('Emulation.setScriptExecutionDisabled',value=False)
def cp(s=2.5): return sum(cpu(s).values())
def anim(t):
    t.ws.send(json.dumps({'id':9001,'method':'Animation.enable','params':{}})); ids=[]; end=time.time()+1
    t.ws.settimeout(.5)
    try:
        while time.time()<end:
            r=json.loads(t.ws.recv())
            if r.get('method')=='Animation.animationStarted':
                a=r['params']['animation']; s=a.get('source') or {}
                if not (s.get('iterations') or 1e9)<1e6: ids.append(a['id'])
    except websocket.WebSocketTimeoutException: pass
    t.ws.settimeout(8); return len(ids), t.call('Animation.setPaused',animations=ids,paused=True) if ids else '-'
def sec(f):
    try: f()
    except BaseException as e: print('WYJATEK',f.__name__,repr(e)[:200])
print(sh('getprop ro.build.type; getprop ro.build.version.release')); go('petla.html?k=spokoj','z',25); print(json.dumps(get('/json/version') if forward() is None else 0)[:300])
def rodzaje():
    for k in ('raf','interval','lancuch1s','async','css','gif','zmieszane'):
        go('petla.html?k='+k,'p',5); t=tab('k='+k); t.call('Performance.enable'); a=metrics(t); s=time.time(); b0=cp(); b=metrics(t); d=time.time()-s
        m={x:round(100*(b[x]-a[x])/d) for x in ('TaskDuration','ProcessTime')}; imp(t); an=anim(t); t.close(); time.sleep(1); p=cp()
        print(k,'przed',b0,m,'po impulsie i animacjach, rozlaczony',p,an)
def pauza():
    for what in ('ta','przeladuj','inna','wstecz'):
        go('zycie.html','v'+what,5); t=tab('zycie'); t.call('Emulation.setVirtualTimePolicy',policy='pause'); t.close(); time.sleep(.5)
        t=tab('zycie'); s1=J(t,'stan()'); time.sleep(1); print('PAUZA',what,'na stronie',s1,J(t,'stan()'))
        if what in('ta','wstecz'): J(t,"document.getElementById('ta').click()")
        if what=='inna': J(t,'inna.click()')
        if what=='przeladuj': J(t,'location.reload()')
        t.close(); time.sleep(5); q='zycie' if what=='przeladuj' else 'nast'
        t=tab(q); s1=J(t,'stan()'); time.sleep(1.5); print('  potem',s1,'->',J(t,'stan()'))
        if what=='wstecz': J(t,'history.back()'); t.close(); time.sleep(3); t=tab('zycie'); s1=J(t,'stan()'); time.sleep(1.5); print('  wstecz',s1,'->',J(t,'stan()'))
        t.close(); sh('am force-stop com.android.chrome'); time.sleep(1)
def zycie():
    go('zycie.html?film','w',9); t=tab('zycie'); print('przed',cp(),J(t,'stan()')); imp(t); print(anim(t)); t.close(); time.sleep(1); print('po',cp())
    t=tab('zycie'); s=J(t,'stan()')
    for b in 'bsza': J(t,b+'.click()')
    J(t,'t.focus()'); time.sleep(.5); t.close(); sh('input text ala'); time.sleep(1); t=tab('zycie'); J(t,'scrollTo(0,9999)'); time.sleep(1.5); print('po impulsie',s,'->',J(t,'stan()'))
    J(t,'r.click()'); time.sleep(.5); print('spa',J(t,'stan()')); J(t,"document.getElementById('ta').click()"); t.close(); time.sleep(4); t=tab('nast'); s=J(t,'stan()'); time.sleep(1); print('nastepna',s,'->',J(t,'stan()')); J(t,'history.back()'); t.close(); time.sleep(3); t=tab('zycie'); s=J(t,'stan()'); time.sleep(1); print('wstecz',s,'->',J(t,'stan()'),cp()); t.close()
def zegary():
    go('petla.html?k=interval','i',5); t=tab('k=interval'); print('interwal',cp()); f=t.call('Page.getFrameTree')['frameTree']['frame']['id']; w=t.call('Page.createIsolatedWorld',frameId=f,worldName='chlodnik')
    print(t.call('Runtime.evaluate',expression='for(let i=setTimeout(String),k=0;i>0&&k<2e5;i--,k++)clearInterval(i)',contextId=w['executionContextId'])); t.close(); time.sleep(1); print('po zdjeciu zegarow w osobnym swiecie',cp()); t=tab('k=interval'); J(t,"b.click()"); print(J(t,'klik')); t.close()
def tlo():
    go('petla.html?k=interval','i',4); go('petla.html?k=spokoj','z',4); t=tab('k=interval'); print('w tle',J(t,'document.visibilityState'),t.call('Page.setWebLifecycleState',state='frozen')); n=J(t,'n'); i=t.t['id']; t.close(); time.sleep(3); t=tab('k=interval'); print('zamrozona',n,J(t,'n')); t.close(); go('petla.html?k=interval','i',4)
    get('/json/activate/'+i); time.sleep(2); t=tab('k=interval'); n=J(t,'n'); time.sleep(1); print('po powrocie',J(t,'document.visibilityState'),n,J(t,'n')); t.close()
def konteksty():
    v=get('/json/version'); w=websocket.create_connection(v['webSocketDebuggerUrl'].replace('localhost','127.0.0.1'),timeout=8,suppress_origin=True); w.send('{"id":1,"method":"Target.getBrowserContexts"}'); print('konteksty',w.recv()[:200]); w.send('{"id":2,"method":"Target.getTargets"}'); print(w.recv()[:500]); w.close()
def wyladowane():
    sh('am force-stop com.android.chrome'); time.sleep(1); go('petla.html?k=spokoj','nowa',15); forward(); l=list_tabs(); print('kart',len(l))
    for x in l[:7]:
        s=time.time()
        try: t=Tab(x); t.ws.settimeout(1.2); r=t.ev('document.visibilityState'); t.close()
        except Exception as e: r=repr(e)[:50]
        print(x['url'][-22:],r,round(time.time()-s,2))
    print('procesow',sh('ps -A | grep -c sandboxed_process'))
def siec():
    print('gniazda',sh("grep -o '@.*_devtools_remote.*' /proc/net/unix | sort | uniq -c")); sh('svc wifi enable'); time.sleep(6)
    f=lambda: sorted({(l.split()[1],l.split()[7]) for l in sh('cat /proc/net/tcp6 /proc/net/tcp').splitlines() if len(l.split())>8 and l.split()[3]=='0A'}); a=f(); print('przed',a)
    sh('settings put global adb_wifi_enabled 1'); time.sleep(3); x=sh('uiautomator dump /sdcard/u.xml >/dev/null; cat /sdcard/u.xml'); import re
    for w in ('Always allow on this network','Allow'):
        m=re.search(r'text="%s"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]'%w,x,re.I)
        if m: g=[int(v) for v in m.groups()]; sh('input tap %d %d'%((g[0]+g[2])//2,(g[1]+g[3])//2)); time.sleep(1); print('stuk',w)
    time.sleep(3); print('wlaczone',sh('settings get global adb_wifi_enabled'),'prop',repr(sh('getprop service.adb.tls.port')),'nowe',[y for y in f() if y not in a]); sh('settings put global adb_wifi_enabled 0'); print('aktywnosc',sh('dumpsys power | grep -i lastUserActivityTime'))
for f in (rodzaje,zycie,zegary,tlo,konteksty,siec,pauza,wyladowane): print('=====',f.__name__); sec(f)
