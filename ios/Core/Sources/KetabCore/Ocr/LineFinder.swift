// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/book/text_lines.py (Apache-2.0, https://github.com/iw4p/ketab-ocr),
// which follows PaddleX's DBNet pre/post-processing (Apache-2.0). The polygon offset follows Clipper's ClipperOffset
// (Boost Software License 1.0, as used through pyclipper).
// Modified: ported from Python to Kotlin, and ported from Kotlin to Swift. See NOTICE in the repository root.
import Foundation

/// Text line finder: PaddleOCR's PP-OCRv5 mobile detector (DBNet, `ocr_lines.onnx`) run with ONNX Runtime.
final class LineFinder {
  private let session: Model
  private static let INPUT = "x"  // the name of the model's only input

  private static let MEAN: [Float] = [0.485, 0.456, 0.406]
  private static let STD: [Float] = [0.229, 0.224, 0.225]
  static let SMALL = 160  // images less tall than this are enlarged to this height before detection...
  static let MAX_ZOOM = 4.0  // ...by at most this much
  static let MARGIN = 8  // pixels of edge added around a small image first, so lines touching its edge are found
  static let LONG_SIDE = 960
  static let THRESHOLD: Float = 0.3  // pixel probability that counts as text
  static let BOX_THRESHOLD = 0.6  // mean probability inside a box to keep it
  static let UNCLIP_RATIO = 1.5  // how far to grow the shrunk text kernel back
  static let MAX_CANDIDATES = 1000
  static let MIN_SIZE = 3.0

  init(_ session: Model) {
    self.session = session
  }

  /// `gray`: an 8-bit image. Returns line boxes in its pixels. Small images get a margin and are enlarged first
  /// (between the nearest pixels; the Android app does it with OpenCV's cubic resize).
  func detect(_ gray: Gray) throws -> [LineBox] {
    let height = gray.height
    let width = gray.width
    if height >= LineFinder.SMALL { return try detectRaw(gray) }
    if height == 0 || width == 0 { return [] }
    let margin = Double(LineFinder.MARGIN)
    let padded = gray.framed(LineFinder.MARGIN)
    let scale = min(LineFinder.MAX_ZOOM, Double(LineFinder.SMALL) / Double(padded.height))
    let big = scale > 1 ? Img.resizeLinear(padded, pyRound(Double(padded.width) * scale), pyRound(Double(padded.height) * scale)) : padded
    return try detectRaw(big).compactMap { b -> LineBox? in
      let x0 = max(0.0, b.x0 / scale - margin)
      let y0 = max(0.0, b.y0 / scale - margin)
      let x1 = min(Double(width), b.x1 / scale - margin)
      let y1 = min(Double(height), b.y1 / scale - margin)
      return x1 - x0 >= 2 && y1 - y0 >= 2 ? LineBox(x0: x0, y0: y0, x1: x1, y1: y1) : nil
    }
  }

  private func detectRaw(_ gray: Gray) throws -> [LineBox] {
    let (input, shape) = preprocess(gray)
    let result = try session.run([LineFinder.INPUT: Tensor.floats(input, shape)])
    guard let name = session.outputs.first, let out = result[name] else { throw Failure("the line finder gave no answer") }
    let outShape = out.shape  // [1, 1, H, W]
    if outShape.count != 4 { throw Failure("the line finder gave an answer of another shape") }
    return boxesFromMap(out.floats(), outShape[2], outShape[3], gray.width, gray.height).map { quad -> LineBox in
      let xs = quad.map { $0[0] }
      let ys = quad.map { $0[1] }
      return LineBox(x0: xs.min() ?? 0, y0: ys.min() ?? 0, x1: xs.max() ?? 0, y1: ys.max() ?? 0)
    }
  }

  /// Resize (long side at most 960, both sides multiples of 32), 3 channels, ImageNet normalisation; NCHW.
  private func preprocess(_ gray: Gray) -> ([Float], [Int]) {
    let h = gray.height
    let w = gray.width
    let ratio = max(h, w) > LineFinder.LONG_SIDE ? Double(LineFinder.LONG_SIDE) / Double(max(h, w)) : 1.0
    let rh = max(pyRound(Double(toInt(Double(h) * ratio)) / 32.0) * 32, 32)
    let rw = max(pyRound(Double(toInt(Double(w) * ratio)) / 32.0) * 32, 32)
    // the three colour channels of a gray image are equal, so resizing the gray image gives each of them
    let px = (rh != h || rw != w ? Img.resizeLinear(gray, rw, rh) : gray).data
    let plane = rh * rw
    var out = [Float](repeating: 0, count: 3 * plane)
    for c in 0..<3 {
      let mean = LineFinder.MEAN[c]
      let std = LineFinder.STD[c]
      let values: [Float] = (0..<256).map { (Float($0) / 255 - mean) / std }
      px.withUnsafeBufferPointer { p in
        out.withUnsafeMutableBufferPointer { o in
          values.withUnsafeBufferPointer { v in
            var i = 0
            while i < plane {
              o[c * plane + i] = v[Int(p[i])]
              i += 1
            }
          }
        }
      }
    }
    return (out, [1, 3, rh, rw])
  }

  /// DBNet post-processing: text-probability map -> quadrilaterals in image pixels.
  private func boxesFromMap(_ prob: [Float], _ ph: Int, _ pw: Int, _ width: Int, _ height: Int) -> [[[Double]]] {
    if prob.count < ph * pw { return [] }
    let mask = prob.map { $0 > LineFinder.THRESHOLD }
    let sx = Double(width) / Double(pw)
    let sy = Double(height) / Double(ph)
    var out: [[[Double]]] = []
    for contour in Img.contours(mask, pw, ph).prefix(LineFinder.MAX_CANDIDATES) {
      let (points, shortSide) = miniBox(contour.map { (Double($0.0), Double($0.1)) })
      if points.count != 4 || shortSide < LineFinder.MIN_SIZE || meanScore(prob, pw, ph, points) < LineFinder.BOX_THRESHOLD { continue }
      let back = miniBox(unclip(points, LineFinder.UNCLIP_RATIO))
      var grown = back.0
      if grown.count != 4 || back.1 < LineFinder.MIN_SIZE + 2 { continue }
      for k in grown.indices {
        grown[k][0] = Double(toInt(min(max((grown[k][0] * sx).rounded(.toNearestOrEven), 0.0), Double(width))))
        grown[k][1] = Double(toInt(min(max((grown[k][1] * sy).rounded(.toNearestOrEven), 0.0), Double(height))))
      }
      out.append(grown)
    }
    return out
  }

  /// Minimum-area rectangle, corners ordered top-left, top-right, bottom-right, bottom-left (float32 like cv2).
  private func miniBox(_ points: [(Double, Double)]) -> ([[Double]], Double) {
    let rect = Img.minAreaRect(points)
    if rect.corners.count != 4 { return ([], 0) }
    let p = rect.corners.map { [Double(Float($0[0])), Double(Float($0[1]))] }.sortedBy { $0[0] }
    let left = p[1][1] > p[0][1] ? (p[0], p[1]) : (p[1], p[0])  // (top, bottom)
    let right = p[3][1] > p[2][1] ? (p[2], p[3]) : (p[3], p[2])
    return ([left.0, right.0, right.1, left.1], min(rect.width, rect.height))
  }

  /// The mean probability inside a box: the pixels in it and on its edge count.
  private func meanScore(_ prob: [Float], _ w: Int, _ h: Int, _ box: [[Double]]) -> Double {
    let xs = box.map { $0[0] }
    let ys = box.map { $0[1] }
    let x0 = max(0, min(toInt((xs.min() ?? 0).rounded(.down)), w - 1))
    let x1 = max(0, min(toInt((xs.max() ?? 0).rounded(.up)), w - 1))
    let y0 = max(0, min(toInt((ys.min() ?? 0).rounded(.down)), h - 1))
    let y1 = max(0, min(toInt((ys.max() ?? 0).rounded(.up)), h - 1))
    let poly = box.map { (toInt($0[0] - Double(x0)) + x0, toInt($0[1] - Double(y0)) + y0) }
    var sum = 0.0
    var count = 0
    for y in through(y0, y1) {
      for x in through(x0, x1) {
        var plus = false
        var minus = false
        for k in 0..<4 {
          let a = poly[k]
          let b = poly[(k + 1) % 4]
          let cross = (b.0 - a.0) * (y - a.1) - (b.1 - a.1) * (x - a.0)
          if cross > 0 { plus = true }
          if cross < 0 { minus = true }
        }
        if plus && minus { continue }
        sum += Double(prob[y * w + x])
        count += 1
      }
    }
    return count > 0 ? sum / Double(count) : 0.0
  }

  /// Grow the shrunk text kernel back to the full line (DBNet's 'unclip'), as pyclipper's round offset does.
  private func unclip(_ box: [[Double]], _ ratio: Double) -> [(Double, Double)] {
    let around = Img.perimeter(box)
    if around <= 0 { return [] }
    let distance = Img.area(box) * ratio / around
    return Clipper.offsetRound(box.map { [toInt($0[0]), toInt($0[1])] }, distance).map { (Double($0[0]), Double($0[1])) }
  }
}

/// The part of Clipper 6 (ClipperOffset, round joins, one closed polygon) that DBNet's unclip uses.
enum Clipper {
  private static let ARC_TOLERANCE = 0.25

  private static func nearest(_ v: Double) -> Int { v < 0 ? toInt(v - 0.5) : toInt(v + 0.5) }

  private static func area(_ poly: [[Int]]) -> Double {
    var a = 0.0
    var j = poly.count - 1
    for i in poly.indices {
      a += (Double(poly[j][0]) + Double(poly[i][0])) * (Double(poly[j][1]) - Double(poly[i][1]))
      j = i
    }
    return -a * 0.5
  }

  static func offsetRound(_ points: [[Int]], _ delta: Double) -> [[Int]] {
    // clean up: drop repeated points (and a closing point equal to the first), orient positively
    var src: [[Int]] = []
    for (i, p) in points.enumerated() where i == 0 || p != points[i - 1] { src.append(p) }
    if src.count > 1 && src[0] == src[src.count - 1] { src.removeLast() }
    if src.count < 3 || delta <= 0 { return src }
    if area(src) < 0 { src.reverse() }

    var steps = Double.pi / acos(1 - ARC_TOLERANCE / abs(delta))
    if steps > abs(delta) * Double.pi { steps = abs(delta) * Double.pi }  // ie excessive precision check
    let sinStep = sin(2 * Double.pi / steps)
    let cosStep = cos(2 * Double.pi / steps)
    let stepsPerRad = steps / (2 * Double.pi)

    let n = src.count
    let normals = (0..<n).map { j -> [Double] in
      let a = src[j]
      let b = src[(j + 1) % n]
      let dx = Double(b[0] - a[0])
      let dy = Double(b[1] - a[1])
      if dx == 0.0 && dy == 0.0 { return [0.0, 0.0] }
      let f = 1.0 / (dx * dx + dy * dy).squareRoot()
      return [dy * f, -dx * f]
    }
    var out: [[Int]] = []
    func add(_ x: Double, _ y: Double) { out.append([nearest(x), nearest(y)]) }
    var k = n - 1
    for j in 0..<n {
      let p = src[j]
      let px = Double(p[0])
      let py = Double(p[1])
      let nk = normals[k]
      let nj = normals[j]
      var sinA = nk[0] * nj[1] - nj[0] * nk[1]
      if abs(sinA * delta) < 1.0 {
        let cosA = nk[0] * nj[0] + nj[1] * nk[1]
        if cosA > 0 {  // angle close to 0 degrees
          add(px + nk[0] * delta, py + nk[1] * delta)
          k = j
          continue
        }
      } else if sinA > 1.0 {
        sinA = 1.0
      } else if sinA < -1.0 {
        sinA = -1.0
      }
      if sinA * delta < 0 {  // concave corner
        add(px + nk[0] * delta, py + nk[1] * delta)
        out.append([p[0], p[1]])
        add(px + nj[0] * delta, py + nj[1] * delta)
      } else {  // round join
        let a = atan2(sinA, nk[0] * nj[0] + nk[1] * nj[1])
        let count = max(toInt((stepsPerRad * abs(a)).rounded(.toNearestOrAwayFromZero)), 1)
        var x = nk[0]
        var y = nk[1]
        for _ in 0..<count {
          add(px + x * delta, py + y * delta)
          let x2 = x
          x = x * cosStep - sinStep * y
          y = x2 * sinStep + y * cosStep
        }
        add(px + nj[0] * delta, py + nj[1] * delta)
      }
      k = j
    }
    return out
  }
}
