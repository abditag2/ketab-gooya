#!/usr/bin/env python3
"""Makes the sample book that comes with the app from app/src/main/assets/sample/source.txt. Needs the models and `pip install av` (AAC).
Run it again when the voice changes:  python scripts/make_sample_book.py "TITLE" """
import json, os, subprocess, sys, tempfile
import av, numpy as np
os.chdir(os.path.dirname(os.path.abspath(__file__)) + '/..'); to = 'app/src/main/assets/sample'; chapters = []
with tempfile.TemporaryDirectory() as t:
    subprocess.run([os.environ.get('GRADLE', './gradlew'), '-q', '--console=plain', ':app:testDebugUnitTest', '--tests', '*SampleBook*'], env={**os.environ, 'SAMPLE_BOOK_OUT': t}, check=True)
    for line in open(t + '/titles.tsv'):
        name, title = line.rstrip('\n').split('\t'); x = np.fromfile(f'{t}/{name}.pcm', '<i2')
        with av.open(f'{to}/audio/{name}.m4a', 'w', format='mp4') as f:
            s = f.add_stream('aac', rate=24000, layout='mono'); s.codec_context.bit_rate = 64000
            for i in range(0, len(x), 1024):
                a = av.AudioFrame.from_ndarray(x[None, i:i + 1024], format='s16', layout='mono'); a.sample_rate = 24000; a.pts = i
                f.mux(s.encode(a))
            f.mux(s.encode(None))
        open(f'{to}/audio/{name}.txt', 'w').write(open(f'{t}/{name}.txt').read())
        chapters.append(dict(title=title, seconds=len(x) / 24000, ready=True))
json.dump(dict(title=sys.argv[1], kind='txt', stage='DONE', progress=1.0, error='', chapters=chapters), open(to + '/book.json', 'w'), ensure_ascii=False)
print(chapters, sum(os.path.getsize(f'{to}/audio/{f}') for f in os.listdir(to + '/audio')) >> 10, 'KB')
