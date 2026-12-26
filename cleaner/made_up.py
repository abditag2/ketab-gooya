"""Made-up headers, page numbers, adverts and footnotes around the real text of real books."""
import random
FA='۰۱۲۳۴۵۶۷۸۹'
fa=lambda n:''.join(FA[int(c)] for c in str(n))
TITLES='بوف کور|تاریخ مشروطه ایران|سووشون|جامعه‌شناسی خودکامگی|در جست‌وجوی زمان ازدست‌رفته|شازده کوچولو|مقدمه‌ای بر فلسفه|سفر به انتهای شب|روان‌شناسی کودک|ایران بین دو انقلاب|کلیدر|چشمهایش|خاطرات یک مترجم|صد سال تنهایی|مبانی اقتصاد خرد|راهنمای باغبانی'.split('|')
HEADS='فصل اول|فصل دوم: آغاز سفر|پیشگفتار|مقدمه|بخش سوم|گفتار پنجم: زبان و اندیشه|کودکی|یادداشت مترجم|پیدایش دولت مدرن|شب هفتم'.split('|')
NAMES='صادق هدایت|احمد کسروی|سیمین دانشور|دکتر محمدعلی موحد|مریم رضایی|علی‌اکبر دهخدا|ترجمهٔ نجف دریابندری|رضا براهنی'.split('|')
ADS='@ketabkhaneh|t.me/roman_fa|www.ketabnak.com|دانلود از سایت کتاب سبز|کانال تلگرام دنیای رمان|http://www.example.ir|کتابخانه مجازی ایران|نسخهٔ رایگان - فروش ممنوع'.split('|')
LATIN='John Stuart Mill|The Wealth of Nations|Ibid., p. 45.|Gauthorpe Street|Friedrich Nietzsche, Beyond Good and Evil, 1886.|alienation|see: Marx, Capital, vol. 1, p. 212|Paul Ricoeur|Discourse|A. Lambton, Landlord and Peasant in Persia, Oxford, 1953, pp. 12-18'.split('|')
NOTES='همان، ص ۴۵.|برای آگاهی بیشتر نگاه کنید به: آدمیت، فکر آزادی، تهران: سخن، ۱۳۴۰، ص ۲۱۲.|در متن اصلی به فرانسه آمده است.|نام روستایی در نزدیکی نیشابور.|م.|از شاعران سدهٔ ششم هجری که دیوانش به چاپ رسیده است.|رجوع کنید به فصل سوم همین کتاب.|همانجا.|این واژه در گویش گیلکی به معنای باران ریز است.|کسروی، تاریخ مشروطهٔ ایران، ج ۲، ص ۵۱۸؛ همچنین دولت‌آبادی، حیات یحیی، ج ۱، ص ۹۹.|توضیح مترجم: در آن روزگار رسم بر این بود که نامه‌ها را با پیک می‌فرستادند.|اشاره به آیهٔ قرآن.|نک: پیوست ۲.'.split('|')
def style(r):
    """one book's way of printing its margins"""
    title,author=r.choice(TITLES),r.choice(NAMES); ch=r.sample(HEADS,2)
    d=r.choice([fa,fa,fa,str]); num=r.choice(['{}','{}','{}','- {} -','ـ {} ـ','[{}]','({})','صفحه {}','صفحهٔ {} از 240','{}.','* {} *'])
    head=r.choice(['none','pair','pair','joined','joined','center','numonly'])
    foot=r.choice(['none','none','num','num','joined','ad']) if head!='numonly' else r.choice(['none','ad','title'])
    numtop=head in('pair','joined') and foot not in('num','joined') and r.random()<.8
    return dict(title=title,author=author,ch=ch,d=d,num=num,head=head,foot=foot,numtop=numtop,ad=r.choice(ADS),start=r.randrange(5,300),
      sep=r.random()<.6,sepw=r.choice([.15,.25,.33,.5,.9]),mark=r.choice(['{}. ','{}- ','{}ـ ','({}) ','{} ','{}) ','[{}] ']),latin=r.random(),notes=r.choice([0,0,.3,.6,.9]),small=r.uniform(.68,.95),lat=r.choice([fa,fa,str]),join=r.choice([' / ',' | ','  ',' • ',' ... ']),star=r.random()<.12)
def margins(st,k,r):
    """-> (header pieces, footer pieces); a piece is (text, place) with place 0 left, .5 middle, 1 right"""
    n=st['start']+k; odd=n%2; N=st['num'].format(st['d'](n)); side=1 if odd else 0
    t=[st['title'],st['ch'][k>6] if st['author'] in st['title'] or r else st['author']][odd]; H=[];Fo=[]
    if st['head']=='pair': H=[(t,side)]+([(N,1-side)] if st['numtop'] else [(st['author'],1-side)])
    elif st['head']=='joined': H=[(t+st['join']+N if odd else N+st['join']+t,side) if st['numtop'] else (t,side)]
    elif st['head']=='center': H=[(t,.5)]
    elif st['head']=='numonly': H=[(N,st['start']%3/2)]
    if st['foot']=='num': Fo=[(N,.5 if st['start']%2 else side)]
    elif st['foot']=='joined': Fo=[(N+st['join']+st['title'],side)]
    elif st['foot']=='ad': Fo=[(st['ad'],0 if st['start']%2 else .5)]+([(N,1)] if not st['numtop'] and st['head']!='numonly' else [])
    elif st['foot']=='title': Fo=[(st['title'],.5)]
    return H,Fo
class Notes(list): numbers=[]
def notes(st,r,wide=75):
    """-> the lines of a page's footnotes, or none"""
    if r.random()>=st['notes']: return Notes()
    out=[]; first=r.choice([1,1,1,r.randrange(1,40)]); c=r.choice([1,1,2,2,3,4,6])
    lose=st['start']%4==0; dash=['- ','·','','ـ ',"' "][st['start']%5]  # small raised numbers are often misread
    for i in range(c):
        t=r.choice(LATIN) if r.random()<st['latin'] else ' '.join(r.sample(NOTES,r.choice([1,1,1,2,3])))
        m='*'*(i+1)+' ' if st['star'] else st['mark'].format(st['lat'](first+i)); t=(dash if lose and r.random()<.8 else m)+t; line=''
        for w in t.split(' '):
            if len(line)+len(w)>wide: out.append(line); line=w
            else: line=(line+' '+w).strip()
        out.append(line)
    out=Notes(out); out.numbers=[] if st['star'] else [first+i for i in range(c)]; return out
def refer(lines,numbers,st,r):
    """small numbers in the text that point to the notes; the reader misses some"""
    if not lines or not numbers: return
    at=sorted(r.randrange(len(lines)) for _ in numbers); form='({})' if '(' in st['mark'] and r.random()<.7 else '{}'
    for n,k in zip(numbers,at):
        if r.random()<.15: continue
        w=lines[k]['text'].split(' '); j=r.randrange(len(w)); w[j]+=form.format(st['d'](n)); lines[k]['text']=' '.join(w)
def dress(pages,labels,r):
    """Takes a book's own margins off its pages and puts made-up ones on. -> pages, labels (0 text, 1 margin, 2 footnote)"""
    st=style(r); out=[]; lab=[]; gap=r.uniform(1.1,3); fgap=r.uniform(1.1,3); wob=r.choice([0,.002,.004])
    for k,(p,y) in enumerate(zip(pages,labels)):
        w,h=p['w'],p['h']; B=[dict(box=list(l['box']),text=l['text']) for l,c in zip(p['lines'],y) if c==0]; Y=[0]*len(B); S=[]
        if len(B)<3: out.append(p); lab.append(list(y)); continue
        B.sort(key=lambda l:l['box'][1]+l['box'][3]); hs=sorted(l['box'][3]-l['box'][1] for l in B); mh=hs[len(hs)//2]; x0=min(l['box'][0] for l in B); x1=max(l['box'][2] for l in B)
        d=sorted(b['box'][1]-a['box'][1] for a,b in zip(B,B[1:]) if b['box'][1]-a['box'][1]>.5*mh); pitch=d[len(d)//2] if d else 1.6*mh
        def piece(t,at,yc,s=1.0,cl=1):
            ww=min(x1-x0,len(t)*.42*mh*s*r.uniform(.9,1.1)); a=x0+(x1-x0-ww)*at; hh=mh*s*r.uniform(.9,1.1); B.append(dict(box=[a,yc-hh/2,a+ww,yc+hh/2],text=t)); Y.append(cl)
        H,Fo=margins(st,k,r); N=notes(st,r); s=r.uniform(.98,1.02)*st['small']; fp=pitch*st['small']
        if N:
            nums=N.numbers; N=N[:max(1,int(.5*(B[-1]['box'][3]-B[0]['box'][1])/fp))]; bottom=max(l['box'][3] for l in B); room=(len(N)+.9)*fp
            if r.random()<.75:
                keep=[l for l in B if l['box'][3]<bottom-room]
                if len(keep)>=2: B[:]=keep; Y[:]=[0]*len(keep)
                else: bottom+=room
            else: bottom+=room
            y0=bottom-len(N)*fp; refer(B,nums,st,r)
            if st['sep']: a=st['sepw']; S=[[x1/w-a*(x1-x0)/w,x1/w,(y0-.45*fp)/h] if st['start']%2 else [x0/w,x0/w+a*(x1-x0)/w,(y0-.45*fp)/h]]
            for i,t in enumerate(N): piece(t,0 if not any('ء'<=c<='ی' for c in t) and st['start']%3 else 1,y0+(i+.5)*fp,st['small'],2)
        if r.random()<.15 and len(B)>6:  # a chapter opens here: a title, mostly on a page without a header
            t=r.choice([r.choice(HEADS),r.choice(TITLES),r.choice(HEADS).split(':')[-1].strip()+' و '+r.choice(TITLES),fa(r.randrange(1,30)),r.choice(['فصل ','بخش ','گفتار '])+r.choice(['اول','دوم','سوم','نهم','۴','۱۲'])]); sz=r.uniform(.9,1.6); g=r.uniform(1.2,4)*pitch; b0=min(l['box'][1] for l in B)
            if r.random()<.5:
                for l in list(B)[:r.randrange(0,4)]: i=B.index(l); B.pop(i); Y.pop(i)
                b0=min(l['box'][1] for l in B)
            else: b0+=0
            piece(t,r.choice([.5,.5,1]),b0-g,sz,0)
            if r.random()<.3: piece(r.choice([fa(r.randrange(1,30)),r.choice(HEADS),r.choice(NAMES)]),r.choice([.5,.5,1]),b0-g-1.8*pitch*sz,sz,0)
            if r.random()<.75: H=[]
        top=min(l['box'][1] for l in B); bot=max(l['box'][3] for l in B); j=r.uniform(-wob,wob)*h
        for t,at in H: piece(t,at,top-gap*pitch+j,r.uniform(.8,1.05))
        for t,at in Fo: piece(t,at,bot+fgap*pitch+j,r.uniform(.8,1.05))
        lo=min(l['box'][1] for l in B); hi=max(l['box'][3] for l in B); a=min(1,.97*h/(hi-lo)); q=.015*h if lo<.015*h else lo
        if q+(hi-lo)*a>.985*h: q=.985*h-(hi-lo)*a
        for l in B: l['box'][1]=(l['box'][1]-lo)*a+q; l['box'][3]=(l['box'][3]-lo)*a+q
        S=[[u,v,((z*h-lo)*a+q)/h] for u,v,z in S]
        o=sorted(range(len(B)),key=lambda i:B[i]['box'][1]+B[i]['box'][3]); out.append(dict(page=p['page'],w=w,h=h,rules=S,lines=[B[i] for i in o])); lab.append([Y[i] for i in o])
    return out,lab
