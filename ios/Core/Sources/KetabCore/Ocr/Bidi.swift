// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/bidi.py (Apache-2.0, https://github.com/iw4p/ketab-ocr).
// Modified: ported from Python to Kotlin, and ported from Kotlin to Swift. See NOTICE in the repository root.
import Foundation

/// The bidi class of a character, by the name Unicode gives it.
enum BidiClass: String {
  case L, R, AL, EN, ES, ET, AN, CS, NSM, BN, B, S, WS, ON, LRE, LRO, RLE, RLO, PDF, LRI, RLI, FSI, PDI
}

/// Reading order for mixed right-to-left / left-to-right text.
///
/// The model reads a line left to right, so its output is in visual order. `logicalFromVisual` turns that back into
/// the order the text is read and stored in (Unicode bidi, UAX #9). `visualLabel` does the opposite and is used to
/// check candidates. Works on code points, like Python strings.
enum Bidi {
  private static let MIRROR: [Char: Char] = [
    "(": ")", ")": "(", "[": "]", "]": "[", "{": "}", "}": "{", "<": ">", ">": "<",
    "«": "»", "»": "«", "‹": "›", "›": "‹",
  ]
  private static let BRACKETS: [Char: Char] = ["(": ")", "[": "]", "{": "}"]

  /// Visual (left-to-right) string -> logical reading order.
  static func logicalFromVisual(_ visual: String) -> String {
    let v = visual.chars
    if !hasRtl(v) { return visual }
    let candidates = [islands(v, digitsJoin: true), reverseRuns(v), islands(v, digitsJoin: false)]
    for base in [1, 0] {  // right-to-left paragraph first, then left-to-right
      for candidate in candidates {
        if visualLabel(candidate, base) == v { return String(chars: candidate) }
      }
    }
    return String(chars: candidates[0])
  }

  /// Logical text -> the left-to-right order it is displayed in (base 1 = right-to-left paragraph).
  static func visualLabel(_ text: String, _ base: Int = 1) -> String { String(chars: visualLabel(text.chars, base)) }

  private static func visualLabel(_ text: [Char], _ base: Int) -> [Char] {
    let levels = bidiLevels(text, base)
    return visualOrder(levels).map { i in levels[i] % 2 != 0 ? MIRROR[text[i]] ?? text[i] : text[i] }
  }

  // Android asks Java for the class of a character; Swift has no such function, so the classes of the scripts a Persian
  // book can hold are written here (Unicode 15: Latin to Thaana, punctuation and symbols, the Arabic presentation forms).
  // Any other character counts as left-to-right.
  private static let CLASSES: [(first: UInt32, last: UInt32, kind: BidiClass)] = {
    let table = [
      "0-8:BN 9-9:S A-A:B B-B:S C-C:WS D-D:B E-1B:BN 1C-1E:B 1F-1F:S 20-20:WS 21-22:ON 23-25:ET 26-2A:ON 2B-2B:ES",
      "2C-2C:CS 2D-2D:ES 2E-2F:CS 30-39:EN 3A-3A:CS 3B-40:ON 41-5A:L 5B-60:ON 61-7A:L 7B-7E:ON 7F-84:BN 85-85:B",
      "86-9F:BN A0-A0:CS A1-A1:ON A2-A5:ET A6-A9:ON AA-AA:L AB-AC:ON AD-AD:BN AE-AF:ON B0-B1:ET B2-B3:EN B4-B4:ON",
      "B5-B5:L B6-B8:ON B9-B9:EN BA-BA:L BB-BF:ON C0-D6:L D7-D7:ON D8-F6:L F7-F7:ON F8-2B8:L 2B9-2BA:ON 2BB-2C1:L",
      "2C2-2CF:ON 2D0-2D1:L 2D2-2DF:ON 2E0-2E4:L 2E5-2ED:ON 2EE-2EE:L 2EF-2FF:ON 300-36F:NSM 370-373:L 374-375:ON",
      "376-37D:L 37E-37E:ON 37F-383:L 384-385:ON 386-386:L 387-387:ON 388-3F5:L 3F6-3F6:ON 3F7-482:L 483-489:NSM",
      "48A-589:L 58A-58E:ON 58F-590:ET 591-5BD:NSM 5BE-5BE:R 5BF-5BF:NSM 5C0-5C0:R 5C1-5C2:NSM 5C3-5C3:R 5C4-5C5:NSM",
      "5C6-5C6:R 5C7-5CF:NSM 5D0-5FF:R 600-605:AN 606-607:ON 608-608:AL 609-60A:ET 60B-60B:AL 60C-60C:CS 60D-60D:AL",
      "60E-60F:ON 610-61A:NSM 61B-64A:AL 64B-65F:NSM 660-669:AN 66A-66A:ET 66B-66C:AN 66D-66F:AL 670-670:NSM 671-6D5:AL",
      "6D6-6DC:NSM 6DD-6DD:AN 6DE-6DE:ON 6DF-6E4:NSM 6E5-6E6:AL 6E7-6E8:NSM 6E9-6E9:ON 6EA-6ED:NSM 6EE-6EF:AL",
      "6F0-6F9:EN 6FA-710:AL 711-711:NSM 712-72F:AL 730-74C:NSM 74D-7A5:AL 7A6-7B0:NSM 7B1-7BF:AL 7C0-7EA:R 7EB-7F3:NSM",
      "7F4-7F5:R 7F6-7F9:ON 7FA-7FC:R 7FD-7FD:NSM 7FE-7FF:R 2000-200A:WS 200B-200D:BN 200E-200E:L 200F-200F:R",
      "2010-2027:ON 2028-2028:WS 2029-2029:B 202A-202A:LRE 202B-202B:RLE 202C-202C:PDF 202D-202D:LRO 202E-202E:RLO",
      "202F-202F:CS 2030-2034:ET 2035-2043:ON 2044-2044:CS 2045-205E:ON 205F-205F:WS 2060-2065:BN 2066-2066:LRI",
      "2067-2067:RLI 2068-2068:FSI 2069-2069:PDI 206A-206F:BN 2070-2070:EN 2071-2073:L 2074-2079:EN 207A-207B:ES",
      "207C-207E:ON 207F-207F:L 2080-2089:EN 208A-208B:ES 208C-208F:ON 2090-209F:L 20A0-20CF:ET 20D0-20FF:NSM",
      "2100-2101:ON 2102-2102:L 2103-2106:ON 2107-2107:L 2108-2109:ON 210A-2113:L 2114-2114:ON 2115-2115:L 2116-2118:ON",
      "2119-211D:L 211E-2123:ON 2124-2124:L 2125-2125:ON 2126-2126:L 2127-2127:ON 2128-2128:L 2129-2129:ON 212A-212D:L",
      "212E-212E:ET 212F-2139:L 213A-213B:ON 213C-213F:L 2140-2144:ON 2145-2149:L 214A-214D:ON 214E-214F:L 2150-215F:ON",
      "2160-2188:L 2189-2211:ON 2212-2212:ES 2213-2213:ET 2214-2335:ON 2336-237A:L 237B-2394:ON 2395-2395:L",
      "2396-2487:ON 2488-249B:EN 249C-24E9:L 24EA-26AB:ON 26AC-26AC:L 26AD-27FF:ON 2800-28FF:L 2900-2BFF:ON FB00-FB1C:L",
      "FB1D-FB1D:R FB1E-FB1E:NSM FB1F-FB28:R FB29-FB29:ES FB2A-FB4F:R FB50-FD3D:AL FD3E-FD4F:ON FD50-FDCE:AL",
      "FDCF-FDEF:ON FDF0-FDFC:AL FDFD-FDFF:ON FE00-FE0F:NSM FE10-FE1F:ON FE20-FE2F:NSM FE30-FE4F:ON FE50-FE50:CS",
      "FE51-FE51:ON FE52-FE53:CS FE54-FE54:ON FE55-FE55:CS FE56-FE5E:ON FE5F-FE5F:ET FE60-FE61:ON FE62-FE63:ES",
      "FE64-FE68:ON FE69-FE6A:ET FE6B-FE6F:ON FE70-FEFE:AL FEFF-FEFF:BN",
    ].joined(separator: " ")
    return table.split(" ").map { run -> (first: UInt32, last: UInt32, kind: BidiClass) in
      let range = run.substringBefore(":").split("-")
      return (UInt32(range[0], radix: 16) ?? 0, UInt32(range[1], radix: 16) ?? 0, BidiClass(rawValue: run.substringAfter(":")) ?? .ON)
    }
  }()

  /// The bidi class of a character.
  static func bidiClass(_ c: Char) -> BidiClass {
    let v = c.value
    var lo = 0
    var hi = CLASSES.count - 1
    while lo <= hi {
      let mid = (lo + hi) / 2
      let run = CLASSES[mid]
      if v < run.first { hi = mid - 1 } else if v > run.last { lo = mid + 1 } else { return run.kind }
    }
    return .L
  }

  /// Embedding level per character, following the UAX #9 rules named in the comments.
  static func bidiLevels(_ text: [Char], _ base: Int = 1) -> [Int] {
    let n = text.count
    let types = text.map { bidiClass($0) }
    let real = (0..<n).filter { types[$0] != .BN }  // X9: boundary neutrals (e.g. ZWNJ) are skipped
    var t = real.map { types[$0] }
    let sos: BidiClass = base % 2 != 0 ? .R : .L
    let embedding = sos

    for k in t.indices where t[k] == .NSM {  // W1
      t[k] = k > 0 ? t[k - 1] : sos
    }
    var last = sos
    for k in t.indices {  // W2
      let x = t[k]
      if x == .R || x == .L || x == .AL {
        last = x
      } else if x == .EN && last == .AL {
        t[k] = .AN
      }
    }
    for k in t.indices where t[k] == .AL { t[k] = .R }  // W3
    for k in until(1, t.count - 1) {  // W4
      if t[k] == .ES && t[k - 1] == .EN && t[k + 1] == .EN {
        t[k] = .EN
      } else if t[k] == .CS && t[k - 1] == t[k + 1] && (t[k - 1] == .EN || t[k - 1] == .AN) {
        t[k] = t[k - 1]
      }
    }
    for (start, end) in runs(t, { $0 == .ET }) {  // W5
      if (start > 0 && t[start - 1] == .EN) || (end < t.count && t[end] == .EN) {
        for k in start..<end { t[k] = .EN }
      }
    }
    for k in t.indices where t[k] == .ES || t[k] == .ET || t[k] == .CS { t[k] = .ON }  // W6
    last = sos
    for k in t.indices {  // W7
      let x = t[k]
      if x == .R || x == .L {
        last = x
      } else if x == .EN && last == .L {
        t[k] = .L
      }
    }

    // N0: a bracket pair takes the direction of the text inside it
    let chars = real.map { text[$0] }
    let found = bracketPairs(chars, t).sorted { $0.0 < $1.0 || ($0.0 == $1.0 && $0.1 < $1.1) }
    for (open, close) in found {
      let inside = Set(until(open + 1, close).compactMap { strong(t[$0]) })
      if inside.isEmpty { continue }
      var direction = embedding
      if !inside.contains(embedding) {
        direction = sos
        for k in stride(from: open - 1, through: 0, by: -1) {
          if let s = strong(t[k]) {
            direction = s
            break
          }
        }
      }
      t[open] = direction
      t[close] = direction
    }

    for (start, end) in runs(t, { $0 == .B || $0 == .S || $0 == .WS || $0 == .ON }) {  // N1, N2
      let before = start > 0 ? asStrong(t[start - 1]) : sos
      let after = end < t.count ? asStrong(t[end]) : sos
      let value = before == after ? before : embedding
      for k in start..<end { t[k] = value }
    }

    let resolved = t.map { x -> Int in  // I1, I2
      if base % 2 == 0 { return base + (x == .R ? 1 : (x == .AN || x == .EN ? 2 : 0)) }
      return base + (x == .L || x == .EN || x == .AN ? 1 : 0)
    }
    var levels = [Int](repeating: base, count: n)
    for (k, i) in real.enumerated() { levels[i] = resolved[k] }
    for i in 0..<n where types[i] == .BN {  // boundary neutrals take their neighbour's level
      levels[i] = i > 0 ? levels[i - 1] : (i + 1 < n ? levels[i + 1] : base)
    }
    var i = n - 1
    while i >= 0 && (types[i] == .WS || types[i] == .BN) {  // L1: trailing white space goes to the base level
      levels[i] = base
      i -= 1
    }
    return levels
  }

  /// L2: character indices in left-to-right display order.
  static func visualOrder(_ levels: [Int]) -> [Int] {
    var order = Array(levels.indices)
    let odd = levels.filter { $0 % 2 != 0 }
    guard let lowest = odd.min(), let highest = levels.max() else { return order }
    for level in stride(from: highest, through: lowest, by: -1) {
      for (start, end) in runs(order, { levels[$0] >= level }) {
        order[start..<end].reverse()
      }
    }
    return order
  }

  private static func strong(_ x: BidiClass) -> BidiClass? { x == .R || x == .EN || x == .AN ? .R : (x == .L ? .L : nil) }

  /// N1: numbers count as right-to-left.
  private static func asStrong(_ x: BidiClass) -> BidiClass { x == .R || x == .EN || x == .AN ? .R : x }

  /// (start, end) of each maximal stretch of items passing `test`.
  static func runs<T>(_ items: [T], _ test: (T) -> Bool) -> [(Int, Int)] {
    var out: [(Int, Int)] = []
    var start = -1
    for (k, item) in items.enumerated() {
      if test(item) {
        if start < 0 { start = k }
      } else if start >= 0 {
        out.append((start, k))
        start = -1
      }
    }
    if start >= 0 { out.append((start, items.count)) }
    return out
  }

  private static func bracketPairs(_ chars: [Char], _ types: [BidiClass]) -> [(Int, Int)] {
    var stack: [(Char, Int)] = []  // (expected closing bracket, position)
    var pairs: [(Int, Int)] = []
    for (k, ch) in chars.enumerated() {
      if types[k] != .ON { continue }
      if let closing = BRACKETS[ch] {
        if stack.count < 63 { stack.append((closing, k)) }
      } else if BRACKETS.values.contains(ch) {
        for depth in stack.indices.reversed() where stack[depth].0 == ch {
          pairs.append((stack[depth].1, k))
          stack.removeSubrange(depth...)
          break
        }
      }
    }
    return pairs
  }

  private static func hasRtl(_ s: [Char]) -> Bool {
    s.contains { c in
      let b = bidiClass(c)
      return b == .R || b == .AL
    }
  }

  /// Candidate: reverse the whole line, then restore the order of its left-to-right runs.
  private static func reverseRuns(_ visual: [Char]) -> [Char] {
    let reversed: [Char] = visual.reversed().map { MIRROR[$0] ?? $0 }
    let levels = bidiLevels(reversed, 1)
    var out: [Char] = []
    var i = 0
    while i < reversed.count {
      if levels[i] % 2 == 0 {
        var j = i
        while j < reversed.count && levels[j] % 2 == 0 { j += 1 }
        out += reversed[i..<j].reversed().map { MIRROR[$0] ?? $0 }
        i = j
      } else {
        out.append(reversed[i])
        i += 1
      }
    }
    return out
  }

  private enum Kind { case ltr, rtl, digit, neutral }

  /// Candidate: reverse the line but keep each left-to-right stretch (Latin words, numbers and the punctuation between
  /// them) together and in its own order.
  private static func islands(_ visual: [Char], digitsJoin: Bool) -> [Char] {
    func kind(_ c: Char) -> Kind {
      let b = bidiClass(c)
      if b == .L || (digitsJoin && (b == .EN || b == .AN)) { return .ltr }
      if b == .R || b == .AL { return .rtl }
      return b == .EN || b == .AN ? .digit : .neutral
    }

    let kinds = visual.map { kind($0) }
    var tokens: [[Char]] = []
    var i = 0
    while i < visual.count {
      if kinds[i] == .ltr || kinds[i] == .digit {
        let k = kinds[i]
        var j = i
        var last = i
        while j < visual.count && kinds[j] != .rtl && !((kinds[j] == .ltr || kinds[j] == .digit) && kinds[j] != k) {
          if kinds[j] == k { last = j }
          j += 1
        }
        // a stretch that opens a bracket also takes its closing bracket
        while last + 1 < visual.count && CLOSERS.contains(visual[last + 1]) && openBrackets(Array(visual[i...last])) > 0 {
          last += 1
        }
        tokens.append(Array(visual[i...last]))
        i = last + 1
      } else {
        tokens.append([MIRROR[visual[i]] ?? visual[i]])
        i += 1
      }
    }
    var out: [Char] = []
    for token in tokens.reversed() { out += token }
    return out
  }

  private static let CLOSERS: Set<Char> = [")", "]", "}"]

  private static func openBrackets(_ s: [Char]) -> Int {
    var n = 0
    for (o, c) in BRACKETS {
      n += s.countIf { $0 == o } - s.countIf { $0 == c }
    }
    return n
  }
}
