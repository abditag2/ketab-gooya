"""Reads the marked pages of the books with ketab-ocr: work/pdf -> work/pages (lines) and work/pictures (small pictures).

python read.py NAME...     needs ketab-ocr and its models, see README.md; about a second a page
python read.py --stamped   reads the test PDFs that stamp.py made"""
import csv,json,os,sys
def windows(name):
    b=next(b for b in csv.DictReader(open('books.csv')) if b['name']==name); return [f'{name}-{s}' for s in b['first_pages'].split()]
def models(d="../app/src/main/assets/models"):  # the app's own: scripts/fetch_models.sh
    from ketab_ocr.ocr import KetabOCR
    from ketab_ocr.book.layout.analyze import Models
    from ketab_ocr.book.models.couplets import CoupletModel
    from ketab_ocr.book.models.english import EnglishReader
    from ketab_ocr.book.models.text_lines import TextLineDetector
    class NoLayout:  # its page-layout model is too big for a phone, and the network does better
        def detect(self,g): return []
    k=dict(threads=os.cpu_count()//2 or 1)
    return Models(reader=KetabOCR(f'{d}/ocr_reader.onnx',**k),lines=TextLineDetector(f'{d}/ocr_lines.onnx',**k),layout=NoLayout(),couplets=CoupletModel(f'{d}/ocr_couplets.onnx',**k),english=EnglishReader(f'{d}/ocr_english.onnx',**k))
def read(m,pdf,first,count,name,out='work/pages'):
    import numpy as np,pypdfium2
    from ketab_ocr.book.layout.analyze import analyze_page
    from printed_lines import seps
    os.makedirs(out,exist_ok=True); os.makedirs('work/pictures',exist_ok=True); d=pypdfium2.PdfDocument(pdf); P=[]
    for i in range(first,min(first+count,len(d))):
        im=d[i].render(scale=1240/d[i].get_size()[0]).to_pil().convert('RGB'); L=analyze_page(m,'x',im,None).page.lines
        P.append(dict(page=i,w=im.width,h=im.height,rules=[list(map(float,s)) for s in seps(np.asarray(im.convert('L')))],lines=[dict(box=list(map(int,l.box)),text=l.text,rule=str(l.role)) for l in L]))
        im.resize((620,int(620*im.height/im.width))).save(f"work/pictures/{name.rsplit('-',1)[0]}-{i}.jpg",quality=70)
    json.dump(P,open(f'{out}/{name}.json','w'),ensure_ascii=False)
if __name__=='__main__':
    m=models()
    if sys.argv[1:]==['--stamped']:
        for n in range(12): read(m,f'work/stamped/s{n}.pdf',0,99,f's{n}-0','work/stamped')
    else:
        for b in sys.argv[1:]:
            for n in windows(b): read(m,f'work/pdf/{b}.pdf',int(n.rsplit('-',1)[1]),12,n)
