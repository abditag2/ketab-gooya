import KetabCore
import SwiftUI
import UIKit

@main
struct KetabGooyaApp: App {
  @StateObject private var model = AppModel()

  init() {
    Theme.apply()
  }

  var body: some Scene {
    WindowGroup {
      Root()
        .environmentObject(model)
        .environmentObject(model.library)
        .environmentObject(model.player)
        .environment(\.layoutDirection, .rightToLeft)
        .environment(\.locale, Locale(identifier: "fa"))
        .font(Theme.body)
        .tint(Theme.primary)
    }
  }
}

/// The pages one can go to from the first one.
enum Route: Hashable {
  case book(String)
  case samples
  case settings
  case corrections
  case story
}

/// What the whole app shares: the books, the maker, the player, and where the reader is.
final class AppModel: ObservableObject {
  let library: Library
  let maker: Maker
  let player: Player

  @Published var path: [Route] = []
  @Published var guide = false
  @Published var adding = false
  @Published var message: String?

  init() {
    let arguments = ProcessInfo.processInfo.arguments
    let files = FileManager.default
    var base = files.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("KetabGooya")
    if arguments.contains("-fresh") { try? files.removeItem(at: base) }  // for the tests of the screens
    try? files.createDirectory(at: base, withIntermediateDirectories: true)
    // the audio can be made again, and the reader's own books are theirs to keep: neither goes to iCloud
    var values = URLResourceValues()
    values.isExcludedFromBackup = true
    try? base.setResourceValues(values)

    let bundle = Bundle.main
    library = Library(base, sample: bundle.url(forResource: "sample", withExtension: nil))
    maker = Maker(
      library: library, models: bundle.url(forResource: "models", withExtension: nil) ?? bundle.bundleURL,
      lexicon: bundle.url(forResource: "lexicon_en", withExtension: "tsv") ?? bundle.bundleURL)
    player = Player(library)
    guide = !arguments.contains("-noguide") && library.isNewHere()
    // making a book stops when the phone locks itself, so it does not while a book is made
    maker.onActive = { UIApplication.shared.isIdleTimerDisabled = $0 }
    // books that were being made when the app was closed
    maker.wake()
    #if DEBUG
      // the tests of the screens hand the app a book this way
      if let i = arguments.firstIndex(of: "-add"), i + 1 < arguments.count { add(URL(fileURLWithPath: arguments[i + 1])) }
    #endif
  }

  /// A book was added, or was there already: show it and start making it.
  func added(_ book: Book) {
    guide = false
    path = [.book(book.id)]
    if book.stage == .WAITING { maker.start(book.id) }
  }

  /// Takes a file that the reader chose or that another app sent.
  func add(_ url: URL) {
    if adding { return }
    adding = true
    Task.detached(priority: .userInitiated) { [library] in
      let scoped = url.startAccessingSecurityScopedResource()
      defer { if scoped { url.stopAccessingSecurityScopedResource() } }
      let result = Result { try library.add(url.lastPathComponent) { try FileManager.default.copyItem(at: url, to: $0) } }
      if url.path.contains("/Documents/Inbox/") { try? FileManager.default.removeItem(at: url) }  // the copy iOS made of a file sent by another app
      await MainActor.run {
        self.adding = false
        switch result {
        case .success(let book): self.added(book)
        case .failure(let e): self.message = (e as? Failure)?.message ?? "این فایل اضافه نشد."
        }
      }
    }
  }
}

struct Root: View {
  @EnvironmentObject private var model: AppModel
  @EnvironmentObject private var library: Library
  @Environment(\.scenePhase) private var phase

  var body: some View {
    NavigationStack(path: $model.path) {
      LibraryScreen()
        .navigationDestination(for: Route.self) { route in
          switch route {
          case .book(let id): BookScreen(id: id)
          case .samples: SamplesScreen()
          case .settings: SettingsScreen()
          case .corrections: CorrectionsScreen()
          case .story: StoryScreen()
          }
        }
    }
    .background(Theme.background)
    .fullScreenCover(isPresented: $model.guide) {
      GuideScreen { model.guide = false }
        .environment(\.layoutDirection, .rightToLeft)
        .font(Theme.body)
    }
    .modifier(Toast(message: $model.message))
    .onOpenURL { model.add($0) }
    .onChange(of: phase) { if $0 == .active { model.maker.wake() } }
  }
}
