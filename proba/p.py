import subprocess, threading, socket, time, szybko as s
subprocess.run(['adb','install','-r','-g',s.HOG],capture_output=True); H='pl.test.hog'
got=[0,0]
def serve():
    k=socket.socket(); k.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1); k.bind(('0.0.0.0',9009)); k.listen(9)
    while True:
        c,_=k.accept(); got[1]+=1
        def f(c):
            try:
                while True:
                    d=c.recv(65536)
                    if not d: break
                    got[0]+=len(d)
            except OSError: pass
        threading.Thread(target=f,args=(c,),daemon=True).start()
threading.Thread(target=serve,daemon=True).start()
subprocess.run(['adb','reverse','tcp:9009','tcp:9009'])
def cpu(sec=8): return s.cpu(sec,H,'system_server','audioserver')
def track():
    u=s.sh(f"cmd package list packages -U {H}").split('uid:')[-1].split()[0]
    return [l.split() for l in s.sh('dumpsys media.audio_flinger').splitlines() if f'/{u} ' in l or f'/ {u} ' in l][:2]
def kolej(on,off,sek):
    return f'''e=$(($(date +%s)+{sek})); n=0; while [ $(date +%s) -lt $e ]; do cmd activity freeze {H} >/dev/null 2>&1; sleep {on}; cmd activity unfreeze {H} >/dev/null 2>&1; sleep {off}; n=$((n+1)); done; echo cykli $n; pidof {H}'''
for tryb in ('dzwiek','wysyla'):
    print('=====',tryb); s.sh(f'am force-stop {H}; am start -W -n {H}/.Tlo --es tryb {tryb} --ei ile 95 --es host 127.0.0.1 --ei port 9009'); time.sleep(4); s.sh('input keyevent HOME'); time.sleep(5)
    print('adj',s.sh(f'cat /proc/$(pidof {H})/oom_score_adj'),'bez niczego',cpu()); print(track())
    for on,off in ((0.1,0.05),(0.2,0.1),(0.3,0.2),(0.4,0.1),(0.8,0.2)):
        r=[]; b=list(got); th=threading.Thread(target=lambda:r.append(s.sh(kolej(on,off,14),40))); th.start(); time.sleep(3); c=cpu(8); th.join(); print(on,off,'procesor',c,r,'odebrane',got[0]-b[0],'nowe polaczenia',got[1]-b[1]); print(track()); time.sleep(2)
        if not s.sh(f'pidof {H}'): print('APKA ZABITA'); break
    print('po',cpu(5)); g=got[0]; time.sleep(4); print('odbiera dalej',got[0]-g,'polaczen',got[1])

print('===== długo'); s.sh(f'am force-stop {H}; am start -W -n {H}/.Tlo --es tryb dzwiek --ei ile 95; sleep 4; input keyevent 223; sleep 4'); print(track(),s.sh(f'pidof {H}'))
print(s.sh(kolej(0.2,0.1,150),200)); print(track(), cpu(4))
