import Compression
import Foundation

/// As much of the ZIP format as an EPUB file needs: reading entries by name, and writing a new file.
/// Foundation has nothing for ZIP files, and this is small enough not to need a library.
public enum Zip {
  public struct Entry {
    public let name: String
    let method: UInt16
    let packed: Int
    let size: Int
    let header: Int
  }

  /// An open ZIP file.
  public struct Reader {
    private let data: Data
    public let entries: [Entry]

    public init(_ file: URL) throws {
      data = try Data(contentsOf: file, options: .mappedIfSafe)
      let n = data.count
      // the list of entries is at the end, after at most 64 KiB of comment
      var end = -1
      var i = n - 22
      while i >= max(0, n - 22 - 65_535) {
        if Zip.u32(data, i) == 0x0605_4b50 {
          end = i
          break
        }
        i -= 1
      }
      guard end >= 0 else { throw Failure("not a ZIP file") }
      let count = Int(Zip.u16(data, end + 10))
      var at = Int(Zip.u32(data, end + 16))
      var list: [Entry] = []
      for _ in 0..<count {
        guard at + 46 <= n, Zip.u32(data, at) == 0x0201_4b50 else { throw Failure("broken ZIP file") }
        let nameLength = Int(Zip.u16(data, at + 28)), extra = Int(Zip.u16(data, at + 30)), comment = Int(Zip.u16(data, at + 32))
        guard at + 46 + nameLength <= n else { throw Failure("broken ZIP file") }
        let name = String(decoding: data.subdata(in: (at + 46)..<(at + 46 + nameLength)), as: UTF8.self)
        list.append(Entry(name: name, method: Zip.u16(data, at + 10), packed: Int(Zip.u32(data, at + 20)), size: Int(Zip.u32(data, at + 24)), header: Int(Zip.u32(data, at + 42))))
        at += 46 + nameLength + extra + comment
      }
      entries = list
    }

    /// The bytes of an entry, or nil when there is none of that name. An entry longer than `limit` is refused.
    public func read(_ name: String, limit: Int) throws -> Data? {
      guard let e = entries.first(where: { $0.name == name }) else { return nil }
      guard e.size <= limit else { throw Failure("EPUB page too large") }
      let h = e.header
      guard h + 30 <= data.count, Zip.u32(data, h) == 0x0403_4b50 else { throw Failure("broken ZIP file") }
      let start = h + 30 + Int(Zip.u16(data, h + 26)) + Int(Zip.u16(data, h + 28))
      guard start + e.packed <= data.count else { throw Failure("broken ZIP file") }
      let packed = data.subdata(in: start..<(start + e.packed))
      switch e.method {
      case 0: return packed
      case 8:
        if e.size == 0 { return Data() }
        guard e.packed > 0 else { throw Failure("broken ZIP file") }
        var out = Data(count: e.size)
        let n = out.withUnsafeMutableBytes { to in
          packed.withUnsafeBytes { from in
            compression_decode_buffer(to.bindMemory(to: UInt8.self).baseAddress!, e.size, from.bindMemory(to: UInt8.self).baseAddress!, e.packed, nil, COMPRESSION_ZLIB)
          }
        }
        guard n == e.size else { throw Failure("broken ZIP file") }
        return out
      default: throw Failure("a ZIP file packed in a way this app does not know")
      }
    }
  }

  /// Builds a ZIP file in memory.
  public struct Writer {
    private var out = Data()
    private var directory = Data()
    private var count = 0

    public init() {}

    /// `plain` entries are stored as they are.
    public mutating func add(_ name: String, _ bytes: Data, plain: Bool = false) {
      var packed = bytes
      var method: UInt16 = 0
      if !plain && bytes.count > 64 {
        var buffer = Data(count: bytes.count)
        let n = buffer.withUnsafeMutableBytes { to in
          bytes.withUnsafeBytes { from in
            compression_encode_buffer(to.bindMemory(to: UInt8.self).baseAddress!, bytes.count, from.bindMemory(to: UInt8.self).baseAddress!, bytes.count, nil, COMPRESSION_ZLIB)
          }
        }
        if n > 0 && n < bytes.count {  // 0: it did not get smaller
          packed = buffer.prefix(n)
          method = 8
        }
      }
      let file = Data(name.utf8)
      let crc = Zip.crc32(bytes)
      let offset = out.count
      func head(_ signature: UInt32, _ central: Bool) -> Data {
        var d = Data()
        Zip.put(&d, signature, 4)
        if central { Zip.put(&d, 20, 2) }  // made by
        Zip.put(&d, 20, 2)  // version needed
        Zip.put(&d, 0x0800, 2)  // names are UTF-8
        Zip.put(&d, UInt32(method), 2)
        Zip.put(&d, 0, 2)  // time
        Zip.put(&d, 0x21, 2)  // date: 1 January 1980
        Zip.put(&d, crc, 4)
        Zip.put(&d, UInt32(packed.count), 4)
        Zip.put(&d, UInt32(bytes.count), 4)
        Zip.put(&d, UInt32(file.count), 2)
        Zip.put(&d, 0, 2)  // extra
        if central {
          Zip.put(&d, 0, 2)  // comment
          Zip.put(&d, 0, 2)  // disk
          Zip.put(&d, 0, 2)  // attributes
          Zip.put(&d, 0, 4)
          Zip.put(&d, UInt32(offset), 4)
        }
        return d + file
      }
      out += head(0x0403_4b50, false) + packed
      directory += head(0x0201_4b50, true)
      count += 1
    }

    public func finish() -> Data {
      var end = Data()
      Zip.put(&end, 0x0605_4b50, 4)
      Zip.put(&end, 0, 2)
      Zip.put(&end, 0, 2)
      Zip.put(&end, UInt32(count), 2)
      Zip.put(&end, UInt32(count), 2)
      Zip.put(&end, UInt32(directory.count), 4)
      Zip.put(&end, UInt32(out.count), 4)
      Zip.put(&end, 0, 2)
      return out + directory + end
    }
  }

  static func u16(_ d: Data, _ at: Int) -> UInt16 {
    guard at >= 0, at + 2 <= d.count else { return 0 }
    let s = d.startIndex + at
    return UInt16(d[s]) | UInt16(d[s + 1]) << 8
  }

  static func u32(_ d: Data, _ at: Int) -> UInt32 {
    guard at >= 0, at + 4 <= d.count else { return 0 }
    let s = d.startIndex + at
    return UInt32(d[s]) | UInt32(d[s + 1]) << 8 | UInt32(d[s + 2]) << 16 | UInt32(d[s + 3]) << 24
  }

  private static func put(_ d: inout Data, _ value: UInt32, _ bytes: Int) {
    for i in 0..<bytes { d.append(UInt8(truncatingIfNeeded: value >> UInt32(8 * i))) }
  }

  private static let table: [UInt32] = (0..<256).map { i -> UInt32 in
    var c = UInt32(i)
    for _ in 0..<8 { c = c & 1 != 0 ? 0xEDB8_8320 ^ (c >> 1) : c >> 1 }
    return c
  }

  static func crc32(_ data: Data) -> UInt32 {
    var c: UInt32 = 0xFFFF_FFFF
    for b in data { c = table[Int((c ^ UInt32(b)) & 0xFF)] ^ (c >> 8) }
    return c ^ 0xFFFF_FFFF
  }
}
