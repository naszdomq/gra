import szybko as s
s.start(hog=True)
print(s.t('state', id='karty')); print(s.t('state', id='kompilacja')); print(s.t('tips'))
print(s.t('modul', polecenie='chwilowe|animator_duration_scale|0|1')); print(s.sh('settings get global animator_duration_scale; cat /data/local/tmp/chlodnik_cofnij'))
print(s.t('modul', polecenie='chwilowe|animator_duration_scale|1|koniec')); print(s.sh('settings get global animator_duration_scale; ls /data/local/tmp'))
s.t('modul', polecenie='chwilowe|animator_duration_scale|0|1'); s.sh('pkill -9 -f chlodnik_modul'); 
import time; time.sleep(25); s.check('strażnik cofa po śmierci modułu', s.sh('settings get global animator_duration_scale')=='1', s.sh('settings get global animator_duration_scale'))
s.module(); print(s.t('przebieg')); print(s.t('wpis', app='com.android.chrome', cpu='com.android.chrome=150', temp=36.5))
r=s.t('raport'); print(r[:3000]); s.check('raport ma sekcje', '== DANE ==' in r); s.shot('dom'); s.end()
