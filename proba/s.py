import socket,subprocess,threading,time,re,json
ev=[]
def handle(c):
    try:
        f=c.makefile('rb')
        for l in f:
            ev.append((time.time(),l.decode().split())); c.sendall(b'k')
    except Exception: pass
def serve(p):
    s=socket.socket(); s.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1); s.bind(('0.0.0.0',p)); s.listen(50)
    while 1: threading.Thread(target=handle,args=(s.accept()[0],),daemon=True).start()
for p in (9000,9001): threading.Thread(target=serve,args=(p,),daemon=True).start()
def sh(c):
    r=subprocess.run(['adb','shell',c],capture_output=True,text=True,timeout=90); return (r.stdout+r.stderr).strip()
P=['pl.test.hog','pl.test.hog.gra']
import glob
print(glob.glob('hog/build/outputs/apk/*/*.apk'))
for a in glob.glob('hog/build/outputs/apk/*/*.apk'): print(subprocess.run(['adb','install','-r','-g',a],capture_output=True,text=True).stdout)
print(sh('id; getprop ro.build.type; getprop ro.build.version.release'))
sh('input keyevent 82')
for p in P: print(sh(f'am start -n {p}/pl.test.hog.Hog --ez net true')); time.sleep(3)
sh('input keyevent 3'); time.sleep(2)
def cpu():
    o={}
    for p in P:
        s=sh(f'cat /proc/$(pidof {p})/stat').split(') ')[-1].split()
        o[p]=int(s[11])+int(s[12]) if len(s)>12 else None
    return o
def nd():
    for l in sh('cat /proc/net/dev').splitlines():
        if re.match(r'\s*(wlan0|eth0|radio0)',l) : print('   ',re.sub(r'\s+',' ',l)[:120])
def tail(ts,a,b,T):
    tot=0; end=a
    for t in sorted(ts):
        s=max(t,end); e=min(t+T,b)
        if e>s: tot+=e-s
        end=max(end,e)
    return 100*tot/(b-a)
def phase(name,sec,fn=None):
    sh('logcat -c'); c0=cpu(); a=time.time(); print('\n==',name); nd()
    if fn: fn(a+sec)
    else: time.sleep(sec)
    b=time.time(); c1=cpu(); nd(); E=[e for e in ev if a<=e[0]<b]; k={}
    for t,l in E: k[' '.join(l[:2])]=k.get(' '.join(l[:2]),0)+1
    ts=[e[0] for e in E]
    print(f'{b-a:.0f}s dotarlo {len(ts)}',json.dumps(k)); w=[t for i,t in enumerate(sorted(ts)) if i==0 or t-sorted(ts)[i-1]>2]
    print('pobudki(przerwa>2s)/min',round(len(w)/(b-a)*60,2),'radio wlaczone % przy ogonie 0.2/2/5/10s:',[round(tail(ts,a,b,T),1) for T in (.2,2,5,10)])
    print('cpu ms',{p:(c1[p]-c0[p])*10 if c1[p] and c0[p] else (c0[p],c1[p]) for p in P})
    L=sh('logcat -d -s HOGNET'); 
    for x in ('fail krotkie','fail zadanie','stale POLACZONE','stale ZERWANE','zablokowana=true','zablokowana=false'): print('  ',x,L.count(x))
    print('  czasy',[round(t-a,1) for t in ts][:80])
    return a

sh('dumpsys battery unplug; input keyevent 223'); time.sleep(5)
for p in P: sh(f'am set-standby-bucket {p} active')
def job(): print('  zadanie:',sh("dumpsys jobscheduler pl.test.hog | grep -iE 'JOB #u0a[0-9]*/77|Unsatisfied|Required constraints|Standby bucket|Ready:' | head -12"))
phase('A bez niczego',100)
def rule(v): return '; '.join(f'cmd connectivity set-package-networking-enabled {v} {p}' for p in P)
def loop(cl,op,n):
    def f(end):
        for i in range(n):
            sh(rule('false')); time.sleep(cl-3)
            if i==0: job()
            time.sleep(3); x=time.time(); sh(rule('true')); time.sleep(op)
            z=[(round(t-x,1),' '.join(l)) for t,l in ev if t>=x]
            print('  po otwarciu:',z)
    return f
sh(rule('true')+'; cmd connectivity set-chain3-enabled true')
phase('D 120/15',405,loop(120,15,3))
phase('E 300/15',630,loop(300,15,2))
sh(rule('true')+'; cmd connectivity set-chain3-enabled false'); print(sh('cmd connectivity get-chain3-enabled'))
phase('F po cofnieciu',150); job()
sh('dumpsys battery reset')
