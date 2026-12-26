"""The network, its training, and how its chances become an answer."""
import numpy as np,torch,torch.nn as nn,torch.nn.functional as F
from facts import N
torch.set_num_threads(1)
class Net(nn.Module):
    def __init__(s,n=N,c=24):
        super().__init__(); s.i=nn.Linear(n,c); s.c=nn.ModuleList([nn.Conv1d(c,c,3,padding=d,dilation=d) for d in (1,2,4)]); s.o=nn.Linear(c,3); s.d=nn.Dropout(.1)
    def forward(s,x):
        m=(x.abs().sum(-1,keepdim=True)>0).float().transpose(1,2)  # rows that only fill up a short page must look like nothing
        x=F.relu(s.i(x)).transpose(1,2)*m
        for c in s.c: x=(x+F.relu(c(s.d(x))))*m
        return s.o(x.transpose(1,2))
def pad(P):
    m=max(len(x) for x,_ in P); X=np.zeros((len(P),m,N),np.float32); Y=np.full((len(P),m),-1)
    for i,(x,y) in enumerate(P): X[i,:len(x)]=x; Y[i,:len(x)]=y
    return torch.tensor(X),torch.tensor(Y)
def fit(P,seed=0,steps=1500):
    torch.manual_seed(seed); np.random.seed(seed); net=Net(); o=torch.optim.AdamW(net.parameters(),3e-3,weight_decay=.02); sch=torch.optim.lr_scheduler.OneCycleLR(o,6e-3,steps); X,Y=pad(P)
    w=torch.tensor([2.,1.,1.])
    for _ in range(steps):
        i=torch.randint(0,len(X),(64,)); l=F.cross_entropy(net(X[i]).reshape(-1,3),Y[i].reshape(-1),w,ignore_index=-1,label_smoothing=.02); o.zero_grad(); l.backward(); o.step(); sch.step()
    return net.eval()
def decide(P):
    """best reading of a page's lines [n,3] in which no text follows a footnote -> classes"""
    L=np.log(np.maximum(P,1e-6)); a=np.maximum(L[:,0],L[:,1]); b=np.maximum(L[:,2],L[:,1]); n=len(L)
    s=max(range(n+1),key=lambda s:a[:s].sum()+b[s:].sum()); return [int(np.argmax(L[k,:2])) if k<s else 1+int(np.argmax(L[k,1:])) for k in range(n)]
class Mean(nn.Module):
    """several networks, one vote each"""
    def __init__(s,nets): super().__init__(); s.nets=nn.ModuleList(nets)
    def forward(s,x): return torch.log(sum(torch.softmax(n(x),-1) for n in s.nets)/len(s.nets))
def answer(net,x):
    """the facts of one page -> one class per line"""
    if not len(x): return []
    with torch.no_grad(): return decide(torch.softmax(net(torch.tensor(x)[None]),-1)[0].numpy())
