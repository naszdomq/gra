import subprocess, threading, time, re, szybko as s
subprocess.run(['adb','install','-r','-g',s.HOG],capture_output=True); H='pl.test.hog'
def last():
    l=[x for x in s.sh('logcat -d -s DZWIEK:I | tail -3').splitlines() if 'DZWIEK' in x]; return list(map(int,l[-1].split('DZWIEK')[1].split(':')[1].split()))
def cykl(on,off,sek): return f'e=$(($(date +%s)+{sek})); n=0; while [ $(date +%s) -lt $e ]; do cmd activity freeze {H} >/dev/null 2>&1; sleep {on}; cmd activity unfreeze {H} >/dev/null 2>&1; sleep {off}; n=$((n+1)); done; echo $n; pidof {H}'
s.sh(f'am force-stop {H}; am start -W -n {H}/.Tlo --es tryb dzwiek --ei ile 95'); time.sleep(6); s.sh('input keyevent HOME'); time.sleep(4)
def mierz(n,on=None,off=None,sek=20):
    a=last(); r=[]
    th=threading.Thread(target=lambda:r.append(s.sh(cykl(on,off,sek),sek+40) if on else time.sleep(sek))); th.start(); time.sleep(3); c=s.cpu(sek-8,H,'system_server'); th.join(); time.sleep(.6); b=last()
    print(n,'procesor',c,'zagrane %.1f%%'%(100*(b[1]-a[1])/44.1/(b[0]-a[0])),'dziury',b[2]-a[2],r,flush=True)
mierz('bez'); mierz('0.1/0.05',.1,.05); mierz('0.2/0.1',.2,.1); mierz('0.4/0.1',.4,.1); mierz('0.4/0.2',.4,.2); mierz('0.8/0.2',.8,.2); mierz('znowu bez')
s.sh('input keyevent 223'); time.sleep(3); mierz('ekran zgaszony 2 min',.2,.1,120)
