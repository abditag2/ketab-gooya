import Foundation

/// رویا, the voice of the app: pocket-tts-farsi-v2 (CC BY-NC 4.0, non-commercial), a language model over sound that makes
/// 80 ms at a time.
public final class Voice {
  private let front: FrontEnd
  private let flow: Model
  private let mimi: Model
  private let embeddings: [UInt16]  // half-precision floats
  private let project: [Float]
  private let bos: [Float]
  private let tokenizer: PhonemeTokenizer
  private var random = JavaRandom(7)
  private var speaker: [String: Tensor] = [:]  // the model's memory after hearing the voice sample

  public init(_ dir: URL, front: FrontEnd, threads: Int) throws {
    self.front = front
    flow = try Model(dir.appendingPathComponent("pocket_flow.onnx"), threads: threads)
    mimi = try Model(dir.appendingPathComponent("pocket_decoder.onnx"), threads: threads)
    let halves = try Data(contentsOf: dir.appendingPathComponent("pocket_text.bin"))
    embeddings = halves.withUnsafeBytes { raw in
      (0..<(halves.count / 2)).map { UInt16(littleEndian: raw.loadUnaligned(fromByteOffset: $0 * 2, as: UInt16.self)) }
    }
    project = try readFloats(dir.appendingPathComponent("pocket_proj.bin"))
    bos = try readFloats(dir.appendingPathComponent("pocket_bos.bin"))
    tokenizer = try PhonemeTokenizer.load(dir.appendingPathComponent("pocket_tokens.json"))
    // The voice copies everything in its sample: silence at the ends, and now and then its words. See docs/MODELS.md before changing it.
    speaker = try step(readFloats(dir.appendingPathComponent("voice_f.bin")), nil, [Float](repeating: 0, count: Self.LATENT))
  }

  /// Says one utterance as 24 kHz mono samples.
  public func speak(_ text: String) throws -> [Float] {
    var out: [Float] = []
    for clause in try Phrases.join(front.clauses(text), tokenizer) {
      for piece in Phrases.breaths(clause, tokenizer) {
        for (i, phrase) in Phrases.cut(piece, tokenizer).enumerated() {
          if !out.isEmpty { out += [Float](repeating: 0, count: i == 0 ? Self.CLAUSE_GAP : Self.PHRASE_GAP) }
          out += try say(phrase)
        }
      }
    }
    return out
  }

  /// One phrase. Now and then the voice loses the thread and says words that are not there. The phrase is then too long for
  /// its text and is made again; of the attempts the shortest is kept.
  private func say(_ phrase: String) throws -> [Float] {
    let ids = tokenizer.encode(phrase)
    let frames = Int(((Double(ids.count) / 3.0 + 2) * Self.FRAME_RATE).rounded(.up))
    var best: [Float] = []
    for _ in 1...Self.TRIES {
      let x = try Silence.trim(sound(generate(ids, frames)))
      if best.isEmpty || x.count < best.count { best = x }
      if Double(best.count) < Self.longest(phrase) * Double(Self.SAMPLE_RATE) { break }
    }
    return best
  }

  private func sound(_ latents: [[Float]]) throws -> [Float] {
    let x = try Tensor.floats(latents.flatMap { $0 }, [1, latents.count, Self.LATENT])
    let result = try mimi.run(["latent": x])
    guard let name = mimi.outputs.first, let samples = result[name]?.floats() else { throw Failure("the voice gave no sound") }
    return Self.level(samples)
  }

  private func generate(_ ids: [Int], _ limit: Int) throws -> [[Float]] {
    var text = [Float](repeating: 0, count: ids.count * Self.DIM)
    for (k, id) in ids.enumerated() {
      for d in 0..<Self.DIM { text[k * Self.DIM + d] = Self.half(embeddings[id * Self.DIM + d]) }
    }
    var out: [[Float]] = []
    var state = try step(text, speaker, [Float](repeating: 0, count: Self.LATENT))
    var input = bos
    var left = -1  // pieces still to make after the model said that it is done: the last sound fades in them
    while out.count < limit && left != 0 {
      let noise = (0..<Self.LATENT).map { _ in Float(random.nextGaussian() * Self.NOISE) }
      let next = try step(embed(input), state, noise)
      state = next
      if left > 0 {
        left -= 1
      } else if let eos = next["eos_logit"]?.floats().first, eos > Self.EOS {
        left = Self.TAIL
      }
      guard let latent = next["latent"]?.floats(), latent.count == Self.LATENT else { throw Failure("the voice gave no sound") }
      input = latent
      out.append(latent)
    }
    return out.isEmpty ? [bos] : out
  }

  private func embed(_ latent: [Float]) -> [Float] {
    (0..<Self.DIM).map { r in
      var s: Float = 0
      for c in 0..<Self.LATENT { s += project[r * Self.LATENT + c] * latent[c] }
      return s
    }
  }

  private func step(_ input: [Float], _ past: [String: Tensor]?, _ noise: [Float]) throws -> [String: Tensor] {
    var feed: [String: Tensor] = [
      "inputs_embeds": try Tensor.floats(input, [1, input.count / Self.DIM, Self.DIM]),
      "noise": try Tensor.floats(noise, [1, Self.LATENT]),
    ]
    for i in 0..<Self.LAYERS {
      for kind in ["key", "value"] {
        if let past {
          guard let t = past["present_\(kind)_\(i)"] else { throw Failure("the voice lost its memory") }
          feed["past_\(kind)_\(i)"] = t
        } else {
          feed["past_\(kind)_\(i)"] = try Tensor.floats([], [1, 16, 0, 64])
        }
      }
    }
    return try flow.run(feed)
  }

  public static let SAMPLE_RATE = 24_000
  private static let CLAUSE_GAP = 6240  // samples of silence after a comma and at a breath without one: 0.26 s, as narrators pause
  private static let PHRASE_GAP = 480  // and where a long clause had to be cut
  private static let TAIL = 3
  private static let TRIES = 3

  /// Seconds a phrase may take: a third more than its letters did on average in 169 phrases of real books, and a little for very short ones.
  private static func longest(_ phrase: String) -> Double { 1.33 * (0.115 + 0.068 * Double(phrase.countChars(\.isLetter))) + 0.25 }
  private static let DIM = 1024
  private static let LATENT = 32
  private static let LAYERS = 6
  private static let FRAME_RATE = 12.5
  private static let EOS: Float = -2
  private static let NOISE = (0.3).squareRoot()

  /// Brings quiet and loud utterances to one level, so a chapter does not jump in volume.
  private static func level(_ x: [Float]) -> [Float] {
    var sum = 0.0
    var peak: Float = 0
    var n = 0
    for v in x {
      if abs(v) > peak { peak = abs(v) }
      if abs(v) > 0.01 {
        sum += Double(v) * Double(v)
        n += 1
      }
    }
    if n == 0 { return x }
    let gain = Float(min(0.11 / (sum / Double(n)).squareRoot(), 0.95 / Double(peak), 6.0))
    return x.map { $0 * gain }
  }

  /// IEEE half precision to float.
  static func half(_ bits: UInt16) -> Float {
    let sign: Float = bits & 0x8000 != 0 ? -1 : 1
    let exp = UInt32(bits >> 10) & 0x1F
    let man = UInt32(bits) & 0x3FF
    switch exp {
    case 0: return sign * Float(man) * 5.9604645e-8
    case 31: return man == 0 ? sign * .infinity : .nan
    default: return sign * Float(bitPattern: ((exp + 112) << 23) | (man << 13))
    }
  }
}
