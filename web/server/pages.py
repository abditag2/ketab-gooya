"""Draws the pages of a PDF for the maker, with pdfium as on Android. Started by it: pages.py BOOK.pdf

Writes the number of pages (-1 not readable, -2 password). Then for a line "PAGE" its size in whole points,
and for a line "PAGE WIDTH HEIGHT" the page stretched over that many pixels, as BGRA bytes.
"""
import sys

import pypdfium2 as pdfium
import pypdfium2.raw as raw

out = sys.stdout.buffer


def say(*numbers):
    for n in numbers:
        out.write(int(n).to_bytes(4, "big", signed=True))


try:
    pdf = pdfium.PdfDocument(sys.argv[1])
    say(len(pdf))
except pdfium.PdfiumError as e:
    say(-2 if "assword" in str(e) else -1)
    sys.exit()
out.flush()
for line in sys.stdin:
    index, *size = map(int, line.split())
    page = pdf[index]
    if size:
        w, h = size
        bitmap = pdfium.PdfBitmap.new_native(w, h, raw.FPDFBitmap_BGRA)
        raw.FPDFBitmap_FillRect(bitmap, 0, 0, w, h, 0xFFFFFFFF)
        raw.FPDF_RenderPageBitmap(bitmap, page, 0, 0, w, h, 0, raw.FPDF_ANNOT)
        data = memoryview(bitmap.buffer).cast("B")
        for row in range(h):
            out.write(data[row * bitmap.stride : row * bitmap.stride + w * 4])
        bitmap.close()
    else:
        say(*page.get_size())
    page.close()
    out.flush()
