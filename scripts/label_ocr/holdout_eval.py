import os,subprocess,concurrent.futures,sys,time,json,pathlib,numpy as np,collections,csv,io
root=pathlib.Path(sys.argv[1] if len(sys.argv)>1 else 'holdout');out=pathlib.Path(str(root)+'-results');out.mkdir(exist_ok=True)
paths=sorted(root.glob('*.png'))
for v in ['base','raw','contrast','adaptive','filtered']:(out/v).mkdir(exist_ok=True)
for variant in ['contrast','adaptive']:
 lines='\n'.join(f'{p}\t{out/variant/p.name}\t{str(variant=="adaptive").lower()}' for p in paths)+'\n'
 subprocess.run(['java','-cp','prepare.jar:ktlint.jar','club.touchtech.openmemeband.ui.nutrition.PrepareEvalKt'],input=lines,text=True,check=True)
def run(task):
 p,mode=task
 img=out/mode/p.name if mode in ('contrast','adaptive') else p
 model='tessdata' if mode=='base' else 'tuned'
 ps={'base':3,'raw':3,'contrast':6,'adaptive':11}[mode]
 start=time.monotonic()
 q=subprocess.run(['tesseract',str(img),'stdout','--tessdata-dir',model,'-l','rus+eng','--oem','1','--psm',str(ps)]+(['-c','tessedit_create_tsv=1'] if mode=='adaptive' else []),capture_output=True,env={**os.environ,'OMP_THREAD_LIMIT':'1'},timeout=25,check=True)
 if mode=='adaptive':
  lines=collections.defaultdict(list)
  for row in csv.DictReader(io.StringIO(q.stdout.decode()),delimiter='\t'):
   if row['level']=='5' and row['text'].strip():
    lines[tuple(row[k] for k in ('block_num','par_num','line_num'))].append((float(row['conf']),row['text']))
  (out/'filtered'/p.with_suffix('.txt').name).write_text('\n'.join(' '.join(t for _,t in line) for line in lines.values() if min(c for c,_ in line)>=85))
 else:(out/mode/p.with_suffix('.txt').name).write_bytes(q.stdout)
 return (mode,p.stem,time.monotonic()-start)
with concurrent.futures.ThreadPoolExecutor(max_workers=5) as ex:timings=list(ex.map(run,[(p,m) for p in paths for m in ['base','raw','contrast','adaptive']]))
truth=json.load(open(root/'groundtruth.json'));keys=['basis','servingGrams','kcal','protein','fat','carbs','fiber','sugars','salt','saturatedFat'];core=keys[2:6]
for runname,cp,klass,dirs in [
 ('baseline','eval.jar','LabelEvalKt',['base']),('improved','mergeeval.jar','MergeEvalKt',['raw','contrast','filtered'])]:
 lines=['\t'.join(str(out/d/p.with_suffix('.txt').name) for d in dirs) for p in paths]
 result=subprocess.run(['java','-cp',cp+':ktlint.jar','club.touchtech.openmemeband.ui.nutrition.'+klass],input='\n'.join(lines)+'\n',text=True,capture_output=True,check=True)
 pred={}
 for f,line in zip(paths,result.stdout.splitlines()):
  vals=line.split('\t');pred[f.stem]=dict(zip(keys,[vals[0]]+[float(v) if v else None for v in vals[1:]]))
 stats={}
 for subset in ['clean','degraded','all']:
  s=collections.Counter()
  for id,t in truth.items():
   if subset!='all' and t['clean']!=(subset=='clean'):continue
   a=pred[id]
   s['basis_correct']+=a['basis']==t['basis'];s['samples']+=1
   for k in keys[2:]:
    x='core' if k in core else 'other';s[x+'_n']+=1
    if a[k] is None:s[x+'_unknown']+=1
    elif abs(a[k]-t[k])<.001:s[x+'_correct']+=1
    else:s[x+'_wrong']+=1
  stats[subset]=dict(s)
 print(runname,json.dumps(stats),flush=True)
 (out/(runname+'.json')).write_text(json.dumps({'metrics':stats,'pred':pred},indent=2))
(out/'timings.json').write_text(json.dumps(timings))
