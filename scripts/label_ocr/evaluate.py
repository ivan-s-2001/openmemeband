import pathlib,subprocess,json,sys,numpy as np,re,collections
keys=['basis','servingGrams','kcal','protein','fat','carbs','fiber','sugars','salt','saturatedFat']
core=keys[2:6]
def dist(a,b):
 prev=list(range(len(b)+1))
 for i,x in enumerate(a,1):
  cur=[i]
  for j,y in enumerate(b,1):cur.append(min(cur[-1]+1,prev[j]+1,prev[j-1]+(x!=y)))
  prev=cur
 return prev[-1]
def norm(s):return re.sub(r'\s+',' ',s.strip()).lower()
def evaluate(mode,parser):
 p=pathlib.Path('results')/mode
 paths=sorted(p.glob('*.txt'))
 if len(paths)!=249: print('not ready',mode,len(paths));return
 parsed=subprocess.run(['java','-cp',parser+':ktlint.jar','club.touchtech.openmemeband.ui.nutrition.LabelEvalKt'],input='\n'.join(str(x) for x in paths)+'\n',text=True,capture_output=True,check=True)
 pred={}
 for f,line in zip(paths,parsed.stdout.splitlines()):
  vals=line.split('\t');pred[f.stem]=dict(zip(keys,[vals[0]]+[float(v) if v else None for v in vals[1:]]))
 truth_tables=json.load(open('tables/groundtruth.json'));truth_real=json.load(open('real/groundtruth.json'))
 d={}
 for kind,truth in [('tables',truth_tables),('real',truth_real)]:
  for subset in (['clean','degraded','all'] if kind=='tables' else ['all']):
   stats=collections.Counter()
   for id,t in truth.items():
    if t.get('unreadable') or (subset!='all' and t['clean']!=(subset=='clean')):continue
    a=pred[kind+'-'+id]
    stats['basis_ok']+=a['basis']==t['basis'];stats['samples']+=1
    for k in keys[1:]:
     if k not in t:continue
     prefix='core' if k in core else 'other'
     stats[prefix+'_n']+=1
     if a[k] is None:stats[prefix+'_unknown']+=1
     elif abs(a[k]-t[k])<.001:stats[prefix+'_correct']+=1
     else:stats[prefix+'_wrong']+=1
   d[kind+'_'+subset]=dict(stats)
 error=length=0
 for id in pathlib.Path('test').glob('*.gt.txt'):
  text=norm(id.read_text());out=norm((p/('test-'+id.name.split('.')[0]+'.txt')).read_text());error+=dist(text,out);length+=len(text)
 d['line_CER']=round(error/length*100,2)
 d['timings']=json.load(open(p/'timings.json'))
 d['median_s']=round(float(np.median([i[1] for i in d['timings']])),3);del d['timings']
 print(mode,json.dumps(d),flush=True)
 (p/('parsed-'+parser+'.json')).write_text(json.dumps(pred,indent=2,ensure_ascii=False))
for mode in ('baseline','preprocess','tuned_raw','tuned_preprocess'):
 evaluate(mode,sys.argv[1] if len(sys.argv)>1 else 'eval.jar')
