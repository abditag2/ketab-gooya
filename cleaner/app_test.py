"""Writes the answers the app must give too (app/src/test/resources/cleaner-answers.json), from three books.

Page geometry is real, but every Persian letter becomes one of three, so no book's text is in the file.
With book pages in work/pages, `python app_test.py all FILE` writes all of them with their real text: run the app's test with CLEANER_PARITY=FILE."""
import json,sys,glob,numpy as np
from facts import FA,feats,prep
from net import answer
from score import load
def hide(t): return ''.join('ابپ'[ord(c)%3] if FA.match(c) else 'x' if c.isalpha() and c.isascii() and c!='l' else 'ب' if c.isalpha() and not c.isascii() else c for c in t)
whole=sys.argv[1:2]==['all']; net=load(); out=[]
for f in sorted(glob.glob('work/pages/*.json')) if whole else [f'work/pages/{n}.json' for n in ('zanan-20','najm-140','journal-0')]:
    ps=json.load(open(f))[:None if whole else 6]
    for p in ps:
        p['rules']=[[round(v,4) for v in r] for r in p['rules']]
        for l in p['lines']: l['text']=l['text'] if whole else hide(l['text'])
    out.append(dict(book=f[11:-5],pages=[dict(page=p['page'],w=p['w'],h=p['h'],rules=p['rules'],lines=[dict(box=l['box'],text=l['text']) for l in prep(p)['L']],facts=np.round(x,4).tolist(),kinds=[int(c) for c in answer(net,x)]) for p,x in zip(ps,feats(ps))]))
json.dump(out,open(sys.argv[2] if whole else '../app/src/test/resources/cleaner-answers.json','w'),ensure_ascii=False,separators=(',',':'))
