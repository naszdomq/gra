import szybko as s, subprocess, time, re, threading, socket
O='proba/out/'; H='pl.test.hog'
def w(n,t):
    with open(O+n,'a') as f: f.write(str(t)+'\n')
def sink():
    q=socket.socket(); q.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR,1); q.bind(('0.0.0.0',9009)); q.listen(5)
    while True:
        c,_=q.accept()
        def go(c=c):
            while c.recv(65536): pass
        threading.Thread(target=go,daemon=True).start()
threading.Thread(target=sink,daemon=True).start()
def step(f,*a):
    try: return f(*a)
    except Exception as e: print('BLAD KROKU',f.__name__,a,repr(e),flush=True)
print(subprocess.run(['adb','install','-r','-g',s.HOG],capture_output=True,text=True).stdout)
s.sh(f'appops set {H} SCHEDULE_EXACT_ALARM allow; settings put global development_settings_enabled 1; svc power stayon true; input keyevent WAKEUP; wm dismiss-keyguard')
print(s.sh('getprop ro.build.type; getprop ro.build.version.sdk_full; pm list features | grep -iE "cant_save|picture"; id; cat /proc/meminfo | grep -E "MemTotal|Swap"; dumpsys activity settings | grep -iE "freez|compact" | head -40'))

def pids(): 
    out=[]
    for l in s.sh(f"ps -A -o PID,NAME | grep {H}").splitlines():
        m=re.match(r'\s*(\d+)\s+(\S+)',l)
        if m: out.append((m.group(1),m.group(2)))
    return out
def stan(tag=''):
    p=pids(); r=[]
    for a,n in p: r.append(f"{n}:{a} adj {s.sh(f'cat /proc/{a}/oom_score_adj')}")
    c=s.cpu(3,H)
    return f"{tag} {r} cpu {c}"
def start(tryb,**k):
    s.sh(f'am force-stop {H}; sleep 1')
    a=f'am start -W -n {H}/.Tlo --es tryb {tryb}'
    for n,v in k.items(): a+=f' --ez {n} {str(v).lower()}' if isinstance(v,bool) else f' --ei {n} {v}' if isinstance(v,int) else f' --es {n} {v}'
    r=s.sh(a); time.sleep(4); return r
def home(): s.sh('input keyevent HOME')
FAKTY=[('procesy',f'dumpsys activity processes {H}'),('uslugi',f'dumpsys activity services {H}'),('recents',f'dumpsys activity recents'),
 ('dzwiek',"dumpsys audio | sed -n '/[pP]layers/,/ducked/p'"),('blokady',"dumpsys power | grep \"'Audio\""),('sesje',"dumpsys media_session | grep -oE 'package=[A-Za-z0-9_.]+|PlaybackState .state=[A-Z_]*[(]?[0-9]+'"),
 ('zadania',f'dumpsys jobscheduler {H} | head -150'),('lru','dumpsys activity lru | head -80'),('oom','dumpsys activity oom | head -60')]
def tryb(t,**k):
    print('=====',t,start(t,**k).replace('\n',' ')[:200])
    print(stan('na ekranie'))
    if t!='okienko': home()
    time.sleep(8); print(stan('po 8 s w tle'))
    for n,c in FAKTY: w(f'fakty_{t}.txt',f'##### {n}: {c}\n'+s.sh(c))
    if t in('zwykla','okienko'): w(f'fakty_{t}.txt','##### activities\n'+s.sh('dumpsys activity activities'))
    if t=='wysyla':
        for c in ['dumpsys connectivity trafficcontroller','dumpsys netstats','dumpsys netstats --uid','cmd netstats help','cmd connectivity help','dumpsys netstats detail','dumpsys netd','cat /proc/net/xt_qtaguid/stats','dumpsys connectivity --short']:
            t0=time.time(); x=s.sh(c); w('siec.txt',f'##### {c} ({time.time()-t0:.2f} s, {len(x)} znaków)\n'+x[:60000])
    s.sh(f'am kill {H}'); time.sleep(3); print(stan('po am kill'))
    s.sh(f'am stop-app {H}'); time.sleep(1); print('1 s po stop-app',pids()); time.sleep(4); print(stan('5 s po stop-app'))
    print('stopped:',s.sh(f"dumpsys package {H} | grep -oE 'stopped=[a-z]+' | sort | uniq -c").replace('\n',' '))
U=s.sh(f"dumpsys package {H} | grep -m1 -oE '(appId|userId)=[0-9]+'").split('=')[-1]; print('uid',U)
for t,k in [('zwykla',{}),('zadanie',{}),('lepka',{}),('dane',{}),('dzwiek',{}),('gra',{}),('wyciszona',{}),('okienko',{}),('wysyla',{'host':'10.0.2.2','port':9009})]: step(lambda: tryb(t,**k))
# --- co zostaje po stop-app ---
def zostaje():
    s.sh('logcat -c'); print('===== co zostaje', start('budzik',znak=True,pozniej=True)[:80]); home(); time.sleep(3)
    q=lambda: (s.sh(f"dumpsys notification --noredact | grep -cE 'NotificationRecord.*{H}'"), s.sh(f"dumpsys alarm | grep -cE 'tag=.*{H}|{H}/.Tlo'"), s.sh(f"dumpsys jobscheduler | grep -cE 'JOB #.*{H}'"), s.sh(f"dumpsys activity recents | grep -c '{H}'"))
    print('przed: znaki, budziki, zadania, ostatnie', q()); s.sh(f'am stop-app {H}'); time.sleep(1); print('po stop-app', q(), pids())
    time.sleep(50); print(s.sh('logcat -d -v time -s HOGTLO')); print('po 50 s',q(),pids())
    print(s.sh(f'am stop-app {H}; sleep 2; am broadcast -a pl.test.hog.PUSH -n {H}/.Tlo\\$Odbior; sleep 2; logcat -d -v time -s HOGTLO | tail -2'))
    print('start-info\n'+s.sh(f'dumpsys activity start-info {H} | head -90')); print('exit-info\n'+s.sh(f'dumpsys activity exit-info {H} | head -60'))
    print('force-stop:',s.sh(f'am force-stop {H}; sleep 2; am broadcast -a pl.test.hog.PUSH -n {H}/.Tlo\\$Odbior; sleep 2; logcat -d -v time -s HOGTLO | tail -2'), q(), s.sh(f"dumpsys package {H} | grep -oE 'stopped=[a-z]+' | sort | uniq -c"))
step(zostaje)
def ostatnie(jak):
    start('zwykla'); s.sh('logcat -c'); home(); time.sleep(4); a=s.sh(f"dumpsys activity recents | grep -E 'Recent #|{H}|lastActiveTime|inactive|hasTask|intent=' | head -40"); w('ostatnie.txt',f'### przed {jak}\n'+a)
    print('=====',jak,s.sh(f'am {jak} {H}')); time.sleep(3); w('ostatnie.txt',f'### po {jak}\n'+s.sh(f"dumpsys activity recents | grep -E 'Recent #|{H}|lastActiveTime|inactive|hasTask|intent=' | head -40"))
    s.sh('input keyevent APP_SWITCH'); time.sleep(3); s.shot('ostatnie_'+jak); s.sh('input tap 540 1100'); time.sleep(4); s.shot('powrot_'+jak); print(s.sh('logcat -d -v time -s HOGTLO'), stan('po powrocie')); home(); time.sleep(1)
for j in ['kill','stop-app','force-stop']: step(ostatnie,j)
# --- koszty ---
SS=s.sh('pidof system_server').split()[0]
def ticks(extra=''):
    d={}
    for l in s.sh("for p in $(pidof system_server lmkd kswapd0 zygote64 kcompactd0) $(pidof %s); do echo \"$(cat /proc/$p/comm) $(cut -d')' -f2- /proc/$p/stat | awk '{print $12+$13}')\"; done"%H).splitlines():
        k,_,v=l.rpartition(' ')
        if v.isdigit(): d[k]=d.get(k,0)+int(v)
    return d
def watki():
    d={}
    for l in s.sh(f"for t in /proc/{SS}/task/*; do echo \"$(cat $t/comm)|$(cut -d')' -f2- $t/stat | awk '{{print $12+$13}}')\"; done").splitlines():
        k,_,v=l.rpartition('|')
        if v.isdigit(): d[k]=d.get(k,0)+int(v)
    return d
def rozn(a,b): return {k:b.get(k,0)-a.get(k,0) for k in b if b.get(k,0)!=a.get(k,0)}
def dodaj(x,y):
    for k,v in y.items(): x[k]=x.get(k,0)+v
def koszt(nazwa,przygotuj,op,n=12,po=2.5):
    A={}; B={}; W=watki()
    for i in range(n):
        s.sh(przygotuj); time.sleep(3)
        a=ticks(); time.sleep(po); b=ticks(); dodaj(B,rozn(a,b))
        a=ticks(); s.sh(op); time.sleep(po); b=ticks(); dodaj(A,rozn(a,b))
    top=sorted(rozn(W,watki()).items(),key=lambda x:-x[1])[:8]
    r={k:round((A.get(k,0)-B.get(k,0))*10/n,1) for k in set(A)|set(B)}
    print(f'KOSZT {nazwa}: ms procesora na jedną czynność {r} | surowe czynność {A} spokój {B} | wątki system_server razem {top}',flush=True)
PUSH=f'am broadcast -a pl.test.hog.PUSH -n {H}/.Tlo\\$Odbior --ei ile 4'
for mb in (20,250):
    def f():
        print('=====',mb,'MB'); s.sh(f'am force-stop {H}; am start -W -n {H}/.Tlo --es tryb zwykla --ei ile 4 --ei mb {mb}; sleep 5; input keyevent HOME; sleep 75'); print(stan('w pamięci'), s.sh(f'grep -E "VmRSS|RssAnon|VmSwap" /proc/$(pidof {H})/status').replace('\n',' '))
        P=pids()[0][0]; print(s.sh(f'cat /proc/{P}/cgroup; ls -la /sys/fs/cgroup | head -5; for f in $(find /sys/fs/cgroup -name cgroup.freeze -path "*pid_{P}*" 2>/dev/null); do echo $f $(cat $f) ; cat $(dirname $f)/cgroup.events; done'))
        koszt(f'zamrozenie {mb} MB',f'am unfreeze {H}',f'am freeze {H}')
        print(stan('po zamrożeniu'), s.sh(f'grep -E "VmRSS|RssAnon|VmSwap" /proc/$(pidof {H})/status').replace('\n',' '))
        koszt(f'odmrozenie {mb} MB',f'am freeze {H}',f'am unfreeze {H}')
        koszt(f'am kill {mb} MB',PUSH+f' --ei mb {mb}',f'am kill {H}')
        koszt(f'am stop-app {mb} MB',PUSH+f' --ei mb {mb}',f'am stop-app {H}')
        koszt(f'start od nowa {mb} MB',f'am kill {H}',PUSH+f' --ei mb {mb}',po=4)
    step(f)
print(s.sh("dumpsys activity | sed -n '/CachedAppOptimizer settings/,/^  [A-Z].*:$/p' | head -120"))
# --- ile kosztuje pytanie ---
s.sh(f'am start -W -n {H}/.Tlo --es tryb zwykla --ei ile 4; sleep 2; input keyevent HOME')
for c in [f'dumpsys activity processes {H}',f'dumpsys activity services {H}','dumpsys activity recents','dumpsys activity activities','dumpsys activity lru','dumpsys activity oom','dumpsys audio','dumpsys power','dumpsys media_session','dumpsys jobscheduler '+H,'dumpsys connectivity trafficcontroller','dumpsys netstats','dumpsys activity start-info '+H,'dumpsys window displays','cat /proc/stat',"for p in /proc/[0-9]*; do cat $p/stat; done"]:
    a=ticks(); t0=time.time(); n=0
    for i in range(6): n=len(s.sh(c+' 2>&1 | cat'))
    b=ticks(); print(f"PYTANIE {c[:60]}: {(time.time()-t0)/6*1000:.0f} ms, system_server {(b['system_server']-a['system_server'])*10/6:.0f} ms, {n} znaków",flush=True)
