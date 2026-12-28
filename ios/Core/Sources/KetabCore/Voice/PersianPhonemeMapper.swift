// Derived from https://github.com/mallahyari/tiny-ava (Apache-2.0). Modified for Ketab Gooya.
import Foundation

/// The byte alphabet of the pronunciation model, and the cutting of text into clauses.
public enum PersianPhonemeMapper {
  public static func byt5Encode(_ text: String) -> [Int64] {
    text.utf8.map { Int64($0) + 3 } + [1]
  }

  public static func byt5Decode(_ ids: [Int]) -> String {
    let raw = ids.filter { (3...258).contains($0) }.map { UInt8($0 - 3) }
    return String(decoding: raw, as: UTF8.self).trim()
  }

  private static let MARKS = Rx("[,.?!;:\"'()—…،؟؛«»]")

  /// The text between punctuation marks.
  public static func clauses(_ text: String) -> [String] {
    MARKS.split(text).map { $0.trim() }.filter { !$0.isEmpty }
  }
}
