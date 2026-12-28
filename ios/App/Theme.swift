import SwiftUI
import UIKit

/// The colours and letters of the Android app.
enum Theme {
  private static func color(_ light: UInt32, _ dark: UInt32) -> Color {
    Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(rgb: dark) : UIColor(rgb: light) })
  }

  static let primary = color(0x0F4C5C, 0x8FD0DF)
  static let onPrimary = color(0xFFFFFF, 0x00363F)
  static let primaryContainer = color(0x0F4C5C, 0x134E5C)
  static let onPrimaryContainer = color(0xFFFFFF, 0xD3E8EC)
  static let secondary = color(0xF4C168, 0xF2B84B)
  static let onSecondary = color(0x0F3A46, 0x3A2500)
  static let secondaryContainer = color(0xFFE6B8, 0x5A3D00)
  static let onSecondaryContainer = color(0x3A2500, 0xFFE6B8)
  static let background = color(0xFFFBF4, 0x14140F)
  static let onSurface = color(0x1D1B18, 0xE8E2D8)
  static let surfaceHigh = color(0xF2EADC, 0x2B2924)
  static let quiet = color(0x56514A, 0xC9C1B4)  // onSurfaceVariant
  static let outline = color(0xDCD3C4, 0x49453D)
  static let error = color(0xB3261E, 0xF2B8B5)

  enum Weight: String { case regular = "Vazirmatn-Regular", medium = "Vazirmatn-Medium", bold = "Vazirmatn-Bold" }

  /// Vazirmatn in a size that follows the reader's choice of letter size.
  static func font(_ size: CGFloat, _ weight: Weight = .regular, relativeTo style: Font.TextStyle = .body) -> Font {
    .custom(weight.rawValue, size: size, relativeTo: style)
  }

  static let headline = font(24, .bold, relativeTo: .title2)
  static let titleLarge = font(22, .bold, relativeTo: .title2)
  static let title = font(17, .bold, relativeTo: .headline)
  static let body = font(16)
  static let bodyLarge = font(17)
  static let small = font(13, relativeTo: .footnote)

  /// The bars at the top are UIKit's: they get the same letters.
  static func apply() {
    let bar = UINavigationBarAppearance()
    bar.configureWithOpaqueBackground()
    bar.backgroundColor = UIColor(background)
    bar.shadowColor = .clear
    if let f = UIFont(name: Weight.bold.rawValue, size: 20) { bar.titleTextAttributes = [.font: f, .foregroundColor: UIColor(onSurface)] }
    if let f = UIFont(name: Weight.bold.rawValue, size: 30) { bar.largeTitleTextAttributes = [.font: f, .foregroundColor: UIColor(onSurface)] }
    UINavigationBar.appearance().standardAppearance = bar
    UINavigationBar.appearance().scrollEdgeAppearance = bar
    UINavigationBar.appearance().compactAppearance = bar
  }
}

extension UIColor {
  convenience init(rgb: UInt32) {
    self.init(red: CGFloat((rgb >> 16) & 0xFF) / 255, green: CGFloat((rgb >> 8) & 0xFF) / 255, blue: CGFloat(rgb & 0xFF) / 255, alpha: 1)
  }
}

/// A wide button in the app's main colour.
struct FilledButton: ButtonStyle {
  var tonal = false

  func makeBody(configuration: Configuration) -> some View {
    configuration.label
      .font(Theme.font(15, .medium))
      .multilineTextAlignment(.center)
      .padding(.horizontal, 16)
      .padding(.vertical, 14)
      .frame(maxWidth: .infinity, maxHeight: .infinity)
      .background(tonal ? Theme.secondaryContainer : Theme.primary)
      .foregroundColor(tonal ? Theme.onSecondaryContainer : Theme.onPrimary)
      .clipShape(Capsule())
      .opacity(configuration.isPressed ? 0.8 : 1)
  }
}

/// A button with a line around it.
struct OutlinedButton: ButtonStyle {
  func makeBody(configuration: Configuration) -> some View {
    configuration.label
      .font(Theme.font(15, .medium))
      .padding(.horizontal, 24)
      .padding(.vertical, 10)
      .foregroundColor(Theme.primary)
      .overlay(Capsule().stroke(Theme.outline))
      .contentShape(Capsule())
      .opacity(configuration.isPressed ? 0.6 : 1)
  }
}
