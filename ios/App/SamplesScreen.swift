import KetabCore
import SwiftUI

/// The sample books: a touch downloads one and starts making its audio. Leaving the page stops the download.
/// This page, through `Samples`, is the only place where the app goes online.
struct SamplesScreen: View {
  @EnvironmentObject private var model: AppModel
  @EnvironmentObject private var library: Library
  @State private var samples: [Sample]?
  @State private var failed = false
  @State private var unreadable = false  // there are books, but only of a kind that this version cannot read
  @State private var attempt = 0
  @State private var coming: String?  // the one being downloaded
  @State private var share: Float = 0
  @State private var download: Task<Void, Never>?

  var body: some View {
    Group {
      if let list = samples, !list.isEmpty {
        ScrollView {
          LazyVStack(alignment: .leading, spacing: 0) {
            Text("روی هر کتاب بزنید تا از اینترنت گرفته شود و ساختن صدایش شروع شود. اینترنت فقط برای همین لازم است.")
              .foregroundColor(Theme.quiet).padding(.bottom, 8)
            ForEach(list) { row($0) }
          }
          .padding(.horizontal, 16)
          .padding(.top, 8)
          .padding(.bottom, 24)
        }
      } else if failed || samples != nil {
        VStack(spacing: 16) {
          Text(
            failed ? "فهرست کتاب‌ها باز نشد. اینترنت گوشی روشن است؟"
              : unreadable ? "کتاب‌های نمونه فعلاً همه PDF هستند و این نسخه هنوز کتاب PDF نمی‌خواند."
              : "فعلاً کتابی این‌جا نیست. بعداً سر بزنید."
          ).multilineTextAlignment(.center)
          Button("دوباره امتحان کن") {
            samples = nil
            attempt += 1
          }
          .buttonStyle(FilledButton()).fixedSize()
        }
        .padding(32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
      } else {
        ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
      }
    }
    .background(Theme.background)
    .navigationTitle("کتاب‌های نمونه")
    .navigationBarTitleDisplayMode(.inline)
    .task(id: attempt) {
      failed = false
      do {
        // books this version cannot read are not offered
        let all = try await Samples.list()
        let readable = all.filter { Maker.readsPdf || !$0.file.lowercased().hasSuffix(".pdf") }
        unreadable = readable.isEmpty && !all.isEmpty
        samples = readable
      } catch {
        if !Task.isCancelled { failed = true }
      }
    }
    .onDisappear { download?.cancel() }
  }

  private func row(_ s: Sample) -> some View {
    let have = library.books.first { $0.from == s.id }
    let on = coming == s.id
    return Button {
      if let have { model.added(have) } else { get(s) }
    } label: {
      HStack(spacing: 14) {
        Cover(title: s.title, width: 54)
        VStack(alignment: .leading, spacing: 4) {
          Text(s.title).font(Theme.font(16, .bold)).lineLimit(2).foregroundColor(Theme.onSurface)
          Text(on ? "در حال گرفتن… \(persianDigits(Int(share * 100)))٪" : have != nil ? "در کتاب‌های شما هست" : "گرفتن و ساختن صدا")
            .font(Theme.small).foregroundColor(Theme.quiet)
          if on { Bar(value: share).padding(.top, 2) }
        }
        .multilineTextAlignment(.leading)
        .frame(maxWidth: .infinity, alignment: .leading)
      }
      .padding(.vertical, 12)
      .contentShape(Rectangle())
    }
    .buttonStyle(.plain)
    .disabled(coming != nil)
  }

  private func get(_ sample: Sample) {
    coming = sample.id
    share = 0
    download = Task { @MainActor in
      let file = FileManager.default.temporaryDirectory.appendingPathComponent("sample-\(UUID().uuidString)")
      defer { try? FileManager.default.removeItem(at: file) }
      do {
        try await Samples.download(sample, to: file) { p in DispatchQueue.main.async { share = p } }
        try Task.checkCancellation()
        let book = try library.add(sample.file, from: sample.id) { try FileManager.default.moveItem(at: file, to: $0) }
        coming = nil
        model.added(book)
      } catch {
        coming = nil
        if !Task.isCancelled { model.message = "کتاب گرفته نشد. اینترنت و جای خالی گوشی را ببینید و دوباره امتحان کنید." }
      }
    }
  }
}
