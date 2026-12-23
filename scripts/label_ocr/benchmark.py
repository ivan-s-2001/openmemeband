import os,subprocess,concurrent.futures,sys,time,json,pathlib,numpy as np
from PIL import Image,ImageOps,ImageFilter
root=pathlib.Path('.')
mode=sys.argv[1]
modeldir=sys.argv[2] if len(sys.argv)>2 else 'tessdata'
out=pathlib.Path('results')/mode;out.mkdir(parents=True,exist_ok=True)
paths=list(root.glob('tables/*.png'))+[p for p in root.glob('real/*.jpg') if p.stem.isdigit()]+list(root.glob('test/*.png'))
def run(p):
    ident=p.parent.name+'-'+p.stem;dst=out/(ident+'.txt')
    ps=7 if p.parent.name=='test' else (3 if mode=='baseline' else 6)
    im=p
    if mode!='baseline' and mode!='tuned_raw':
        img=Image.open(p).convert('L')
        # 1/99 percentile contrast normalization, inversion only if majority background dark.
        a=np.asarray(img,dtype=np.uint8); lo,hi=np.percentile(a,[1,99]); med=float(np.median(a))
        if hi-lo>10:a=np.clip((a.astype(np.float32)-lo)*255/(hi-lo),0,255).astype('uint8')
        if med<110:a=255-a
        img=Image.fromarray(a)
        factor=min(3,1500/max(img.size))
        if factor>1.0:img=img.resize(tuple(round(x*factor) for x in img.size),Image.Resampling.BICUBIC)
        # modest sharpen following enlargement
        img=img.filter(ImageFilter.UnsharpMask(radius=1,percent=80,threshold=2))
        im=out/(ident+'.png');img.save(im)
    if mode=='tuned_raw':ps=7 if p.parent.name=='test' else 3
    t=time.monotonic()
    q=subprocess.run(['tesseract',str(im),'stdout','--tessdata-dir',modeldir,'-l','rus+eng','--oem','1','--psm',str(ps)],capture_output=True,env={**os.environ,'OMP_THREAD_LIMIT':'1'},timeout=20)
    dst.write_bytes(q.stdout)
    return (ident,round(time.monotonic()-t,3),q.returncode)
with concurrent.futures.ThreadPoolExecutor(max_workers=4) as ex: results=list(ex.map(run,paths))
(out/'timings.json').write_text(json.dumps(results))
print(mode,'files',len(results),'median s',np.median([i[1] for i in results]),'errors',sum(i[2]!=0 for i in results),flush=True)
