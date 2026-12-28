import Foundation

/// Grayscale closing (dilate, then erode) with OpenCV's elliptic structuring element, as
/// `morphologyEx(src, dst, MORPH_CLOSE, getStructuringElement(MORPH_ELLIPSE, (k, k)))` with its default border.
/// Ported from Kotlin to Swift; here it serves kernels of every size, and works on one core.
///
/// The ellipse is a stack of horizontal chords, kernel row dy spanning -c(dy)..c(dy). For each source row, the running
/// max over -c..c for every c comes from the one over -(c-1)..c-1 with one comparison per pixel; output row y takes,
/// for each dy, the chord's result from source row y + dy. Pixels outside the image are ignored, as OpenCV's default
/// morphology border does.
enum EllipseMorph {
  /// Chord half-widths of OpenCV's k x k ellipse, by OpenCV's own formula: index r + dy, for dy in -r..r.
  static func chords(_ k: Int) -> [Int] {
    let r = k / 2
    let inverse = r > 0 ? 1.0 / Double(r * r) : 0.0
    return (0..<k).map { i -> Int in
      let dy = i - r
      return toInt((Double(r) * (Double(r * r - dy * dy) * inverse).squareRoot()).rounded(.toNearestOrEven))
    }
  }

  static func close(_ src: Gray, _ k: Int) -> Gray {
    if src.width == 0 || src.height == 0 { return src }
    let chord = chords(k)
    let wide = apply(src.data, src.height, src.width, chord, true)
    return Gray(src.width, src.height, apply(wide, src.height, src.width, chord, false))
  }

  /// One dilation (max) or erosion (min) by the ellipse given as chord half-widths.
  private static func apply(_ src: [UInt8], _ h: Int, _ w: Int, _ chord: [Int], _ isMax: Bool) -> [UInt8] {
    let r = chord.count / 2
    let widest = chord.max() ?? 0
    var out = [UInt8](repeating: isMax ? 0 : 255, count: h * w)
    var cur = UnsafeMutablePointer<UInt8>.allocate(capacity: w)
    var next = UnsafeMutablePointer<UInt8>.allocate(capacity: w)
    defer {
      cur.deallocate()
      next.deallocate()
    }
    src.withUnsafeBufferPointer { s in
      out.withUnsafeMutableBufferPointer { o in
        for sy in 0..<h {
          // output rows y with |sy - y| <= r read this source row, with kernel row dy = sy - y
          let dyLo = sy - min(h - 1, sy + r)
          let dyHi = sy - max(0, sy - r)
          var need = 0
          for dy in dyLo...dyHi { need = max(need, chord[r + dy]) }
          var x = 0
          while x < w {
            cur[x] = s[sy * w + x]
            x += 1
          }
          var c = 0
          while true {
            for dy in dyLo...dyHi where chord[r + dy] == c {
              let at = (sy - dy) * w
              x = 0
              if isMax {
                while x < w {
                  if cur[x] > o[at + x] { o[at + x] = cur[x] }
                  x += 1
                }
              } else {
                while x < w {
                  if cur[x] < o[at + x] { o[at + x] = cur[x] }
                  x += 1
                }
              }
            }
            if c == need || c == widest { break }
            grow(cur, w, isMax, next)
            swap(&cur, &next)
            c += 1
          }
        }
      }
    }
    return out
  }

  /// From the running extreme over -c..c to the one over -c-1..c+1, inside the row.
  private static func grow(_ src: UnsafeMutablePointer<UInt8>, _ w: Int, _ isMax: Bool, _ dst: UnsafeMutablePointer<UInt8>) {
    if w == 1 {
      dst[0] = src[0]
      return
    }
    dst[0] = isMax ? max(src[0], src[1]) : min(src[0], src[1])
    var x = 1
    if isMax {
      while x < w - 1 {
        let a = src[x - 1], b = src[x], d = src[x + 1]
        dst[x] = a > b ? (a > d ? a : d) : (b > d ? b : d)
        x += 1
      }
    } else {
      while x < w - 1 {
        let a = src[x - 1], b = src[x], d = src[x + 1]
        dst[x] = a < b ? (a < d ? a : d) : (b < d ? b : d)
        x += 1
      }
    }
    dst[w - 1] = isMax ? max(src[w - 2], src[w - 1]) : min(src[w - 2], src[w - 1])
  }
}
