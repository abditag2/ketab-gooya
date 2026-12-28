// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/ocr.py (Apache-2.0, https://github.com/iw4p/ketab-ocr).
// Modified: ported from Python to Kotlin, and ported from Kotlin to Swift. See NOTICE in the repository root.
import Foundation

/// Image preparation for the line reader, step for step as in ketab-ocr's `ocr.py` (same constants, the picture
/// operations of OpenCV as `Img` has them, numpy's float32 arithmetic and truncating casts).
enum Preprocess {
  static let MAX_WIDTH = 1600  // longer lines are squeezed to this width
  static let UNEVEN = 40.0  // paper brightness range that counts as uneven lighting
  static let INK_LEVEL = 0.5  // ink is darker than this point between the darkest ink and the paper
  static let GROW = 0.3  // how far (in line heights) stroke edges may widen the box
  static let FAINT = 100.0  // ink-to-paper range below which print counts as faint

  /// PIL's `convert("L")` of pixels of four bytes, red first: L = (19595 R + 38470 G + 7471 B + 0x8000) >> 16.
  static func toGray(_ rgbx: UnsafePointer<UInt8>, _ width: Int, _ height: Int, _ bytesPerRow: Int) -> Gray {
    var gray = [UInt8](repeating: 0, count: width * height)
    var at = 0
    for y in 0..<height {
      var p = rgbx + y * bytesPerRow
      for _ in 0..<width {
        let r: Int = 19595 * Int(p[0])
        let g: Int = 38470 * Int(p[1])
        let b: Int = 7471 * Int(p[2])
        let sum: Int = r + g + b + 0x8000
        let level: Int = sum / 65536
        gray[at] = UInt8(level)
        at += 1
        p += 4
      }
    }
    return Gray(width, height, gray)
  }

  /// The paper without the text: a wide closing (strokes are thinner than a third of the image) and a blur.
  private static func paper(_ gray: Gray) -> Gray {
    let k = max(3, (min(gray.height, gray.width) / 3) | 1)
    return Img.blur(EllipseMorph.close(gray, k), k)
  }

  private static func stretch(_ pixels: [UInt8]) -> [UInt8] {
    let hist = histogram(pixels)
    let lo = percentile(hist, pixels.count, 1.0)
    let hi = percentile(hist, pixels.count, 99.0)
    if hi - lo < 25 { return pixels }
    let loF = Float(lo)
    let scale = Float(255.0 / (hi - lo))
    return pixels.map { p -> UInt8 in
      let v: Float = (Float(p) - loF) * scale
      return Img.cut(v)
    }
  }

  private static func isDark(_ pixels: [UInt8]) -> Bool {
    let hist = histogram(pixels)
    let lo = percentile(hist, pixels.count, 1.0)
    let hi = percentile(hist, pixels.count, 99.0)
    if hi - lo < 25 { return false }
    let mid = (lo + hi) / 2
    var light = 0
    for v in 0..<256 where Double(v) > mid { light += hist[v] }
    return Double(light) / Double(pixels.count) < 0.5  // mostly dark: light text on dark
  }

  /// The part of the contrast both variants share (the costly paper estimate), computed once.
  private struct Prepared {
    let h: Int
    let w: Int
    let px: [UInt8]
    let paperPx: [UInt8]?
  }

  private static func prepareContrast(_ gray: Gray) -> Prepared {
    var px = gray.data
    if isDark(px) { px = px.map { 255 - $0 } }
    let both = min(gray.height, gray.width) >= 8 ? paper(Gray(gray.width, gray.height, px)).data : nil
    return Prepared(h: gray.height, w: gray.width, px: px, paperPx: both)
  }

  /// Dark text on light paper: light text on a dark background is inverted, uneven paper evened out, faint print
  /// stretched. `gentle` (the image the model reads) evens out and stretches only when the paper is uneven or the
  /// print faint; otherwise (the image used to find the lines) always does both.
  private static func finishContrast(_ p: Prepared, _ gentle: Bool) -> Gray {
    var px = p.px
    if let paperPx = p.paperPx {
      let hist = histogram(paperPx)
      let pLo = percentile(hist, paperPx.count, 5.0)
      let pHi = percentile(hist, paperPx.count, 95.0)
      if !gentle || pHi - pLo > UNEVEN {
        let src = px
        for i in src.indices {
          let under: Float = Float(max(paperPx[i], 1))
          let flat: Float = Float(src[i]) / under * 255
          px[i] = Img.cut(flat)
        }
      }
    }
    let hist = histogram(px)
    let lo = percentile(hist, px.count, 1.0)
    let hi = percentile(hist, px.count, 99.0)
    if !gentle || hi - lo < FAINT { px = stretch(px) }
    return Gray(p.w, p.h, px)
  }

  /// The parts of `mask` connected to a seed pixel; falls back to `seeds` when that would flood the image.
  private static func joined(_ mask: Mask, _ seeds: Mask) -> Mask {
    let found = Img.components(mask.data, mask.width, mask.height)
    if found.count <= 1 { return seeds }
    let labels = found.labels
    var keep = [Bool](repeating: false, count: found.count)
    for i in labels.indices where seeds.data[i] && mask.data[i] { keep[Int(labels[i])] = true }
    keep[0] = false
    var data = [Bool](repeating: false, count: labels.count)
    var count = 0
    for i in labels.indices where keep[Int(labels[i])] || seeds.data[i] {
      data[i] = true
      count += 1
    }
    if Double(count) / Double(labels.count) > 0.3 && count > 3 * max(1, seeds.count()) { return seeds }
    return Mask(mask.height, mask.width, data)
  }

  /// Cut each text line out of an image the way the training lines were cut (margins of about a fifth of the line
  /// height), after the contrast is put right. With `split` false only the tallest line is kept.
  static func lineCrops(_ gray: Gray, _ split: Bool = true) -> [Gray] {
    let prepared = min(gray.height, gray.width) < 4 ? nil : prepareContrast(gray)
    let g = prepared.map { finishContrast($0, false) } ?? gray
    let read = prepared.map { finishContrast($0, true) } ?? gray
    let height = g.height
    let width = g.width
    let gPx = g.data
    if min(height, width) < 4 || Int(gPx.max() ?? 0) - Int(gPx.min() ?? 0) < 25 { return [read] }
    let blurred = Img.medianBlur3(g)
    let bPx = blurred.data
    let otsu = Img.otsu(bPx)
    let lo = Double(bPx.min() ?? 0)  // the darkest ink, even when it is a tiny part
    let hi = percentile(histogram(bPx), bPx.count, 99.0)
    let strict = min(otsu, lo + INK_LEVEL * (hi - lo))
    let loose = min(otsu, lo + 0.8 * (hi - lo))
    var ink = Mask(height, width, bPx.map { Double($0) <= strict })  // the core of the strokes
    // the blur also removes strokes one pixel wide: take back those joined to a stroke it kept
    ink = joined(Mask(height, width, gPx.map { Double($0) <= strict }), ink)
    let soft = joined(Mask(height, width, gPx.map { Double($0) <= loose }), ink)  // edges, light marks
    var bands = Lines.textBands(ink)
    if bands.isEmpty { return [read] }
    if !split || bands.count == 1 {
      var tallest = bands[0]
      for band in bands where band[1] - band[0] > tallest[1] - tallest[0] { tallest = band }
      bands = [tallest]
    }
    var crops: [Gray] = []
    for (i, band) in bands.enumerated() {
      let top = band[0]
      let bottom = band[1]
      let cols = (0..<width).filter { ink.columnAny($0, top, bottom) }
      guard let firstCol = cols.first, let lastCol = cols.last else { continue }
      var th = bottom - top
      let up = i > 0 ? (bands[i - 1][1] + top) / 2 : 0
      let down = i + 1 < bands.count ? (bottom + bands[i + 1][0]) / 2 : height
      let grow = max(1, pyRound(GROW * Double(th)))
      var left = firstCol
      var right = lastCol + 1
      let need = max(1.0, 0.003 * Double(right - left))
      var t = top
      var b = bottom
      while t > max(up, top - grow) && Double(soft.rowCount(t - 1, left, right)) >= need { t -= 1 }
      while b < min(down, bottom + grow) && Double(soft.rowCount(b, left, right)) >= need { b += 1 }
      while left > max(0, firstCol - grow) && soft.columnAny(left - 1, t, b) { left -= 1 }
      while right < min(width, lastCol + 1 + grow) && soft.columnAny(right, t, b) { right += 1 }
      th = b - t
      let pv = max(2, pyRound(0.2 * Double(th)))
      let ph = max(2, pyRound(0.4 * Double(th)))
      crops.append(read.crop(max(0, left - ph), max(up, t - pv), min(width, right + ph), min(down, b + pv)))
    }
    return crops.isEmpty ? [read] : crops
  }

  /// Scale a crop to the model's line height: ink is 1, paper is 0. Returns the pixels row by row and the width.
  static func scaleToHeight(_ gray: Gray, _ lineHeight: Int) -> ([Float], Int) {
    let newWidth = max(8, min(MAX_WIDTH, pyRound(Double(gray.width) * Double(lineHeight) / Double(max(1, gray.height)))))
    let resized = Img.resizeArea(gray, newWidth, lineHeight)
    let ink: [Float] = resized.data.map { p -> Float in
      let v: Float = Float(p) / 255
      return 1 - v
    }
    return (ink, newWidth)
  }
}
