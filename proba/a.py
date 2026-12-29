import sys; sys.path.insert(0,'proba')
from cdp import *
U='http://127.0.0.1:8000/'
def open_(p,w=12): sh("am start -W -a android.intent.action.VIEW -d '%s' com.android.chrome"%(U+p)); time.sleep(w)
def tab(part):
    l=list_tabs()
    if isinstance(l,str): print(l); return None
    for t in l:
        if part in t['url'] and t['type']=='page': return Tab(t)
forward(); print('wersja',get('/json/version')); print('lista',json.dumps(list_tabs())[:900])
t=tab('css'); print('reduced motion?',t and t.ev("matchMedia('(prefers-reduced-motion: reduce)').matches")); t and t.close()
print('czy flagi zostają bez debug_app:'); sh('settings delete global debug_app; am force-stop com.android.chrome'); time.sleep(3); open_('css.html',20)
forward(); t=tab('css'); print('reduced motion bez debug_app?',t and t.ev("matchMedia('(prefers-reduced-motion: reduce)').matches")); t and t.close()
sh('am force-stop com.android.chrome'); time.sleep(2); open_('css.html',15); t=tab('css'); print('trzeci start?',t and t.ev("matchMedia('(prefers-reduced-motion: reduce)').matches")); t and t.close()
print('gdy znika plik:'); sh('rm /data/local/tmp/chrome-command-line; am force-stop com.android.chrome'); time.sleep(2); open_('css.html',20)
subprocess.run('adb exec-out screencap -p > proba/out/2.png',shell=True); t=tab('css'); print('bez pliku reduced?',t and t.ev("matchMedia('(prefers-reduced-motion: reduce)').matches")); t and t.close()
