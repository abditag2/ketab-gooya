import KetabCore
import SwiftUI

/// What the app does and how to use it. Comes by itself the first times the app is opened, and with the help button.
struct GuideScreen: View {
  let onClose: () -> Void

  var body: some View {
    GeometryReader { g in
      ScrollView {
        VStack(spacing: 0) {
          BookWave(size: 104)
          Text("به کتاب گویا خوش آمدید").font(Theme.headline).multilineTextAlignment(.center)
          Text("این برنامه کتاب‌های فارسی شما را با صدای بلند می‌خواند.").foregroundColor(Theme.quiet).multilineTextAlignment(.center).padding(.top, 8)
          Steps().padding(.top, 28)
          Step(icon: "lock", title: "فقط روی گوشی خودتان", text: "نه ثبت‌نام می‌خواهد و نه اینترنت؛ فقط گرفتن کتاب‌های نمونه اینترنت لازم دارد. کتاب شما هیچ‌وقت از گوشی بیرون نمی‌رود.")
            .padding(.top, 20)
        }
        .padding(24)
        .frame(maxWidth: .infinity, minHeight: g.size.height)
      }
    }
    .safeAreaInset(edge: .bottom) {
      Button("فهمیدم، برویم", action: onClose)
        .buttonStyle(FilledButton())
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: 420)
        .padding(.horizontal, 24)
        .padding(.top, 8)
        .padding(.bottom, 24)
        .accessibilityIdentifier("understood")
    }
    .background(Theme.background)
    .foregroundColor(Theme.onSurface)
  }
}

struct Steps: View {
  var body: some View {
    VStack(spacing: 20) {
      Step(icon: "doc", title: "۱. کتاب را انتخاب کنید", text: Maker.readsPdf ? "یک فایل PDF، EPUB یا متنی که در گوشی دارید، یا یکی از کتاب‌های نمونه." : "یک فایل EPUB یا متنی که در گوشی دارید، یا یکی از کتاب‌های نمونه.")
      Step(icon: "hourglass", title: "۲. کمی صبر کنید", text: "ساختن صدا زمان می‌برد. برنامه را نبندید؛ فصل اول زودتر از بقیه آماده می‌شود.")
      Step(icon: "headphones", title: "۳. گوش کنید", text: "هر وقت برگردید، از همان‌جا که بودید ادامه می‌دهد.")
    }
  }
}

struct Step: View {
  let icon: String
  let title: String
  let text: String

  var body: some View {
    HStack(alignment: .top, spacing: 16) {
      Image(systemName: icon).font(.system(size: 20)).foregroundColor(Theme.onPrimaryContainer).frame(width: 48, height: 48).background(Theme.primaryContainer, in: Circle())
        .accessibilityHidden(true)
      VStack(alignment: .leading, spacing: 2) {
        Text(title).font(Theme.title)
        Text(text).font(Theme.font(14)).foregroundColor(Theme.quiet)
      }
      .multilineTextAlignment(.leading)
      .frame(maxWidth: .infinity, alignment: .leading)
    }
    .frame(maxWidth: 420)
  }
}
