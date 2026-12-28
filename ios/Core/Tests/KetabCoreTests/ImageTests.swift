import XCTest
@testable import KetabCore

/// The picture operations the page reader is built on, on pictures small enough to work out by hand.
final class ImageTests: XCTestCase {
  func testOtsuPartsTwoGrays() {
    let half = [UInt8](repeating: 50, count: 32) + [UInt8](repeating: 200, count: 32)
    XCTAssertEqual(50, Img.otsu(half))  // the first gray at which dark and light are best apart, as OpenCV gives it
    XCTAssertEqual(0, Img.otsu([UInt8](repeating: 90, count: 10)))
  }

  func testPartsThatTouchAtACornerAreOne() {
    let rows = ["11001", "00010", "00000", "10000"]
    let mask = rows.flatMap { $0.unicodeScalars.map { $0 == "1" } }
    let found = Img.components(mask, 5, 4)
    XCTAssertEqual(4, found.count)  // the paper and three parts
    XCTAssertEqual([1, 1, 0, 0, 2, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, 3, 0, 0, 0, 0], found.labels.map { Int($0) })
    XCTAssertEqual([[0, 0, 2, 1], [3, 0, 2, 2], [0, 3, 1, 1]], Img.boxes(found.labels, found.count, 5, 4))
  }

  func testAPictureOfOneGrayKeepsItAtAnySize() {
    let g = Gray(37, 23, fill: 137)
    for (w, h) in [(10, 7), (50, 30), (37, 12), (20, 40)] {
      let area = Img.resizeArea(g, w, h)
      XCTAssertEqual([w, h, w * h], [area.width, area.height, area.data.count])
      XCTAssertEqual([137], Array(Set(area.data)), "area \(w)x\(h)")
      XCTAssertEqual([137], Array(Set(Img.resizeLinear(g, w, h).data)), "linear \(w)x\(h)")
    }
    XCTAssertEqual([137], Array(Set(Img.blur(g, 41).data)))
    XCTAssertEqual([137], Array(Set(Img.medianBlur3(g).data)))
  }

  func testResizeGivesTheNumbersOfOpenCV() {
    XCTAssertEqual([35, 55], Img.resizeArea(Gray(4, 2, [10, 20, 30, 40, 50, 60, 70, 80]), 2, 1).data)  // means of 2 x 2
    XCTAssertEqual([30, 150], Img.resizeArea(Gray(3, 1, [0, 90, 180]), 2, 1).data)  // one pixel and half of the next
    XCTAssertEqual([0, 25, 75, 100], Img.resizeLinear(Gray(2, 1, [0, 100]), 4, 1).data)
    XCTAssertEqual([40, 20], Img.resizeArea(Gray(6, 1, [30, 40, 50, 10, 20, 30]), 2, 1).data)  // means of three
  }

  func testAMedianDropsASpeckAndABlurSpreadsIt() {
    var g = Gray(9, 9, fill: 200)
    g.data[4 * 9 + 4] = 0
    XCTAssertEqual([200], Array(Set(Img.medianBlur3(g).data)))
    let soft = Img.blur(g, 3)
    XCTAssertEqual(178, soft[4, 4])  // 8 x 200 / 9, to the nearest
    XCTAssertEqual(178, soft[3, 3])
    XCTAssertEqual(200, soft[2, 4])
    XCTAssertEqual([200], Array(Set(EllipseMorph.close(g, 3).data)))  // a closing fills what is smaller than its ellipse
  }

  func testTheEllipseIsThatOfOpenCV() {
    XCTAssertEqual([0, 2, 2, 2, 0], EllipseMorph.chords(5))
    XCTAssertEqual([0, 2, 3, 3, 3, 2, 0], EllipseMorph.chords(7))
    // a dark bar wider than the ellipse stays, and nothing around it changes
    var g = Gray(20, 20, fill: 220)
    for y in 5..<15 {
      for x in 5..<15 { g.data[y * 20 + x] = 30 }
    }
    let closed = EllipseMorph.close(g, 5)
    XCTAssertEqual(30, closed[10, 10])
    XCTAssertEqual(220, closed[2, 2])
    XCTAssertEqual(220, closed[5, 5])  // the corner of the bar, which the round ellipse does not reach
  }

  func testWideningAndNarrowingAMask() {
    var mask = [UInt8](repeating: 0, count: 25)
    mask[12] = 1
    let wide = Img.dilate(mask, 5, 5, 3, 1)
    XCTAssertEqual([11, 12, 13], wide.indices.filter { wide[$0] == 1 })
    XCTAssertEqual([12], Img.erode(wide, 5, 5, 3, 1).indices.filter { Img.erode(wide, 5, 5, 3, 1)[$0] == 1 })
    XCTAssertEqual([UInt8](repeating: 1, count: 25), Img.erode([UInt8](repeating: 1, count: 25), 5, 5, 3, 3))  // the edge does not eat it
  }

  func testTheOutlineOfARectangle() {
    var mask = [Bool](repeating: false, count: 8 * 6)
    for y in 1...3 {
      for x in 2...5 { mask[y * 8 + x] = true }
    }
    let found = Img.contours(mask, 8, 6)
    XCTAssertEqual(1, found.count)
    let outline = found[0]
    XCTAssertEqual(10, Set(outline.map { $0.1 * 8 + $0.0 }).count)  // every pixel of the edge, and none inside
    XCTAssertFalse(outline.contains { $0.1 == 2 && ($0.0 == 3 || $0.0 == 4) })
    let rect = Img.minAreaRect(outline.map { (Double($0.0), Double($0.1)) })
    XCTAssertEqual([2, 3], [rect.width, rect.height].sorted())
    let corners = Set(rect.corners.map { "\(Int($0[0].rounded())),\(Int($0[1].rounded()))" })
    XCTAssertEqual(["2,1", "5,1", "5,3", "2,3"], corners)
    XCTAssertEqual(6, Img.area(rect.corners), accuracy: 1e-9)
    XCTAssertEqual(10, Img.perimeter(rect.corners), accuracy: 1e-9)

    // a ring has two outlines: its outer edge and the edge of its hole
    var ring = [Bool](repeating: true, count: 25)
    ring[12] = false
    XCTAssertEqual(2, Img.contours(ring, 5, 5).count)
    // two parts apart are two outlines, a lone pixel is one of a single point
    let dots = Img.contours([true, false, false, false, true, true], 6, 1)
    XCTAssertEqual([2, 1], dots.map { $0.count })
  }

  func testGrowingABoxAsClipperDoes() {
    let grown = Clipper.offsetRound([[0, 0], [10, 0], [10, 10], [0, 10]], 2)
    XCTAssertEqual([-2, 12, -2, 12], [grown.map { $0[0] }.min(), grown.map { $0[0] }.max(), grown.map { $0[1] }.min(), grown.map { $0[1] }.max()])
    XCTAssertGreaterThan(grown.count, 8)  // round corners
    for p in grown {  // no corner sticks out further than the box was grown
      let dx = Double(max(0 - p[0], p[0] - 10, 0)), dy = Double(max(0 - p[1], p[1] - 10, 0))
      XCTAssertLessThanOrEqual((dx * dx + dy * dy).squareRoot(), 2.5)
    }
  }

  func testAPrintedLineIsFound() {
    var page = Gray(620, 877, fill: 255)
    for y in 600..<602 {
      for x in 100..<400 { page.data[y * 620 + x] = 0 }
    }
    for y in 300..<330 {  // a block of ink is no line
      for x in 100..<400 { page.data[y * 620 + x] = 0 }
    }
    let rules = PrintedLines.find(page)
    XCTAssertEqual(1, rules.count)
    guard let rule = rules.first else { return }
    XCTAssertEqual(100.0 / 620, rule[0], accuracy: 0.01)
    XCTAssertEqual(400.0 / 620, rule[1], accuracy: 0.01)
    XCTAssertEqual(601.0 / 877, rule[2], accuracy: 0.005)
    XCTAssertEqual(1, Footnotes.separatorRules(page).count)
  }

  func testLinesOfInkAreCutOutOneByOne() {
    // two "lines" of dark blocks on light paper, the second smaller
    var g = Gray(300, 120, fill: 230)
    func block(_ x0: Int, _ y0: Int, _ x1: Int, _ y1: Int) {
      for y in y0..<y1 {
        for x in x0..<x1 { g.data[y * 300 + x] = 20 }
      }
    }
    for k in 0..<8 { block(40 + 28 * k, 20, 60 + 28 * k, 50) }
    for k in 0..<6 { block(40 + 28 * k, 80, 60 + 28 * k, 104) }
    let both = Preprocess.lineCrops(g, true)
    XCTAssertEqual(2, both.count)
    let one = Preprocess.lineCrops(g, false)
    XCTAssertEqual(1, one.count)
    guard let crop = one.first else { return }
    XCTAssertEqual(30 + 2 * 6, crop.height)  // the tallest line, with a fifth of its height above and below
    XCTAssertEqual(216 + 2 * 12, crop.width)
    let (pixels, width) = Preprocess.scaleToHeight(crop, 48)
    XCTAssertEqual(48 * width, pixels.count)
    XCTAssertEqual(pyRound(Double(crop.width) * 48 / Double(crop.height)), width)
    XCTAssertGreaterThan(pixels.max() ?? 0, 0.9)  // ink is 1
    XCTAssertLessThan(pixels.min() ?? 1, 0.1)  // paper is 0
  }

  func testAPageOfThePdfBecomesAPicture() throws {
    let pages = try PdfPages(Repo.root.appendingPathComponent("tests/books/sample.pdf"))
    XCTAssertEqual(10, pages.count)
    let (gray, scale) = try pages.render(0)
    XCTAssertEqual(1556, gray.width)  // 595.2 x 841.92 points, the long side 2200 pixels
    XCTAssertTrue(gray.height == 2200 || gray.height == 2201, "\(gray.height)")
    XCTAssertEqual(2200 / 841.92, scale, accuracy: 1e-4)
    let small = Img.resizeArea(gray, gray.width / 4, gray.height / 4)
    var picture = Data("P5\n\(small.width) \(small.height)\n255\n".utf8)
    picture.append(contentsOf: small.data)
    try picture.write(to: Repo.out.appendingPathComponent("sample-page1.pgm"))
    // the first page of a chapter: white paper, nothing above the heading, the page number at the foot
    func dark(_ from: Double, _ to: Double) -> Int {
      let rows = Int(from * Double(gray.height))..<Int(to * Double(gray.height))
      return gray.data[(rows.lowerBound * gray.width)..<(rows.upperBound * gray.width)].reduce(0) { $0 + ($1 < 128 ? 1 : 0) }
    }
    XCTAssertEqual(255, gray[5, 5])
    XCTAssertEqual(0, dark(0, 0.15))
    XCTAssertGreaterThan(dark(0.2, 0.28), 500)  // the heading
    XCTAssertGreaterThan(dark(0.91, 0.96), 50)  // the page number
    XCTAssertEqual(0, dark(0.97, 1))
  }
}
