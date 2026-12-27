"""Scores the network on the PDFs of stamp.py, whose headers, page numbers and footnotes are known because we printed them."""
import json,numpy as np
from facts import feats,prep
from net import answer
from score import load
def truth(n,p,t):
    y=[]
    for l in prep(p)['L']:
        c=(l['box'][1]+l['box'][3])/2/p['h']; k=1 if c<t['top'] and t['head'] or c>t['bottom'] else 2 if c>t['foot'] else 0
        # signs without letters are not scored, nor are the leftovers of the third book's own page numbers
        y.append(-1 if k==0 and (not any(q.isalnum() for q in l['text']) or n%3==2 and l['text'].strip().isdigit()) else k)
    return np.array(y)
net=load(); S=np.zeros(4,int)
for n in range(12):
    ps=json.load(open(f'work/stamped/s{n}-0.json')); T=json.load(open(f'work/stamped/s{n}.truth')); r=np.zeros(4,int)
    for p,t,x in zip(ps,T,feats(ps)):
        if len(x): y=truth(n,p,t); j=np.array(answer(net,x))>0; r+=[(j&(y>0)).sum(),(y>0).sum(),(j&(y==0)).sum(),(y==0).sum()]
    S+=r; print(f's{n:<3} junk removed {r[0]}/{r[1]}, text lost {r[2]}/{r[3]}')
print(f'== junk removed {S[0]}/{S[1]}, text lost {S[2]}/{S[3]}')
