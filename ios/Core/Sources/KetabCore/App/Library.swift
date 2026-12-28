import Combine
import Foundation

/// Whether the book's text was asked for as an EPUB file: read all of it first, and then go on with the audio or not.
public enum TextFirst: String { case NO, THEN_AUDIO, ONLY }

public enum Stage: String { case WAITING, MAKING, DONE, STOPPED, FAILED }

public struct AudioChapter: Equatable {
  public let title: String
  public let seconds: Double
  public let ready: Bool

  public init(_ title: String, _ seconds: Double, _ ready: Bool) {
    self.title = title
    self.seconds = seconds
    self.ready = ready
  }
}

/// `at` is its place in the chapter in milliseconds.
public struct Sentence: Equatable {
  public let at: Int
  public let text: String
  public let endsParagraph: Bool
}

public struct Book: Equatable, Identifiable {
  public let id: String
  public var title: String
  public let kind: String  // pdf, epub or txt
  public var stage = Stage.WAITING
  public var progress: Float = 0  // of making the whole book
  public var chapters: [AudioChapter] = []
  public var error = ""
  public var textFirst = TextFirst.NO
  public var from = ""  // the sample book it was made from
  public var run = 0  // goes up when making starts anew, so that older work knows it is over; not saved

  public var working: Bool { stage == .WAITING || stage == .MAKING }

  /// The chapters that can be heard: all before the first that is not ready.
  public var ready: [AudioChapter] { Array(chapters.prefix { $0.ready }) }
}

/// What the app remembers besides the books: a small file of names and values.
public final class Settings {
  private let file: URL
  private var values: [String: Any]
  private let lock = NSLock()

  public init(_ file: URL) {
    self.file = file
    values = (try? Data(contentsOf: file)).flatMap { try? JSONSerialization.jsonObject(with: $0) } as? [String: Any] ?? [:]
  }

  public subscript(name: String) -> Any? {
    get {
      lock.lock()
      defer { lock.unlock() }
      return values[name]
    }
    set {
      lock.lock()
      defer { lock.unlock() }
      values[name] = newValue
      try? JSONSerialization.data(withJSONObject: values).write(to: file, options: .atomic)
    }
  }

  public func all(startingWith prefix: String) -> [String: Any] {
    lock.lock()
    defer { lock.unlock() }
    return values.filter { $0.key.hasPrefix(prefix) }
  }
}

/// The books, each in its own folder: `source.<kind>`, `book.json`, `text/` (what was read), `audio/`.
public final class Library: ObservableObject {
  public static let SAMPLE = "sample"

  /// The books as the screens show them. It follows `all` on the main thread.
  @Published public private(set) var books: [Book] = []
  /// Words the reader corrected: as printed to as it should be said.
  @Published public private(set) var corrections: [String: String] = [:]

  public let settings: Settings
  private let root: URL
  private let lock = NSRecursiveLock()
  private var state: [Book] = []
  private let files = FileManager.default

  /// `base` holds everything of the library. `sample` is the folder of the story that comes with the app.
  public init(_ base: URL, sample: URL? = nil) {
    root = base.appendingPathComponent("books")
    try? files.createDirectory(at: root, withIntermediateDirectories: true)
    settings = Settings(base.appendingPathComponent("settings.json"))
    if let sample { addSample(sample) }
    state = load()
    books = state
    corrections = settings["corrections"] as? [String: String] ?? [:]
  }

  /// The books as they are this moment, on any thread.
  public var all: [Book] {
    lock.lock()
    defer { lock.unlock() }
    return state
  }

  public func dir(_ id: String) -> URL { root.appendingPathComponent(id) }
  public func source(_ b: Book) -> URL { dir(b.id).appendingPathComponent("source.\(b.kind)") }
  public func textDir(_ id: String) -> URL { dir(id).appendingPathComponent("text") }
  public func audio(_ id: String, _ chapter: Int) -> URL { dir(id).appendingPathComponent(String(format: "audio/%03d.m4a", chapter + 1)) }
  public func spoken(_ id: String, _ chapter: Int) -> URL { dir(id).appendingPathComponent(String(format: "audio/%03d.txt", chapter + 1)) }

  /// What the voice was given to say in a chapter, sentence by sentence.
  public func text(_ id: String, _ chapter: Int) -> [Sentence] {
    guard let s = try? String(contentsOf: spoken(id, chapter), encoding: .utf8) else { return [] }
    return s.lines().map { $0.split("\t") }.filter { $0.count > 1 }.compactMap { p in Int(p[0]).map { Sentence(at: $0, text: p[1], endsParagraph: p.count > 2) } }
  }

  public func book(_ id: String) -> Book? { all.first { $0.id == id } }

  /// Puts the short story that comes with the app in a new library, ready to be heard. Once: who deletes it does not get it again.
  private func addSample(_ from: URL) {
    if settings["sample"] as? Bool == true { return }
    if (try? files.contentsOfDirectory(atPath: root.path))?.isEmpty ?? true {
      do {
        try files.createDirectory(at: dir(Self.SAMPLE).appendingPathComponent("audio"), withIntermediateDirectories: true)
        for path in ["audio", ""] {  // book.json last: a half-copied book is not a book
          let folder = path.isEmpty ? from : from.appendingPathComponent(path)
          for name in try files.contentsOfDirectory(atPath: folder.path).sorted() where name.has(".") {
            try files.copyItem(at: folder.appendingPathComponent(name), to: dir(Self.SAMPLE).appendingPathComponent(path).appendingPathComponent(name))
          }
        }
      } catch {
        try? files.removeItem(at: dir(Self.SAMPLE))
      }
    }
    settings["sample"] = true
  }

  /// True the first three times the app is opened.
  public func isNewHere() -> Bool {
    let opened = settings["opened"] as? Int ?? 0
    if opened < 3 { settings["opened"] = opened + 1 }
    return opened < 3
  }

  /// Copies a file into the library, or finds the book when it is already there. Throws a `Failure` with a message for the reader.
  /// `from` is the sample book it is; `copy` writes the file to the place it is given.
  public func add(_ name: String, from: String = "", copy: (URL) throws -> Void) throws -> Book {
    let id = UUID().uuidString.lowercased()
    try files.createDirectory(at: dir(id), withIntermediateDirectories: true)
    let part = dir(id).appendingPathComponent("source.part")
    do {
      try copy(part)
      let kind = try Self.kind(part, name)
      if let same = all.first(where: { files.contentsEqual(atPath: source($0).path, andPath: part.path) }) {
        try? files.removeItem(at: dir(id))
        if !from.isEmpty { update(same.id) { $0.from = from } }
        return book(same.id) ?? same
      }
      let book = Book(id: id, title: Self.title(name), kind: kind, from: from)
      try files.moveItem(at: part, to: source(book))
      lock.lock()
      defer { lock.unlock() }
      save(book)
      state.insert(book, at: 0)
      publish()
      return book
    } catch {
      try? files.removeItem(at: dir(id))
      throw error
    }
  }

  /// What kind of book a file is, by its first bytes and its name.
  static func kind(_ file: URL, _ name: String) throws -> String {
    let handle = try FileHandle(forReadingFrom: file)
    defer { try? handle.close() }
    let head = handle.readData(ofLength: 1024)
    if head.isEmpty { throw Failure("این فایل خالی است.") }
    let s = String(data: head, encoding: .isoLatin1) ?? ""
    if s.has("%PDF-") { return "pdf" }
    if s.startsWith("PK") && (s + name.lowercased()).has("epub") { return "epub" }
    if name.lowercased().endsWith(".txt") { return "txt" }
    throw Failure("فقط PDF، EPUB و TXT پشتیبانی می‌شود.")
  }

  public func update(_ id: String, _ change: (inout Book) -> Void) {
    lock.lock()
    defer { lock.unlock() }
    guard let i = state.firstIndex(where: { $0.id == id }) else { return }
    let old = state[i]
    var new = old
    change(&new)
    var a = old, b = new
    a.progress = 0
    b.progress = 0
    if a != b { save(new) }
    state[i] = new
    publish()
  }

  public func delete(_ id: String) {
    lock.lock()
    defer { lock.unlock() }
    state.removeAll { $0.id == id }
    try? files.removeItem(at: dir(id))
    publish()
  }

  /// Forgets the audio so that the book is made again; what was read of it stays.
  public func remake(_ id: String) {
    lock.lock()
    defer { lock.unlock() }
    update(id) {
      $0.stage = .WAITING
      $0.progress = 0
      $0.chapters = []
      $0.error = ""
      $0.run += 1
    }
    try? files.removeItem(at: dir(id).appendingPathComponent("audio"))
  }

  public func correct(_ word: String, _ say: String?) {
    var fixes = settings["corrections"] as? [String: String] ?? [:]
    if let say, !say.isBlank { fixes[word.trim()] = say.trim() } else { fixes[word.trim()] = nil }
    settings["corrections"] = fixes
    onMain { self.corrections = fixes }
  }

  /// The words to correct, for the voice.
  public var fixes: [String: String] { settings["corrections"] as? [String: String] ?? [:] }

  /// Copies of the audio with names for people, to hand to other apps: one file, or one for each chapter.
  public func export(_ b: Book, oneFile: Bool) async throws -> [URL] {
    let out = try outbox()
    let chapters = b.ready
    let made = chapters.indices.map { audio(b.id, $0) }
    if oneFile {
      let whole = out.appendingPathComponent(Self.fileName(b.title) + ".m4a")
      try await AudioFile.join(made, whole)
      return [whole]
    }
    return try chapters.enumerated().map { i, c -> URL in
      let to = out.appendingPathComponent(String(format: "%03d - ", i + 1) + Self.fileName(c.title) + ".m4a")
      try files.copyItem(at: made[i], to: to)
      return to
    }
  }

  /// An empty folder for files that are handed to other apps.
  private func outbox() throws -> URL {
    let out = files.temporaryDirectory.appendingPathComponent("ketab-out")
    try? files.removeItem(at: out)
    try files.createDirectory(at: out, withIntermediateDirectories: true)
    return out
  }

  /// The book's chapters when all of its text is known, which for a PDF is only after its last page was read.
  private func chapters(_ b: Book) throws -> [Chapter]? {
    let draft = Draft(textDir(b.id).appendingPathComponent("chapters.json"))
    if draft.complete { return draft.chapters }
    return b.kind == "txt" ? Chapters.of(TextFiles.txt(try Data(contentsOf: source(b)))) : nil
  }

  /// The book as an EPUB file, for reading apps. `cover` draws its front. Nil when its text was not read to the end yet.
  public func saveEpub(_ b: Book, cover: (String) -> Data?) throws -> URL? {
    let to = try outbox().appendingPathComponent(Self.fileName(b.title) + ".epub")
    if b.kind == "epub" {
      try files.copyItem(at: source(b), to: to)
      return to
    }
    guard let chapters = try chapters(b) else { return nil }
    if chapters.isEmpty { throw Failure("در این کتاب متنی پیدا نشد.") }
    let id = UUID(uuidString: b.id)?.uuidString.lowercased() ?? "00000000-0000-4000-8000-000000000000"
    try Epub.write(id: id, title: b.title, chapters: chapters, cover: cover(b.title)).write(to: to)
    return to
  }

  private static let UNSAFE = Rx("[\\\\/:*?\"<>|\\p{Cntrl}]")

  static func fileName(_ t: String) -> String {
    let name = UNSAFE.replace(t, " ").trim().trim { $0 == "." }
    return (name.isEmpty ? "کتاب" : name).take(60)
  }

  /// A book's title from the name of its file.
  public static func title(_ file: String) -> String { bookTitle(file) }

  private func save(_ b: Book) {
    let o: [String: Any] = [
      "title": b.title, "kind": b.kind, "stage": b.stage.rawValue, "progress": Double(b.progress), "error": b.error,
      "textFirst": b.textFirst.rawValue, "from": b.from,
      "chapters": b.chapters.map { ["title": $0.title, "seconds": $0.seconds, "ready": $0.ready] as [String: Any] },
    ]
    try? JSONSerialization.data(withJSONObject: o).write(to: dir(b.id).appendingPathComponent("book.json"), options: .atomic)
  }

  private func load() -> [Book] {
    let folders = (try? files.contentsOfDirectory(at: root, includingPropertiesForKeys: nil)) ?? []
    let found = folders.map { $0.appendingPathComponent("book.json") }.compactMap { file -> (Date, Book)? in
      guard let data = try? Data(contentsOf: file), let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
            let title = o["title"] as? String, let kind = o["kind"] as? String, let list = o["chapters"] as? [[String: Any]]
      else { return nil }
      var b = Book(id: file.deletingLastPathComponent().lastPathComponent, title: title, kind: kind)
      b.stage = (o["stage"] as? String).flatMap { Stage(rawValue: $0) } ?? .STOPPED
      b.progress = (o["progress"] as? NSNumber)?.floatValue ?? 0
      b.chapters = list.compactMap { c -> AudioChapter? in
        guard let t = c["title"] as? String, let s = c["seconds"] as? NSNumber, let r = c["ready"] as? Bool else { return nil }
        return AudioChapter(t, s.doubleValue, r)
      }
      b.error = o["error"] as? String ?? ""
      b.textFirst = (o["textFirst"] as? String).flatMap { TextFirst(rawValue: $0) } ?? .NO
      b.from = o["from"] as? String ?? ""
      let changed = (try? file.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate ?? .distantPast
      return (changed, b)
    }
    return found.sorted { $0.0 > $1.0 }.map(\.1)
  }

  /// Shows the books as they are now. Asked on any thread; the screens get them on the main one.
  private func publish() {
    let now = state
    onMain { self.books = now }
  }

  private func onMain(_ work: @escaping () -> Void) {
    if Thread.isMainThread { work() } else { DispatchQueue.main.async(execute: work) }
  }
}
