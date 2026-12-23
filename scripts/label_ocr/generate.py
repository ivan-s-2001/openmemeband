"""Reproducible Russian label-line training samples, grouped by font family."""
import random, pathlib, numpy as np
from PIL import Image, ImageFont, ImageDraw, ImageFilter
root=pathlib.Path('.')
fonts={
 'train':['/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf','/usr/share/fonts/truetype/open-sans/OpenSans-Regular.ttf','/usr/share/fonts/truetype/artifacts/jost/Jost_400Regular.ttf','/usr/share/fonts/truetype/artifacts/merriweather/Merriweather_400Regular.ttf'],
 'val':['/usr/share/fonts/truetype/artifacts/raleway/Raleway_400Regular.ttf','/usr/share/fonts/opentype/urw-base35/NimbusSans-Regular.otf'],
 'test':['/usr/share/fonts/truetype/dejavu/DejaVuSerif.ttf','/usr/share/fonts/truetype/artifacts/playfair-display/PlayfairDisplay_400Regular.ttf','/usr/share/fonts/opentype/urw-base35/URWBookman-Light.otf']}
# Some groups may lack a font on other machines: fail rather than silently leak a train font into test.
for f in sum(fonts.values(),[]): assert pathlib.Path(f).exists(),f
words=['Белки','Жиры','Углеводы','Энергетическая ценность','Пищевая ценность','Калорийность','Сахара','Соль','Клетчатка','Насыщенные жирные кислоты','Пищевые волокна','Белок','Энергия','Содержание белков','Массовая доля жира']
def val(r):
    n=r.randint(0,90); d=r.randint(0,9)
    return f'{n}{r.choice([".",","])}{d}' if r.random()<.75 else str(n)
def line(r):
    w=r.choice(words); q=val(r); unit=r.choice(['г','г.','g','мг'])
    if w in ('Калорийность','Энергетическая ценность','Энергия'): return f'{w}: {r.randint(5,850)} ккал / {r.randint(30,3400)} кДж'
    if w=='Пищевая ценность': return r.choice(['Пищевая ценность на 100 г','Пищевая ценность (в 100 г продукта)','Пищевая ценность на порцию 30 г','ПИЩЕВАЯ ЦЕННОСТЬ 100 г'])
    return r.choice([f'{w}: {q} {unit}',f'{w}   {q} {unit}',f'{w} — {q} {unit}',f'{w} (г) {q}',f'{w.upper()} {q} {unit}'])
def degrade(im,r,nr,severity):
    if severity==0:return im.convert('RGB')
    # Preserve real glyph information; samples range from faint to visibly damaged, not random erasure.
    scale=r.uniform(.55,.94) if severity<3 else r.uniform(.4,.68)
    w,h=im.size
    im=im.resize((max(12,round(w*scale)),max(12,round(h*scale))),Image.Resampling.BICUBIC)
    if r.random()<.5:
        im=im.rotate(r.uniform(-2.2,2.2),Image.Resampling.BILINEAR,expand=True,fillcolor=im.getpixel((0,0)))
    im=im.filter(ImageFilter.GaussianBlur(r.uniform(.12,.75 if severity<3 else 1.15)))
    a=np.asarray(im,dtype=np.float32); contrast=r.uniform(.30,.85) if severity>1 else r.uniform(.65,1)
    # Illumination gradient, gentle highlight and camera noise; constrain to physically plausible intensities.
    a=128+(a-128)*contrast
    x=np.arange(a.shape[1])[None,:]
    if severity>1:
        a+=22*np.sin(x/max(1,a.shape[1])*np.pi*2+r.random()*4)
        if r.random()<.5:a+=r.uniform(18,45)*np.exp(-((x-r.uniform(0,a.shape[1]))/(max(1,a.shape[1])*.11))**2)
    a=np.clip(a+nr.normal(0,2.5 if severity<3 else 5.2,a.shape),0,255).astype('uint8')
    return Image.fromarray(a).convert('RGB')
for split,n,seed in [('train',640,70201),('val',100,70202),('test',150,70203)]:
 (root/split).mkdir(exist_ok=True)
 r=random.Random(seed); nr=np.random.default_rng(seed)
 for i in range(n):
    f=ImageFont.truetype(r.choice(fonts[split]),r.randint(22,39))
    s=line(r)
    bounds=f.getbbox(s); w=bounds[2]-bounds[0]+28; h=bounds[3]-bounds[1]+22
    bg=250 if r.random()<.9 else 35; fg=r.randint(10,45) if bg>100 else r.randint(210,250)
    im=Image.new('L',(w,h),bg); d=ImageDraw.Draw(im); d.text((14-bounds[0],11-bounds[1]),s,fill=fg,font=f)
    im=degrade(im,r,nr,r.choices([0,1,2,3],weights=[15,25,40,20])[0])
    path=root/split/f'{i:04d}'; im.save(path.with_suffix('.png'));path.with_suffix('.gt.txt').write_text(s+'\n',encoding='utf8')
    if split!='test':
      w,h=im.size
      path.with_suffix('.box').write_text(''.join(f'{c} 0 0 {w} {h} 0\n' for c in s)+f'\t 0 0 {w} {h} 0\n',encoding='utf8')
print('generated',*[len(list((root/s).glob('*.png'))) for s in fonts])
