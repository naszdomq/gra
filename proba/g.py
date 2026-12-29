import sys; sys.path.insert(0,'proba')
from cdp import *
import socket,threading
print('=== limit pobierania')
def serve():
    s=socket.socket(); s.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1); s.bind(('0.0.0.0',9555)); s.listen(5)
    while True:
        c,_=s.accept()
        def f(c):
            b=b'x'*65536
            try:
                while True: c.sendall(b)
            except OSError: pass
        threading.Thread(target=f,args=(c,),daemon=True).start()
threading.Thread(target=serve,daemon=True).start()
def speed(sec=6): 
    r=sh('T=$(date +%%s%%N); timeout %d nc 10.0.2.2 9555 | wc -c'%sec,30); return r.split()[-1]+' B, '+str(round(int(r.split()[-1])/sec/125000,1))+' Mbit/s' if r and r.split()[-1].isdigit() else r
print('bez limitu',speed()); print(sh('settings put global ingress_rate_limit_bytes_per_second 250000; sleep 3; tc filter show dev wlan0 ingress 2>&1 | head -4')); print('limit 2 Mbit',speed(8)); sh('settings put global ingress_rate_limit_bytes_per_second -1'); time.sleep(3); print('po zdjęciu',speed())
print('=== oszczędzanie baterii'); sh('dumpsys battery unplug; dumpsys battery set level 70'); time.sleep(4); print(sh('cmd power set-mode 1; sleep 2; settings get global low_power; dumpsys power | grep -iE "mSettingBatterySaverEnabled=|Battery Saver is currently"')); print(sh('cmd power set-mode 0; sleep 1; settings get global low_power; dumpsys battery reset'))
print('=== łagodne zatrzymanie'); sh('am start -a android.settings.SETTINGS; sleep 3; input keyevent HOME; sleep 2'); print('pid',sh('pidof com.android.settings')); print(sh('am stop-app com.android.settings; sleep 2; pidof com.android.settings; dumpsys package com.android.settings | grep -oE "stopped=[a-z]+" | head -2; dumpsys activity recents | grep -c "com.android.settings"'))
print('=== stan kompilacji'); print(sh('dumpsys package dexopt | grep -A12 -E "\\[com.android.chrome\\]|\\[com.google.android.youtube\\]|\\[pl.test.hog\\]" | head -60')); print(sh('cmd package compile -m speed-profile -f pl.test.hog; dumpsys package dexopt | grep -A8 "\\[pl.test.hog\\]"; cmd package compile -m speed -f pl.test.hog;  dumpsys package dexopt | grep -A8 "\\[pl.test.hog\\]"'))
print('=== trim apki z usługą'); print(sh('for l in RUNNING_MODERATE RUNNING_LOW RUNNING_CRITICAL; do am send-trim-memory com.google.android.gms.persistent $l 2>&1 | head -3; echo $l kod $?; done'))
print('=== gorączka 3'); print(sh('cmd thermalservice override-status 3; dumpsys thermalservice | head -3; cmd thermalservice reset; dumpsys thermalservice | head -3'))
print('=== czujniki cieplne'); print(sh('dumpsys thermalservice | grep -E "Temperature\\{" | head -30'))
