import Foundation

/// Makes the audio of the waiting books, one after another, on a thread of its own. Every finished sentence and chapter
/// is kept if it is stopped: iOS stops an app that is not on the screen, and the work goes on when it is opened again.
public final class Maker {
  private let library: Library
  private let models: URL
  private let lexicon: URL
  private let cleaner: URL
  private let lock = NSLock()
  private var active = false  // the thread is at work

  /// Called on the main thread when the work starts or ends, so that the app can keep the screen awake meanwhile.
  public var onActive: ((Bool) -> Void)?

  /// `models` is the folder of the model files, `lexicon` the English dictionary, `cleaner` the file `cleaner.bin`
  /// that PDF books need: when it is not given, it is looked for beside the folder of the models.
  public init(library: Library, models: URL, lexicon: URL, cleaner: URL? = nil) {
    self.library = library
    self.models = models
    self.lexicon = lexicon
    self.cleaner = cleaner ?? models.deletingLastPathComponent().appendingPathComponent("cleaner.bin")
  }

  /// Phones slow down when every core is busy; the fast cores are usually at most four.
  public static var threads: Int { min(4, max(2, ProcessInfo.processInfo.activeProcessorCount / 2)) }

  public var isActive: Bool {
    lock.lock()
    defer { lock.unlock() }
    return active
  }

  public func start(_ id: String) {
    library.update(id) {
      $0.stage = .WAITING
      $0.error = ""
      $0.run += 1
    }
    wake()
  }

  /// Goes on with unfinished books. Work in progress is left alone: it takes the next book by itself.
  public func wake() {
    lock.lock()
    defer { lock.unlock() }
    if active || !library.all.contains(where: \.working) { return }
    active = true
    let thread = Thread { [weak self] in self?.work() }
    thread.stackSize = 8 << 20
    thread.qualityOfService = .userInitiated
    thread.name = "maker"
    thread.start()
    tell(true)
  }

  /// Reads the rest of the book's text first, for an EPUB file; the audio waits for that long.
  public func wantText(_ id: String) {
    guard let b = library.book(id) else { return }
    library.update(id) {
      $0.progress = 0
      $0.textFirst = b.working ? .THEN_AUDIO : .ONLY
    }
    if b.working { wake() } else { start(id) }
  }

  public func stop(_ id: String) {
    library.update(id) {
      if $0.working {
        $0.stage = .STOPPED
        $0.textFirst = .NO
      }
    }
  }

  private func tell(_ on: Bool) {
    DispatchQueue.main.async { self.onActive?(on) }
  }

  private func work() {
    while true {
      let waiting = library.all.filter(\.working)
      guard let book = waiting.last(where: { $0.stage == .MAKING }) ?? waiting.last else {
        lock.lock()
        // a book that came just now is not missed: whoever added it saw `active` and left it to this thread
        if library.all.contains(where: \.working) {
          lock.unlock()
          continue
        }
        active = false
        lock.unlock()
        tell(false)
        return
      }
      do {
        try autoreleasepool { try make(book) }
      } catch {
        let message = Self.message(error)
        library.update(book.id) {
          if $0.run == book.run {
            $0.stage = .FAILED
            $0.error = message
          }
        }
      }
    }
  }

  /// What to tell the reader: the message itself when it is in Persian.
  static func message(_ e: Error) -> String {
    if let f = e as? Failure, f.message.any({ (0x0622...0x06CC).contains($0.value) }) { return f.message }
    let n = e as NSError
    if n.domain == NSCocoaErrorDomain && n.code == NSFileWriteOutOfSpaceError || n.domain == NSPOSIXErrorDomain && n.code == Int(ENOSPC) { return "فضای خالی گوشی کافی نیست." }
    if n.domain == NSCocoaErrorDomain && (NSFileReadNoSuchFileError...NSFileReadUnknownStringEncodingError).contains(n.code) { return "این فایل خراب است یا خوانده نمی‌شود." }
    return "این کتاب تبدیل نشد."
  }

  private func running(_ b: Book) -> Bool {
    guard let now = library.book(b.id) else { return false }
    return now.working && now.run == b.run
  }

  /// Changes the book unless it was stopped, deleted or started anew meanwhile.
  private func update(_ b: Book, _ change: (inout Book) -> Void) {
    library.update(b.id) { if $0.working && $0.run == b.run { change(&$0) } }
  }

  private func voice() throws -> Voice {
    let dir = models, words = lexicon
    let table = dir.appendingPathComponent("breaths.tsv")
    let breaths = FileManager.default.fileExists(atPath: table.path) ? try Breaths.load(table) : nil
    let front = FrontEnd(try Pronouncer(dir, threads: Self.threads), corrections: library.fixes, breaths: breaths) { try EnglishPhonemizer.load(words) }
    return try Voice(dir, front: front, threads: Self.threads)
  }

  /// Reads until a chapter is complete, says it, and reads on: the first chapter is there long before the last page.
  private func make(_ book: Book) throws {
    update(book) { $0.stage = .MAKING }
    let source = library.source(book)
    let draft = Draft(library.textDir(book.id).appendingPathComponent("chapters.json"))
    let pdf = try book.kind == "pdf" ? PdfBook(source, library.textDir(book.id), cleaner: cleaner) : nil
    // The voice and the models that read pages are never in memory together: one is let go before the other is loaded.
    var eyes: BookModels?
    var voice: Voice?
    var pages = 1
    var read: Float = draft.complete ? 1 : 0  // share of the pages

    // Until the first chapter is there the bar is about that chapter alone, then about the whole book.
    var first = library.book(book.id)?.ready.isEmpty ?? true
    var before: Float = 0

    func progress(_ spoken: Double) {
      var p: Float
      if textFirst(book, draft) {
        p = read
      } else if first {
        if let c = draft.chapters.first {
          p = before + (1 - before) * Float(spoken / Double(max(1, c.letters)))
        } else {
          p = 0.5 * (1 - exp(-read * Float(pages) / 10))
        }
      } else {
        let known = draft.complete ? 1.0 : min(1.0, max(0.01, Double(draft.nextPage) / Double(pages)))
        p = Float(Double(Self.READING) * Double(read) + Double(1 - Self.READING) * spoken * known / Double(max(1, draft.letters)))
      }
      p = min(0.99, max(0, p))
      if first && draft.chapters.isEmpty { before = p }
      update(book) { $0.progress = max($0.progress, p) }
    }

    var next = 0
    var spoken = 0.0
    while running(book) {
      if draft.complete && wantsText(book) && !giveText(book) { return }
      while next < draft.chapters.count && !textFirst(book, draft) {
        let chapter = draft.chapters[next]
        let known = library.book(book.id).flatMap { next < $0.chapters.count ? $0.chapters[next] : nil }
        if known?.ready != true || !FileManager.default.fileExists(atPath: library.audio(book.id, next).path) {
          let index = next
          update(book) { $0.chapters = Array($0.chapters.prefix(index)) + [AudioChapter(chapter.title, 0, false)] }
          if voice == nil {
            eyes = nil
            voice = try self.voice()
          }
          let base = spoken
          guard let seconds = try speak(book, draft, next, chapter, voice!, { progress(base + $0 * Double(chapter.letters)) }) else {
            if !running(book) { return }
            break  // the whole text is wanted first; this chapter is said again later
          }
          let wasFirst = first
          update(book) {
            if wasFirst { $0.progress = 0 }
            $0.chapters = Array($0.chapters.prefix(index)) + [AudioChapter(chapter.title, seconds, true)]
          }
          first = false
        }
        spoken += Double(chapter.letters)
        next += 1
      }
      if draft.complete {
        if next == draft.chapters.count { break }
        continue
      }
      if let pdf {
        let base = spoken
        let more = try pdf.read(
          draft,
          { () throws -> BookModels in
            if let m = eyes { return m }
            voice = nil
            let m = try PdfBook.models(self.models, Self.threads)
            eyes = m
            return m
          },
          { done, total in
            pages = max(1, total)
            read = Float(done) / Float(max(1, total))
            progress(base)
            return self.running(book)
          })
        if !more { return }
      } else if book.kind == "epub" {
        try draft.add(TextFiles.epub(source), nextPage: 0, last: true)
      } else {
        try draft.add(TextFiles.txt(Data(contentsOf: source)), nextPage: 0, last: true)
      }
      if draft.chapters.isEmpty && draft.complete { throw Failure("در این کتاب متنی پیدا نشد.") }
    }
    if !running(book) { return }
    update(book) {
      $0.stage = .DONE
      $0.progress = 1
    }
  }

  private func wantsText(_ b: Book) -> Bool { library.book(b.id).map { $0.textFirst != .NO } ?? false }

  private func textFirst(_ b: Book, _ draft: Draft) -> Bool { !draft.complete && wantsText(b) }

  /// The text is all there, as was asked for an EPUB file. False if that was all that was wanted.
  private func giveText(_ b: Book) -> Bool {
    guard let now = library.book(b.id) else { return false }
    let only = now.textFirst == .ONLY
    update(b) {
      $0.textFirst = .NO
      $0.progress = 0
      if only { $0.stage = .STOPPED }
    }
    return !only
  }

  /// The chapter's length in seconds, or nil when it was stopped.
  private func speak(_ book: Book, _ draft: Draft, _ index: Int, _ chapter: Chapter, _ voice: Voice, _ onPart: (Double) -> Void) throws -> Double? {
    let all = chapter.paragraphs.flatMap(SpeechText.utterances)
    let out = try Takes(library.audio(book.id, index), sampleRate: Voice.SAMPLE_RATE)
    let done = out.lines  // what was said before a stop is kept
    var spoken = out.text
    if done == 0 { try out.silence(300) }
    for (k, u) in all.dropFirst(done).enumerated() {
      if !running(book) || textFirst(book, draft) { return nil }
      spoken += "\(Int(out.seconds * 1000))\t\(u.text.replace("\n", " "))" + (u.pauseMs == SpeechText.PAUSE_PARAGRAPH ? "\t¶\n" : "\n")
      try autoreleasepool {
        try out.write(voice.speak(u.text))
        try out.silence(u.pauseMs)
        try out.keep(spoken)
      }
      onPart(Double(done + k + 1) / Double(all.count))
    }
    try spoken.write(to: library.spoken(book.id, index), atomically: true, encoding: .utf8)
    try out.finish()
    return out.seconds
  }

  private static let READING: Float = 0.2  // reading's share of the work

  /// Whether this version makes books of PDF files: their pages are read as pictures.
  public static let readsPdf = true
}
