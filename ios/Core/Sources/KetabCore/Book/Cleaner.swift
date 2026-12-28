import Foundation

/// Finds what a listener should not hear: running headers and footers, page numbers, stamps, advertisements, footnotes.
///
/// Three tiny neural networks (18,000 numbers in all; cleaner/ has their making) look at each line of a page together
/// with the lines around it, and their mean decides. They see no picture, only facts about the lines: where they
/// stand, the gaps between them, whether they lie under the printed footnote line, start with a number the text above
/// refers to, or stand on the neighbouring pages too.
final class Cleaner {
  private static let F = 32  // facts about a line
  private static let C = 24
  private static let NETS = 3
  private static let NEAR = 6  // pages to look at on each side
  private static let SIZE = F * C + C + 3 * (C * C * 3 + C) + C * 3 + 3  // the numbers of one network

  private let weights: [Float]

  /// `file` is cleaner.bin, the networks' numbers as the Android app has them in its resources.
  init(_ file: URL) throws {
    weights = try readFloats(file)
    if weights.count != Cleaner.NETS * Cleaner.SIZE { throw Failure("cleaner.bin has \(weights.count) numbers") }
  }

  /// Sets the role of every line that is not the book's text, and gives back lines the page rules took by mistake.
  func mark(_ pages: [Page]) {
    for (p, x) in zip(pages, Cleaner.facts(pages)) {
      let lines = Cleaner.sorted(p)
      for (l, kind) in zip(lines, Cleaner.decide(net(x))) {
        if kind == Cleaner.TEXT {
          if l.role == .HEADER || l.role == .PAGE_NUMBER || l.role == .FOOTNOTE { l.role = .BODY }
        } else if kind == Cleaner.MARGIN {
          l.role = .HEADER
        } else {
          l.role = .FOOTNOTE
        }
      }
    }
    Cleaner.runningHeads(pages)
    for p in pages { Cleaner.dropNoteNumbers(Cleaner.sorted(p)) }
  }

  private static func edges(_ l: Line) -> [Int] { EDGE.findAll(latin(l.text.trim())).compactMap { Int($0.value) } }

  /// Headers the networks miss, mostly where a site's stamp stands above them: the first line under the stamp is one if a
  /// bare page number stands beside it, or if it begins or ends with a number that counts on with those of other pages.
  private static func runningHeads(_ pages: [Page]) {
    let heads = pages.map { p in
      sorted(p).filter { Double($0.box[3]) < 0.1 * Double(p.height) && !ADDRESS.containsMatchIn($0.text) && $0.text.any(\.isLetterOrDigit) }
    }
    // a line of another page at the same height whose number is as much further as its page is
    func countsOn(_ l: Line, _ n: Int, _ i: Int) -> Bool {
      for j in pages.indices where j != i && abs(j - i) <= 2 * NEAR {
        for o in heads[j] {
          let same = abs(Double(o.box[1]) / Double(pages[j].height) - Double(l.box[1]) / Double(pages[i].height)) < 0.01
          if same && edges(o).contains(where: { $0 - n == j - i }) { return true }
        }
      }
      return false
    }
    for (i, all) in heads.enumerated() {
      guard let first = all.first else { continue }
      let middle = Double(first.box[1] + first.box[3]) / 2.0
      let row = all.filter { abs(Double($0.box[1] + $0.box[3]) / 2.0 - middle) < 0.6 * Double(first.box[3] - first.box[1]) }
      let beside = row.count > 1 && row.contains { $0.role == .HEADER && key($0.text).isEmpty }
      var counts = false
      for l in row where !counts {
        for n in edges(l) where countsOn(l, n, i) {
          counts = true
          break
        }
      }
      if beside || counts { row.forEach { $0.role = .HEADER } }
    }
  }

  private static let EDGE = Rx("^[0-9]{1,4}(?![0-9])|(?<![0-9])[0-9]{1,4}$")

  private static let TEXT = 0
  private static let MARGIN = 1
  private static let NOTE = 2

  /// The likeliest reading of a page in which no text follows a footnote.
  static func decide(_ chances: [[Float]]) -> [Int] {
    let logs = chances.map { c in (0..<3).map { log(Double(max(c[$0], Float(1e-6)))) } }
    var score = logs.reduce(0.0) { $0 + max($1[NOTE], $1[MARGIN]) }
    var best = score
    var split = 0  // the first line that can be a footnote
    for (k, l) in logs.enumerated() {
      score += max(l[TEXT], l[MARGIN]) - max(l[NOTE], l[MARGIN])
      if score > best {
        best = score
        split = k + 1
      }
    }
    return logs.indices.map { k -> Int in
      let other = k < split ? TEXT : NOTE
      return logs[k][MARGIN] > logs[k][other] ? MARGIN : other
    }
  }

  /// The small numbers in the text that point to this page's notes, and [12] for notes at the book's end.
  private static func dropNoteNumbers(_ lines: [Line]) {
    var notes: Set<Int> = []
    for l in lines where l.role == .FOOTNOTE {
      let t = l.text.trim()
      if let n = lead(t) { notes.insert(n) }
      if let m = TRAIL.find(t) { notes.insert(number(m.value)) }
    }
    for l in lines {
      if l.role == .FOOTNOTE || l.role == .HEADER { continue }
      let whole = l.text
      let text = POINTER.replace(whole) { m -> String in
        let stuck = m.groups[2]
        if !m.groups[1].isEmpty || notes.contains(number(stuck.isEmpty ? m.groups[3] : stuck)) {
          return whole.drop(m.range.upperBound).firstChar?.isLetter == true ? " " : ""
        }
        return m.value
      }
      if text != whole { l.check(text) }
    }
  }

  private static let TRAIL = Rx("(?<![0-9۰-۹٠-٩])[0-9۰-۹٠-٩]{1,2}$")
  private static let POINTER = Rx("\\s?(\\[[0-9۰-۹٠-٩]{1,3}])|(?<=[\\p{L}»\"”])([0-9۰-۹٠-٩]{1,2})(?![0-9۰-۹٠-٩])|\\s?\\(([0-9۰-۹٠-٩]{1,2})\\)")

  // ------------------------------------------------------------------------------------------------ the facts

  private struct Spot {
    let y: Double
    let key: String
    let numbers: [Int]
  }

  static func sorted(_ p: Page) -> [Line] { p.lines.sortedBy { $0.box[1] + $0.box[3] } }

  /// For each page, for each line from top to bottom: its facts. Must be the same as feats() in cleaner/facts.py.
  static func facts(_ pages: [Page]) -> [[[Float]]] {
    let lines = pages.map { sorted($0) }
    var spots: [[Spot]] = []
    for (p, ls) in zip(pages, lines) {
      spots.append(ls.map { Spot(y: Double($0.box[1] + $0.box[3]) / 2.0 / Double(p.height), key: key($0.text), numbers: numbers($0.text)) })
    }
    return pages.indices.map { facts($0, pages, lines[$0], spots) }
  }

  private static func facts(_ i: Int, _ pages: [Page], _ ls: [Line], _ spots: [[Spot]]) -> [[Float]] {
    let p = pages[i]
    if ls.isEmpty { return [] }
    let w = Double(p.width)
    let h = Double(p.height)
    let wide = ls.filter { $0.box[2] - $0.box[0] > 3 * ($0.box[3] - $0.box[1]) }
    let flat = wide.isEmpty ? ls : wide
    let mh = median(flat.map { Double($0.box[3] - $0.box[1]) })
    let x0 = flat.map { $0.box[0] }.min() ?? 0
    let x1 = flat.map { $0.box[2] }.max() ?? 0
    let tw = Double(max(1, x1 - x0))
    let cy = ls.map { Double($0.box[1] + $0.box[3]) / 2.0 }
    let steps = zip(cy, cy.dropFirst()).map { $1 - $0 }.filter { $0 > 0.5 * mh }
    let pitch = steps.isEmpty ? 1.5 * mh : median(steps)
    var rule: Double?
    for r in p.rules {
      let y = r[2] * h
      let x = (r[0] + r[1]) / 2 * w
      let crossed = ls.contains { l in
        Double(l.box[0]) < x && x < Double(l.box[2]) && Double(l.box[1]) + 0.2 * mh < y && y < Double(l.box[3]) - 0.2 * mh
      }
      if cy.contains(where: { $0 < y }) && cy.contains(where: { $0 > y }) && !crossed { rule = max(rule ?? y, y) }
    }
    let near = through(max(0, i - NEAR), min(pages.count - 1, i + NEAR)).filter { $0 != i }
    let nn = max(1, near.count)
    let tail = notes(ls.map { $0.text.trim() })
    var out: [[Float]] = []
    for k in ls.indices {
      let a = Double(ls[k].box[0])
      let b = Double(ls[k].box[1])
      let c = Double(ls[k].box[2])
      let e = Double(ls[k].box[3])
      let t = ls[k].text.trim()
      let s = spots[i][k]
      let n = Double(max(1, t.length))
      var up = 4 * pitch
      for j in stride(from: k - 1, through: 0, by: -1) where cy[k] - cy[j] > 0.5 * mh {
        up = cy[k] - cy[j]
        break
      }
      var down = 4 * pitch
      for j in until(k + 1, ls.count) where cy[j] - cy[k] > 0.5 * mh {
        down = cy[j] - cy[k]
        break
      }
      var same = 0
      var counted = 0
      var slot = 0
      for j in near {
        let there = spots[j].filter { abs($0.y - s.y) < 0.02 }
        if spots[j].contains(where: { abs($0.y - s.y) < 0.006 }) { slot += 1 }
        if s.key.length > 1 && !(s.y > 0.2 && s.y < 0.8) && there.contains(where: { $0.key.length > 1 && alike(s.key, $0.key) }) { same += 1 }
        if !s.numbers.isEmpty && there.contains(where: { o in o.numbers.contains { m in s.numbers.contains { m - $0 == j - i } } }) { counted += 1 }
      }
      let under = rule.map { cy[k] > $0 } ?? false
      let below = rule.map { min(1.0, max(-1.0, (cy[k] - $0) / h * 5)) } ?? 0.0
      let ends = t.lastChar.map { $0.isIn(".!؟?:»") } ?? false
      var d = [Double](repeating: 0, count: F)
      d[0] = s.y
      d[1] = max(0.0, (0.15 - s.y) / 0.15)
      d[2] = max(0.0, (s.y - 0.85) / 0.15)
      d[3] = (e - b) / mh - 1
      d[4] = (c - a) / tw
      d[5] = ((a + c) / 2.0 - Double(x0 + x1) / 2.0) / tw
      d[6] = (a - Double(x0)) / tw
      d[7] = (Double(x1) - c) / tw
      d[8] = min(up / pitch, 4.0) - 1
      d[9] = min(down / pitch, 4.0) - 1
      d[10] = 1.0 / Double(k + 1)
      d[11] = 1.0 / Double(ls.count - k)
      d[12] = bit(k == 0)
      d[13] = bit(k == ls.count - 1)
      d[14] = bit(rule != nil)
      d[15] = bit(under)
      d[16] = below
      d[17] = bit(MARK.find(t) != nil)
      d[18] = Double(t.countChars(isDigit)) / n
      d[19] = Double(t.countChars { (0x61...0x7A).contains($0.value) || (0x41...0x5A).contains($0.value) }) / n
      d[20] = Double(t.countChars(isPersian)) / n
      d[21] = min(n, 80.0) / 80
      d[22] = bit(ends)
      d[23] = bit(ADDRESS.containsMatchIn(t))
      d[24] = Double(min(same, 6)) / 6.0
      d[25] = Double(min(counted, 6)) / 6.0
      d[26] = Double(slot) / Double(nn)
      d[27] = bit(s.key.isEmpty && !s.numbers.isEmpty)
      d[28] = bit(e - b > 2 * (c - a))
      d[29] = Double(nn) / 12.0
      d[30] = k >= tail.from ? tail.counted : 0.0
      d[31] = k >= tail.from ? tail.referred : 0.0
      out.append(d.map { Float($0) })
    }
    return out
  }

  struct Notes {
    let from: Int
    let counted: Double
    let referred: Double
  }

  /// Where the page's notes begin if its last numbered lines count on (1, 2, 3), how well they do so, and how many of them the text above refers to.
  static func notes(_ texts: [String]) -> Notes {
    var leads: [(at: Int, number: Int)] = []
    for (k, t) in texts.enumerated() {
      if let n = lead(t) { leads.append((k, n)) }
    }
    let refs = texts.map { pointers($0) }
    var best = Notes(from: texts.count, counted: 0.0, referred: 0.0)
    var top = -1
    var length = -1
    for q in leads.indices {
      let from = leads[q].at
      let first = leads[q].number
      var want = first
      for j in q..<leads.count where leads[j].number == want { want += 1 }
      let above = Set(refs.prefix(from).flatMap { $0 })
      let referred = until(first, want).countIf { above.contains($0) }
      let hits = want - first
      if referred > top || (referred == top && hits > length) {
        top = referred
        length = hits
        best = Notes(from: from, counted: Double(hits) / Double(leads.count - q), referred: Double(referred) / Double(max(1, hits)))
      }
    }
    return best
  }

  /// The number a line starts with, as a note or a list item does.
  private static func lead(_ t: String) -> Int? {
    if MARK.find(t) == nil { return nil }
    guard let n = LEAD.find(t)?.groups[1] else { return nil }
    return n == "l" ? 1 : number(n)
  }

  /// Numbers that can refer to a note: in brackets, or small ones stuck to a word.
  private static func pointers(_ t: String) -> [Int] {
    (BRACKETED.findAll(t) + STUCK.findAll(t)).map { number($0.groups[1]) }
  }

  private static func number(_ s: String) -> Int { Int(latin(s)) ?? -1 }

  private static func latin(_ s: String) -> String {
    s.mapChars { c in digitValue(c).flatMap { Char(UInt32(0x30 + $0)) } ?? c }
  }

  private static let LEAD = Rx("^[\\s(\\[«]*([0-9۰-۹٠-٩]{1,3}|l)(?![0-9۰-۹٠-٩])")
  private static let BRACKETED = Rx("[(\\[]([0-9۰-۹٠-٩]{1,3})[)\\]]")
  private static let STUCK = Rx("(?<=\\p{L})[»\"”)]?[.،؛:]?([0-9۰-۹٠-٩]{1,2})(?![0-9۰-۹٠-٩])")
  private static let MARK = Rx("^[\\s(\\[«]*([0-9۰-۹٠-٩]{1,3}|[*†]{1,3}|l)[\\s)\\]]*([.\\-ـ_–—:)]|\\s|$)|^[*†]")
  private static let ADDRESS = Rx("@|t\\.me|https?:|www\\.|telegram|\\.com|\\.ir(?![\\p{L}\\p{N}_])|\\.org", ignoreCase: true)
  private static let NUMBER = Rx("[0-9]+")

  private static func bit(_ b: Bool) -> Double { b ? 1.0 : 0.0 }

  private static func isDigit(_ c: Char) -> Bool { digitValue(c) != nil }

  private static func isPersian(_ c: Char) -> Bool { (0x0621...0x064A).contains(c.value) || c.isIn("پچژکگیۀ") }

  private static func key(_ s: String) -> String { s.keep(\.isLetter).lowercased() }

  private static func numbers(_ s: String) -> [Int] {
    NUMBER.findAll(latin(s)).map(\.value).filter { $0.length <= 4 }.compactMap { Int($0) }
  }

  /// The same text, but for a few letters the reader got wrong.
  static func alike(_ first: String, _ second: String) -> Bool {
    if first == second { return true }
    let a = Array(first.utf16)
    let b = Array(second.utf16)
    let limit = max(a.count, b.count) / 4
    if abs(a.count - b.count) > limit { return false }
    var row = Array(0...b.count)
    for i in through(1, a.count) {
      var next = [Int](repeating: 0, count: b.count + 1)
      next[0] = i
      for j in through(1, b.count) {
        next[j] = min(row[j] + 1, next[j - 1] + 1, row[j - 1] + (a[i - 1] == b[j - 1] ? 0 : 1))
      }
      row = next
    }
    return row[b.count] <= limit
  }

  // ---------------------------------------------------------------------------------------------- the network

  /// The chance of each line to be text, a header or the like, or a footnote.
  func net(_ x: [[Float]]) -> [[Float]] {
    let votes = (0..<Cleaner.NETS).map { net(x, $0 * Cleaner.SIZE) }
    return x.indices.map { k in
      (0..<3).map { q -> Float in
        var sum = 0.0
        for v in votes { sum += Double(v[k][q]) }
        return Float(sum) / Float(Cleaner.NETS)
      }
    }
  }

  private func net(_ x: [[Float]], _ start: Int) -> [[Float]] {
    let w = weights
    let C = Cleaner.C
    var at = start
    func dense(_ v: [[Float]], _ n: Int, _ m: Int) -> [[Float]] {
      let base = at
      at += n * m + m
      return v.map { row in
        (0..<m).map { o -> Float in
          var s = w[base + n * m + o]
          for q in 0..<n { s += w[base + o * n + q] * row[q] }
          return s
        }
      }
    }
    var v = dense(x, Cleaner.F, C).map { row in row.map { max(Float(0), $0) } }
    for d in [1, 2, 4] {  // each line with those 1, 2 and 4 lines away
      let base = at
      at += C * C * 3 + C
      var next = v
      for k in v.indices {
        for o in 0..<C {
          var s = w[base + C * C * 3 + o]
          for j in 0...2 {
            let r = k + (j - 1) * d
            if r < 0 || r >= v.count { continue }
            for q in 0..<C { s += w[base + (o * C + q) * 3 + j] * v[r][q] }
          }
          next[k][o] = v[k][o] + max(Float(0), s)
        }
      }
      v = next
    }
    v = dense(v, C, 3)
    return v.map { r in
      let top = r.max() ?? 0
      let e = r.map { exp($0 - top) }
      let sum = e.reduce(Float(0), +)
      return e.map { $0 / sum }
    }
  }
}
