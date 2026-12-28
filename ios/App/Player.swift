import AVFoundation
import Combine
import KetabCore
import MediaPlayer
import UIKit

/// Where the listener is in a book.
struct Place: Equatable {
  let chapter: Int
  let ms: Int
  let finished: Bool
  let at: Double  // seconds since 1970
}

/// Plays books and remembers the place in each. One for the app; it also stands behind the buttons of the lock screen
/// and of headphones.
final class Player: ObservableObject {
  static let END_OF_CHAPTER = -1

  @Published private(set) var places: [String: Place] = [:]
  @Published private(set) var bookId: String?
  @Published private(set) var chapter = 0
  @Published private(set) var playing = false
  @Published private(set) var position = 0  // milliseconds
  @Published private(set) var duration = 0
  @Published private(set) var speed: Float

  /// Everything made so far was heard, and more is coming.
  @Published private(set) var waiting = false
  private var waitingSince = Date()

  /// Sleep timer: minutes, `END_OF_CHAPTER`, or 0 for off.
  @Published private(set) var sleep = 0
  private var sleepAt = Date.distantFuture

  private let library: Library
  private let av = AVPlayer()
  private var loaded = 0  // chapters that were ready when the book was opened or last followed
  private var ended = false  // the last ready chapter was played to its end
  private var wanted = false  // the listener wants sound: playing, or waiting for the next chapter
  private var saved = Date.distantPast
  private var watching: [Any] = []
  private var follower: AnyCancellable?
  private var artwork: (String, MPMediaItemArtwork)?

  init(_ library: Library) {
    self.library = library
    speed = (library.settings["speed"] as? NSNumber)?.floatValue ?? 1
    for (key, value) in library.settings.all(startingWith: "book.") {
      let v = (value as? String ?? "").split(separator: " ").map(String.init)
      if v.count == 4, let c = Int(v[0]), let ms = Int(v[1]), let at = Double(v[3]) { places[String(key.dropFirst(5))] = Place(chapter: c, ms: ms, finished: v[2] == "1", at: at) }
    }
    av.automaticallyWaitsToMinimizeStalling = false
    watching.append(av.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 2), queue: .main) { [weak self] _ in self?.tick() })
    watching.append(av.observe(\.timeControlStatus) { [weak self] _, _ in DispatchQueue.main.async { self?.statusChanged() } })
    let center = NotificationCenter.default
    watching.append(center.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: nil, queue: .main) { [weak self] n in
      if let s = self, (n.object as? AVPlayerItem) === s.av.currentItem { s.chapterEnded() }
    })
    watching.append(center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] n in self?.interrupted(n) })
    watching.append(center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] n in
      // headphones pulled out: the book does not go on aloud, now or after a phone call
      let reason = (n.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt).flatMap { AVAudioSession.RouteChangeReason(rawValue: $0) }
      if reason == .oldDeviceUnavailable, self?.wanted == true { self?.pause() }
    })
    follower = library.$books.receive(on: DispatchQueue.main).sink { [weak self] _ in self?.follow() }
    remoteButtons()
  }

  private var book: Book? { bookId.flatMap(library.book) }

  // MARK: what the listener does

  /// Goes on where the listener left the book, or at the start of chapter `at`.
  func open(_ id: String, at: Int? = nil) {
    guard let b = library.book(id), !b.ready.isEmpty else { return }
    let place = places[id].flatMap { p -> Place? in !p.finished && p.chapter < b.ready.count ? p : nil }
    let c = at ?? place?.chapter ?? 0
    let ms = at != nil ? 0 : max(0, (place?.ms ?? 0) - 2000)  // two seconds back, to get into it again
    if bookId != id || av.currentItem == nil {
      remember()
      waiting = false
      bookId = id
      loaded = b.ready.count
      load(c, ms)
    } else if at != nil || ended {
      load(c, ms)
    }
    play()
  }

  func toggle(_ id: String) {
    if playing && bookId == id { pause() } else if bookId == id && !ended && av.currentItem != nil { play() } else { open(id) }
  }

  func seek(_ ms: Int) {
    guard av.currentItem != nil else { return }
    let to = max(0, min(ms, max(0, duration - 500)))
    av.seek(to: CMTime(value: CMTimeValue(to), timescale: 1000), toleranceBefore: .zero, toleranceAfter: .zero)
    position = to
    ended = false
    remember()
    show()
  }

  func back() { seek(position - 10_000) }
  func forward() { seek(position + 30_000) }

  func changeSpeed(_ value: Float) {
    speed = value
    library.settings["speed"] = Double(value)
    av.defaultRate = value
    if playing { av.rate = value }
    show()
  }

  func sleepAfter(_ minutes: Int) {
    sleep = minutes
    sleepAt = minutes > 0 ? Date().addingTimeInterval(Double(minutes) * 60) : .distantFuture
  }

  func stop() {
    av.pause()
    av.replaceCurrentItem(with: nil)
    bookId = nil
    wanted = false
    playing = false
    waiting = false
    ended = false
    position = 0
    MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
  }

  func forget(_ id: String) {
    if bookId == id { stop() }
    places[id] = nil
    library.settings["book.\(id)"] = nil
  }

  // MARK: playing

  private func play() {
    guard av.currentItem != nil else { return }
    let session = AVAudioSession.sharedInstance()
    try? session.setCategory(.playback, mode: .spokenAudio)
    try? session.setActive(true)
    wanted = true
    ended = false
    av.defaultRate = speed
    av.playImmediately(atRate: speed)
    show()
  }

  private func pause() {
    wanted = false
    av.pause()
    remember()
    show()
  }

  private func load(_ c: Int, _ ms: Int) {
    guard let b = book, c < b.ready.count else { return }
    let item = AVPlayerItem(url: library.audio(b.id, c))
    item.audioTimePitchAlgorithm = .timeDomain  // keeps a voice natural at other speeds
    av.replaceCurrentItem(with: item)
    if ms > 0 { av.seek(to: CMTime(value: CMTimeValue(ms), timescale: 1000), toleranceBefore: .zero, toleranceAfter: .zero) }
    chapter = c
    position = ms
    duration = Int(b.ready[c].seconds * 1000)
    ended = false
  }

  private func chapterEnded() {
    guard let b = book else { return }
    let asleep = sleep == Self.END_OF_CHAPTER
    if asleep { sleepAfter(0) }
    if chapter + 1 < b.ready.count {
      loaded = b.ready.count
      load(chapter + 1, 0)
      if asleep { pause() } else { play() }
      remember()
      return
    }
    ended = true
    position = duration
    if b.working && !asleep {
      waiting = true
      waitingSince = Date()
    } else {
      wanted = false
    }
    remember()
    show()
  }

  /// Goes on with chapters that became ready while the listener was waiting for them.
  private func follow() {
    guard let id = bookId else { return }
    guard let b = library.book(id), b.ready.count >= loaded else { return stop() }  // deleted, or made anew
    let more = b.ready.count > loaded
    loaded = b.ready.count
    if !waiting { return }
    if more {
      waiting = false
      load(chapter + 1, 0)
      // someone still listening wants the next chapter; someone who left long ago does not want a sudden voice
      if Date().timeIntervalSince(waitingSince) > 600 { pause() } else { play() }
      remember()
    } else if !b.working {  // that was the last chapter after all
      waiting = false
      wanted = false
      remember()
    }
  }

  private func tick() {
    guard bookId != nil, let item = av.currentItem, !ended else { return }
    let t = item.currentTime().seconds
    if t.isFinite { position = Int(t * 1000) }
    let d = item.duration.seconds
    if d.isFinite && d > 0 { duration = Int(d * 1000) }
    if !playing { return }
    if sleep > 0 && Date() >= sleepAt {
      sleepAfter(0)
      pause()
    }
    if Date().timeIntervalSince(saved) > 5 { remember() }
  }

  private func statusChanged() {
    let on = av.timeControlStatus != .paused
    if on != playing { playing = on }
    if on { waiting = false }
    remember()
    show()
  }

  private func interrupted(_ n: Notification) {
    guard let raw = n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt, let kind = AVAudioSession.InterruptionType(rawValue: raw) else { return }
    if kind == .began {
      remember()
    } else if wanted, let o = n.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt, AVAudioSession.InterruptionOptions(rawValue: o).contains(.shouldResume) {
      play()  // after a phone call
    }
  }

  private func remember() {
    guard let id = bookId, av.currentItem != nil else { return }
    saved = Date()
    let finished = ended && library.book(id)?.stage == .DONE
    let p = Place(chapter: chapter, ms: position, finished: finished, at: Date().timeIntervalSince1970)
    places[id] = p
    library.settings["book.\(id)"] = "\(p.chapter) \(p.ms) \(finished ? 1 : 0) \(p.at)"
  }

  // MARK: the lock screen and headphones

  private func remoteButtons() {
    let c = MPRemoteCommandCenter.shared()
    func on(_ command: MPRemoteCommand, _ work: @escaping (MPRemoteCommandEvent) -> Void) {
      command.isEnabled = true
      command.addTarget { [weak self] event in
        guard self?.bookId != nil else { return .noActionableNowPlayingItem }
        work(event)
        return .success
      }
    }
    on(c.playCommand) { [weak self] _ in self?.resume() }
    on(c.pauseCommand) { [weak self] _ in self?.pause() }
    on(c.togglePlayPauseCommand) { [weak self] _ in
      guard let s = self else { return }
      if s.playing { s.pause() } else { s.resume() }
    }
    c.skipBackwardCommand.preferredIntervals = [10]
    on(c.skipBackwardCommand) { [weak self] _ in self?.back() }
    c.skipForwardCommand.preferredIntervals = [30]
    on(c.skipForwardCommand) { [weak self] _ in self?.forward() }
    on(c.changePlaybackPositionCommand) { [weak self] event in
      if let e = event as? MPChangePlaybackPositionCommandEvent { self?.seek(Int(e.positionTime * 1000)) }
    }
  }

  private func resume() {
    if let id = bookId { if ended { open(id) } else { play() } }
  }

  /// Tells the lock screen what is playing.
  private func show() {
    guard let b = book, chapter < b.chapters.count else { return }
    if artwork?.0 != b.title, let data = Covers.png(b.title), let image = UIImage(data: data) {
      artwork = (b.title, MPMediaItemArtwork(boundsSize: image.size) { _ in image })
    }
    var info: [String: Any] = [
      MPMediaItemPropertyTitle: b.title, MPMediaItemPropertyArtist: b.chapters[chapter].title, MPMediaItemPropertyAlbumTitle: b.title,
      MPMediaItemPropertyPlaybackDuration: Double(duration) / 1000, MPNowPlayingInfoPropertyElapsedPlaybackTime: Double(position) / 1000,
      MPNowPlayingInfoPropertyPlaybackRate: playing ? Double(speed) : 0.0, MPNowPlayingInfoPropertyDefaultPlaybackRate: Double(speed),
    ]
    if let a = artwork?.1 { info[MPMediaItemPropertyArtwork] = a }
    MPNowPlayingInfoCenter.default().nowPlayingInfo = info
  }
}
