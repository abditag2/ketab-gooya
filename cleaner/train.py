"""Trains the networks on data/examples.npz.  python train.py            -> the app's cleaner.bin (3 networks)
python train.py --without BOOK...  -> trains without these books and scores on them"""
import sys,csv,numpy as np,torch
from multiprocessing import Pool
from net import Net,Mean,fit
from score import read,score
STEPS=1300; OUT='../app/src/main/resources/cleaner.bin'
def one(a): seed,skip=a; return fit([(x,y) for b,x,y in read('data/examples.npz') if b not in skip],seed=seed,steps=STEPS).state_dict()
def train(skip=()):
    nets=[]
    with Pool(3) as p:
        for s in p.map(one,[(i,skip) for i in range(3)]): n=Net(); n.load_state_dict(s); nets.append(n.eval())
    return nets
def export(nets,f):
    out=[]
    for n in nets:
        for m in [n.i,*n.c,n.o]: out+=[m.weight.detach().numpy().ravel(),m.bias.detach().numpy()]
    np.concatenate(out).astype('<f4').tofile(f)
if __name__=='__main__':
    skip=sys.argv[2:] if sys.argv[1:2]==['--without'] else []
    nets=train(skip)
    if skip: score(Mean(nets),lambda b:b in skip)
    else: export(nets,OUT); score(Mean(nets))
