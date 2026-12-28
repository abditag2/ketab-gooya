import KetabCore
import SwiftUI
import UIKit

private enum Sheet: Identifiable {
  case chapters, speed, sleep, save
  case share([URL])

  var id: String {
    switch self {
    case .chapters: return "chapters"
    case .speed: return "speed"
    case .sleep: return "sleep"
    case .save: return "save"
    case .share: return "share"
    }
  }
}

private enum Question { case remake, rename, delete }

private let READING = "در حال آماده کردن نسخه‌ی خواندنی. وقتی تمام شد، همین‌جا خبرتان می‌کنیم."
private let KEEP_OPEN = "وقتی برنامه بسته یا پشت برنامه‌های دیگر است، آیفون کارش را متوقف می‌کند. برنامه را باز بگذارید و گوشی را به شارژ بزنید. اگر بسته شد، بار بعد از همان‌جا ادامه می‌دهد."

/// The player of one book. While its first chapter is being made it says so instead.
struct BookScreen: View {
  @EnvironmentObject private var model: AppModel
  @EnvironmentObject private var library: Library
  @EnvironmentObject private var player: Player
  let id: String

  @State private var sheet: Sheet?
  @State private var question: Question?
  @State private var text = false
  @State private var name = ""
  @State private var wantsEpub = false
  @State private var dragged: Double?

  var body: some View {
    if let book = library.books.first(where: { $0.id == id }) { page(book) } else { Color.clear }
  }

  private func page(_ book: Book) -> some View {
    GeometryReader { g in
      ScrollView {
        VStack(spacing: 16) {
          Cover(title: book.title, width: min(300, max(96, g.size.height - 430)) * 0.72)
          VStack(spacing: 4) {
            Text(book.title).font(Theme.titleLarge).multilineTextAlignment(.center).lineLimit(2)
            if !book.ready.isEmpty {
              Text(title(book, chapter(book))).foregroundColor(Theme.quiet).multilineTextAlignment(.center).lineLimit(1)
            }
          }
          if book.ready.isEmpty { making(book) } else { controls(book) }
        }
        .padding(.horizontal, 24)
        .padding(.bottom, 16)
        .frame(maxWidth: .infinity, minHeight: g.size.height)
      }
    }
    .background(Theme.background)
    .navigationBarTitleDisplayMode(.inline)
    .toolbar {
      ToolbarItem(placement: .navigationBarTrailing) {
        Menu {
          if !book.ready.isEmpty { Button("ذخیره در گوشی") { sheet = .save } }
          Button("نسخه‌ی خواندنی (EPUB)") { epub(book) }
          Button("ساختن دوباره") { question = .remake }
          Button("تغییر نام") {
            name = book.title
            question = .rename
          }
          if book.working { Button("توقف ساخت") { model.maker.stop(id) } }
          Button("حذف کتاب", role: .destructive) { question = .delete }
        } label: {
          Image(systemName: "ellipsis.circle")
        }
        .accessibilityLabel("گزینه‌ها")
        .accessibilityIdentifier("options")
      }
    }
    .sheet(item: $sheet) { s in
      sheetBody(s, book).environmentObject(player).environment(\.layoutDirection, .rightToLeft).font(Theme.body)
    }
    .fullScreenCover(isPresented: $text) {
      TextScreen(book: book) { text = false }.environmentObject(library).environmentObject(player).environment(\.layoutDirection, .rightToLeft).font(Theme.body)
    }
    .alert("کتاب دوباره ساخته شود؟", isPresented: asking(.remake)) {
      Button("بساز") {
        player.forget(id)
        library.remake(id)
        model.maker.start(id)
      }
      Button("نه", role: .cancel) {}
    } message: {
      Text("صدای قبلی پاک می‌شود و کتاب با تلفظ‌های اصلاح‌شده از اول خوانده می‌شود.")
    }
    .alert("نام کتاب", isPresented: asking(.rename)) {
      TextField("نام کتاب", text: $name)
      Button("ذخیره") {
        let new = String(name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(120))
        if !new.isEmpty { library.update(id) { $0.title = new } }
      }
      Button("نه", role: .cancel) {}
    }
    .alert("این کتاب حذف شود؟", isPresented: asking(.delete)) {
      Button("حذف", role: .destructive) {
        model.path.removeAll { $0 == .book(id) }
        player.forget(id)
        library.delete(id)
      }
      Button("نه", role: .cancel) {}
    } message: {
      Text("صدایی که ساخته شده هم پاک می‌شود.")
    }
    .onChange(of: book.textFirst) { now in
      if now == .NO && wantsEpub { epub(book) }  // the text was read to its end for the EPUB file that was asked for
    }
  }

  private func asking(_ q: Question) -> Binding<Bool> {
    Binding(get: { question == q }, set: { if !$0 && question == q { question = nil } })
  }

  /// The chapter the listener is in.
  private func chapter(_ book: Book) -> Int {
    if player.bookId == id { return player.chapter }
    return player.places[id].flatMap { p -> Int? in p.finished ? nil : p.chapter } ?? 0
  }

  private func title(_ book: Book, _ chapter: Int) -> String { chapter < book.chapters.count ? book.chapters[chapter].title : "" }

  /// Hands the book's text to other apps as an EPUB file; a PDF that was not read to its end is read first.
  private func epub(_ book: Book) {
    wantsEpub = false
    Task.detached { [library] in
      let result = Result { try library.saveEpub(book) { Covers.jacket($0) } }
      await MainActor.run {
        switch result {
        case .success(let url?): sheet = .share([url])
        case .success(nil):
          wantsEpub = true
          model.maker.wantText(id)
        case .failure(let e): model.message = (e as? Failure)?.message ?? "ذخیره نشد. شاید گوشی جای خالی ندارد."
        }
      }
    }
  }

  @ViewBuilder
  private func making(_ book: Book) -> some View {
    if book.working && book.textFirst != .NO {
      Bar(value: book.progress)
      Text(READING).multilineTextAlignment(.center)
    } else if book.working {
      Bar(value: book.progress)
      Text(book.stage == .WAITING ? "در نوبت ساخت" : "فصل اول در حال ساخت است").font(Theme.font(16, .medium)).multilineTextAlignment(.center)
      Group {
        Text("به‌محض این‌که آماده شد می‌توانید گوش کنید.")
        Text("این کار زمان می‌برد و طبیعی است: همه چیز روی گوشی خودتان انجام می‌شود و هیچ چیز از گوشی بیرون نمی‌رود. لطفاً صبور باشید و برنامه را نبندید.")
        Text(KEEP_OPEN)
      }
      .font(Theme.font(14)).foregroundColor(Theme.quiet).multilineTextAlignment(.center)
    } else {
      if book.stage == .FAILED { Text(book.error).foregroundColor(Theme.error).multilineTextAlignment(.center) }
      Button(book.stage == .FAILED ? "دوباره امتحان کن" : "ساختن کتاب صوتی") { model.maker.start(id) }
        .buttonStyle(FilledButton()).fixedSize()
    }
  }

  @ViewBuilder
  private func controls(_ book: Book) -> some View {
    let here = player.bookId == id
    let place = player.places[id].flatMap { p -> Place? in p.finished ? nil : p }
    let chapter = self.chapter(book)
    let length = here && player.duration > 0 ? player.duration : Int((chapter < book.chapters.count ? book.chapters[chapter].seconds : 0) * 1000)
    let at = here ? player.position : place?.ms ?? 0
    // like the tape it stands for, time runs left to right in every language
    VStack(spacing: 8) {
      Slider(
        value: Binding(get: { dragged ?? Double(at) }, set: { dragged = $0 }), in: 0...Double(max(1, length)),
        onEditingChanged: { editing in
          if !editing, let d = dragged {
            player.seek(Int(d))
            dragged = nil
          }
        }
      )
      .disabled(!here)
      .accessibilityLabel("جای پخش")
      HStack {
        Text(clock(Int(dragged ?? Double(at))))
        Spacer()
        Text(clock(length))
      }
      .font(Theme.small).foregroundColor(Theme.quiet)
      HStack {
        Spacer()
        Button { player.back() } label: { Image(systemName: "gobackward.10").font(.system(size: 32)).frame(width: 64, height: 64) }
          .disabled(!here).accessibilityLabel("۱۰ ثانیه عقب")
        Spacer()
        let on = here && player.playing
        Button { player.toggle(id) } label: {
          Image(systemName: on ? "pause.fill" : "play.fill").font(.system(size: 34)).frame(width: 80, height: 80)
            .background(Theme.primary, in: Circle()).foregroundColor(Theme.onPrimary)
        }
        .accessibilityLabel(on ? "مکث" : "پخش").accessibilityIdentifier("play")
        Spacer()
        Button { player.forward() } label: { Image(systemName: "goforward.30").font(.system(size: 32)).frame(width: 64, height: 64) }
          .disabled(!here).accessibilityLabel("۳۰ ثانیه جلو")
        Spacer()
      }
    }
    .environment(\.layoutDirection, .leftToRight)
    .frame(maxWidth: 520)

    HStack(spacing: 8) {
      tile("speed", "سرعت", speedName(player.speed)) { sheet = .speed }
      tile("chapters", "فصل‌ها", persianDigits(book.ready.count)) { sheet = .chapters }
      tile("sleep", "تایمر خواب", sleepName(player.sleep)) { sheet = .sleep }
    }
    .frame(maxWidth: 520)

    Button("دیدن متن") { text = true }.buttonStyle(OutlinedButton()).accessibilityIdentifier("text")

    if book.working {
      VStack(spacing: 6) {
        Text(book.textFirst != .NO ? READING : here && player.waiting ? "فصل بعد تا کمی دیگر آماده می‌شود" : "بقیه‌ی کتاب در حال ساخت است")
          .font(Theme.small).foregroundColor(Theme.quiet).multilineTextAlignment(.center)
        Bar(value: book.progress)
      }
    } else if book.stage != .DONE {
      Button("ساختن بقیه‌ی کتاب") { model.maker.start(id) }.font(Theme.font(15, .medium))
    }
  }

  private func tile(_ id: String, _ name: String, _ value: String, _ action: @escaping () -> Void) -> some View {
    Button(action: action) {
      VStack(spacing: 2) {
        Text(name).font(Theme.small).foregroundColor(Theme.quiet).lineLimit(1)
        Text(value).font(Theme.font(14, .bold)).foregroundColor(Theme.onSurface).lineLimit(1)
      }
      .padding(.horizontal, 4)
      .padding(.vertical, 10)
      .frame(maxWidth: .infinity, minHeight: 64)
      .background(Theme.surfaceHigh, in: RoundedRectangle(cornerRadius: 16))
    }
    .buttonStyle(.plain)
    .accessibilityIdentifier(id)
  }

  @ViewBuilder
  private func sheetBody(_ s: Sheet, _ book: Book) -> some View {
    switch s {
    case .chapters:
      ChapterList(book: book) {
        player.open(id, at: $0)
        sheet = nil
      }
      .presentationDetents([.medium, .large])
    case .speed:
      Choices(title: "سرعت خواندن", all: [0.75, 1, 1.25, 1.5, 1.75, 2] as [Float], now: player.speed, name: speedName) {
        player.changeSpeed($0)
        sheet = nil
      }
      .presentationDetents([.medium])
    case .sleep:
      Choices(title: "تایمر خواب", all: [0, 15, 30, 60, Player.END_OF_CHAPTER], now: player.sleep, name: sleepName) {
        player.sleepAfter($0)
        sheet = nil
      }
      .presentationDetents([.medium])
    case .save:
      Choices(
        title: "ذخیره در گوشی", all: [true, false], now: nil, name: { $0 ? "کل کتاب در یک فایل" : "هر فصل در یک فایل" },
        note: book.stage != .DONE ? "هنوز همه‌ی کتاب ساخته نشده؛ فقط فصل‌های آماده ذخیره می‌شوند." : nil
      ) { one in
        sheet = nil
        Task {
          do {
            let files = try await library.export(book, oneFile: one)
            sheet = .share(files)
          } catch {
            model.message = "ذخیره نشد. شاید گوشی جای خالی ندارد."
          }
        }
      }
      .presentationDetents([.medium])
    case .share(let files):
      ShareSheet(files: files)
    }
  }
}

/// A list to choose one of.
private struct Choices<T: Equatable>: View {
  let title: String
  let all: [T]
  let now: T?
  let name: (T) -> String
  var note: String?
  let onChoose: (T) -> Void

  var body: some View {
    ScrollView {
      VStack(alignment: .leading, spacing: 0) {
        Text(title).font(Theme.title).padding(.horizontal, 24).padding(.top, 24).padding(.bottom, 8)
        ForEach(Array(all.enumerated()), id: \.offset) { _, x in
          Button { onChoose(x) } label: {
            HStack {
              Text(name(x)).font(Theme.font(17, x == now ? .bold : .regular)).foregroundColor(Theme.onSurface)
              Spacer()
              if x == now { Image(systemName: "checkmark").foregroundColor(Theme.primary).accessibilityLabel("انتخاب شده") }
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 14)
            .contentShape(Rectangle())
          }
          .buttonStyle(.plain)
        }
        if let note { Text(note).font(Theme.small).padding(.horizontal, 24).padding(.bottom, 24) }
      }
    }
    .background(Theme.background)
  }
}

private struct ChapterList: View {
  @EnvironmentObject private var player: Player
  let book: Book
  let onOpen: (Int) -> Void

  var body: some View {
    let place = player.places[book.id]
    let here = player.bookId == book.id ? player.chapter : place.flatMap { p -> Int? in p.finished ? nil : p.chapter } ?? -1
    ScrollViewReader { proxy in
      ScrollView {
        LazyVStack(spacing: 0) {
          ForEach(Array(book.chapters.enumerated()), id: \.offset) { i, c in
            Button { onOpen(i) } label: {
              HStack(spacing: 12) {
                Group {
                  if i < here || place?.finished == true {
                    Image(systemName: "checkmark").foregroundColor(Theme.quiet).accessibilityLabel("شنیده شده")
                  } else if i == here {
                    Image(systemName: "play.fill").foregroundColor(Theme.primary).accessibilityLabel("این‌جا هستید")
                  } else {
                    Color.clear
                  }
                }
                .frame(width: 20, height: 20)
                Text(c.title).font(Theme.font(16, i == here ? .bold : .regular)).lineLimit(2)
                  .foregroundColor(i == here ? Theme.primary : c.ready ? Theme.onSurface : Theme.quiet)
                  .frame(maxWidth: .infinity, alignment: .leading).multilineTextAlignment(.leading)
                Text(c.ready ? duration(c.seconds) : "در حال ساخت").font(Theme.small).foregroundColor(Theme.quiet)
              }
              .padding(.horizontal, 24)
              .padding(.vertical, 14)
              .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(!c.ready)
            .id(i)
          }
          if book.working {
            Text("فصل‌های بعدی کم‌کم اضافه می‌شوند.").font(Theme.small).foregroundColor(Theme.quiet).padding(.horizontal, 24).padding(.vertical, 12)
              .frame(maxWidth: .infinity, alignment: .leading)
          }
        }
        .padding(.top, 16)
        .padding(.bottom, 24)
      }
      .onAppear { proxy.scrollTo(max(0, here - 2), anchor: .top) }
    }
    .background(Theme.background)
  }
}

/// The system's page for handing files to other apps or saving them in Files.
private struct ShareSheet: UIViewControllerRepresentable {
  let files: [URL]

  func makeUIViewController(context: Context) -> UIActivityViewController {
    UIActivityViewController(activityItems: files, applicationActivities: nil)
  }

  func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}
