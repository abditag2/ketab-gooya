import Foundation

/// An 8-bit gray picture, row by row: what the Android app keeps in an OpenCV `Mat`.
struct Gray {
  let width: Int
  let height: Int
  var data: [UInt8]

  init(_ width: Int, _ height: Int, _ data: [UInt8]) {
    self.width = width
    self.height = height
    self.data = data
  }

  init(_ width: Int, _ height: Int, fill: UInt8 = 0) {
    self.init(width, height, [UInt8](repeating: fill, count: max(0, width * height)))
  }

  subscript(x: Int, y: Int) -> Int { Int(data[y * width + x]) }

  /// The part from (x0, y0) up to (x1, y1), as a picture of its own.
  func crop(_ x0: Int, _ y0: Int, _ x1: Int, _ y1: Int) -> Gray {
    let w = max(0, x1 - x0)
    let h = max(0, y1 - y0)
    var out = [UInt8]()
    out.reserveCapacity(w * h)
    if w > 0 {
      for y in until(y0, y1) { out += data[(y * width + x0)..<(y * width + x1)] }
    }
    return Gray(w, h, out)
  }

  /// With a frame of its own edge pixels around it (OpenCV's copyMakeBorder with BORDER_REPLICATE).
  func framed(_ margin: Int) -> Gray {
    if width == 0 || height == 0 { return self }
    let w = width + 2 * margin
    var out = [UInt8]()
    out.reserveCapacity(w * (height + 2 * margin))
    for y in -margin..<(height + margin) {
      let row = min(max(y, 0), height - 1) * width
      out += [UInt8](repeating: data[row], count: margin)
      out += data[row..<(row + width)]
      out += [UInt8](repeating: data[row + width - 1], count: margin)
    }
    return Gray(w, height + 2 * margin, out)
  }

  /// With a frame of one gray around it (OpenCV's copyMakeBorder with a constant).
  func framed(_ top: Int, _ bottom: Int, _ left: Int, _ right: Int, _ value: UInt8) -> Gray {
    let w = width + left + right
    var out = [UInt8](repeating: value, count: w * (height + top + bottom))
    for y in 0..<height {
      out.replaceSubrange(((y + top) * w + left)..<((y + top) * w + left + width), with: data[(y * width)..<((y + 1) * width)])
    }
    return Gray(w, height + top + bottom, out)
  }
}

/// The picture operations of OpenCV that the Android app uses, written out for gray pictures. Each follows what OpenCV
/// documents for it, so that the models see pages as they do on Android; the last bit of a pixel may differ.
enum Img {
  /// A number as a pixel, to the nearest whole one and kept between 0 and 255 (OpenCV's saturate_cast).
  static func pixel(_ v: Float) -> UInt8 { cut(v.rounded(.toNearestOrEven)) }

  /// A number as a pixel, what is after the point dropped, and kept between 0 and 255 (numpy's clip and cast).
  static func cut(_ v: Float) -> UInt8 {
    if !(v > 0) { return 0 }
    if v >= 255 { return 255 }
    return UInt8(v)
  }

  /// The threshold of Otsu's method: the gray that best parts dark from light (OpenCV's THRESH_OTSU).
  static func otsu(_ pixels: [UInt8]) -> Double {
    let hist = histogram(pixels)
    let scale = 1.0 / Double(max(1, pixels.count))
    var mu = 0.0
    for i in 0..<256 { mu += Double(i) * Double(hist[i]) }
    mu *= scale
    var mu1 = 0.0
    var q1 = 0.0
    var best = 0.0
    var value = 0.0
    let tiny = Double(Float.ulpOfOne)
    for i in 0..<256 {
      let p = Double(hist[i]) * scale
      mu1 *= q1
      q1 += p
      let q2 = 1.0 - q1
      if min(q1, q2) < tiny || max(q1, q2) > 1.0 - tiny { continue }
      mu1 = (mu1 + Double(i) * p) / q1
      let mu2 = (mu - q1 * mu1) / q2
      let sigma = q1 * q2 * (mu1 - mu2) * (mu1 - mu2)
      if sigma > best {
        best = sigma
        value = Double(i)
      }
    }
    return value
  }

  /// The median of each pixel and its eight neighbours; the edge pixels are repeated outwards (medianBlur, size 3).
  static func medianBlur3(_ g: Gray) -> Gray {
    let w = g.width
    let h = g.height
    if w == 0 || h == 0 { return g }
    var out = [UInt8](repeating: 0, count: w * h)
    g.data.withUnsafeBufferPointer { s in
      out.withUnsafeMutableBufferPointer { o in
        var y = 0
        while y < h {
          let r0 = (y > 0 ? y - 1 : 0) * w
          let r1 = y * w
          let r2 = (y < h - 1 ? y + 1 : y) * w
          var x = 0
          while x < w {
            let xa = x > 0 ? x - 1 : 0
            let xb = x < w - 1 ? x + 1 : x
            var p0 = s[r0 + xa], p1 = s[r0 + x], p2 = s[r0 + xb]
            var p3 = s[r1 + xa], p4 = s[r1 + x], p5 = s[r1 + xb]
            var p6 = s[r2 + xa], p7 = s[r2 + x], p8 = s[r2 + xb]
            var t: UInt8
            // the sorting network for nine values that OpenCV uses
            if p1 > p2 { t = p1; p1 = p2; p2 = t }
            if p4 > p5 { t = p4; p4 = p5; p5 = t }
            if p7 > p8 { t = p7; p7 = p8; p8 = t }
            if p0 > p1 { t = p0; p0 = p1; p1 = t }
            if p3 > p4 { t = p3; p3 = p4; p4 = t }
            if p6 > p7 { t = p6; p6 = p7; p7 = t }
            if p1 > p2 { t = p1; p1 = p2; p2 = t }
            if p4 > p5 { t = p4; p4 = p5; p5 = t }
            if p7 > p8 { t = p7; p7 = p8; p8 = t }
            if p0 > p3 { t = p0; p0 = p3; p3 = t }
            if p5 > p8 { t = p5; p5 = p8; p8 = t }
            if p4 > p7 { t = p4; p4 = p7; p7 = t }
            if p3 > p6 { t = p3; p3 = p6; p6 = t }
            if p1 > p4 { t = p1; p1 = p4; p4 = t }
            if p2 > p5 { t = p2; p2 = p5; p5 = t }
            if p4 > p7 { t = p4; p4 = p7; p7 = t }
            if p4 > p2 { t = p4; p4 = p2; p2 = t }
            if p6 > p4 { t = p6; p6 = p4; p4 = t }
            if p4 > p2 { t = p4; p4 = p2; p2 = t }
            o[r1 + x] = p4
            x += 1
          }
          y += 1
        }
      }
    }
    return Gray(w, h, out)
  }

  /// An index past the edge of a row of `n`, mirrored back in without repeating the edge (OpenCV's BORDER_REFLECT_101).
  static func mirrored(_ index: Int, _ n: Int) -> Int {
    if n <= 1 { return 0 }
    var i = index
    let far = 2 * (n - 1)
    while i < 0 || i >= n {
      if i < 0 { i = -i } else { i = far - i }
    }
    return i
  }

  /// The mean of the k x k pixels around each pixel (OpenCV's blur); k is odd.
  static func blur(_ g: Gray, _ k: Int) -> Gray {
    let w = g.width
    let h = g.height
    if w == 0 || h == 0 || k <= 1 { return g }
    let r = k / 2
    var rows = [Int](repeating: 0, count: w * h)  // the sums of k pixels across
    var out = [UInt8](repeating: 0, count: w * h)
    let add = (0..<w).map { mirrored($0 + r, w) }
    let drop = (0..<w).map { mirrored($0 - r - 1, w) }
    g.data.withUnsafeBufferPointer { s in
      rows.withUnsafeMutableBufferPointer { sums in
        var y = 0
        while y < h {
          let row = y * w
          var sum = 0
          for d in -r...r { sum += Int(s[row + mirrored(d, w)]) }
          sums[row] = sum
          var x = 1
          while x < w {
            sum += Int(s[row + add[x]]) - Int(s[row + drop[x]])
            sums[row + x] = sum
            x += 1
          }
          y += 1
        }
      }
    }
    var column = [Int](repeating: 0, count: w)
    for d in -r...r {
      let row = mirrored(d, h) * w
      for x in 0..<w { column[x] += rows[row + x] }
    }
    let scale: Double = 1.0 / Double(k * k)
    rows.withUnsafeBufferPointer { sums in
      out.withUnsafeMutableBufferPointer { o in
        column.withUnsafeMutableBufferPointer { c in
          var y = 0
          while y < h {
            var x = 0
            while x < w {
              let mean: Double = Double(c[x]) * scale
              o[y * w + x] = pixel(Float(mean))
              x += 1
            }
            if y + 1 < h {
              let next = mirrored(y + 1 + r, h) * w
              let last = mirrored(y - r, h) * w
              x = 0
              while x < w {
                c[x] += sums[next + x] - sums[last + x]
                x += 1
              }
            }
            y += 1
          }
        }
      }
    }
    return Gray(w, h, out)
  }

  /// How many old pixels make a new one, computed as OpenCV does.
  private static func shrink(_ from: Int, _ to: Int) -> Double { 1.0 / (Double(to) / Double(from)) }

  /// The source pixels each new pixel is made of, and their weights, when a row of `from` pixels shrinks to `to`
  /// (OpenCV's INTER_AREA: every new pixel is the mean of the part of the row it covers).
  private static func areaWeights(_ from: Int, _ to: Int) -> [(to: Int, from: Int, weight: Float)] {
    let scale = shrink(from, to)
    var out: [(to: Int, from: Int, weight: Float)] = []
    for d in 0..<to {
      let f1 = Double(d) * scale
      let f2 = f1 + scale
      let cell = min(scale, Double(from) - f1)
      var s2 = min(Int(f2.rounded(.down)), from - 1)
      let s1 = min(Int(f1.rounded(.up)), s2)
      if Double(s1) - f1 > 1e-3 { out.append((d, s1 - 1, Float((Double(s1) - f1) / cell))) }
      for s in until(s1, s2) { out.append((d, s, Float(1.0 / cell))) }
      if f2 - Double(s2) > 1e-3 {
        s2 = min(s2, from - 1)
        out.append((d, s2, Float(min(min(f2 - Double(s2), 1.0), cell) / cell)))
      }
    }
    return out
  }

  /// Another size, as OpenCV's resize with INTER_AREA: the mean of the covered pixels when the picture shrinks both
  /// ways, and otherwise between the two nearest pixels.
  static func resizeArea(_ g: Gray, _ width: Int, _ height: Int) -> Gray {
    if g.width == width && g.height == height { return g }
    if g.width == 0 || g.height == 0 || width <= 0 || height <= 0 { return Gray(max(0, width), max(0, height)) }
    if g.width < width || g.height < height { return resizeLinear(g, width, height, area: true) }
    let sw = g.width
    let sh = g.height
    let nx = shrink(sw, width)
    let ny = shrink(sh, height)
    if abs(nx - nx.rounded()) < Double.ulpOfOne && abs(ny - ny.rounded()) < Double.ulpOfOne {
      return resizeBlocks(g, width, height, Int(nx.rounded()), Int(ny.rounded()))
    }
    let across = areaWeights(sw, width)
    let down = areaWeights(sh, height)
    var mid = [Float](repeating: 0, count: width * sh)
    var sums = [Float](repeating: 0, count: width * height)
    var out = [UInt8](repeating: 0, count: width * height)
    g.data.withUnsafeBufferPointer { s in
      mid.withUnsafeMutableBufferPointer { m in
        across.withUnsafeBufferPointer { taps in
          var y = 0
          while y < sh {
            var k = 0
            while k < taps.count {
              let t = taps[k]
              m[y * width + t.to] += Float(s[y * sw + t.from]) * t.weight
              k += 1
            }
            y += 1
          }
        }
      }
    }
    mid.withUnsafeBufferPointer { m in
      sums.withUnsafeMutableBufferPointer { o in
        for t in down {
          var x = 0
          while x < width {
            o[t.to * width + x] += m[t.from * width + x] * t.weight
            x += 1
          }
        }
      }
    }
    for i in out.indices { out[i] = pixel(sums[i]) }
    return Gray(width, height, out)
  }

  /// A picture shrunk a whole number of times each way: every new pixel is the mean of a block of old ones.
  private static func resizeBlocks(_ g: Gray, _ width: Int, _ height: Int, _ nx: Int, _ ny: Int) -> Gray {
    var out = [UInt8](repeating: 0, count: width * height)
    let scale: Float = 1 / Float(nx * ny)
    let quarters = nx == 2 && ny == 2
    let sw = g.width
    for y in 0..<height {
      for x in 0..<width {
        var sum = 0
        for dy in 0..<ny {
          let row = (y * ny + dy) * sw + x * nx
          for dx in 0..<nx { sum += Int(g.data[row + dx]) }
        }
        if quarters {
          let mean: Int = (sum + 2) / 4
          out[y * width + x] = UInt8(mean)
        } else {
          out[y * width + x] = pixel(Float(sum) * scale)
        }
      }
    }
    return Gray(width, height, out)
  }

  /// Where a new pixel lies between two old ones, in parts of 2048 as OpenCV counts. Along a row (`clamp`) a pixel past
  /// the edge is the edge pixel alone; down the rows OpenCV keeps both weights and repeats the edge row.
  private static func linearWeights(_ from: Int, _ to: Int, _ area: Bool, _ clamp: Bool) -> [(first: Int, second: Int, a: Int, b: Int)] {
    let inverse = Double(to) / Double(from)
    let scale = 1.0 / inverse
    return (0..<to).map { d -> (first: Int, second: Int, a: Int, b: Int) in
      var s: Int
      var f: Float
      if area {
        s = Int((Double(d) * scale).rounded(.down))
        f = Float(Double(d + 1) - Double(s + 1) * inverse)
        f = f <= 0 ? 0 : f - f.rounded(.down)
      } else {
        f = Float((Double(d) + 0.5) * scale - 0.5)
        s = Int(f.rounded(.down))
        f -= Float(s)
      }
      if clamp && s < 0 {
        f = 0
        s = 0
      }
      if clamp && s >= from - 1 {
        f = 0
        s = from - 1
      }
      let b = Int((f * 2048).rounded(.toNearestOrEven))
      let a = Int(((1 - f) * 2048).rounded(.toNearestOrEven))
      return (min(max(s, 0), from - 1), min(max(s + 1, 0), from - 1), a, b)
    }
  }

  /// Another size, between the two nearest pixels each way (OpenCV's resize with INTER_LINEAR, in its whole numbers).
  static func resizeLinear(_ g: Gray, _ width: Int, _ height: Int, area: Bool = false) -> Gray {
    if g.width == width && g.height == height { return g }
    if g.width == 0 || g.height == 0 || width <= 0 || height <= 0 { return Gray(max(0, width), max(0, height)) }
    let sw = g.width
    let sh = g.height
    if !area && sw == 2 * width && sh == 2 * height { return resizeBlocks(g, width, height, 2, 2) }  // as OpenCV does
    let xs = linearWeights(sw, width, area, true)
    let ys = linearWeights(sh, height, area, false)
    var rows = [Int](repeating: 0, count: width * sh)  // every old row at its new width, times 2048
    var out = [UInt8](repeating: 0, count: width * height)
    g.data.withUnsafeBufferPointer { s in
      rows.withUnsafeMutableBufferPointer { m in
        xs.withUnsafeBufferPointer { taps in
          var y = 0
          while y < sh {
            var x = 0
            while x < width {
              let t = taps[x]
              let left: Int = Int(s[y * sw + t.first]) * t.a
              let right: Int = Int(s[y * sw + t.second]) * t.b
              m[y * width + x] = left + right
              x += 1
            }
            y += 1
          }
        }
      }
    }
    rows.withUnsafeBufferPointer { m in
      out.withUnsafeMutableBufferPointer { o in
        var y = 0
        while y < height {
          let t = ys[y]
          let r0 = t.first * width
          let r1 = t.second * width
          var x = 0
          while x < width {
            // whole numbers only, as OpenCV: the rows hold values times 2048, the weights are parts of 2048
            let top: Int = (t.a * (m[r0 + x] / 16)) / 65536
            let bottom: Int = (t.b * (m[r1 + x] / 16)) / 65536
            let v: Int = (top + bottom + 2) / 4
            o[y * width + x] = UInt8(min(255, max(0, v)))
            x += 1
          }
          y += 1
        }
      }
    }
    return Gray(width, height, out)
  }

  /// For a picture of 0 and 1: 1 where any (`all` false) or every (`all` true) pixel of the kw x kh window around a
  /// pixel is 1. What lies outside the picture does not count, as in OpenCV's dilate and erode.
  private static func window(_ mask: [UInt8], _ w: Int, _ h: Int, _ kw: Int, _ kh: Int, _ all: Bool) -> [UInt8] {
    var out = mask
    var sums = [Int](repeating: 0, count: max(w, h) + 1)
    let rx = kw / 2
    let ry = kh / 2
    if kw > 1 {
      for y in 0..<h {
        for x in 0..<w { sums[x + 1] = sums[x] + Int(mask[y * w + x]) }
        for x in 0..<w {
          let lo = max(0, x - rx)
          let hi = min(w - 1, x + rx)
          let n = sums[hi + 1] - sums[lo]
          let on: Bool = all ? n == hi - lo + 1 : n > 0
          out[y * w + x] = on ? 1 : 0
        }
      }
    }
    if kh > 1 {
      let across = out
      for x in 0..<w {
        for y in 0..<h { sums[y + 1] = sums[y] + Int(across[y * w + x]) }
        for y in 0..<h {
          let lo = max(0, y - ry)
          let hi = min(h - 1, y + ry)
          let n = sums[hi + 1] - sums[lo]
          let on: Bool = all ? n == hi - lo + 1 : n > 0
          out[y * w + x] = on ? 1 : 0
        }
      }
    }
    return out
  }

  static func dilate(_ mask: [UInt8], _ w: Int, _ h: Int, _ kw: Int, _ kh: Int) -> [UInt8] { window(mask, w, h, kw, kh, false) }
  static func erode(_ mask: [UInt8], _ w: Int, _ h: Int, _ kw: Int, _ kh: Int) -> [UInt8] { window(mask, w, h, kw, kh, true) }

  /// The connected parts of a mask, pixels touching also at their corners: a label for each pixel (0 where the mask
  /// is false, then 1, 2, ...) and the number of labels with the 0 (OpenCV's connectedComponents).
  static func components(_ mask: [Bool], _ w: Int, _ h: Int) -> (labels: [Int32], count: Int) {
    var labels = [Int32](repeating: 0, count: w * h)
    var next: Int32 = 1
    var stack: [Int] = []
    mask.withUnsafeBufferPointer { m in
      labels.withUnsafeMutableBufferPointer { l in
        var start = 0
        while start < w * h {
          if m[start] && l[start] == 0 {
            l[start] = next
            stack.append(start)
            while let p = stack.popLast() {
              let x = p % w
              let y = p / w
              let x0 = x > 0 ? x - 1 : x
              let x1 = x < w - 1 ? x + 1 : x
              var ny = y > 0 ? y - 1 : y
              let y1 = y < h - 1 ? y + 1 : y
              while ny <= y1 {
                var q = ny * w + x0
                let end = ny * w + x1
                while q <= end {
                  if m[q] && l[q] == 0 {
                    l[q] = next
                    stack.append(q)
                  }
                  q += 1
                }
                ny += 1
              }
            }
            next += 1
          }
          start += 1
        }
      }
    }
    return (labels, Int(next))
  }

  /// The smallest upright box around each label but 0: x, y, width, height (the stats of connectedComponentsWithStats).
  static func boxes(_ labels: [Int32], _ count: Int, _ w: Int, _ h: Int) -> [[Int]] {
    var out = [[Int]](repeating: [w, h, -1, -1], count: max(0, count - 1))  // x0, y0, x1, y1
    for y in 0..<h {
      for x in 0..<w {
        let k = Int(labels[y * w + x]) - 1
        if k < 0 { continue }
        if x < out[k][0] { out[k][0] = x }
        if y < out[k][1] { out[k][1] = y }
        if x > out[k][2] { out[k][2] = x }
        if y > out[k][3] { out[k][3] = y }
      }
    }
    return out.map { [$0[0], $0[1], $0[2] - $0[0] + 1, $0[3] - $0[1] + 1] }
  }

  // the eight neighbours of a pixel, clockwise on the screen from the one to its right: (dx, dy)
  private static let AROUND = [(1, 0), (1, 1), (0, 1), (-1, 1), (-1, 0), (-1, -1), (0, -1), (1, -1)]

  /// The outlines of the parts of a mask, outer edges and the edges of holes alike, each as its pixels (x, y): OpenCV's
  /// findContours with RETR_LIST, by the border following of Suzuki and Abe. Every pixel of an outline is given, not
  /// only its corners, and the outline found last comes first, as OpenCV gives them.
  static func contours(_ mask: [Bool], _ w: Int, _ h: Int) -> [[(Int, Int)]] {
    if w == 0 || h == 0 { return [] }
    let W = w + 2  // a frame of nothing around the picture
    var f = [Int32](repeating: 0, count: W * (h + 2))
    for y in 0..<h {
      for x in 0..<w where mask[y * w + x] { f[(y + 1) * W + x + 1] = 1 }
    }
    let step = AROUND.map { $0.1 * W + $0.0 }
    var out: [[(Int, Int)]] = []
    var nbd: Int32 = 1
    for y in 1...h {
      for x in 1...w {
        let p = y * W + x
        var from = -1  // the direction to look from first
        if f[p] == 1 && f[p - 1] == 0 {
          from = 4
        } else if f[p] >= 1 && f[p + 1] == 0 {
          from = 0
        }
        if from < 0 { continue }
        nbd += 1
        var points = [(x - 1, y - 1)]
        // clockwise from there: the first pixel of the part
        var first = -1
        for k in 0..<8 where f[p + step[(from + k) % 8]] != 0 {
          first = (from + k) % 8
          break
        }
        if first < 0 {
          f[p] = -nbd
          out.append(points)
          continue
        }
        let p1 = p + step[first]
        var p2 = p1
        var p3 = p
        while true {
          // counterclockwise around p3, from the neighbour after p2
          var toP2 = 0
          for k in 0..<8 where p3 + step[k] == p2 { toP2 = k }
          var p4 = p3
          var rightWasEmpty = false
          for k in 1...8 {
            let d = (toP2 - k + 16) % 8
            let q = p3 + step[d]
            if f[q] != 0 {
              p4 = q
              break
            }
            if d == 0 { rightWasEmpty = true }
          }
          if rightWasEmpty {
            f[p3] = -nbd
          } else if f[p3] == 1 {
            f[p3] = nbd
          }
          if p4 == p && p3 == p1 { break }
          p2 = p3
          p3 = p4
          points.append((p3 % W - 1, p3 / W - 1))
        }
        out.append(points)
      }
    }
    return out.reversed()
  }

  /// The corners of the hull of some points, counterclockwise on paper (Andrew's chain).
  static func hull(_ points: [(Double, Double)]) -> [(Double, Double)] {
    let p = points.sorted { $0.0 < $1.0 || ($0.0 == $1.0 && $0.1 < $1.1) }
    if p.count < 3 { return p }
    func cross(_ o: (Double, Double), _ a: (Double, Double), _ b: (Double, Double)) -> Double {
      (a.0 - o.0) * (b.1 - o.1) - (a.1 - o.1) * (b.0 - o.0)
    }
    var lower: [(Double, Double)] = []
    for q in p {
      while lower.count >= 2 && cross(lower[lower.count - 2], lower[lower.count - 1], q) <= 0 { lower.removeLast() }
      lower.append(q)
    }
    var upper: [(Double, Double)] = []
    for q in p.reversed() {
      while upper.count >= 2 && cross(upper[upper.count - 2], upper[upper.count - 1], q) <= 0 { upper.removeLast() }
      upper.append(q)
    }
    return Array(lower.dropLast() + upper.dropLast())
  }

  /// The smallest rectangle, at any angle, around some points: its four corners and its two sides (OpenCV's
  /// minAreaRect and boxPoints). One side of it lies along a side of the hull.
  static func minAreaRect(_ points: [(Double, Double)]) -> (corners: [[Double]], width: Double, height: Double) {
    let hullPoints = hull(points)
    guard let first = hullPoints.first else { return ([], 0, 0) }
    if hullPoints.count == 1 { return ([[first.0, first.1], [first.0, first.1], [first.0, first.1], [first.0, first.1]], 0, 0) }
    var best: (corners: [[Double]], width: Double, height: Double) = ([], 0, 0)
    var least = Double.infinity
    for i in hullPoints.indices {
      let a = hullPoints[i]
      let b = hullPoints[(i + 1) % hullPoints.count]
      let length = ((b.0 - a.0) * (b.0 - a.0) + (b.1 - a.1) * (b.1 - a.1)).squareRoot()
      if length == 0 { continue }
      let ux = (b.0 - a.0) / length
      let uy = (b.1 - a.1) / length
      var u0 = Double.infinity, u1 = -Double.infinity, v0 = Double.infinity, v1 = -Double.infinity
      for q in hullPoints {
        let u = q.0 * ux + q.1 * uy
        let v = -q.0 * uy + q.1 * ux
        u0 = min(u0, u)
        u1 = max(u1, u)
        v0 = min(v0, v)
        v1 = max(v1, v)
      }
      let size = (u1 - u0) * (v1 - v0)
      if size < least {
        least = size
        let corners = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)].map { [$0.0 * ux - $0.1 * uy, $0.0 * uy + $0.1 * ux] }
        best = (corners, u1 - u0, v1 - v0)
      }
      if hullPoints.count == 2 { break }
    }
    return best
  }

  /// The area inside a closed line through some points.
  static func area(_ p: [[Double]]) -> Double {
    var a = 0.0
    for i in p.indices {
      let q = p[(i + 1) % p.count]
      a += p[i][0] * q[1] - q[0] * p[i][1]
    }
    return abs(a) / 2
  }

  /// The length of a closed line through some points.
  static func perimeter(_ p: [[Double]]) -> Double {
    var sum = 0.0
    for i in p.indices {
      let q = p[(i + 1) % p.count]
      sum += ((q[0] - p[i][0]) * (q[0] - p[i][0]) + (q[1] - p[i][1]) * (q[1] - p[i][1])).squareRoot()
    }
    return sum
  }
}
