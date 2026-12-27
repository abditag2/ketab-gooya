"""Prints made-up margins onto real pages of books the model never saw. Writes PDFs of images and the true labels."""
import random,json,io,os,numpy as np,cv2,pypdfium2 as pdfium
from PIL import Image,ImageDraw,ImageFont
from made_up import style,margins,notes
FT='/usr/share/fonts/truetype/'; FONTS=[FT+x for x in('noto/NotoNaskhArabic-Regular.ttf','vazirmatn/Vazirmatn-Regular.ttf','noto/NotoSansArabic-Regular.ttf','dejavu/DejaVuSans.ttf','noto/NotoNaskhArabic-Bold.ttf')]
LF=FT+'freefont/FreeSerif.ttf'
def put(d,t,x0,x1,at,yc,size,font):
    rtl=any('ء'<=c<='ی' for c in t); f=ImageFont.truetype(font if rtl else LF,int(size))
    kw=dict(direction='rtl' if rtl else 'ltr',features=None); w=d.textlength(t,font=f,**kw)
    if w>x1-x0: f=ImageFont.truetype(font if rtl else LF,int(size*(x1-x0)/w)); w=d.textlength(t,font=f,**kw)
    x=x0+(x1-x0-w)*at; b=d.textbbox((x,0),t,font=f,**kw); d.text((x,yc-(b[1]+b[3])/2),t,fill=25,font=f,**kw)
def rows(g):
    ink=(g<128).sum(1)>2; e=np.flatnonzero(np.diff(np.r_[0,ink.astype(int),0])); return list(zip(e[::2],e[1::2]))
def scan(im,r):
    g=np.asarray(im,np.float32); h,w=g.shape; R=cv2.getRotationMatrix2D((w/2,h/2),r.uniform(-.8,.8),1); g=cv2.warpAffine(g,R,(w,h),borderValue=255); g=cv2.GaussianBlur(g,(0,0),r.uniform(.6,1.1))
    g=g*.75+45+np.linspace(-20,10,w)[None]+np.random.default_rng(r.randrange(9999)).normal(0,7,g.shape); return Image.open(io.BytesIO(cv2.imencode('.jpg',np.clip(g,0,255).astype(np.uint8),[1,55])[1].tobytes())).convert('L')
SRC={'doris':(60,.05,.945),'jazireh':(30,.05,.945),'elahiat':(6,.05,.93)}
def book(n):
    r=random.Random(100+n); src=list(SRC)[n%3]; s,a,b=SRC[src]; s+=n*9 if src=='doris' else n; doc=pdfium.PdfDocument(f'work/pdf/{src}.pdf'); st=style(r)
    while st['head']=='none' and st['foot']=='none': st=style(r)
    st['notes']=[.8,.8,0,.5][n%4]; font=r.choice(FONTS); W=1240; pages=[]; truth=[]; bad=n%2==1
    for k in range(9):
        pg=doc[s+k]; im=pg.render(scale=W/pg.get_size()[0]).to_pil().convert('L'); h=im.height; g=np.asarray(im)[int(a*h):int(b*h)]; R=rows(g); R=[x for x in R if x[1]-x[0]>6]
        if len(R)<3: g=g[:200]; R=[(10,40)]
        big=[y1-y0 for y0,y1 in R]; size=max(18,min(30,np.median(big)*.62)); N=notes(st,r); fp=size*st['small']*1.75
        cols=np.flatnonzero((g<128).sum(0)>3); x0,x1=(cols.min(),cols.max()) if len(cols) and cols.max()-cols.min()>.5*W else (.12*W,.88*W)
        N=N[:int(.45*len(g)/fp)]; end=len(g); lim=1.45*W*.925-.075*1.45*W-(len(N)+1.2)*fp*bool(N)
        if lim<end:
             ok=[y1 for y0,y1 in R if y1<lim]; end=int(ok[-1]+4) if ok else int(R[0][1]+4)
        C=Image.new('L',(W,int(1.45*W)+60),255); top=int(.075*C.height); C.paste(Image.fromarray(g[:end]),(0,top)); d=ImageDraw.Draw(C); H,Fo=margins(st,k,r)
        for t,at in H: put(d,t,x0,x1,at,top*.55,size*r.uniform(.95,1.05),font)
        for t,at in Fo: put(d,t,x0,x1,at,C.height*.965,size,font)
        fy=C.height*.94-len(N)*fp
        if N and st['sep']: q=st['sepw']*(x1-x0); d.line([(x1-q,fy-.5*fp),(x1,fy-.5*fp)] if st['start']%2 else [(x0,fy-.5*fp),(x0+q,fy-.5*fp)],fill=30,width=2)
        for i,t in enumerate(N): put(d,t,x0,x1,1 if any('ء'<=c<='ی' for c in t) or st['start']%3==0 else 0,fy+(i+.5)*fp,size*st['small'],font)
        truth.append(dict(top=top*.85/C.height,foot=(fy-.4*fp)/C.height if N else 1,bottom=.948,head=[t for t,_ in H],tail=[t for t,_ in Fo],notes=N)); pages.append(scan(C,r) if bad else C)
    pages[0].save(f'work/stamped/s{n}.pdf',save_all=True,append_images=pages[1:],resolution=150); json.dump(truth,open(f'work/stamped/s{n}.truth','w'),ensure_ascii=False); return pages
if __name__=='__main__':
    os.makedirs('work/stamped',exist_ok=True)
    S=Image.new('L',(12*250,2*390),128)
    for n in range(12):
        P=book(n)
        for j,k in enumerate((3,5)): S.paste(P[k].resize((246,int(246*P[k].height/P[k].width))),(n*250,j*390))
    S.save('work/stamped/sheet.png')
