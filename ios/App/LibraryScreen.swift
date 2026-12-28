import KetabCore
import SwiftUI
import UniformTypeIdentifiers

/// One line about a book: how far the listener is, or how far making it is.
func status(_ b: Book, _ player: Player) -> String {
  let place = player.places[b.id]
  let ready = b.ready.count
  if b.stage == .FAILED && ready == 0 { return b.error }
  if ready == 0 && b.stage == .WAITING { return "در نوبت ساخت" }
  if ready == 0 && b.working { return "فصل اول در حال ساخت است" }
  if ready == 0 { return "هنوز ساخته نشده" }
  if place?.finished == true { return "تمام شد ✓" }
  if b.working { return "\(persianDigits(ready)) فصل آماده‌ی شنیدن • بقیه در حال ساخت" }
  if let p = place { return "\(duration(left(b, p.chapter, p.ms))) مانده" }
  return "شروع نشده • \(duration(b.ready.reduce(0) { $0 + $1.seconds }))"
}

func left(_ b: Book, _ chapter: Int, _ ms: Int) -> Double {
  b.ready.dropFirst(chapter).reduce(0) { $0 + $1.seconds } - Double(ms) / 1000
}

func heard(_ b: Book, _ player: Player) -> Float {
  guard let p = player.places[b.id] else { return 0 }
  let all = b.ready.reduce(0) { $0 + $1.seconds }
  return p.finished ? 1 : all <= 0 ? 0 : Float(min(1, max(0, 1 - left(b, p.chapter, p.ms) / all)))
}

/// The first page: the books, and the two ways to a new one.
struct LibraryScreen: View {
  @EnvironmentObject private var model: AppModel
  @EnvironmentObject private var library: Library
  @EnvironmentObject private var player: Player
  @State private var picking = false

  var body: some View {
    let books = library.books
    let newcomer = !books.contains { $0.id != Library.SAMPLE }
    Group {
      if newcomer { first(books) } else { list(books) }
    }
    .background(Theme.background)
    .navigationTitle("کتاب گویا")
    .navigationBarTitleDisplayMode(.inline)
    .toolbar {
      ToolbarItemGroup(placement: .navigationBarTrailing) {
        Button { model.guide = true } label: { Image(systemName: "questionmark.circle") }.accessibilityLabel("راهنما")
        Button { model.path.append(.settings) } label: { Image(systemName: "gearshape") }.accessibilityLabel("تنظیمات")
      }
    }
    .fileImporter(isPresented: $picking, allowedContentTypes: Self.kinds) { result in
      if case .success(let url) = result { model.add(url) }
    }
  }

  /// The files this version makes books of.
  static let kinds: [UTType] = Maker.readsPdf ? [UTType.pdf, .epub, .plainText] : [UTType.epub, .plainText]

  /// For new users: the three steps, the buttons, and a story to listen to.
  private func first(_ books: [Book]) -> some View {
    ScrollView {
      VStack(spacing: 0) {
        BookWave(size: 96)
        Text("کتابتان را بشنوید").font(Theme.headline).multilineTextAlignment(.center)
        Steps().padding(.top, 20)
        addButtons.padding(.top, 24)
        ForEach(books) { b in
          Text("یا همین حالا این داستان کوتاه را گوش کنید").foregroundColor(Theme.quiet).padding(.top, 32).padding(.bottom, 4)
          BookRow(book: b)
        }
      }
      .padding(.horizontal, 24)
      .padding(.top, 8)
      .padding(.bottom, 32)
    }
  }

  private func list(_ books: [Book]) -> some View {
    let now = books.filter { !$0.ready.isEmpty && player.places[$0.id]?.finished == false }.max { (player.places[$0.id]?.at ?? 0) < (player.places[$1.id]?.at ?? 0) }
    let rest = books.filter { $0.id != now?.id }
    return ScrollView {
      LazyVStack(alignment: .leading, spacing: 0) {
        if let now { NowCard(book: now) }
        if now != nil && !rest.isEmpty {
          Text("کتاب‌های من").font(Theme.font(14, .medium)).foregroundColor(Theme.quiet).padding(.top, 24).padding(.bottom, 4)
        }
        ForEach(rest) { BookRow(book: $0) }
      }
      .padding(.horizontal, 16)
      .padding(.top, 8)
      .padding(.bottom, 24)
    }
    .safeAreaInset(edge: .bottom) {
      addButtons.padding(.horizontal, 16).padding(.vertical, 12).background(Theme.background.shadow(radius: 4, y: -2))
    }
  }

  /// The two ways to a new book: a file of the reader's own, or one of the sample books.
  private var addButtons: some View {
    HStack(spacing: 12) {
      Button { if !model.adding { picking = true } } label: {
        HStack(spacing: 8) {
          if model.adding { ProgressView().tint(Theme.onPrimary) } else { Image(systemName: "plus") }
          Text(model.adding ? "کمی صبر کنید…" : "کتاب از این گوشی")
        }
      }
      .buttonStyle(FilledButton())
      .accessibilityIdentifier("add")
      Button { model.path.append(.samples) } label: {
        HStack(spacing: 8) {
          Image(systemName: "books.vertical")
          Text("چند کتاب نمونه")
        }
      }
      .buttonStyle(FilledButton(tonal: true))
      .accessibilityIdentifier("samples")
    }
    .fixedSize(horizontal: false, vertical: true)
    .frame(maxWidth: 480)
  }
}

/// The book being listened to, at the top of the list.
private struct NowCard: View {
  @EnvironmentObject private var model: AppModel
  @EnvironmentObject private var player: Player
  let book: Book

  var body: some View {
    let b = book
    let place = player.places[b.id]
    let on = player.playing && player.bookId == b.id
    let chapter = place.flatMap { $0.chapter < b.chapters.count ? b.chapters[$0.chapter].title : nil } ?? ""
    HStack(spacing: 14) {
      Cover(title: b.title, width: 68)
      VStack(alignment: .leading, spacing: 4) {
        Text(b.title).font(Theme.title).lineLimit(2)
        Text(chapter + (b.working ? "" : " • \(duration(left(b, place?.chapter ?? 0, place?.ms ?? 0))) مانده")).font(Theme.small).lineLimit(2)
        Bar(value: heard(b, player), color: Theme.secondary, track: Theme.onPrimaryContainer.opacity(0.2)).padding(.top, 4)
      }
      .frame(maxWidth: .infinity, alignment: .leading)
      Button { player.toggle(b.id) } label: {
        Image(systemName: on ? "pause.fill" : "play.fill").font(.system(size: 24)).frame(width: 56, height: 56)
          .background(Theme.secondary, in: Circle()).foregroundColor(Theme.onSecondary)
      }
      .accessibilityLabel(on ? "مکث" : "ادامه‌ی \(b.title)")
    }
    .padding(16)
    .background(Theme.primaryContainer, in: RoundedRectangle(cornerRadius: 24))
    .foregroundColor(Theme.onPrimaryContainer)
    .contentShape(Rectangle())
    .onTapGesture { model.path.append(.book(b.id)) }
    .accessibilityIdentifier("now")
  }
}

struct BookRow: View {
  @EnvironmentObject private var model: AppModel
  @EnvironmentObject private var player: Player
  let book: Book

  var body: some View {
    let b = book
    Button { model.path.append(.book(b.id)) } label: {
      HStack(spacing: 14) {
        Cover(title: b.title, width: 54)
        VStack(alignment: .leading, spacing: 4) {
          Text(b.title).font(Theme.font(16, .bold)).lineLimit(2).foregroundColor(Theme.onSurface)
          Text(status(b, player)).font(Theme.small).foregroundColor(b.stage == .FAILED ? Theme.error : Theme.quiet)
          if b.working {
            Bar(value: b.progress, color: Theme.secondary).padding(.top, 2)
          } else if (0.001...0.999).contains(heard(b, player)) {
            Bar(value: heard(b, player), color: Theme.primary).padding(.top, 2)
          }
        }
        .multilineTextAlignment(.leading)
        .frame(maxWidth: .infinity, alignment: .leading)
      }
      .padding(.vertical, 12)
      .contentShape(Rectangle())
    }
    .buttonStyle(.plain)
    .accessibilityIdentifier("book-\(b.id)")
  }
}
