"""Fetches the books of books.csv into work/pdf, from where their publishers and archives offer them.  python download.py [NAME...]"""
import csv,hashlib,json,os,sys,urllib.parse,urllib.request
def get(u): return urllib.request.urlopen(urllib.request.Request(u,headers={'User-Agent':'ketab-gooya-cleaner'}),timeout=60)
def link(s):
    """the PDF behind a page of archive.org or Wikimedia Commons"""
    if 'archive.org/details/' in s:
        i=s.rsplit('/',1)[1]; F=[f for f in json.load(get(f'https://archive.org/metadata/{i}/files'))['result'] if f['name'].lower().endswith('.pdf') and not f['name'].endswith('_text.pdf')]
        return f'https://archive.org/download/{i}/'+urllib.parse.quote(max(F,key=lambda f:int(f.get('size',0)))['name'])
    if '/wiki/File:' in s:
        q=urllib.parse.urlencode(dict(action='query',prop='imageinfo',iiprop='url',format='json',titles='File:'+s.split('File:',1)[1]))
        return next(iter(json.load(get('https://commons.wikimedia.org/w/api.php?'+q))['query']['pages'].values()))['imageinfo'][0]['url']
    return s
os.makedirs('work/pdf',exist_ok=True)
for b in csv.DictReader(open('books.csv')):
    f=f"work/pdf/{b['name']}.pdf"
    if sys.argv[1:] and b['name'] not in sys.argv[1:] or os.path.exists(f): continue
    try: d=get(link(b['source'])).read()
    except Exception as e: print(b['name'],'not fetched:',e); continue
    if d[:4]!=b'%PDF': print(b['name'],'is no PDF any more'); continue
    open(f,'wb').write(d); print(b['name'],len(d)>>20,'MB','' if hashlib.sha256(d).hexdigest()==b['sha256'] else 'differs from the file the labels were made on')
