"""Scores the app's cleaner.bin on the marked pages in data/real.npz: how much junk goes, how much text is lost."""
import csv,numpy as np,torch
from net import Net,Mean,answer
BOOKS=list(csv.DictReader(open('books.csv'))); SETS={b['name']:b['set'] for b in BOOKS}; KIND={b['name']:b['kind'] for b in BOOKS}
def read(f):
    """-> (book, facts [lines, N], classes) for each page; class -1 is not scored"""
    d=np.load(f); e=np.cumsum(d['n'].astype(int)); x=d['x'].astype(np.float32); y=d['y'].astype(int)
    return [(str(b),x[i-n:i],y[i-n:i]) for b,i,n in zip(d['book'],e,d['n'].astype(int))]
def load(f='../app/src/main/resources/cleaner.bin'):
    a=np.fromfile(f,'<f4'); nets=[]; at=0
    for _ in range(3):
        n=Net()
        for m in [n.i,*n.c,n.o]:
            for w in (m.weight,m.bias): w.data=torch.tensor(a[at:at+w.numel()].copy()).reshape(w.shape); at+=w.numel()
        nets.append(n.eval())
    assert at==len(a); return Mean(nets)
def score(net,want=lambda b:True):
    R={}
    for b,x,y in read('data/real.npz'):
        if not want(b) or not len(x): continue
        j=np.array(answer(net,x))>0; R[b]=R.get(b,np.zeros(4,int))+[(j&(y>0)).sum(),(y>0).sum(),(j&(y==0)).sum(),(y==0).sum()]
    for s in ('train','tuned','unseen'):
        B=[b for b in R if SETS[b]==s]
        for b in B: print(f'{b:10} junk removed {R[b][0]}/{R[b][1]}, text lost {R[b][2]}/{R[b][3]}')
        if B: t=sum(R[b] for b in B); print(f'== {s}: junk removed {t[0]}/{t[1]}, text lost {t[2]}/{t[3]}')
    B=[b for b in R if KIND[b]=='novel']
    if B: t=sum(R[b] for b in B); print(f'== all novels among these: junk removed {t[0]}/{t[1]}, text lost {t[2]}/{t[3]}')
if __name__=='__main__': score(load())
