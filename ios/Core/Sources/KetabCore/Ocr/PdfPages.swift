// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/book/source.py (Apache-2.0, https://github.com/iw4p/ketab-ocr).
// Modified: ported from Python (pypdfium2) to Kotlin (Android's PdfRenderer, also pdfium), and ported from Kotlin to
// Swift (Core Graphics). See NOTICE in the repository root.
import CoreGraphics
import Foundation

/// PDF pages as images for book mode: 200 dpi, the long side at most 2200 pixels. Only the picture of a page is
/// taken; the text a PDF may carry under it is never read.
final class PdfPages {
  static let DPI = 200.0
  static let MAX_SIDE = 2200.0
  static let LOCKED = "این PDF رمز دارد. اول رمزش را بردارید."
  static let BROKEN = "این فایل خراب است یا خوانده نمی‌شود."

  private let document: CGPDFDocument

  init(_ file: URL) throws {
    guard let d = CGPDFDocument(file as CFURL) else { throw Failure(PdfPages.BROKEN) }
    // many PDFs are locked only against changes, and open with no password
    if d.isEncrypted && !d.isUnlocked && !d.unlockWithPassword("") { throw Failure(PdfPages.LOCKED) }
    if d.numberOfPages < 1 { throw Failure(PdfPages.BROKEN) }
    document = d
  }

  var count: Int { document.numberOfPages }

  /// Pixels per PDF point for a page of this size (points).
  static func scale(_ width: Double, _ height: Double) -> Double { min(DPI / 72, MAX_SIDE / max(width, height)) }

  /// Page `index` (from 0) as pypdfium2 renders it for ketab-ocr: ceil(size x scale) pixels, the page stretched over
  /// them, on white. Returns the gray image and the scale (pixels per point).
  func render(_ index: Int) throws -> (Gray, Double) {
    guard let page = document.page(at: index + 1) else { throw Failure(PdfPages.BROKEN) }
    let box = page.getBoxRect(.cropBox)  // the part of the page that is shown, before it is turned
    let turned = abs(page.rotationAngle) % 180 == 90
    let w = Double(turned ? box.height : box.width)
    let h = Double(turned ? box.width : box.height)
    if !(w >= 1 && h >= 1) { throw Failure(PdfPages.BROKEN) }
    let scale = PdfPages.scale(w, h)
    let bw = max(1, toInt((w * scale).rounded(.up)))
    let bh = max(1, toInt((h * scale).rounded(.up)))
    guard let context = CGContext(
      data: nil, width: bw, height: bh, bitsPerComponent: 8, bytesPerRow: bw * 4, space: CGColorSpaceCreateDeviceRGB(),
      bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)
    else { throw Failure("حافظه‌ی گوشی کافی نبود.") }
    context.setFillColor(red: 1, green: 1, blue: 1, alpha: 1)
    context.fill(CGRect(x: 0, y: 0, width: bw, height: bh))
    context.interpolationQuality = .high
    context.scaleBy(x: CGFloat(Double(bw) / w), y: CGFloat(Double(bh) / h))
    // puts the shown part of the page, turned as the PDF says, on the rectangle from (0, 0)
    context.concatenate(page.getDrawingTransform(.cropBox, rect: CGRect(x: 0, y: 0, width: w, height: h), rotate: 0, preserveAspectRatio: true))
    context.drawPDFPage(page)
    guard let data = context.data else { throw Failure(PdfPages.BROKEN) }
    // the first row in memory is the top of the page
    let gray = Preprocess.toGray(UnsafePointer(data.assumingMemoryBound(to: UInt8.self)), bw, bh, context.bytesPerRow)
    return (gray, scale)
  }
}
