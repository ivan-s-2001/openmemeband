import os,subprocess,json,time,re,sys
from pathlib import Path
pkg=sys.argv[1];assert pkg in ('app.falseheat.openmemeband.debug','app.falseheat.openmemeband.nutrition.debug')
serials=subprocess.check_output(['adb','devices'],text=True).splitlines()[1:]
active=[x.split()[0] for x in serials if x.endswith('\tdevice')]; assert len(active)==1 and active[0].startswith('emulator-')
adb=['adb','-s',active[0]]
def run(*a,timeout=60):return subprocess.check_output(adb+list(a),text=True,timeout=timeout)
gt=json.load(open('app/src/debug/assets/ocr_audit/groundtruth.json'))
run('shell','svc','wifi','disable');run('shell','svc','data','disable');run('shell','cmd','connectivity','airplane-mode','enable')
run('shell','am','start','-W','-n',pkg+'/club.touchtech.openmemeband.MainActivity')
results=[]
for id in gt:
 run('shell','run-as',pkg,'rm','-f','files/ocr-audit-result.json')
 response=run('shell','am','broadcast','-n',pkg+'/club.touchtech.openmemeband.audit.OcrAuditReceiver','--es','fixture',id,timeout=60)
 assert f'OK {id}' in response,response
 result=json.loads(run('shell','run-as',pkg,'cat','files/ocr-audit-result.json'));assert result['fixture']==id
 print('PASS',result,flush=True);results.append(result)
assert run('shell','pidof',pkg).strip()
metrics={}
for mode in ('baseline','candidate'):
 s={'correct':0,'wrong':0,'unknown':0}
 for r in results:
  expected=gt[r['fixture']]
  for k in ('kcal','protein','fat','carbs'):
   value=r[mode][k]
   if value is None:s['unknown']+=1
   elif abs(value-expected[k])<.001:s['correct']+=1
   else:s['wrong']+=1
 metrics[mode]=s
print('ACTUAL DEVICE METRICS',metrics,flush=True)
Path('audit-results/ocr-results.json').write_text(json.dumps({'metrics':metrics,'results':results},indent=2))
assert metrics['candidate']['correct']>=metrics['baseline']['correct'],metrics
assert metrics['candidate']['wrong']<=metrics['baseline']['wrong'],metrics
assert metrics['candidate']['correct']>0,metrics
