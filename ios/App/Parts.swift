import KetabCore
import SwiftUI
import UIKit

/// A plain cover. Its text is part of the picture: it follows the cover's size, not the phone's letter size.
struct Cover: View {
  let title: String
  var width: CGFloat

  var body: some View {
    let w = width
    let size = w * (title.count > 14 ? 0.115 : 0.15)
    ZStack(alignment: .bottomLeading) {
      Color(UIColor(rgb: Covers.color(title)))
      HStack(spacing: 0) {
        Color.black.opacity(0.22).frame(width: w * 0.06)
        Spacer(minLength: 0)
      }
      Text(title)
        .font(.custom(Theme.Weight.bold.rawValue, fixedSize: size))
        .lineSpacing(size * 0.3)
        .foregroundColor(.white)
        .multilineTextAlignment(.leading)
        .lineLimit(4)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.leading, w * 0.13)  // the spine is on the right, as in a Persian book
        .padding(.trailing, w * 0.07)
        .padding(.bottom, w * 0.09)
    }
    .frame(width: w, height: w / 0.72)
    .clipShape(RoundedRectangle(cornerRadius: 8))
    .accessibilityHidden(true)
  }
}

struct Bar: View {
  let value: Float
  var color = Theme.secondary
  var track = Theme.outline

  var body: some View {
    GeometryReader { g in
      ZStack(alignment: .leading) {
        track
        color.frame(width: g.size.width * CGFloat(min(1, max(0, value))))
      }
    }
    .frame(height: 4)
    .clipShape(Capsule())
    .accessibilityHidden(true)
  }
}

/// The app's sign: a book and the waves of a voice.
struct BookWave: View {
  var size: CGFloat = 96

  var body: some View {
    Canvas { context, _ in
      let k = size / 72
      func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: (x - 18) * k, y: (y - 18) * k) }
      var book = Path()
      book.move(to: p(52, 42))
      book.addCurve(to: p(30, 37), control1: p(46, 37), control2: p(38, 36))
      book.addLine(to: p(30, 70))
      book.addCurve(to: p(52, 75), control1: p(38, 69), control2: p(46, 70))
      book.closeSubpath()
      context.fill(book, with: .color(Theme.primary))
      var waves = Path()
      for (x, a, b) in [(60.0, 48.0, 66.0), (68.0, 41.0, 73.0), (76.0, 50.0, 64.0)] {
        waves.move(to: p(x, a))
        waves.addLine(to: p(x, b))
      }
      context.stroke(waves, with: .color(Theme.secondary), style: StrokeStyle(lineWidth: 4 * k, lineCap: .round))
    }
    .frame(width: size, height: size)
    .environment(\.layoutDirection, .leftToRight)
    .accessibilityHidden(true)
  }
}

/// A short message at the foot of the screen that goes away by itself.
struct Toast: ViewModifier {
  @Binding var message: String?

  func body(content: Content) -> some View {
    content.overlay(alignment: .bottom) {
      if let m = message {
        Text(m)
          .font(Theme.body)
          .foregroundColor(Theme.background)
          .padding(.horizontal, 16)
          .padding(.vertical, 12)
          .frame(maxWidth: .infinity, alignment: .leading)
          .background(Theme.onSurface, in: RoundedRectangle(cornerRadius: 8))
          .padding(16)
          .transition(.opacity)
          .task(id: m) {
            try? await Task.sleep(nanoseconds: 4_000_000_000)
            if !Task.isCancelled { message = nil }
          }
          .accessibilityIdentifier("toast")
      }
    }
    .animation(.default, value: message)
  }
}

func duration(_ seconds: Double) -> String {
  let minutes = Int((seconds / 60).rounded())
  if minutes < 1 { return "کمتر از یک دقیقه" }
  if minutes < 60 { return "\(persianDigits(minutes)) دقیقه" }
  if minutes % 60 == 0 { return "\(persianDigits(minutes / 60)) ساعت" }
  return "\(persianDigits(minutes / 60)) ساعت و \(persianDigits(minutes % 60)) دقیقه"
}

private func digits(_ s: String) -> String { asPersianDigits(s).replacingOccurrences(of: ".", with: "٫") }

func speedName(_ v: Float) -> String {
  let s = v == v.rounded() ? String(Int(v)) : String(v)
  return digits(s) + " برابر"
}

func sleepName(_ m: Int) -> String {
  m == 0 ? "خاموش" : m == Player.END_OF_CHAPTER ? "آخر فصل" : "\(persianDigits(m)) دقیقه"
}

func clock(_ ms: Int) -> String {
  let s = ms / 1000
  return asPersianDigits(s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60))
}
