import os,subprocess,concurrent.futures,sys,time,json,pathlib,numpy as np
root=pathlib.Path('.')
mode=sys.argv[1]
adaptive=mode=='native_adaptive'
out=pathlib.Path('results')/mode;out.mkdir(parents=True,exist_ok=True)
paths=list(root.glob('tables/*.png'))+[p for p in root.glob('real/*.jpg') if p.stem.isdigit()]
ids=[p.parent.name+'-'+p.stem for p in paths]
inputs='\n'.join(f'{p}\t{out/id}.png\t{str(adaptive).lower()}' for p,id in zip(paths,ids))+'\n'
t0=time.monotonic()
subprocess.run(['java','-cp','prepare.jar:ktlint.jar','club.touchtech.openmemeband.ui.nutrition.PrepareEvalKt'],input=inputs,text=True,check=True)
print(mode,'prep total s',time.monotonic()-t0,flush=True)
def run(ident):
    im=out/(ident+'.png');dst=out/(ident+'.txt')
    ps=6 if not adaptive else 11
    t=time.monotonic()
    q=subprocess.run(['tesseract',str(im),'stdout','--tessdata-dir','tuned','-l','rus+eng','--oem','1','--psm',str(ps)],capture_output=True,env={**os.environ,'OMP_THREAD_LIMIT':'1'},timeout=20)
    dst.write_bytes(q.stdout)
    return (ident,round(time.monotonic()-t,3),q.returncode)
with concurrent.futures.ThreadPoolExecutor(max_workers=4) as ex: results=list(ex.map(run,ids))
(out/'timings.json').write_text(json.dumps(results))
print(mode,'files',len(results),'median s',np.median([i[1] for i in results]),'errors',sum(i[2]!=0 for i in results),flush=True)
