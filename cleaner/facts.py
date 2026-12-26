"""The facts about each line that the network sees. app/.../Cleaner.kt computes the same ones; CleanTextTest compares the two."""
from rapidfuzz.distance import Levenshtein
import re,json,numpy as np
FA=re.compile('[ء-يپچژکگیۀ]'); LA=re.compile('[A-Za-z]'); DG=re.compile('[0-9۰-۹٠-٩]')
TR=str.maketrans('۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩','01234567890123456789')
MARK=re.compile(r'^[\s(\[«]*([0-9۰-۹٠-٩]{1,3}|[*†]{1,3}|l)[\s)\]]*([.\-ـ_–—:)]|\s|$)|^[*†]')
AD=re.compile(r'@|t\.me|https?:|www\.|telegram|\.com|\.ir\b|\.org',re.I)
def alike(a,b):
    if a==b: return True
    n=max(len(a),len(b))//4
    if abs(len(a)-len(b))>n: return False
    return Levenshtein.distance(a,b,score_cutoff=n)<=n
def key(s): return ''.join(c for c in s if c.isalpha()).lower()
def nums(s): return [int(x) for x in re.findall(r'\d+',s.translate(TR)) if len(x)<=4]
N=32
STAR=re.compile(r'^[\s(]*([*†]+)'); LEAD=re.compile(r'^[\s(\[«]*([0-9۰-۹٠-٩]{1,3}|l)(?![0-9۰-۹٠-٩])')
def lead(t):
    """the number a line starts with, as a note or a list item does"""
    if not MARK.match(t): return None
    m=LEAD.match(t); return None if not m else 1 if m[1]=='l' else int(m[1].translate(TR))
def refs(t):
    """numbers that can refer to a note: in brackets, or small ones stuck to a word"""
    t=t.translate(TR); return {int(x) for x in re.findall(r'[(\[](\d{1,3})[)\]]',t)}|{int(x) for x in re.findall(r'(?<=[^\W\d_])[»"”)]?[.،؛:]?(\d{1,2})(?!\d)',t)}
def notes(texts):
    """where the page's notes begin if its last numbered lines count on (1, 2, 3), how well they do, how many the text above refers to"""
    M=[(k,lead(t)) for k,t in enumerate(texts)]; M=[(k,n) for k,n in M if n is not None]; best=(-1,-1,None)
    for q,(s,n) in enumerate(M):
        want=n; hit=[]
        for _,v in M[q:]:
            if v==want: hit.append(v); want+=1
        above=set().union(*[refs(t) for t in texts[:s]]) if s else set()
        r=sum(v in above for v in hit); c=(r,len(hit))
        if c>best[:2]: best=(*c,(s,len(hit)/len(M[q:]),r/len(hit)))
    return best[2] or (len(texts),0,0)
def prep(p):
    L=p['lines']; o=sorted(range(len(L)),key=lambda k:(L[k]['box'][1]+L[k]['box'][3]))
    return dict(p=p,o=o,L=[L[k] for k in o])
def feats(pages):
    """pages: consecutive pages -> one array [lines, N] per page, lines from top to bottom"""
    P=[prep(p) for p in pages]; sp=[]
    for i,q in enumerate(P):
        h=q['p']['h']; sp.append([((l['box'][1]+l['box'][3])/2/h,key(l['text']),nums(l['text']),len(l['text'])) for l in q['L']])
    out=[]
    for i,q in enumerate(P):
        p,L=q['p'],q['L']; w,h=p['w'],p['h']; X=np.zeros((len(L),N),np.float32)
        if not L: out.append(X); continue
        flat=[l for l in L if l['box'][2]-l['box'][0]>3*(l['box'][3]-l['box'][1])] or L
        mh=np.median([l['box'][3]-l['box'][1] for l in flat]); x0=min(l['box'][0] for l in flat); x1=max(l['box'][2] for l in flat); tw=max(1,x1-x0)
        cy=[(l['box'][1]+l['box'][3])/2 for l in L]; d=[b-a for a,b in zip(cy,cy[1:]) if b-a>.5*mh]; pitch=np.median(d) if d else 1.5*mh
        sy=[s[2]*h for s in p['rules'] if any(c<s[2]*h for c in cy) and any(c>s[2]*h for c in cy) and not any(l['box'][0]<(s[0]+s[1])/2*w<l['box'][2] and l['box'][1]+.2*mh<s[2]*h<l['box'][3]-.2*mh for l in L)]; sy=max(sy) if sy else None
        near=[j for j in range(max(0,i-6),min(len(P),i+7)) if j!=i]; nn=max(1,len(near))
        ns,nq,nr=notes([l['text'].strip() for l in L])
        for k,l in enumerate(L):
            a,b,c,e=l['box']; t=l['text'].strip(); y,ky,nu,_=sp[i][k]; n=max(1,len(t))
            up=next((cy[k]-cy[j] for j in range(k-1,-1,-1) if cy[k]-cy[j]>.5*mh),4*pitch); dn=next((cy[j]-cy[k] for j in range(k+1,len(L)) if cy[j]-cy[k]>.5*mh),4*pitch)
            rep=num=slot=0
            for j in near:
                S=[s for s in sp[j] if abs(s[0]-y)<.02]
                slot+=any(abs(s[0]-y)<.006 for s in sp[j])
                if len(ky)>1 and not .2<y<.8 and any(len(s[1])>1 and alike(ky,s[1]) for s in S): rep+=1
                if nu and any(m-v==P[j]['p']['page']-p['page'] for s in S for m in s[2] for v in nu): num+=1
            X[k]=[y,max(0,(.15-y)/.15),max(0,(y-.85)/.15),(e-b)/mh-1,(c-a)/tw,((a+c)/2-(x0+x1)/2)/tw,(a-x0)/tw,(x1-c)/tw,
              min(up/pitch,4)-1,min(dn/pitch,4)-1,1/(k+1),1/(len(L)-k),k==0,k==len(L)-1,
              sy is not None,sy is not None and cy[k]>sy,0 if sy is None else max(-1,min(1,(cy[k]-sy)/h*5)),
              bool(MARK.match(t)),len(DG.findall(t))/n,len(LA.findall(t))/n,len(FA.findall(t))/n,min(n,80)/80,bool(re.search(r'[.!؟?:»]$',t)),bool(AD.search(t)),
              min(rep,6)/6,min(num,6)/6,slot/nn,not key(t) and bool(nu),(e-b)>2*(c-a),nn/12,nq if k>=ns else 0,nr if k>=ns else 0]
        out.append(X)
    return out
