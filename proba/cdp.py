import json,subprocess,sys,time,urllib.request,re
import websocket
PORT=9222; C='com.android.chrome'; F='/data/local/tmp/chrome-command-line'; U='http://127.0.0.1:8000/'
def sh(c,t=60):
    try: r=subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=t,errors='replace'); return (r.stdout+r.stderr).strip()
    except subprocess.TimeoutExpired: return 'TIMEOUT'
def forward(name='chrome_devtools_remote'): subprocess.run(['adb','forward','tcp:%d'%PORT,'localabstract:'+name],capture_output=True)
def get(p):
    try: return json.loads(urllib.request.urlopen('http://127.0.0.1:%d%s'%(PORT,p),timeout=8).read())
    except Exception as e: return 'BLAD '+repr(e)[:160]
class Tab:
    def __init__(s,t):
        s.t=t; s.id=0; s.ws=websocket.create_connection(t['webSocketDebuggerUrl'].replace('localhost','127.0.0.1'),timeout=15,suppress_origin=True)
    def call(s,m,**p):
        s.id+=1; i=s.id; s.ws.send(json.dumps({'id':i,'method':m,'params':p}))
        while True:
            r=json.loads(s.ws.recv())
            if r.get('id')==i: return r.get('result',r.get('error'))
    def ev(s,x,wait=False):
        r=s.call('Runtime.evaluate',expression=x,returnByValue=True,awaitPromise=wait); return r.get('result',{}).get('value',r) if isinstance(r,dict) else r
    def close(s): s.ws.close()
def list_tabs(): return get('/json/list')
def tab(part,tries=12):
    l=None
    for i in range(tries):
        forward(); l=list_tabs()
        if not isinstance(l,str):
            for t in l:
                if part in t['url'] and t['type']=='page': return Tab(t)
        time.sleep(2)
    print('brak karty',part,str(l)[:300],flush=True); return None
def ev(part,x,wait=False):
    t=tab(part)
    if not t: return None
    try: return t.ev(x,wait)
    except Exception as e: return 'BLAD '+repr(e)[:120]
    finally: t.close()
def flags(f): sh("echo '%s' > %s; chmod 644 %s; am force-stop %s"%(f,F,F,C)); time.sleep(1.5)
def open_(p,w=8,app='x'): sh("am start -W -a android.intent.action.VIEW -d '%s' --es com.android.browser.application_id %s %s"%(p if '://' in p else U+p,app,C)); time.sleep(w)
def shot(n): subprocess.run('adb exec-out screencap -p > proba/out/%s.png'%n,shell=True)
def scale(v): sh('settings put global animator_duration_scale %s'%v)
def cpu(sec=5):
    """(Chrome razem, surfaceflinger, szczegóły) w % rdzenia"""
    q="for p in $(pgrep -f com.android.chrome) $(pidof surfaceflinger); do echo $p' '$(cut -d')' -f2- /proc/$p/stat | awk '{print $12+$13}'); done"
    f=lambda: {l.split()[0]:int(l.split()[1]) for l in sh(q).splitlines() if len(l.split())==2 and l.split()[1].isdigit()}
    a=f(); t=time.time(); time.sleep(sec); b=f(); d=time.time()-t; n={}
    for l in sh('ps -A -o PID,NAME').splitlines()[1:]:
        x=l.split(); n[x[0]]=x[-1].replace('com.android.chrome','ch')
    r={}
    for k,v in b.items():
        if v-a.get(k,v)>0: m=n.get(k,k)[:26]; r[m]=r.get(m,0)+(v-a.get(k,v))/d
    sf=r.pop('surfaceflinger',0); return round(sum(r.values())),round(sf),{k:round(v) for k,v in r.items() if v>=1}
