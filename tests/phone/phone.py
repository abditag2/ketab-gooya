"""Tries the app on a phone or a simulated phone, for people and for coding agents. Needs adb and a debug build of the app.

  phone.py install                  put the debug app on the phone
  phone.py add FILE [--pages 1-12]  give the app a book (PDF, EPUB, TXT); --pages takes a part of a PDF
  phone.py status                   every test book: stage, share made, chapters and their seconds
  phone.py wait NAME [--minutes 5]  wait until the book is made
  phone.py text NAME                what the app will say of the book
  phone.py check NAME FILE.txt      compare that with the right text; fails if anything is missing or too much
  phone.py audio NAME FOLDER        copy the sound files here
  phone.py see                      what is on the screen, with places;  phone.py tap WORDS   touch it
  phone.py screenshot FILE.png
  phone.py remove NAME              delete a test book (only books that this tool added)

NAME is the file's name without its ending. Test books are called test-NAME inside the app; the reader's own are left alone."""
import argparse, difflib, json, os, re, shutil, subprocess, sys, tempfile, time
ROOT = os.path.abspath(os.path.dirname(__file__) + '/../..')
APP = 'app.ketabgooya'
SDK = os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT') or os.path.expanduser('~/Android/Sdk')
ADB = shutil.which('adb') or SDK + '/platform-tools/adb'


def adb(*a, **k): return subprocess.run([ADB, *a], check=True, capture_output=True, timeout=k.pop('timeout', 60), **k).stdout
def inside(command, **k): return adb('shell', f"run-as {APP} sh -c '{command}'", **k)  # in the app's own folder
def folder(name):
    if not re.fullmatch(r'[\w-]+', name): sys.exit('a name may only have letters, digits, - and _')
    return f'files/books/test-{name}'
def start(): adb('shell', 'am', 'start', '-W', '-n', APP + '/.MainActivity')
def read(name, file): return json.loads(inside(f'cat {folder(name)}/{file}'))


def install():
    abi = adb('shell', 'getprop', 'ro.product.cpu.abi').decode().strip()
    adb('install', '-r', f'{ROOT}/app/build/outputs/apk/debug/app-{abi}-debug.apk', timeout=300)


def add(file, pages=None, voice='MANA'):
    name, kind = os.path.splitext(os.path.basename(file)); name = re.sub(r'[^\w-]', '-', name, flags=re.A); kind = kind[1:].lower()
    d = folder(name); data = open(file, 'rb').read()
    if pages:
        import io, pypdfium2
        a, b = map(int, pages.split('-')); whole = pypdfium2.PdfDocument(data); part = pypdfium2.PdfDocument.new(); out = io.BytesIO()
        part.import_pages(whole, list(range(a - 1, min(b, len(whole))))); part.save(out); data = out.getvalue()
    book = json.dumps(dict(title=name, kind=kind, voice=voice, stage='WAITING', progress=0.0, error='', chapters=[]))
    adb('shell', 'am', 'force-stop', APP)
    inside(f'rm -rf {d}; mkdir -p {d}')
    for f, content in ((f'source.{kind}', data), ('book.json', book.encode())): adb('exec-in', f"run-as {APP} sh -c 'cat > {d}/{f}'", input=content)
    start(); print(name)


def status():
    for d in inside('ls files/books').decode().split():
        if d.startswith('test-'):
            b = read(d[5:], 'book.json'); print(d[5:], b['stage'], [(c['title'], round(c['seconds'])) for c in b['chapters'] if c['ready']], b['error'])


def wait(name, minutes):
    end = time.time() + minutes * 60
    while time.time() < end:
        b = read(name, 'book.json')
        if b['stage'] in ('DONE', 'FAILED', 'STOPPED'): print(b['stage'], b['error']); return b['stage'] == 'DONE'
        time.sleep(3)
    print('not made in time:', b['stage']); return False


def lines(name):
    return [x for c in read(name, 'text/chapters.json')['chapters'] for x in c['text']]  # headings are in the text


def check(name, file):
    words = lambda s: re.findall(r'\w+', re.sub('[\u200c\u200f\u0640\u064b-\u0655]', '', s).translate(str.maketrans('يكۀة', 'یکهه')))
    want, got = [words(x) for x in open(file).read().splitlines() if x.strip()], [words(x) for x in lines(name)]
    a, b = sum(want, []), sum(got, []); m = difflib.SequenceMatcher(None, a, b, autojunk=False)
    for op, i, j, k, l in m.get_opcodes():
        if op != 'equal': print(f'{op}: should be "{" ".join(a[i:j])}", is "{" ".join(b[k:l])}"')
    ends = {len(sum(want[:i], [])) for i in range(1, len(want))}; at = {b: a for a, b in ((i + n, k + n) for i, k, size in m.get_matching_blocks() for n in range(size + 1))}
    for x in got[:-1]:
        at_end = len(sum(got[:got.index(x) + 1], []))
        if at.get(at_end) not in ends: print('paragraph ends too early after:', ' '.join(x[-5:]))
    same = m.ratio(); print(f'words alike: {same:.1%}; paragraphs: {len(got)}, should be {len(want)}')
    return same >= .99 and abs(len(want) - len(got)) <= 1  # one: a page that ends with a sentence may end the paragraph too


def screen():
    adb('shell', 'uiautomator', 'dump', '/sdcard/ketab-ui.xml'); x = adb('shell', 'cat', '/sdcard/ketab-ui.xml').decode(); adb('shell', 'rm', '/sdcard/ketab-ui.xml')
    for n in re.findall(r'<node [^>]*>', x):
        g = lambda k: (re.search(k + '="([^"]*)"', n) or [0, ''])[1]
        if g('text') or g('content-desc'): yield g('text') or g('content-desc'), list(map(int, re.findall(r'\d+', g('bounds'))))


def tap(words):
    for t, (x0, y0, x1, y1) in screen():
        if words in t: adb('shell', 'input', 'tap', str((x0 + x1) // 2), str((y0 + y1) // 2)); return True
    print('not on the screen:', words); return False


def audio(name, out):
    os.makedirs(out, exist_ok=True)
    for f in inside(f'ls {folder(name)}/audio').decode().split():
        if re.fullmatch(r'\d+\.m4a', f): open(f'{out}/{name}-{f}', 'wb').write(adb('exec-out', 'run-as', APP, 'cat', f'{folder(name)}/audio/{f}')); print(f'{out}/{name}-{f}')


p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
p.add_argument('what', choices='install add status wait text check audio see tap screenshot remove'.split()); p.add_argument('args', nargs='*')
p.add_argument('--pages'); p.add_argument('--voice', default='MANA', choices=['MANA', 'PARISA', 'ROYA', 'NEWS']); p.add_argument('--minutes', type=float, default=5)
o = p.parse_args(); ok = True
try:
    if o.what == 'install': install()
    elif o.what == 'add': add(o.args[0], o.pages, o.voice)
    elif o.what == 'status': status()
    elif o.what == 'wait': ok = wait(o.args[0], o.minutes)
    elif o.what == 'text': print('\n'.join(lines(o.args[0])))
    elif o.what == 'check': ok = check(*o.args)
    elif o.what == 'audio': audio(*o.args)
    elif o.what == 'see': [print(t, b) for t, b in screen()]
    elif o.what == 'tap': ok = tap(' '.join(o.args))
    elif o.what == 'screenshot': open(o.args[0], 'wb').write(adb('exec-out', 'screencap', '-p'))
    elif o.what == 'remove': adb('shell', 'am', 'force-stop', APP); inside(f'rm -r {folder(o.args[0])}'); start()
except subprocess.CalledProcessError as e: sys.exit((e.stderr or e.stdout).decode().strip() or str(e))
sys.exit(0 if ok else 1)
