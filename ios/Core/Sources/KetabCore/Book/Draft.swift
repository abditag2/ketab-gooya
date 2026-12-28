import Foundation

/// What has been read of a book so far, on disk, so that making it goes on from there and chapters never change.
public final class Draft {
  private let file: URL
  private let cutter = Chapters()
  public private(set) var chapters: [Chapter] = []

  /// The first page whose text is not in here yet.
  public private(set) var nextPage = 0
  public private(set) var complete = false

  /// Letters read, also those of the chapter that is not complete.
  public var letters: Int { chapters.reduce(0) { $0 + $1.letters } + cutter.size }

  public init(_ file: URL) {
    self.file = file
    guard let data = try? Data(contentsOf: file) else { return }
    guard let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
          let list = o["chapters"] as? [[String: Any]], let next = o["nextPage"] as? Int, let done = o["complete"] as? Bool,
          let title = o["title"] as? String, let piece = o["piece"] as? Int, let text = o["text"] as? [String]
    else { return }
    var read: [Chapter] = []
    for c in list {
      guard let t = c["title"] as? String, let p = c["text"] as? [String] else { return }
      read.append(Chapter(t, p))
    }
    chapters = read
    nextPage = next
    complete = done
    cutter.title = title
    cutter.piece = piece
    cutter.count = read.count
    cutter.inSources = o["inSources"] as? Bool ?? false
    cutter.body = text
  }

  public func add(_ parts: [Part], nextPage: Int, last: Bool) throws {
    for p in parts { chapters += cutter.add(p) }
    if last { chapters += cutter.finish() }
    self.nextPage = nextPage
    complete = last
    try save()
  }

  private func save() throws {
    try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
    let o: [String: Any] = [
      "nextPage": nextPage, "complete": complete, "title": cutter.title, "piece": cutter.piece, "inSources": cutter.inSources,
      "text": cutter.body, "chapters": chapters.map { ["title": $0.title, "text": $0.paragraphs] as [String: Any] },
    ]
    try JSONSerialization.data(withJSONObject: o).write(to: file, options: .atomic)
  }
}
