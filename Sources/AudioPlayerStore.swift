import Foundation
import AVFoundation
import MediaPlayer
import Combine

@MainActor
final class AudioPlayerStore: NSObject, ObservableObject, AVAudioPlayerDelegate {
    @Published var tracks: [TrackItem] = []
    @Published var folderTree: [FolderNode] = []
    @Published var connectedRootName: String?
    @Published var statusMessage: String = "최초 1회 SSD 음악 폴더를 선택해 주세요."
    @Published var isScanning: Bool = false

    @Published var currentTrack: TrackItem?
    @Published var isPlaying: Bool = false
    @Published var currentTime: TimeInterval = 0
    @Published var duration: TimeInterval = 0
    @Published var activeLyricIndex: Int = -1
    @Published var shuffle: Bool = false
    @Published var repeatMode: RepeatMode = .off

    @Published var favorites: Set<String> = []
    @Published var playlists: [Playlist] = []
    @Published var lrcOffsets: [String: Double] = [:]

    enum RepeatMode { case off, all, one }

    private let supportedAudioExts: Set<String> = ["mp3", "m4a", "wav", "flac", "alac", "aac", "aiff", "caf"]
    private let libraryStorageKey = "ssd_audio_saved_library_v1"
    private let bookmarkManager = BookmarkManager()
    private var audioPlayer: AVAudioPlayer?
    private var timer: Timer?
    private var queue: [String] = []

    override init() {
        super.init()
        loadSavedLibrary()
        setupRemoteCommands()
    }

    // MARK: - Bookmark Auto-Reconnect
    func restoreSavedSSD() {
        guard let resolved = bookmarkManager.resolveBookmark() else {
            statusMessage = "저장된 SSD 폴더가 없습니다. 최초 1회 폴더를 연결해 주세요."
            return
        }
        if resolved.isStale {
            try? bookmarkManager.saveBookmark(for: resolved.url)
        }
        connectAndScan(url: resolved.url, saveNewBookmark: false)
    }

    func selectNewSSDFolder(_ url: URL) {
        do {
            try bookmarkManager.saveBookmark(for: url)
            connectAndScan(url: url, saveNewBookmark: false)
        } catch {
            statusMessage = "폴더 북마크 저장 실패: \(error.localizedDescription)"
        }
    }

    func reconnectSSD() {
        restoreSavedSSD()
    }

    private func connectAndScan(url: URL, saveNewBookmark: Bool) {
        guard bookmarkManager.startAccessing(url) else {
            statusMessage = "SSD가 연결되지 않았거나 접근 권한이 만료되었습니다."
            return
        }
        if saveNewBookmark {
            try? bookmarkManager.saveBookmark(for: url)
        }
        connectedRootName = url.lastPathComponent
        isScanning = true
        statusMessage = "\(url.lastPathComponent) 스캔 중..."

        Task.detached(priority: .userInitiated) { [supportedAudioExts] in
            let scanned = Self.scanFolder(rootURL: url, audioExts: supportedAudioExts)
            let tree = Self.buildFolderTree(from: scanned)
            await MainActor.run {
                self.tracks = scanned
                self.folderTree = tree
                self.queue = scanned.map { $0.id }
                self.isScanning = false
                let lrcCount = scanned.filter { $0.lrcURL != nil }.count
                self.statusMessage = "\(url.lastPathComponent) 자동 연결됨 · \(scanned.count)곡 (LRC \(lrcCount)개)"
            }
        }
    }

    nonisolated private static func scanFolder(rootURL: URL, audioExts: Set<String>) -> [TrackItem] {
        let fm = FileManager.default
        guard let enumerator = fm.enumerator(
            at: rootURL,
            includingPropertiesForKeys: [.isRegularFileKey],
            options: [.skipsHiddenFiles]
        ) else { return [] }

        var audioURLs: [URL] = []
        var lrcByDirAndBase: [String: URL] = [:]
        var lrcByBase: [String: URL] = [:]
        let rootPath = rootURL.path

        for case let fileURL as URL in enumerator {
            let ext = fileURL.pathExtension.lowercased()
            let rel = fileURL.path.replacingOccurrences(of: rootPath, with: "").trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            let dir = (rel as NSString).deletingLastPathComponent
            let base = fileURL.deletingPathExtension().lastPathComponent.trimmingCharacters(in: .whitespaces).lowercased()

            if audioExts.contains(ext) {
                audioURLs.append(fileURL)
            } else if ext == "lrc" {
                lrcByDirAndBase["\(dir)::\(base)"] = fileURL
                if lrcByBase[base] == nil {
                    lrcByBase[base] = fileURL
                }
            }
        }

        let items: [TrackItem] = audioURLs.map { url in
            let rel = url.path.replacingOccurrences(of: rootPath, with: "").trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            let dir = (rel as NSString).deletingLastPathComponent
            let folderPath = dir.isEmpty ? "루트" : dir
            let base = url.deletingPathExtension().lastPathComponent.trimmingCharacters(in: .whitespaces).lowercased()
            let matchedLrc = lrcByDirAndBase["\(dir)::\(base)"] ?? lrcByBase[base]

            return TrackItem(
                id: rel,
                fileURL: url,
                name: url.lastPathComponent,
                title: url.deletingPathExtension().lastPathComponent,
                folderPath: folderPath,
                ext: url.pathExtension.uppercased(),
                lrcURL: matchedLrc,
                lrcLines: []
            )
        }

        return items.sorted {
            if $0.folderPath != $1.folderPath {
                return $0.folderPath.localizedStandardCompare($1.folderPath) == .orderedAscending
            }
            return $0.name.localizedStandardCompare($1.name) == .orderedAscending
        }
    }

    nonisolated private static func buildFolderTree(from tracks: [TrackItem]) -> [FolderNode] {
        var rootMap: [String: FolderNode] = [:]

        func insert(parts: [String], fullPath: String, into nodes: inout [String: FolderNode]) {
            guard let head = parts.first else { return }
            let nextPath = fullPath.isEmpty ? head : "\(fullPath)/\(head)"
            var node = nodes[head] ?? FolderNode(id: nextPath, name: head, path: nextPath, trackCount: 0, children: [])
            node.trackCount += 1

            if parts.count > 1 {
                var childDict = Dictionary(uniqueKeysWithValues: node.children.map { ($0.name, $0) })
                insert(parts: Array(parts.dropFirst()), fullPath: nextPath, into: &childDict)
                node.children = childDict.values.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
            }
            nodes[head] = node
        }

        for t in tracks {
            let parts = t.folderPath.split(separator: "/").map(String.init)
            insert(parts: parts, fullPath: "", into: &rootMap)
        }

        return rootMap.values.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
    }

    // MARK: - Playback
    func play(track: TrackItem, customQueue: [TrackItem]? = nil) {
        if let q = customQueue {
            queue = q.map { $0.id }
        }
        var playable = track
        if let lrcURL = track.lrcURL, track.lrcLines.isEmpty {
            playable.lrcLines = LrcParser.parse(url: lrcURL)
        }

        do {
            audioPlayer?.stop()
            let player = try AVAudioPlayer(contentsOf: playable.fileURL)
            player.delegate = self
            player.prepareToPlay()
            player.play()
            audioPlayer = player

            currentTrack = playable
            duration = player.duration
            currentTime = 0
            activeLyricIndex = -1
            isPlaying = true
            startTimer()
            updateNowPlayingInfo()
        } catch {
            statusMessage = "재생 실패 (\(playable.ext)): \(error.localizedDescription)"
            isPlaying = false
        }
    }

    func togglePlayPause() {
        guard let player = audioPlayer else {
            if let first = tracks.first { play(track: first) }
            return
        }
        if player.isPlaying {
            player.pause()
            isPlaying = false
            stopTimer()
        } else {
            player.play()
            isPlaying = true
            startTimer()
        }
        updateNowPlayingInfo()
    }

    func seek(to time: TimeInterval) {
        guard let player = audioPlayer else { return }
        let clamped = max(0, min(player.duration, time))
        player.currentTime = clamped
        currentTime = clamped
        syncLyricIndex()
        updateNowPlayingInfo()
    }

    func playNext(autoEnded: Bool = false) {
        guard !queue.isEmpty else { return }
        if shuffle, queue.count > 1, let cur = currentTrack?.id {
            let candidates = queue.filter { $0 != cur }
            if let nextId = candidates.randomElement(),
               let item = tracks.first(where: { $0.id == nextId }) {
                play(track: item)
                return
            }
        }
        guard let cur = currentTrack?.id, let idx = queue.firstIndex(of: cur) else {
            if let first = tracks.first(where: { $0.id == queue[0] }) { play(track: first) }
            return
        }
        if idx + 1 >= queue.count {
            if autoEnded && repeatMode == .off {
                isPlaying = false
                seek(to: 0)
                return
            }
            if let first = tracks.first(where: { $0.id == queue[0] }) { play(track: first) }
        } else if let next = tracks.first(where: { $0.id == queue[idx + 1] }) {
            play(track: next)
        }
    }

    func playPrevious() {
        if currentTime > 3 {
            seek(to: 0)
            return
        }
        guard !queue.isEmpty, let cur = currentTrack?.id, let idx = queue.firstIndex(of: cur) else { return }
        let prevIdx = idx <= 0 ? queue.count - 1 : idx - 1
        if let prev = tracks.first(where: { $0.id == queue[prevIdx] }) {
            play(track: prev)
        }
    }

    func cycleRepeat() {
        switch repeatMode {
        case .off: repeatMode = .all
        case .all: repeatMode = .one
        case .one: repeatMode = .off
        }
    }

    func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        if repeatMode == .one {
            seek(to: 0)
            player.play()
        } else {
            playNext(autoEnded: true)
        }
    }

    private func startTimer() {
        stopTimer()
        timer = Timer.scheduledTimer(withTimeInterval: 0.15, repeats: true) { [weak self] _ in
            Task { @MainActor in
                guard let self, let player = self.audioPlayer else { return }
                self.currentTime = player.currentTime
                self.syncLyricIndex()
            }
        }
    }

    private func stopTimer() {
        timer?.invalidate()
        timer = nil
    }

    private func syncLyricIndex() {
        guard let track = currentTrack, !track.lrcLines.isEmpty else {
            activeLyricIndex = -1
            return
        }
        let offset = lrcOffsets[track.id] ?? 0
        let effective = currentTime + offset
        var found = -1
        for (idx, line) in track.lrcLines.enumerated() {
            if effective >= line.time { found = idx } else { break }
        }
        activeLyricIndex = found
    }

    func nudgeLrcOffset(delta: Double) {
        guard let id = currentTrack?.id else { return }
        let next = ((lrcOffsets[id] ?? 0) + delta)
        lrcOffsets[id] = (next * 10).rounded() / 10
        saveLibrary()
        syncLyricIndex()
    }

    // MARK: - Lock Screen Controls
    private func setupRemoteCommands() {
        let rc = MPRemoteCommandCenter.shared()
        rc.playCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.togglePlayPause() }
            return .success
        }
        rc.pauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.togglePlayPause() }
            return .success
        }
        rc.nextTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.playNext() }
            return .success
        }
        rc.previousTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in self?.playPrevious() }
            return .success
        }
    }

    private func updateNowPlayingInfo() {
        guard let track = currentTrack else { return }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = [
            MPMediaItemPropertyTitle: track.title,
            MPMediaItemPropertyAlbumTitle: track.folderPath,
            MPMediaItemPropertyPlaybackDuration: duration,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: currentTime,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? 1.0 : 0.0
        ]
    }

    // MARK: - Favorites & Playlists Persistence
    func toggleFavorite(_ trackId: String) {
        if favorites.contains(trackId) { favorites.remove(trackId) }
        else { favorites.insert(trackId) }
        saveLibrary()
    }

    func createPlaylist(name: String) {
        let trimmed = name.trimmingCharacters(in: .whitespaces)
        guard !trimmed.isEmpty else { return }
        playlists.append(Playlist(name: trimmed))
        saveLibrary()
    }

    func deletePlaylist(_ id: String) {
        playlists.removeAll { $0.id == id }
        saveLibrary()
    }

    func toggleTrack(_ trackId: String, inPlaylist playlistId: String) {
        guard let idx = playlists.firstIndex(where: { $0.id == playlistId }) else { return }
        if playlists[idx].trackIds.contains(trackId) {
            playlists[idx].trackIds.removeAll { $0 == trackId }
        } else {
            playlists[idx].trackIds.append(trackId)
        }
        saveLibrary()
    }

    private func saveLibrary() {
        let payload = SavedLibraryData(
            favorites: Array(favorites),
            playlists: playlists,
            lrcOffsets: lrcOffsets
        )
        if let data = try? JSONEncoder().encode(payload) {
            UserDefaults.standard.set(data, forKey: libraryStorageKey)
        }
    }

    private func loadSavedLibrary() {
        guard let data = UserDefaults.standard.data(forKey: libraryStorageKey),
              let decoded = try? JSONDecoder().decode(SavedLibraryData.self, from: data) else { return }
        favorites = Set(decoded.favorites)
        playlists = decoded.playlists
        lrcOffsets = decoded.lrcOffsets
    }
}
