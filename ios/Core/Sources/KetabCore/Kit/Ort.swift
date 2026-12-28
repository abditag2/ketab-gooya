import COrt
import Foundation

/// A tensor of ONNX Runtime.
public final class Tensor {
  let pointer: OpaquePointer

  init(_ pointer: OpaquePointer) {
    self.pointer = pointer
  }

  deinit {
    ko_free(pointer)
  }

  private static func make(_ type: Int32, _ data: UnsafeRawBufferPointer, _ shape: [Int]) throws -> Tensor {
    let dims = shape.map(Int64.init)
    guard let p = ko_tensor(type, data.baseAddress, data.count, dims, dims.count) else { throw Ort.failure() }
    return Tensor(p)
  }

  /// The product of `shape` must be the number of values; a dimension may be 0, for a memory that is still empty.
  public static func floats(_ data: [Float], _ shape: [Int]) throws -> Tensor {
    try data.withUnsafeBytes { try make(Int32(KO_FLOAT), $0, shape) }
  }

  public static func longs(_ data: [Int64], _ shape: [Int]) throws -> Tensor {
    try data.withUnsafeBytes { try make(Int32(KO_INT64), $0, shape) }
  }

  public static func ints(_ data: [Int32], _ shape: [Int]) throws -> Tensor {
    try data.withUnsafeBytes { try make(Int32(KO_INT32), $0, shape) }
  }

  public static func bytes(_ data: [UInt8], _ shape: [Int]) throws -> Tensor {
    try data.withUnsafeBytes { try make(Int32(KO_UINT8), $0, shape) }
  }

  public var shape: [Int] {
    var dims = [Int64](repeating: 0, count: ko_rank(pointer))
    if ko_shape(pointer, &dims, dims.count) != 0 { return [] }
    return dims.map(Int.init)
  }

  public var count: Int { shape.reduce(1, *) }

  private func values<T>(_ type: Int32, _: T.Type) -> [T] {
    let n = count
    guard n > 0, ko_type(pointer) == type, let data = ko_data(pointer) else { return [] }
    return Array(UnsafeBufferPointer(start: data.assumingMemoryBound(to: T.self), count: n))
  }

  /// The numbers of a tensor of floats; empty for any other kind.
  public func floats() -> [Float] { values(Int32(KO_FLOAT), Float.self) }
  public func longs() -> [Int64] { values(Int32(KO_INT64), Int64.self) }
  public func ints() -> [Int32] { values(Int32(KO_INT32), Int32.self) }
}

/// A model, loaded from its file. Freed when nothing holds it any more.
public final class Model {
  private let session: OpaquePointer
  public let outputs: [String]

  /// `small` keeps the memory near the size of the model, for a run that takes a little longer.
  public init(_ file: URL, threads: Int, small: Bool = false) throws {
    guard let s = small ? ko_open_small(file.path, Int32(threads)) : ko_open(file.path, Int32(threads)) else { throw Ort.failure() }
    session = s
    outputs = (0..<ko_output_count(s)).compactMap { i -> String? in
      guard let name = ko_output_name(s, i) else { return nil }
      defer { ko_free_name(name) }
      return String(cString: name)
    }
  }

  deinit {
    ko_close(session)
  }

  /// What the makers of the model wrote in its file under `key`, or nil.
  public func note(_ key: String) -> String? {
    guard let value = ko_metadata(session, key) else { return nil }
    defer { ko_free_name(value) }
    return String(cString: value)
  }

  /// Runs the model and gives every output by its name.
  public func run(_ inputs: [String: Tensor]) throws -> [String: Tensor] {
    let names = Array(inputs.keys)
    let inNames = names.map { strdup($0) }
    let outNames = outputs.map { strdup($0) }
    defer { (inNames + outNames).forEach { free($0) } }
    let values: [OpaquePointer?] = names.map { inputs[$0]!.pointer }
    var results = [OpaquePointer?](repeating: nil, count: outputs.count)
    let bad = ko_run(session, inNames.map { UnsafePointer($0) }, values, values.count, outNames.map { UnsafePointer($0) }, outputs.count, &results)
    var out: [String: Tensor] = [:]
    for (name, p) in zip(outputs, results) { if let p { out[name] = Tensor(p) } }
    if bad != 0 { throw Ort.failure() }
    return out
  }
}

enum Ort {
  static func failure() -> Failure { Failure("ONNX Runtime: " + String(cString: ko_error())) }
}

/// The numbers of a file of little-endian floats.
func readFloats(_ file: URL) throws -> [Float] {
  let data = try Data(contentsOf: file)
  return data.withUnsafeBytes { raw in
    (0..<(data.count / 4)).map { Float(bitPattern: UInt32(littleEndian: raw.loadUnaligned(fromByteOffset: $0 * 4, as: UInt32.self))) }
  }
}
