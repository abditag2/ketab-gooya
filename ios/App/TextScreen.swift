import KetabCore
import SwiftUI

/// The chapter as the voice says it. The sentence being said is marked, and a touch on another goes there.
struct TextScreen: View {
  @EnvironmentObject private var library: Library
  @EnvironmentObject private var player: Player
  let book: Book
  let onClose: () -> Void

  @State private var text: [Sentence] = []
  @State private var shown = -1  // the chapter whose text is on the page

  var body: some View {
    let here = player.bookId == book.id
    let place = player.places[book.id].flatMap { p -> Place? in p.finished ? nil : p }
    let chapter = here ? player.chapter : place?.chapter ?? 0
    let at = here ? player.position : place?.ms ?? 0
    let now = text.lastIndex { $0.at <= at + 50 } ?? -1
    NavigationStack {
      Group {
        if text.isEmpty && shown == chapter {
          Text("متن این فصل موجود نیست. از گزینه‌های کتاب «ساختن دوباره» را بزنید.").padding(24).frame(maxHeight: .infinity, alignment: .top)
        } else {
          ScrollViewReader { proxy in
            ScrollView {
              LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(Array(text.enumerated()), id: \.offset) { i, s in
                  Text(s.text)
                    .font(Theme.bodyLarge)
                    .lineSpacing(8)
                    .multilineTextAlignment(.leading)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(i == now ? Theme.secondaryContainer : Theme.background, in: RoundedRectangle(cornerRadius: 12))
                    .foregroundColor(i == now ? Theme.onSecondaryContainer : Theme.onSurface)
                    .padding(.bottom, s.endsParagraph ? 16 : 0)
                    .contentShape(Rectangle())
                    .onTapGesture {
                      if !here { player.open(book.id, at: chapter) }
                      player.seek(s.at)
                    }
                    .id(i)
                }
              }
              .padding(.horizontal, 12)
              .padding(.bottom, 48)
            }
            .onChange(of: now) { i in
              if i >= 0 { withAnimation { proxy.scrollTo(max(0, i - 1), anchor: .top) } }
            }
            .onChange(of: shown) { _ in
              if now >= 0 { proxy.scrollTo(max(0, now - 1), anchor: .top) }
            }
          }
        }
      }
      .frame(maxWidth: .infinity)
      .background(Theme.background)
      .navigationTitle(chapter < book.chapters.count ? book.chapters[chapter].title : "")
      .navigationBarTitleDisplayMode(.inline)
      .toolbar {
        ToolbarItem(placement: .navigationBarLeading) {
          Button(action: onClose) { Image(systemName: "chevron.backward") }.accessibilityLabel("بازگشت").accessibilityIdentifier("close")
        }
        ToolbarItem(placement: .navigationBarTrailing) {
          let on = here && player.playing
          Button { player.toggle(book.id) } label: { Image(systemName: on ? "pause.fill" : "play.fill") }.accessibilityLabel(on ? "مکث" : "پخش")
        }
      }
    }
    .tint(Theme.primary)
    .task(id: chapter) {
      text = library.text(book.id, chapter)
      shown = chapter
    }
  }
}
