import os,subprocess,pathlib,concurrent.futures,csv,io,collections
source=pathlib.Path('results/native_adaptive');out=pathlib.Path('results/adaptive_confident');out.mkdir(exist_ok=True)
def run(p):
 q=subprocess.run(['tesseract',str(p),'stdout','--tessdata-dir','tuned','-l','rus+eng','--oem','1','--psm','11','-c','tessedit_create_tsv=1'],capture_output=True,env={**os.environ,'OMP_THREAD_LIMIT':'1'},timeout=20,check=True)
 lines=collections.defaultdict(list)
 for row in csv.DictReader(io.StringIO(q.stdout.decode()),delimiter='\t'):
  if row['level']=='5' and row['text'].strip():
   lines[tuple(row[k] for k in ('block_num','par_num','line_num'))].append((float(row['conf']),row['text']))
 for threshold in (75,85,90):
  folder=pathlib.Path('results')/f'adaptive_confident{threshold}';folder.mkdir(exist_ok=True)
  # Only lines whose *every word* reaches the threshold, including all numeric tokens.
  (folder/(p.stem+'.txt')).write_text('\n'.join(' '.join(t for _,t in line) for line in lines.values() if min(c for c,_ in line)>=threshold))
with concurrent.futures.ThreadPoolExecutor(max_workers=5) as ex: list(ex.map(run,source.glob('*.png')))
