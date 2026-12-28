import Foundation

/// The voice waits about a second before each phrase and sometimes inside one; a reader does not.
public enum Silence {
  private static let FRAME = 240  // samples: 10 ms
  private static let QUIET = 0.012  // speech is levelled to about 0.11
  private static let NOTHING = 0.0015  // the end of a soft `t` is this quiet; the voice's silence is about 0.0001
  private static let BEFORE = 3  // frames kept around the speech
  private static let AFTER = 5
  private static let INSIDE = 20

  public static func trim(_ x: [Float]) -> [Float] {
    let frames = (x.count + FRAME - 1) / FRAME
    let level = (0..<frames).map { f -> Double in
      var sum = 0.0
      let end = min(x.count, (f + 1) * FRAME)
      for i in (f * FRAME)..<end { sum += Double(x[i]) * Double(x[i]) }
      return (sum / Double(end - f * FRAME)).squareRoot()
    }
    guard let first = level.firstIndex(where: { $0 > NOTHING }), let last = level.lastIndex(where: { $0 > NOTHING }) else { return x }
    var keep: [Int] = []
    var quiet = 0
    for f in max(0, first - BEFORE)...min(level.count - 1, last + AFTER) {
      quiet = level[f] > QUIET ? 0 : quiet + 1
      if quiet <= INSIDE { keep.append(f) }
    }
    var out: [Float] = []
    out.reserveCapacity(keep.count * FRAME)
    for f in keep { out.append(contentsOf: x[(f * FRAME)..<min(x.count, (f + 1) * FRAME)]) }
    let fade = min(FRAME, out.count / 2)
    for i in 0..<fade {
      out[i] *= Float(i) / Float(fade)
      out[out.count - 1 - i] *= Float(i) / Float(fade)
    }
    return out
  }
}
