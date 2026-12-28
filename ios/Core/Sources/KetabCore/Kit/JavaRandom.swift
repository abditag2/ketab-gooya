import Foundation

/// Java's `Random`, so that the voice gets the same noise here as in the Android app and in its tests.
struct JavaRandom {
  private var seed: UInt64
  private var spare: Double?

  init(_ seed: Int64) {
    self.seed = (UInt64(bitPattern: seed) ^ 0x5_DEEC_E66D) & ((1 << 48) - 1)
  }

  private mutating func next(_ bits: Int) -> Int32 {
    seed = (seed &* 0x5_DEEC_E66D &+ 0xB) & ((1 << 48) - 1)
    return Int32(truncatingIfNeeded: seed >> UInt64(48 - bits))
  }

  mutating func nextDouble() -> Double {
    Double((Int64(next(26)) << 27) + Int64(next(27))) * 0x1.0p-53
  }

  mutating func nextGaussian() -> Double {
    if let s = spare {
      spare = nil
      return s
    }
    while true {
      let a = 2 * nextDouble() - 1
      let b = 2 * nextDouble() - 1
      let s = a * a + b * b
      if s < 1 && s != 0 {
        let m = (-2 * log(s) / s).squareRoot()
        spare = b * m
        return a * m
      }
    }
  }
}
