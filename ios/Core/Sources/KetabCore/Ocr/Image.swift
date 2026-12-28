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
}
