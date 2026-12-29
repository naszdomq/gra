import sys; sys.path.insert(0,'proba')
from cdp import *
U='http://127.0.0.1:8000/'
def open_(p,w=12): sh("am start -W -a android.intent.action.VIEW -d '%s' --es com.android.browser.application_id x%s com.android.chrome"%(U+p,p.split('.')[0])); time.sleep(w)
def tab(part):
    l=list_tabs()
    if isinstance(l,str): print(l); return None
    for t in l:
        if part in t['url'] and t['type']=='page': return Tab(t)
def shot(n): subprocess.run('adb exec-out screencap -p > proba/out/%s.png'%n,shell=True)
open_('spokoj.html',25); forward(); print(get('/json/version')); print('cpu spokoj',cpu())
open_('css.html'); print('cpu css',cpu()); open_('szyfr.html'); print('cpu szyfr',cpu()); shot('szyfr')
print('karty',[(t['type'],t['title'],t['url'],t.get('description','')[:80]) for t in list_tabs()])
def heat(part,sec=5):
    t=tab(part)
    if not t: return
    t.call('Performance.enable'); a=metrics(t); s=time.time(); time.sleep(sec); b=metrics(t); d=time.time()-s
    r={k:round(100*(b[k]-a[k])/d,1) for k in ('TaskDuration','ScriptDuration','LayoutDuration','RecalcStyleDuration')}; r['klatki']=b.get('Frames'); t.call('Performance.disable'); t.close(); return r
for p in ('szyfr','css','spokoj'): print('ciepło karty',p,heat(p))
t=tab('szyfr'); print('widoczna?',t.ev('document.visibilityState'))
print('--- skrypty wyłączone na widocznej stronie'); print(t.call('Emulation.setScriptExecutionDisabled',value=True)); time.sleep(2); print('cpu',cpu()); shot('bez_skryptow'); print(t.call('Emulation.setScriptExecutionDisabled',value=False)); time.sleep(2); print('cpu po włączeniu',cpu()); t.close()
open_('css.html'); t=tab('css'); print('--- css na wierzchu',cpu()); t.call('Animation.enable'); print(t.call('Animation.setPlaybackRate',playbackRate=0)); time.sleep(2); print('cpu z animacją 0',cpu()); shot('anim0'); t.call('Animation.disable'); time.sleep(1); print('cpu po odłączeniu',cpu()); 
print(t.call('Emulation.setEmulatedMedia',features=[{'name':'prefers-reduced-motion','value':'reduce'}])); time.sleep(2); print('cpu reduced (emulacja)',cpu()); t.close(); time.sleep(2); print('cpu po rozłączeniu',cpu())
print('--- animator_duration_scale=0'); sh('settings put global animator_duration_scale 0'); time.sleep(3); t=tab('css'); print('reduced?',t.ev("matchMedia('(prefers-reduced-motion: reduce)').matches"),cpu()); sh('settings put global animator_duration_scale 1'); time.sleep(3); print('po powrocie',t.ev("matchMedia('(prefers-reduced-motion: reduce)').matches")); t.close()
print('--- zamrożenie karty'); t=tab('szyfr'); print('w tle: widoczność',t.ev('document.visibilityState')); t.close(); open_('szyfr.html',8); print('ile kart',len(list_tabs())); print('cpu przed',cpu()); t=tab('szyfr'); print(t.call('Page.setWebLifecycleState',state='frozen')); time.sleep(2); print('cpu po zamrożeniu',cpu()); shot('zamrozona'); t.close(); time.sleep(2); print('cpu po rozłączeniu',cpu())
sh('input keyevent HOME'); time.sleep(4); print('cpu na pulpicie',cpu()); open_('spokoj.html'); print('cpu spokojna na wierzchu',cpu())
print('zamknięcie karty', get('/json/close/'+[t['id'] for t in list_tabs() if 'szyfr' in t['url']][0])); print([(t['title']) for t in list_tabs()])
