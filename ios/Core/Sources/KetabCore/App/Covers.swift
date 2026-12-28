import CoreGraphics
import CoreText
import Foundation
import ImageIO

/// Every book gets a plain cover: a colour of its own and its title.
public enum Covers {
  private static let colors: [UInt32] = [0x8A3B2A, 0x0F4C5C, 0x4B5A2A, 0x56456E, 0x7A5418, 0x2F5D50, 0x7B3553, 0x34507E]

  /// The colour of a book as 0xRRGGBB: the same as in the Android app, which goes by Java's hash of the title.
  public static func color(_ title: String) -> UInt32 {
    var h: Int32 = 0
    for u in title.utf16 { h = 31 &* h &+ Int32(u) }
    return colors[((Int(h) % colors.count) + colors.count) % colors.count]
  }

  private static func fill(_ c: CGContext, _ rgb: UInt32, _ alpha: CGFloat = 1) {
    c.setFillColor(red: CGFloat((rgb >> 16) & 0xFF) / 255, green: CGFloat((rgb >> 8) & 0xFF) / 255, blue: CGFloat(rgb & 0xFF) / 255, alpha: alpha)
  }

  private static func picture(_ width: Int, _ height: Int, _ draw: (CGContext) -> Void) -> Data? {
    guard let c = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(),
                            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
    draw(c)
    let data = NSMutableData()
    guard let image = c.makeImage(), let to = CGImageDestinationCreateWithData(data, "public.png" as CFString, 1, nil) else { return nil }
    CGImageDestinationAddImage(to, image, nil)
    return CGImageDestinationFinalize(to) ? data as Data : nil
  }

  private static func text(_ s: String, size: CGFloat, centred: Bool) -> NSAttributedString {
    let font = CTFontCreateWithName("Vazirmatn-Bold" as CFString, size, nil)
    var alignment: CTTextAlignment = centred ? .center : .right
    var direction: CTWritingDirection = .rightToLeft
    var spacing: CGFloat = size * 0.2
    let style = withUnsafeBytes(of: &alignment) { a in
      withUnsafeBytes(of: &direction) { d in
        withUnsafeBytes(of: &spacing) { l in
          CTParagraphStyleCreate([
            CTParagraphStyleSetting(spec: .alignment, valueSize: MemoryLayout<CTTextAlignment>.size, value: a.baseAddress!),
            CTParagraphStyleSetting(spec: .baseWritingDirection, valueSize: MemoryLayout<CTWritingDirection>.size, value: d.baseAddress!),
            CTParagraphStyleSetting(spec: .lineSpacingAdjustment, valueSize: MemoryLayout<CGFloat>.size, value: l.baseAddress!),
          ], 3)
        }
      }
    }
    let white = CGColor(red: 1, green: 1, blue: 1, alpha: 1)
    return NSAttributedString(string: s, attributes: [
      NSAttributedString.Key(kCTFontAttributeName as String): font, NSAttributedString.Key(kCTForegroundColorAttributeName as String): white,
      NSAttributedString.Key(kCTParagraphStyleAttributeName as String): style,
    ])
  }

  /// The front of the EPUB file, as in the app: the title on the book's own colour.
  public static func jacket(_ title: String) -> Data? {
    picture(600, 860) { c in
      fill(c, color(title))
      c.fill(CGRect(x: 0, y: 0, width: 600, height: 860))
      fill(c, 0, 60.0 / 255)
      c.fill(CGRect(x: 560, y: 0, width: 40, height: 860))
      let setter = CTFramesetterCreateWithAttributedString(text(title, size: 58, centred: false))
      let fits = CTFramesetterSuggestFrameSizeWithConstraints(setter, CFRange(location: 0, length: 0), nil, CGSize(width: 480, height: 620), nil)
      // the title stands at the foot of the cover, 60 points above its edge
      let frame = CTFramesetterCreateFrame(setter, CFRange(location: 0, length: 0), CGPath(rect: CGRect(x: 40, y: 60, width: 480, height: ceil(fits.height)), transform: nil), nil)
      CTFrameDraw(frame, c)
    }
  }

  /// The picture on the lock screen; the title is written beside it there.
  public static func png(_ title: String) -> Data? {
    picture(256, 256) { c in
      fill(c, color(title))
      c.fill(CGRect(x: 0, y: 0, width: 256, height: 256))
      fill(c, 0, 60.0 / 255)
      c.fill(CGRect(x: 236, y: 0, width: 20, height: 256))
      let line = CTLineCreateWithAttributedString(text(title.trim().take(1), size: 130, centred: true))
      let width = CTLineGetTypographicBounds(line, nil, nil, nil)
      c.textPosition = CGPoint(x: 118 - CGFloat(width) / 2, y: 256 - 170)
      CTLineDraw(line, c)
    }
  }
}
