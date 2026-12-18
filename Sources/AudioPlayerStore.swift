import Foundation
import AVFoundation
import MediaPlayer
import Combine

/// 루트 바로 아래에 있는 곡들의 folderPath 표기
private let ssdRootFolderPath = "루트"

/// 폴더 트리를 O(N)에 가깝게 만들기 위한 참조 기반 빌더.
/// 고유 폴더 경로마다 한 번만 노드를 만들고, 직속 곡 수를 상위 노드로 누적한다.
private final class FolderTreeBuilder {
    final class Node {
        let name: String
        let path: String
        var totalCount: Int = 0
        var directCount: Int = 0
        var children: [String: Node] = [:]

        init(name: String, path: String) {
            self.name = name
            self.path = path
        }
    }

    private let root = Node(name: "", path: "")

    func addFolder(path: String, directCount: Int) {
        let parts = path.split(separator: "/").map(String.init)
        guard !parts.isEmpty else { return }

        var node = root
        var builtPath = ""
        var chain: [Node] = []
        chain.reserveCapacity(parts.count)

        for part in parts {
            builtPath = builtPath.isEmpty ? part : builtPath + "/" + part
            if let existing = node.children[builtPath] {
                node = existing
            } else {
                let child = Node(name: part, path: builtPath)
                node.children[builtPath] = child
                node = child
            }
            chain.append(node)
        }

        node.directCount += directCount
        for n in chain {
            n.totalCount += directCount
        }
    }

    func build() -> [FolderNode] {
        return Self.convert(root.children.values)
    }

    private static func convert(_ nodes: Dictionary<String, Node>.Values) -> [FolderNode] {
        let sorted = nodes.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
        return sorted.map { node in
            FolderNode(
                id: node.path,
                name: node.name,
                path: node.path,
                trackCount: node.totalCount,
                directTrackCount: node.directCount,
                children: convert(node.children.values)
            )
        }
    }
}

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

    // O(1) 조회용 인덱스 (tracks / folderTree 갱신과 함께 재구성)
    private(set) var tracksById: [String: TrackItem] = [:]
    private(set) var tracksByFolder: [String: [TrackItem]] = [:]

    private let supportedAudioExts: Set<String> = ["mp3", "m4a", "wav", "flac", "alac", "aac", "aiff", "caf"]
    private let libraryStorageKey = "ssd_audio_saved_library_v1"
    private let bookmarkManager = BookmarkManager()
    private var audioPlayer: AVAudioPlayer?
    private var timer: Timer?
    private var queue: [String] = []
    private var queueIndexById: [String: Int] = [:]
    private var connectedRootPath: String?
    private var scanGeneration: Int = 0

    override init() {
        super.init()
        loadSavedLibrary()
        setupRemoteCommands()
    }

    // MARK: - Index Lookups (O(1))
    func tracks(inFolder folderPath: String) -> [TrackItem] {
        tracksByFolder[folderPath] ?? []
    }

    func track(id: String) -> TrackItem? {
        tracksById[id]
    }

    func tracks(forIds ids: [String]) -> [TrackItem] {
        ids.compactMap { tracksById[$0] }
    }

    var favoriteTracks: [TrackItem] {
        favorites.compactMap { tracksById[$0] }
    }

    var rootTracks: [TrackItem] {
        tracksByFolder[ssdRootFolderPath] ?? []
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
        statusMessage = "\(url.lastPathComponent) 연결 중..."

        let audioExts = supportedAudioExts
        let rootPath = url.path
        if let previous = connectedRootPath, previous != rootPath {
            // 다른 SSD/폴더로 바뀐 경우 이전 라이브러리 기반 큐 초기화
            setQueue([])
        }
        connectedRootPath = rootPath

        scanGeneration += 1
        let generation = scanGeneration

        Task.detached(priority: .userInitiated) { [weak self] in
            // 1) 캐시가 있으면 즉시 목록·폴더 트리 복원 → 바로 재생 가능
            if let cache = Self.loadIndexCache(rootURL: url), !cache.tracks.isEmpty {
                let restored = cache.tracks.map { $0.toTrackItem(rootURL: url) }
                let restoredByFolder = Self.groupTracksByFolder(restored)
                let restoredTree = Self.buildFolderTree(tracksByFolder: restoredByFolder)
                await MainActor.run { [weak self] in
                    guard let self, self.scanGeneration == generation else { return }
                    self.applyTracks(restored, byFolder: restoredByFolder, tree: restoredTree)
                    self.statusMessage = "\(url.lastPathComponent) 캐시 복원 \(restored.count)곡 · SSD 새로고침 중..."
                }
            }

            // 2) 백그라운드 전체 스캔 (0.5초 간격으로 발견 곡 수 표시)
            guard let scanned = Self.scanFolder(rootURL: url, audioExts: audioExts, progress: { count in
                Task { @MainActor [weak self] in
                    guard let self, self.scanGeneration == generation, self.isScanning else { return }
                    self.statusMessage = "\(url.lastPathComponent) 스캔 중... \(count)곡 발견"
                }
            }) else {
                await MainActor.run { [weak self] in
                    guard let self, self.scanGeneration == generation else { return }
                    self.isScanning = false
                    self.statusMessage = "\(url.lastPathComponent) 스캔 실패 · 폴더 접근을 확인해 주세요."
                }
                return
            }

            let byFolder = Self.groupTracksByFolder(scanned)
            let tree = Self.buildFolderTree(tracksByFolder: byFolder)
            let cachedTracks = scanned.map { CachedTrack(track: $0, rootPath: rootPath) }
            let lrcCount = scanned.reduce(0) { $0 + ($1.lrcURL != nil ? 1 : 0) }

            await MainActor.run { [weak self] in
                guard let self, self.scanGeneration == generation else { return }
                self.applyTracks(scanned, byFolder: byFolder, tree: tree)
                self.isScanning = false
                self.statusMessage = "\(url.lastPathComponent) 자동 연결됨 · \(scanned.count)곡 (LRC \(lrcCount)개)"
            }

            // 3) 다음 실행을 위한 로컬 인덱스 캐시 저장 (백그라운드)
            Self.saveIndexCache(cachedTracks, rootPath: rootPath, rootName: url.lastPathComponent)
        }
    }

    private func applyTracks(_ newTracks: [TrackItem], byFolder: [String: [TrackItem]], tree: [FolderNode]) {
        var index: [String: TrackItem] = [:]
        index.reserveCapacity(newTracks.count)
        for track in newTracks {
            index[track.id] = track
        }
        tracksById = index
        tracksByFolder = byFolder
        folderTree = tree
        tracks = newTracks
        updateQueueForLibraryChange()
    }

    private func updateQueueForLibraryChange() {
        if currentTrack == nil || queue.isEmpty {
            setQueue(tracks.map { $0.id })
        } else {
            // 사용자가 폴더/검색 결과 큐로 재생 중이면 유효한 항목만 유지
            let valid = queue.filter { tracksById[$0] != nil }
            setQueue(valid.isEmpty ? tracks.map { $0.id } : valid)
        }
    }

    private func setQueue(_ ids: [String]) {
        queue = ids
        var map: [String: Int] = [:]
        map.reserveCapacity(ids.count)
        for (i, id) in ids.enumerated() {
            map[id] = i
        }
        queueIndexById = map
    }

    // MARK: - Scanning & Indexing
    nonisolated private static func relativePath(of url: URL, rootPath: String) -> String {
        var rel = url.path
        if rel.hasPrefix(rootPath) {
            rel = String(rel.dropFirst(rootPath.count))
        } else {
            rel = rel.replacingOccurrences(of: rootPath, with: "")
        }
        while rel.hasPrefix("/") {
            rel.removeFirst()
        }
        return rel
    }

    nonisolated private static func scanFolder(
        rootURL: URL,
        audioExts: Set<String>,
        progress: ((Int) -> Void)? = nil
    ) -> [TrackItem]? {
        let fm = FileManager.default
        guard let enumerator = fm.enumerator(
            at: rootURL,
            includingPropertiesForKeys: [.isRegularFileKey],
            options: [.skipsHiddenFiles]
        ) else { return nil }

        var audioURLs: [URL] = []
        var lrcByDirAndBase: [String: URL] = [:]
        var lrcByBase: [String: URL] = [:]
        let rootPath = rootURL.path

        var lastReport = Date.distantPast
        for case let fileURL as URL in enumerator {
            let ext = fileURL.pathExtension.lowercased()

            if audioExts.contains(ext) {
                audioURLs.append(fileURL)
                if let progress {
                    let now = Date()
                    if now.timeIntervalSince(lastReport) >= 0.5 {
                        lastReport = now
                        progress(audioURLs.count)
                    }
                }
            } else if ext == "lrc" {
                let rel = relativePath(of: fileURL, rootPath: rootPath)
                let dir = (rel as NSString).deletingLastPathComponent
                let base = fileURL.deletingPathExtension().lastPathComponent.trimmingCharacters(in: .whitespaces).lowercased()
                lrcByDirAndBase["\(dir)::\(base)"] = fileURL
                if lrcByBase[base] == nil {
                    lrcByBase[base] = fileURL
                }
            }
        }
        progress?(audioURLs.count)

        let items: [TrackItem] = audioURLs.map { url in
            let rel = relativePath(of: url, rootPath: rootPath)
            let dir = (rel as NSString).deletingLastPathComponent
            let folderPath = dir.isEmpty ? ssdRootFolderPath : dir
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

    nonisolated private static func groupTracksByFolder(_ tracks: [TrackItem]) -> [String: [TrackItem]] {
        var dict: [String: [TrackItem]] = [:]
        dict.reserveCapacity(256)
        for track in tracks {
            dict[track.folderPath, default: []].append(track)
        }
        return dict
    }

    nonisolated private static func buildFolderTree(tracksByFolder: [String: [TrackItem]]) -> [FolderNode] {
        let builder = FolderTreeBuilder()
        for (folderPath, items) in tracksByFolder {
            // 루트 직속 곡은 별도 섹션에서 보여주므로 합성 폴더 노드는 만들지 않는다.
            if folderPath == ssdRootFolderPath { continue }
            builder.addFolder(path: folderPath, directCount: items.count)
        }
        return builder.build()
    }

    // MARK: - Local Index Cache (Application Support JSON)
    nonisolated private static func indexCacheURL() -> URL? {
        let fm = FileManager.default
        guard let base = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first else {
            return nil
        }
        let dir = base.appendingPathComponent("SSDAudioIndex", isDirectory: true)
        if !fm.fileExists(atPath: dir.path) {
            try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        }
        return dir.appendingPathComponent("library_index_v1.json")
    }

    nonisolated private static func loadIndexCache(rootURL: URL) -> LibraryIndexCache? {
        guard let url = indexCacheURL(), let data = try? Data(contentsOf: url) else { return nil }
        guard let cache = try? JSONDecoder().decode(LibraryIndexCache.self, from: data) else { return nil }
        let standardized = rootURL.standardizedFileURL.path
        if cache.rootPath == standardized || cache.rootPath == rootURL.path || cache.rootName == rootURL.lastPathComponent {
            return cache
        }
        return nil
    }

    nonisolated private static func saveIndexCache(_ tracks: [CachedTrack], rootPath: String, rootName: String) {
        guard let url = indexCacheURL() else { return }
        let payload = LibraryIndexCache(rootPath: rootPath, rootName: rootName, savedAt: Date(), tracks: tracks)
        guard let data = try? JSONEncoder().encode(payload) else { return }
        try? data.write(to: url, options: [.atomic])
    }

    // MARK: - Playback
    func play(track: TrackItem, customQueue: [TrackItem]? = nil) {
        if let q = customQueue {
            setQueue(q.map { $0.id })
        }
        var playable = tracksById[track.id] ?? track
        if let lrcURL = playable.lrcURL, playable.lrcLines.isEmpty {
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
            var idx = Int.random(in: 0..<queue.count)
            if queue[idx] == cur {
                idx = (idx + 1) % queue.count
            }
            if let item = tracksById[queue[idx]] {
                play(track: item)
                return
            }
        }
        guard let cur = currentTrack?.id, let idx = queueIndexById[cur] else {
            if let first = tracksById[queue[0]] { play(track: first) }
            return
        }
        if idx + 1 >= queue.count {
            if autoEnded && repeatMode == .off {
                isPlaying = false
                seek(to: 0)
                return
            }
            if let first = tracksById[queue[0]] { play(track: first) }
        } else if let next = tracksById[queue[idx + 1]] {
            play(track: next)
        }
    }

    func playPrevious() {
        if currentTime > 3 {
            seek(to: 0)
            return
        }
        guard !queue.isEmpty, let cur = currentTrack?.id, let idx = queueIndexById[cur] else { return }
        let prevIdx = idx <= 0 ? queue.count - 1 : idx - 1
        if let prev = tracksById[queue[prevIdx]] {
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
