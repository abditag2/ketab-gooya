// SPDX-License-Identifier: Apache-2.0
// Derived from iw4p/ketab-ocr src/ketab_ocr/book/render.py and toc.py (Apache-2.0, https://github.com/iw4p/ketab-ocr).
// Modified: ported from Python to Kotlin, and ported from Kotlin to Swift; the renderer keeps each chunk as blocks.
// Writing XHTML and the table of contents are left out: Ketab Gooya reads the blocks aloud.
// See NOTICE in the repository root.
import Foundation

/// One piece of the book's text, in reading order.
final class Block {
  enum Kind { case HEADING, PARAGRAPH, COUPLET, NOTE, CODE, TABLE, FIGURE, ORNAMENT }

  let kind: Kind
  var text: String
  let parts: [String]  // couplet: right half, left half
  let rows: [[String]]  // table: rows of cells, right to left
  let spans: [[[Int]]]  // table: (rowspan, colspan) of each cell
  let src: String  // figure, ornament: assets/<file>
  let caption: String
  let anchor: String  // heading: its id in the chunk

  init(_ kind: Kind, _ text: String = "", parts: [String] = [], rows: [[String]] = [], spans: [[[Int]]] = [], src: String = "", caption: String = "", anchor: String = "") {
    self.kind = kind
    self.text = text
    self.parts = parts
    self.rows = rows
    self.spans = spans
    self.src = src
    self.caption = caption
    self.anchor = anchor
  }
}

struct Heading {
  let text: String
  let chunk: Int
  let anchor: String
}

/// Pages -> chunks of blocks, one chunk per page. A paragraph that runs over a page break stays one paragraph;
/// footnotes are placed after the paragraph they interrupt. Headings are collected for a table of contents.
final class BookRenderer {
  var headings: [Heading] = []
  var chunks: [[Block]] = []
  private var para: [String] = []  // the open paragraph's lines
  private var notes: [Block] = []  // the notes that interrupted it
  private var source: String?

  private static let NOTE_START = Rx("^[(\\[]?[0-9۰-۹٠-٩*]")
  private static let TERM_NOTE = Rx("^[^.:]{1,40}\\.\\s*[0-9۰-۹٠-٩]{1,3}\\s*:")  // "Limoge .۲: ...": a Latin term's note
  private static let NOTE_INSIDE = Rx("\\s(?=[^\\s.:]{2,40}\\s?\\.\\s*[0-9۰-۹٠-٩]{1,3}\\s*:)")  // "... Limoge .۲: ..." starts a new note
  private static let NUMBER_START = Rx("^[0-9۰-۹٠-٩]")
  private static let WORDY = Rx("\(Py.W){2,}")

  func render(_ pages: [Page]) -> [[Block]] {
    for p in pages {
      let src = p.source?.pdf
      if !chunks.isEmpty && src != source { close() }  // a paragraph never runs from one file into the next
      source = src
      let blocks = page(p)
      chunks.append(blocks)
    }
    close()
    return chunks
  }

  private func close() {
    let tail = flushParts()
    if !chunks.isEmpty { chunks[chunks.count - 1] += tail }
  }

  private func flushParts() -> [Block] {
    var out: [Block] = []
    if !para.isEmpty { out.append(Block(.PARAGRAPH, para.joined(separator: " "))) }
    out += notes
    para = []
    notes = []
    return out
  }

  private func page(_ p: Page) -> [Block] {
    var out: [Block] = []
    let lines = p.lines
    var partner: [Int: Int] = [:]
    for (a, b) in p.pairs { partner[a] = b }
    for (a, b) in p.pairs { partner[b] = a }
    var inAsset: Set<Int> = []
    for a in p.assets where (a.label == "table" || a.label == "picture") && !a.text {
      for i in lines.indices where containsCenter(a.box.d(), lines[i].box.d()) { inAsset.insert(i) }
    }
    var captionOf: [Int: Int] = [:]
    for (k, a) in p.assets.enumerated() {
      for i in a.captionLines { captionOf[i] = k }
    }
    var pending = Array(p.assets.indices).sortedBy { p.assets[$0].box[1] }
    var done: Set<Int> = []
    var code: [String] = []  // program lines of the open code block
    func flush() { out += flushParts() }
    func closeCode() {
      if !code.isEmpty {
        out.append(Block(.CODE, code.joined(separator: "\n")))
        code = []
      }
    }
    for i in p.order {
      let line = lines[i]
      if done.contains(i) || inAsset.contains(i) || captionOf[i] != nil || Role.OUT_OF_FLOW.contains(line.role) { continue }
      if line.role == .FOOTNOTE {
        note(line)
        continue
      }
      // an asset goes in before the first line of running text below its top edge
      while let first = pending.first, p.assets[first].box[1] < line.box[1] {
        closeCode()
        flush()
        out += assetBlocks(p.assets[pending.removeFirst()], lines)
      }
      if line.role == .CODE {
        flush()
        code.append(line.text)
        continue
      }
      closeCode()
      if line.role == .POETRY, let b = partner[i] {
        flush()
        done.insert(i)
        done.insert(b)
        out.append(Block(.COUPLET, parts: [lines[i].text, lines[b].text]))
      } else if line.role == .HEADING {
        flush()
        let text = headingText(p, i, &done)
        let anchor = "h\(headings.count)"
        headings.append(Heading(text: text, chunk: chunks.count, anchor: anchor))
        out.append(Block(.HEADING, text, anchor: anchor))
      } else {
        if line.start || line.role == .CAPTION { flush() }
        para.append(line.text)
      }
    }
    closeCode()
    if !pending.isEmpty {
      flush()
      for k in pending { out += assetBlocks(p.assets[k], lines) }
    } else if para.isEmpty {
      out += notes
      notes = []
    }
    return out
  }

  /// A footnote line opens a new note when it starts with a number or marker, or is indented; otherwise it continues
  /// the last note. A line can also hold the start of the next note ('Term .2: ...').
  private func note(_ line: Line) {
    let parts = splitBefore(line.text).filter { !$0.isBlank }
    for (k, part) in parts.enumerated() {
      if k == 0, let last = notes.last, !line.start, BookRenderer.NOTE_START.find(part) == nil, BookRenderer.TERM_NOTE.find(part) == nil {
        last.text += " " + part
      } else {
        notes.append(Block(.NOTE, part.trim()))
      }
    }
  }

  /// Python's NOTE_INSIDE.split: the whitespace before each note start is dropped.
  private func splitBefore(_ text: String) -> [String] {
    var out: [String] = []
    var pos = 0
    for m in BookRenderer.NOTE_INSIDE.findAll(text) {
      out.append(text.sub(pos, m.range.lowerBound))
      pos = m.range.upperBound
    }
    out.append(text.drop(pos))
    return out
  }

  /// A heading that wraps onto the next line is one heading.
  private func headingText(_ p: Page, _ i: Int, _ done: inout Set<Int>) -> String {
    var line = p.lines[i]
    var text = line.text
    let at = p.order.firstIndex(of: i) ?? -1
    for j in p.order.dropFirst(at + 1) {
      let next = p.lines[j]
      let h = Double(line.box[3] - line.box[1])
      let gap = Double(next.box[1] - line.box[3])
      if next.role != .HEADING || done.contains(j) || BookRenderer.NUMBER_START.containsMatchIn(next.text.trim()) || !(-0.5 * h <= gap && gap < 0.8 * h) { break }
      text += " " + next.text
      done.insert(j)
      line = next
    }
    return text
  }

  private func assetBlocks(_ a: Asset, _ lines: [Line]) -> [Block] {
    let caption = a.captionLines.map { lines[$0].text }.joined(separator: " ")
    if a.label == "table" && !a.cells.isEmpty { return [Block(.TABLE, rows: a.cells, spans: a.spans, caption: caption)] }
    if a.label == "ornament" { return [Block(.ORNAMENT, src: "assets/\(a.file)")] }
    let figure = Block(.FIGURE, src: "assets/\(a.file)", caption: caption)
    return a.text ? [figure] + figureText(a, lines).map { Block(.PARAGRAPH, $0) } : [figure]
  }

  /// The labels of a text picture: columns right to left, each top to bottom, one paragraph per box.
  private func figureText(_ a: Asset, _ lines: [Line]) -> [String] {
    let ids = lines.indices.filter { lines[$0].role == .FIGURE_TEXT && !a.captionLines.contains($0) && containsCenter(a.box.d(), lines[$0].box.d()) }
    let boxes = lines.map { $0.box.d() }
    let hm = lineHeight(ids.map { boxes[$0] })
    var out: [String] = []
    for col in Rules.columns(ids, boxes, hm) {
      var prev: [Double]?
      for i in col.sortedBy({ boxes[$0][1] }) {
        let b = boxes[i]
        if let q = prev, b[1] - q[3] < 0.6 * hm, min(b[2], q[2]) > max(b[0], q[0]) {
          out[out.count - 1] = out[out.count - 1] + " " + lines[i].text
        } else {
          out.append(lines[i].text)
        }
        prev = b
      }
    }
    return out.filter { BookRenderer.WORDY.containsMatchIn($0) }  // not a lone letter or mark from the drawing
  }
}
