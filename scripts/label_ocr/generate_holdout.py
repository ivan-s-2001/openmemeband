import pathlib,random,json,math,numpy as np
from PIL import Image,ImageFont,ImageDraw,ImageFilter
root=pathlib.Path('holdout');root.mkdir(exist_ok=True)
fonts=['/usr/share/fonts/truetype/artifacts/oswald/Oswald_400Regular.ttf','/usr/share/fonts/truetype/artifacts/nunito/Nunito_400Regular.ttf','/usr/share/fonts/truetype/artifacts/montserrat/Montserrat_400Regular.ttf','/usr/share/fonts/truetype/artifacts/roboto/Roboto_700Bold.ttf']
r=random.Random(926042);nr=np.random.default_rng(926042)
truth={}
for i in range(60):
    df=r.choice(fonts);size=r.randint(18,30);f=ImageFont.truetype(df,size);f2=ImageFont.truetype(df,size+2)
    p=round(r.uniform(0,30),1);fat=round(r.uniform(0,25),1);carb=round(r.uniform(0,99-p-fat),1);sugar=round(r.uniform(0,carb),1);sat=round(r.uniform(0,fat),1);salt=round(r.uniform(0,3),2);fiber=round(r.uniform(0,5),1)
    kcal=round(p*4+fat*9+carb*4);kj=round(kcal*4.184)
    english=i%5==0
    data=[("Energy" if english else "Энергетическая ценность",f'{kj} kJ / {kcal} kcal' if english else f'{kj} кДж / {kcal} ккал'),('Protein' if english else 'Белки',p),('Total Fat' if english else 'Жиры',fat),('Carbohydrates' if english else 'Углеводы',carb),('Dietary fiber' if english else 'Клетчатка',fiber),('Total sugars' if english else 'Сахар',sugar),('Salt' if english else 'Соль',salt),('Saturated fat' if english else 'Насыщенные жиры',sat)]
    def val(v):return str(v).replace('.',',' if not english else '.')+(' g' if english else ' г')
    # Table, compact separate rows, or text block. Fonts in test are held out from training.
    lines=[(k,v if isinstance(v,str) else val(v)) for k,v in data]
    clean=i<12; layout=i%3; dark=i%7==0
    fg=235 if dark else 24;bg=30 if dark else 242
    label='Nutrition per 100 g' if english else r.choice(['Пищевая ценность на 100 г','Пищевая ценность 100 г продукта','В 100 г продукта'])
    width=max(460,int(max(f.getlength(k+'    '+v) for k,v in lines))+45)
    rowh=int(size*1.65);height=(len(lines)+1)*rowh+20
    im=Image.new('L',(width,height),bg); d=ImageDraw.Draw(im);d.text((12,8),label,font=f2,fill=fg)
    for j,(k,v) in enumerate(lines,1):
        y=j*rowh+8
        if layout==0:
            d.text((12,y),k,font=f,fill=fg);d.text((width-12-f.getlength(v),y),v,font=f,fill=fg);d.line((8,y+rowh-4,width-8,y+rowh-4),fill=(160 if not dark else 100),width=1)
        elif layout==1:d.text((12,y),f'{k}: {v}',font=f,fill=fg)
        else:d.text((12,y),f'{k}  {v}',font=f,fill=fg)
    if not clean:
        w,h=im.size
        # low resolution and optical blur
        scale=r.uniform(.42,.85);im=im.resize((int(w*scale),int(h*scale)),Image.Resampling.BICUBIC)
        if i%4==0:
            im=im.rotate(r.uniform(-8,8),Image.Resampling.BILINEAR,expand=True,fillcolor=bg)
        if i%6==0:
            # affine shear and modest perspective
            im=im.transform(im.size,Image.Transform.AFFINE,(1,r.uniform(-.07,.07),0,r.uniform(-.025,.025),1,0),Image.Resampling.BICUBIC,fillcolor=bg)
        im=im.filter(ImageFilter.GaussianBlur(r.uniform(.15,1)))
        a=np.asarray(im,dtype=np.float32);a=128+(a-128)*r.uniform(.35,.8);x=np.arange(a.shape[1])[None,:]
        a+=20*np.sin(x/max(1,a.shape[1])*math.pi*2+r.random()*4)
        if i%3==0:a+=r.uniform(30,75)*np.exp(-((x-r.uniform(0,a.shape[1]))/(max(1,a.shape[1])*.16))**2)
        a=np.clip(a+nr.normal(0,3.8,a.shape),0,255).astype('uint8');im=Image.fromarray(a)
    name=f'{i:03d}'; im.convert('RGB').save(root/(name+'.png'));truth[name]={'basis':'PER_100_GRAMS','clean':clean,'kcal':kcal,'protein':p,'fat':fat,'carbs':carb,'fiber':fiber,'sugars':sugar,'salt':salt,'saturatedFat':sat}
(root/'groundtruth.json').write_text(json.dumps(truth,indent=2))
