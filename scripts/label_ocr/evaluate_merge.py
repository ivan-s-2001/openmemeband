import pathlib,subprocess,json,collections,numpy as np
keys=['basis','servingGrams','kcal','protein','fat','carbs','fiber','sugars','salt','saturatedFat'];core=keys[2:6]
paths=sorted(pathlib.Path('results/native_contrast').glob('*.txt'))
for modes in [('tuned_raw','native_contrast'),('tuned_raw','native_contrast','native_adaptive')]:
 lines=['\t'.join(str(pathlib.Path('results')/m/p.name) for m in modes) for p in paths]
 result=subprocess.run(['java','-cp','mergeeval.jar:ktlint.jar','club.touchtech.openmemeband.ui.nutrition.MergeEvalKt'],input='\n'.join(lines)+'\n',text=True,capture_output=True,check=True)
 pred={}
 for f,line in zip(paths,result.stdout.splitlines()):
  vals=line.split('\t');pred[f.stem]=dict(zip(keys,[vals[0]]+[float(v) if v else None for v in vals[1:]]))
 d={}
 for kind,truth in [('tables',json.load(open('tables/groundtruth.json'))),('real',json.load(open('real/groundtruth.json')))]:
  for subset in (['clean','degraded','all'] if kind=='tables' else ['all']):
   stats=collections.Counter()
   for id,t in truth.items():
    if t.get('unreadable') or (subset!='all' and t['clean']!=(subset=='clean')):continue
    a=pred[kind+'-'+id]
    if t.get('per100ml'):
     stats['volume_abstained']=sum(a[k] is None for k in core);continue
    stats['basis_ok']+=a['basis']==t['basis'];stats['samples']+=1
    for k in keys[1:]:
     if k not in t:continue
     prefix='core' if k in core else 'other'
     stats[prefix+'_n']+=1
     if a[k] is None:stats[prefix+'_unknown']+=1
     elif abs(a[k]-t[k])<.001:stats[prefix+'_correct']+=1
     else:stats[prefix+'_wrong']+=1
   d[kind+'_'+subset]=dict(stats)
 print(modes,json.dumps(d),flush=True)
 pathlib.Path('results/merged-'+str(len(modes))+'.json').write_text(json.dumps(pred,indent=2,ensure_ascii=False))
