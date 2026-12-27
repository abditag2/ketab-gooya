"""Makes data/examples.npz (training examples) and data/real.npz (the marked pages as they are) from work/pages and labels.

Each marked page gives itself, copies as another book might print them, and copies whose own margins and footnotes are
replaced by made-up ones. Only facts about lines are saved: no text of any book."""
import csv,json,os,random,numpy as np
from multiprocessing import Pool
from facts import feats,prep
from made_up import dress
BOOKS=[b for b in csv.DictReader(open('books.csv')) if b['set']!='stamp']
def aug(ps,ys,r):
    """the same pages as another book might have them: no footnote line, other margins, misread letters, fewer pages"""
    drop=r.random()<.35; sy=r.uniform(.9,1.08); dy=r.uniform(-.03,.05); noise=r.choice([0,.03,.08]); a=r.randrange(0,5); b=r.randrange(8,13); out=[];oy=[]
    for p,y in list(zip(ps,ys))[a:b]:
        q=dict(page=p['page'],w=p['w'],h=p['h']); lo=max(.01,min([l['box'][1]/p['h'] for l in p['lines']] or [.1])); d=max(dy,.008-lo*sy)
        f=lambda v:(v/p['h']*sy+d)*p['h']
        L=[];Y=[]
        for k,l in enumerate(prep(p)['L']):
            if r.random()<.01: continue
            t=''.join(r.choice('ابرنیدلمو') if c.isalpha() and r.random()<noise else c for c in l['text']); x=l['box']; j=r.uniform(-.04,.04)*(x[3]-x[1])
            L.append(dict(box=[x[0],f(x[1])-j,x[2],f(x[3])+j],text=t)); Y.append(y[k])
        o=sorted(range(len(L)),key=lambda k:L[k]['box'][1]+L[k]['box'][3])
        q['lines']=[L[k] for k in o]; oy.append([Y[k] for k in o]); q['rules']=[] if drop or r.random()<.1 else [[s[0],s[1],s[2]*sy+d] for s in p['rules']]; out.append(q)
    if r.random()<.3:  # a numbered list or talk with dashes in the text is no footnote
        for q,y in zip(out,oy):
            n=r.choice([1,1,r.randrange(1,9)]); f=r.choice(['{}- ','{}ـ ','{}. ','{}) ','- ','({}) ']); d=r.choice(['۰۱۲۳۴۵۶۷۸۹','0123456789'])
            if len(y)>8 and r.random()<.6:
                k=r.randrange(2,len(y)-2)
                while k<len(y):
                    if y[k]==0: q['lines'][k]['text']=f.format(''.join(d[int(c)] for c in str(n)))+q['lines'][k]['text']; n+=1
                    k+=r.choice([1,1,2,3])
    return out,oy
def load(b):
    for s in b['first_pages'].split():
        n=f"{b['name']}-{s}"; ps=json.load(open(f'work/pages/{n}.json')); L=json.load(open(f'labels/{n}.json'))
        yield [dict(p,lines=prep(p)['L']) for p in ps],[[c for _,c in L[str(p['page'])]] for p in ps]
def make(b,na=5,ns=12):
    r=random.Random(b['name']); P=[]; R=[]
    for ps,ys in load(b):
        R+=list(zip(feats(ps),ys))
        if b['set']=='unseen': continue
        for _ in range(na): a,y=aug(ps,ys,r); P+=list(zip(feats(a),y))
        for _ in range(ns): a,y=dress(ps,[[max(0,c) if c>=0 else 1 for c in y] for y in ys],r); a,y=aug(a,y,r); P+=list(zip(feats(a),y))
    return R,([] if b['set']=='unseen' else R+P)
def save(f,P,names):
    np.savez_compressed(f,x=np.concatenate([np.asarray(x,np.float16) for x,_ in P]),y=np.concatenate([np.asarray(y,np.int8) for _,y in P]),n=np.array([len(x) for x,_ in P],np.int16),book=np.array(names))
if __name__=='__main__':
    os.makedirs('data',exist_ok=True)
    with Pool(2) as p: M=p.map(make,BOOKS,chunksize=1)
    save('data/real.npz',[x for r,_ in M for x in r],[b['name'] for b,(r,_) in zip(BOOKS,M) for _ in r])
    save('data/examples.npz',[x for _,e in M for x in e],[b['name'] for b,(_,e) in zip(BOOKS,M) for _ in e])
