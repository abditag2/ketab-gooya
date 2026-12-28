import Foundation

/// A book in the shared folder.
public struct Sample: Equatable, Identifiable {
  public let id: String
  public let title: String
  public let file: String

  public init(id: String, title: String, file: String) {
    self.id = id
    self.title = title
    self.file = file
  }
}

/// The sample books: whatever PDF, EPUB and TXT files are in a public Google Drive folder, read without an account.
/// This is the only code in the app that goes online, and only when the reader opens the sample books. It sends nothing about the reader or their books.
public enum Samples {
  private static let FOLDER = "14qjCr4aXt2-qN3AIsE5lmtGQnmuPVrkU"

  /// No cookies and nothing kept on disk.
  private static func session(_ delegate: URLSessionDelegate? = nil) -> URLSession {
    let c = URLSessionConfiguration.ephemeral
    c.timeoutIntervalForRequest = 30
    c.waitsForConnectivity = false
    return URLSession(configuration: c, delegate: delegate, delegateQueue: nil)
  }

  public static func list() async throws -> [Sample] {
    let s = session()
    defer { s.finishTasksAndInvalidate() }
    let (data, response) = try await s.data(from: URL(string: "https://drive.google.com/embeddedfolderview?id=\(FOLDER)")!)
    guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw Failure("answer \((response as? HTTPURLResponse)?.statusCode ?? 0)") }
    return try parse(String(decoding: data, as: UTF8.self))
  }

  /// Copies the book to a file. `progress` gets the share that is here. Cancelling the task stops it.
  public static func download(_ sample: Sample, to: URL, progress: @escaping (Float) -> Void) async throws {
    // confirm=t: also for big files, for which Google shows a page with a question first
    let url = URL(string: "https://drive.usercontent.google.com/download?id=\(sample.id)&export=download&confirm=t")!
    let download = Download(to, progress)
    let s = session(download)
    defer { s.finishTasksAndInvalidate() }
    let task = s.downloadTask(with: url)
    try await withTaskCancellationHandler {
      try await withCheckedThrowingContinuation { (c: CheckedContinuation<Void, Error>) in
        download.done = c
        task.resume()
      }
    } onCancel: {
      task.cancel()
    }
  }

  private final class Download: NSObject, URLSessionDownloadDelegate {
    private let to: URL
    private let progress: (Float) -> Void
    private var failure: Error?
    var done: CheckedContinuation<Void, Error>?

    init(_ to: URL, _ progress: @escaping (Float) -> Void) {
      self.to = to
      self.progress = progress
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didWriteData bytesWritten: Int64, totalBytesWritten: Int64, totalBytesExpectedToWrite: Int64) {
      progress(totalBytesExpectedToWrite > 0 ? Float(totalBytesWritten) / Float(totalBytesExpectedToWrite) : 0)
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
      let response = downloadTask.response as? HTTPURLResponse
      do {
        guard response?.statusCode == 200 else { throw Failure("answer \(response?.statusCode ?? 0)") }
        if (response?.mimeType ?? "").hasPrefix("text/html") { throw Failure("a page came in place of the book") }
        try? FileManager.default.removeItem(at: to)
        try FileManager.default.moveItem(at: location, to: to)
      } catch {
        failure = error
      }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
      if let e = error ?? failure { done?.resume(throwing: e) } else { done?.resume() }
      done = nil
    }
  }

  /// The books on Google's page for a folder. Throws when it is another kind of page, so that this is not taken for an empty folder.
  public static func parse(_ page: String) throws -> [Sample] {
    if !page.has("flip-entries") { throw Failure("not the page of a folder") }
    return page.split("id=\"entry-").dropFirst().compactMap { e -> Sample? in
      let id = e.substringBefore("\"")
      guard let file = TITLE.find(e).map({ plain($0.groups[1]).trim() }) else { return nil }
      if !ID.matches(id) || !KINDS.contains(file.substringAfterLast(".", "").lowercased()) { return nil }
      return Sample(id: id, title: bookTitle(file), file: file)
    }
  }

  private static func plain(_ s: String) -> String {
    MARK.replace(s) { m in
      switch m.groups[1] {
      case "amp": return "&"
      case "lt": return "<"
      case "gt": return ">"
      case "quot": return "\""
      default: return UInt32(m.groups[1].drop(1)).flatMap { Char($0) }.map { String($0) } ?? m.value
      }
    }
  }

  private static let KINDS: Set<String> = ["pdf", "epub", "txt"]
  private static let ID = Rx("[\\w-]+")
  private static let TITLE = Rx("flip-entry-title\">([^<]*)<")
  private static let MARK = Rx("&(amp|lt|gt|quot|#[0-9]{1,7});")
}

private let TITLE_SPACES = Rx("[_\\-\\s]+")

/// A book's title from the name of its file.
public func bookTitle(_ file: String) -> String {
  let t = TITLE_SPACES.replace(file.substringBeforeLast("."), " ").trim()
  return (t.isEmpty ? "کتاب" : t).take(120)
}
