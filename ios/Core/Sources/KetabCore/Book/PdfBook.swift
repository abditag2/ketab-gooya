import Foundation

/// Reads a PDF by looking at its pages, scanned or not. Persian PDFs often carry a broken text layer (wrong letters,
/// reversed words, lost half-spaces), so the printed page is the only thing worth trusting.
final class PdfBook {
  /// Notes, tables, pictures and code are for the eye: they are not read aloud.
  static func part(_ b: Block) -> Part? {
    switch b.kind {
    case .HEADING: return .title(b.text)
    case .PARAGRAPH: return TextFiles.isNumberedHeading(b.text) ? .title(b.text) : .paragraph(b.text)
    case .COUPLET: return .paragraph(b.parts.joined(separator: "، ") + ".")
    default: return nil
    }
  }
}
