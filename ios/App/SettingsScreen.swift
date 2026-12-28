import KetabCore
import SwiftUI

private let CREDITS = [
  ("صدا: pocket-tts-farsi-v2، CC BY-NC 4.0 (غیرتجاری)", "https://huggingface.co/mehdi-hf/pocket-tts-farsi-v2"),
  ("تلفظ: Homo-GE2PE، MIT", "https://huggingface.co/mehdi-hf/Homo-GE2PE-Persian-HF"),
  ("خواندن صفحه‌ها: ketab-ocr، Apache 2.0", "https://github.com/iw4p/ketab-ocr"),
  ("نسخه‌ی اندروید ketab-ocr: MIT", "https://github.com/saeid-h/ketab-ocr-apps"),
  ("قلم وزیرمتن: OFL 1.1", "https://github.com/rastikerdar/vazirmatn"),
]

struct SettingsScreen: View {
  @EnvironmentObject private var model: AppModel
  @Environment(\.openURL) private var openURL

  var body: some View {
    ScrollView {
      VStack(alignment: .leading, spacing: 0) {
        Text("تلفظ").font(Theme.title)
        Text("اگر اسمی اشتباه خوانده می‌شود، این‌جا درستش کنید.").foregroundColor(Theme.quiet)
        Button("اصلاح تلفظ کلمه‌ها") { model.path.append(.corrections) }.buttonStyle(OutlinedButton()).padding(.top, 8)
          .accessibilityIdentifier("corrections")

        Text("ساختن کتاب").font(Theme.title).padding(.top, 24)
        Text("وقتی برنامه بسته یا پشت برنامه‌های دیگر است، آیفون کارش را متوقف می‌کند. تا وقتی کتابی ساخته می‌شود برنامه را باز بگذارید و گوشی را به شارژ بزنید؛ صفحه خودش روشن می‌ماند. اگر بسته شد، بار بعد از همان‌جا ادامه می‌دهد.")
          .foregroundColor(Theme.quiet)
        if !Maker.readsPdf {
          Text("این نسخه هنوز کتاب PDF نمی‌خواند؛ فقط EPUB و فایل متنی.").foregroundColor(Theme.quiet).padding(.top, 8)
        }

        Text("درباره‌ی برنامه").font(Theme.title).padding(.top, 24)
        Text("ساخته‌ی فردین عبدی (Fardin Abdi)").foregroundColor(Theme.quiet)
        Button("داستان کتاب گویا: من چطور کتاب می‌خوانم؟") { model.path.append(.story) }.buttonStyle(FilledButton()).fixedSize(horizontal: false, vertical: true)
          .padding(.top, 8).accessibilityIdentifier("story")
        Button("فردین عبدی در لینکدین") { open("https://www.linkedin.com/in/fardinabdi") }.buttonStyle(OutlinedButton()).padding(.top, 8)

        Text("با سپاس از").font(Theme.title).padding(.top, 24)
        ForEach(CREDITS, id: \.1) { text, url in
          Button { open(url) } label: {
            Text(text).font(Theme.small).multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 10)
          }
        }
      }
      .padding(.horizontal, 24)
      .padding(.vertical, 8)
    }
    .background(Theme.background)
    .navigationTitle("تنظیمات")
    .navigationBarTitleDisplayMode(.inline)
  }

  private func open(_ link: String) {
    if let url = URL(string: link) { openURL(url) }
  }
}

/// How the app works, told by itself: story.txt, where `# ` starts a heading and `> ` a highlighted line.
struct StoryScreen: View {
  private let parts: [String] = {
    guard let file = Bundle.main.url(forResource: "story", withExtension: "txt"), let text = try? String(contentsOf: file, encoding: .utf8) else { return [] }
    return text.components(separatedBy: .newlines).filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }
  }()

  var body: some View {
    ScrollView {
      LazyVStack(alignment: .leading, spacing: 0) {
        ForEach(Array(parts.enumerated()), id: \.offset) { _, p in
          if p.hasPrefix("# ") {
            Text(p.dropFirst(2)).font(Theme.titleLarge).foregroundColor(Theme.primary).padding(.top, 28).padding(.bottom, 8)
          } else if p.hasPrefix("> ") {
            Text(p.dropFirst(2)).font(Theme.font(16, .medium)).lineSpacing(8).foregroundColor(Theme.onSecondaryContainer).padding(20)
              .frame(maxWidth: .infinity, alignment: .leading)
              .background(Theme.secondaryContainer, in: RoundedRectangle(cornerRadius: 16)).padding(.vertical, 12)
          } else {
            Text(p).font(Theme.bodyLarge).lineSpacing(8).padding(.vertical, 6)
          }
        }
      }
      .multilineTextAlignment(.leading)
      .frame(maxWidth: .infinity, alignment: .leading)
      .padding(.horizontal, 24)
      .padding(.bottom, 48)
    }
    .background(Theme.background)
    .navigationTitle("داستان کتاب گویا")
    .navigationBarTitleDisplayMode(.inline)
  }
}

struct CorrectionsScreen: View {
  @EnvironmentObject private var library: Library
  @State private var word = ""
  @State private var say = ""

  var body: some View {
    let blank = word.trimmingCharacters(in: .whitespaces).isEmpty || say.trimmingCharacters(in: .whitespaces).isEmpty
    ScrollView {
      VStack(alignment: .leading, spacing: 12) {
        Text("اگر کلمه‌ای، مثلاً یک اسم، اشتباه خوانده می‌شود، بنویسید چطور گفته شود. صداهایی که از این به بعد ساخته می‌شوند اصلاح می‌شوند.")
          .foregroundColor(Theme.quiet)
        field("کلمه در کتاب", $word).accessibilityIdentifier("word")
        field("چطور خوانده شود", $say).accessibilityIdentifier("say")
        Button("افزودن") {
          library.correct(word, say)
          word = ""
          say = ""
        }
        .buttonStyle(FilledButton()).fixedSize().disabled(blank).opacity(blank ? 0.4 : 1)
        ForEach(library.corrections.sorted { $0.key < $1.key }, id: \.key) { from, to in
          HStack {
            VStack(alignment: .leading) {
              Text(from).font(Theme.font(16, .medium))
              Text(to).font(Theme.font(14)).foregroundColor(Theme.quiet)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Button { library.correct(from, nil) } label: { Image(systemName: "trash").frame(width: 44, height: 44) }.accessibilityLabel("حذف \(from)")
          }
        }
      }
      .padding(16)
    }
    .background(Theme.background)
    .navigationTitle("اصلاح تلفظ")
    .navigationBarTitleDisplayMode(.inline)
  }

  private func field(_ label: String, _ text: Binding<String>) -> some View {
    TextField(label, text: text)
      .font(Theme.body)
      .autocorrectionDisabled()
      .textInputAutocapitalization(.never)
      .padding(.horizontal, 16)
      .padding(.vertical, 14)
      .overlay(RoundedRectangle(cornerRadius: 8).stroke(Theme.outline))
  }
}
