import json,subprocess,sys,time,urllib.request
import websocket
PORT=9222
def sh(c,t=60):
    try: return subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=t).stdout.strip()
    except subprocess.TimeoutExpired: return 'TIMEOUT'
def forward(name='chrome_devtools_remote'):
    subprocess.run(['adb','forward','tcp:%d'%PORT,'localabstract:'+name],capture_output=True)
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
    def ev(s,x):
        r=s.call('Runtime.evaluate',expression=x,returnByValue=True); return r.get('result',{}).get('value',r) if isinstance(r,dict) else r
    def close(s): s.ws.close()
def metrics(tab): return {m['name']:m['value'] for m in tab.call('Performance.getMetrics')['metrics']}
def cpu(sec=6):
    """procent rdzenia procesow Chrome wg /proc"""
    q="for p in $(pgrep -f com.android.chrome); do echo $(cat /proc/$p/cmdline | tr '\\0' ' ' | cut -c1-60)'|'$(cut -d')' -f2- /proc/$p/stat | awk '{print $12+$13}'); done"
    a=dict(l.rsplit('|',1) for l in sh(q).splitlines() if '|' in l); t=time.time(); time.sleep(sec); b=dict(l.rsplit('|',1) for l in sh(q).splitlines() if '|' in l); d=time.time()-t
    r={k.strip().replace('com.android.chrome',''):round((int(b[k] or 0)-int(a.get(k) or 0))/d) for k in b if b[k].strip().isdigit()}
    return {k or 'glowny':v for k,v in r.items() if v>0}
def list_tabs(): return get('/json/list')
