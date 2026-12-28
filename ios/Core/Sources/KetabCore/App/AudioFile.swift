import AVFoundation
import Foundation

/// Speech as .m4a files (AAC, mono, 64 kbit/s: about 28 MB per hour).
public enum AudioFile {
  /// Writes 16-bit sound from a file of raw samples to a new .m4a file.
  static func encode(_ pcm: URL, sampleRate: Int, to: URL) throws {
    do {
      try encode(pcm, sampleRate: sampleRate, to: to, bitRate: 64_000)
    } catch {
      try encode(pcm, sampleRate: sampleRate, to: to, bitRate: nil)  // let the encoder choose, should it not know this rate
    }
  }

  private static func encode(_ pcm: URL, sampleRate: Int, to: URL, bitRate: Int?) throws {
    try? FileManager.default.removeItem(at: to)
    var settings: [String: Any] = [AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: Double(sampleRate), AVNumberOfChannelsKey: 1]
    if let bitRate { settings[AVEncoderBitRateKey] = bitRate }
    // the file is complete when this object goes away, at the end of this function
    let file = try AVAudioFile(forWriting: to, settings: settings, commonFormat: .pcmFormatFloat32, interleaved: false)
    let input = try FileHandle(forReadingFrom: pcm)
    defer { try? input.close() }
    let frames = sampleRate  // a second at a time
    guard let buffer = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(frames)) else { throw Failure("no room for sound") }
    while true {
      let data = input.readData(ofLength: frames * 2)
      let n = data.count / 2
      if n == 0 { break }
      guard let out = buffer.floatChannelData?[0] else { throw Failure("no room for sound") }
      data.withUnsafeBytes { raw in
        for i in 0..<n { out[i] = Float(Int16(littleEndian: raw.loadUnaligned(fromByteOffset: i * 2, as: Int16.self))) / 32768 }
      }
      buffer.frameLength = AVAudioFrameCount(n)
      try file.write(from: buffer)
    }
  }

  /// Seconds of sound in a file.
  public static func seconds(_ file: URL) throws -> Double {
    let f = try AVAudioFile(forReading: file)
    return Double(f.length) / f.fileFormat.sampleRate
  }

  /// Puts files made here one after another, without encoding them again.
  public static func join(_ files: [URL], _ out: URL) async throws {
    let all = AVMutableComposition()
    guard let track = all.addMutableTrack(withMediaType: .audio, preferredTrackID: kCMPersistentTrackID_Invalid) else { throw Failure("the files could not be joined") }
    var at = CMTime.zero
    for f in files {
      let asset = AVURLAsset(url: f)
      guard let sound = try await asset.loadTracks(withMediaType: .audio).first else { continue }
      let range = try await sound.load(.timeRange)
      try track.insertTimeRange(range, of: sound, at: at)
      at = at + range.duration
    }
    try? FileManager.default.removeItem(at: out)
    guard let export = AVAssetExportSession(asset: all, presetName: AVAssetExportPresetPassthrough) else { throw Failure("the files could not be joined") }
    export.outputURL = out
    export.outputFileType = .m4a
    await export.export()
    if export.status != .completed { throw export.error ?? Failure("the files could not be joined") }
  }
}

/// A chapter's audio while it is made: plain sound in a file that outlives a stop of the work, and an .m4a file in the end.
/// iOS stops an app that is not on the screen, and a long chapter takes many minutes to say.
public final class Takes {
  private let file: URL
  private let sampleRate: Int
  private let pcm: URL
  private let notes: URL  // the samples so far, then the text, a line for each sentence
  private let out: FileHandle
  private var samples = 0

  /// The sentences that are in the sound already.
  public let text: String
  public var lines: Int { text.countChars { $0 == "\n" } }
  public var seconds: Double { Double(samples) / Double(sampleRate) }

  public init(_ file: URL, sampleRate: Int) throws {
    self.file = file
    self.sampleRate = sampleRate
    pcm = URL(fileURLWithPath: file.path + ".pcm")
    notes = URL(fileURLWithPath: file.path + ".takes")
    let files = FileManager.default
    try files.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
    let saved = (try? String(contentsOf: notes, encoding: .utf8)) ?? ""
    let kept = Int(saved.substringBefore("\n")) ?? 0
    let size = ((try? files.attributesOfItem(atPath: pcm.path))?[.size] as? NSNumber)?.intValue ?? -1
    if size < 0 { files.createFile(atPath: pcm.path, contents: nil) }
    out = try FileHandle(forWritingTo: pcm)
    if kept > 0 && size >= kept * 2 {
      samples = kept
      text = saved.substringAfter("\n")
    } else {
      text = ""
    }
    try out.truncate(atOffset: UInt64(samples * 2))  // what came after the last note was not said to its end
    try out.seekToEnd()
  }

  public func write(_ x: [Float]) throws {
    var data = Data(count: x.count * 2)
    data.withUnsafeMutableBytes { raw in
      for (i, v) in x.enumerated() { raw.storeBytes(of: Int16(v.isFinite ? max(-1, min(1, v)) * 32767 : 0).littleEndian, toByteOffset: i * 2, as: Int16.self) }
    }
    try out.write(contentsOf: data)
    samples += x.count
  }

  public func silence(_ ms: Int) throws {
    try write([Float](repeating: 0, count: sampleRate * ms / 1000))
  }

  /// Makes what was said so far safe. `text` is that of the whole chapter up to here.
  public func keep(_ text: String) throws {
    try out.synchronize()
    try Data("\(samples)\n\(text)".utf8).write(to: notes, options: .atomic)
  }

  /// Makes the .m4a file and clears the rest away.
  public func finish() throws {
    try out.synchronize()
    let part = file.deletingLastPathComponent().appendingPathComponent("part-" + file.lastPathComponent)
    try AudioFile.encode(pcm, sampleRate: sampleRate, to: part)
    try? FileManager.default.removeItem(at: file)
    try FileManager.default.moveItem(at: part, to: file)
    try? out.close()
    try? FileManager.default.removeItem(at: notes)
    try? FileManager.default.removeItem(at: pcm)
  }

  deinit {
    try? out.close()
  }
}
