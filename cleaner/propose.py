"""Proposes labels for the pages of one book by hand-made rules, and draws them: work/sheets/NAME.png.

python propose.py NAME          writes labels/NAME-*.json if there are none yet, and the sheets
Look at the sheets, correct the classes in the label files by hand, and run it again to see them drawn."""
import json,os,sys,cv2,numpy as np
from read import windows
from facts import feats,prep
COLOR={1:(0,0,230),2:(230,80,0)}  # margins red, footnotes blue; text has a green number
def guess(X,ps):
    y=np.zeros(len(X),int)
    for k,f in enumerate(X):
        if f[28] or f[27] and (f[1]>0 or f[2]>0 or f[25]>0) or (f[23] and f[21]<.6): y[k]=1
        elif (f[0]<.2 or f[0]>.88) and (f[24]>=.3 or f[25]>=.5) and (f[10]>.3 or f[11]>.3): y[k]=1
        elif f[15]: y[k]=2
    return y
def sheet(n,ps,Y):
    T=[]
    for p in ps:
        im=cv2.imread(f"work/pictures/{n.rsplit('-',1)[0]}-{p['page']}.jpg"); s=im.shape[1]/p['w']
        for k,(l,c) in enumerate(zip(prep(p)['L'],Y[p['page']])):
            x0,y0,x1,y1=[int(v*s) for v in l['box']]
            if c>0: cv2.rectangle(im,(x0,y0),(x1,y1),COLOR[c],2)
            cv2.putText(im,str(k),(max(0,x0-28),y1-4),0,.5,COLOR.get(c,(0,140,0)),1)
        h=int(500*im.shape[0]/im.shape[1]); im=cv2.copyMakeBorder(cv2.resize(im,(500,h))[:760],0,max(0,760-h),2,2,cv2.BORDER_CONSTANT)
        cv2.putText(im,'p%d'%p['page'],(5,20),0,.7,(200,0,200),2); T.append(im)
    T+=[np.zeros_like(T[0])]*(-len(T)%6)
    os.makedirs('work/sheets',exist_ok=True); cv2.imwrite(f'work/sheets/{n}.png',np.vstack([np.hstack(T[i:i+6]) for i in range(0,len(T),6)]))
if __name__=='__main__':
    for n in windows(sys.argv[1]):
        ps=json.load(open(f'work/pages/{n}.json')); f=f'labels/{n}.json'
        if not os.path.exists(f):
            o={}
            for p,x in zip(ps,feats(ps)):
                L=prep(p)['L']; y=[int(c) for c in guess(x,p)]
                o[p['page']]=[[round((l['box'][1]+l['box'][3])/2/p['h'],4),-1 if c==0 and not any(q.isalnum() for q in l['text']) else c] for l,c in zip(L,y)]
            json.dump(o,open(f,'w'),separators=(',',':'))
        sheet(n,ps,{int(k):[c for _,c in v] for k,v in json.load(open(f)).items()})
