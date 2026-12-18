import Foundation
import AVFoundation
import MediaPlayer
import Combine
import UIKit

/// 루트 바로 아래에 있는 곡들의 folderPath 표기
let ssdRootFolderPath = "루트"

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

/// 스캔 결과: 정상 곡 목록 + 건너뛴 불량 파일 목록
struct ScanResult {
    let tracks: [TrackItem]
    let skipped: [SkippedFile]
}

/// 백그라운드에서 한 번에 만들어 메인 스레드에 적용할 라이브러리 인덱스 묶음.
/// 수십만 곡에서도 캐시 복원·스캔 완료 시 메인 스레드가 멈추지 않도록 준비를 백그라운드에서 끝낸다.
struct PreparedLibrary {
    let tracks: [TrackItem]
    let trackIdsByFolder: [String: [String]]
    let tracksById: [String: TrackItem]
    let trackIndexById: [String: Int]
    let folderTree: [FolderNode]
    let tracksByArtistKey: [String: [String]]
    let artistNameByKey: [String: String]
}

@MainActor
final class AudioPlayerStore: NSObject, ObservableObject, AVAudioPlayerDelegate {
    @Published var tracks: [TrackItem] = []
    @Published var folderTree: [FolderNode] = []
    @Published var connectedRootName: String?
    @Published var statusMessage: String = "최초 1회 SSD 음악 폴더를 선택해 주세요."
    @Published var isScanning: Bool = false
    /// 스캔·태그 인덱싱·재생 중 건너뛴 불량 파일 (상대 경로 + 사유)
    @Published var skippedFiles: [SkippedFile] = []

    @Published var currentTrack: TrackItem?
    /// 현재 재생 중인 곡 1곡의 앨범 커버 (태그 아트워크). 없으면 nil.
    /// 캐시 JSON 에는 이미지 데이터를 저장하지 않고 재생할 때만 백그라운드로 추출한다.
    @Published var currentArtwork: UIImage?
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

    /// 재생 큐의 원본. `.library` 는 store.tracks 를 그대로 읽어 수십만 곡에서도
    /// ID 배열 복사·인덱스 딕셔너리 생성을 하지 않는다. `.custom` 은 폴더/검색/가수 목록 등.
    private enum QueueReference {
        case library
        case custom([TrackItem])
    }

    // O(1) 조회용 인덱스 (tracks / folderTree 갱신과 함께 재구성)
    private(set) var tracksById: [String: TrackItem] = [:]
    private(set) var trackIndexById: [String: Int] = [:]
    private var trackIdsByFolder: [String: [String]] = [:]
    /// 호환용: 폴더별 곡 목록 (folderPath -> 직속 곡). 내부적으로는 id 목록만 보관한다.
    var tracksByFolder: [String: [TrackItem]] {
        var result: [String: [TrackItem]] = [:]
        result.reserveCapacity(trackIdsByFolder.count)
        for (folder, ids) in trackIdsByFolder {
            result[folder] = ids.compactMap { tracksById[$0] }
        }
        return result
    }

    // 가수(아티스트) 인덱스: key(소문자) -> 곡 id 목록 / 표시 이름
    private(set) var tracksByArtistKey: [String: [String]] = [:]
    private(set) var artistNameByKey: [String: String] = [:]
    private var artistSummariesCache: [ArtistSummary]?

    // 큐 상태
    private var queueRef: QueueReference = .library
    private var customQueueIndex: Int = -1
    /// 테스트·호환용: 현재 큐의 곡 id 목록. (`.library` 는 O(N) 이므로 재생 경로에서는 쓰지 않는다.)
    var queue: [String] {
        switch queueRef {
        case .library:
            return tracks.map { $0.id }
        case .custom(let list):
            return list.map { $0.id }
        }
    }

    // 백그라운드 아티스트 태그 인덱싱 상태
    private var tagCheckedIds: Set<String> = []
    private var tagIndexGeneration: Int = 0
    private var tagIndexTask: Task<Void, Never>?

    // 재생 실패 자동 스킵 상태
    private var consecutivePlaybackFailures: Int = 0
    private var artworkTask: Task<Void, Never>?

    private let supportedAudioExts: Set<String> = ["mp3", "m4a", "wav", "flac", "alac", "aac", "aiff", "caf"]
    let libraryStorageKey = "ssd_audio_saved_library_v1"
    private let bookmarkManager = BookmarkManager()
    private var audioPlayer: AVAudioPlayer?
    private var timer: Timer?
    private var connectedRootPath: String?
    private var connectedRootURL: URL?
    private var scanGeneration: Int = 0
    private var playGeneration: Int = 0
    private var isLoadingTrack: Bool = false
    /// 마운트 지연 대비 자동 재시도는 실행당 1회만 (무한 루프 금지)
    private var mountRetryScheduled: Bool = false

    static let maxConsecutivePlaybackFailures = 8

    override init() {
        super.init()
        loadSavedLibrary()
        setupRemoteCommands()
    }

    // MARK: - Index Lookups (O(1))
    func tracks(inFolder folderPath: String) -> [TrackItem] {
        (trackIdsByFolder[folderPath] ?? []).compactMap { tracksById[$0] }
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
        tracks(inFolder: ssdRootFolderPath)
    }

    /// 해당 폴더의 직속 곡과 모든 하위 폴더 곡을 라이브러리 순서대로 돌려준다.
    func tracksIncludingSubfolders(inFolder folderPath: String) -> [TrackItem] {
        let prefix = folderPath + "/"
        return tracks.filter { $0.folderPath == folderPath || $0.folderPath.hasPrefix(prefix) }
    }

    // MARK: - Artist Lookups (O(1) / 캐시)
    /// 이름순 가수 요약 목록. 가수 인덱스가 바뀔 때만 새로 계산한다.
    var artistSummaries: [ArtistSummary] {
        if let cached = artistSummariesCache { return cached }
        let list = tracksByArtistKey.map { key, ids in
            ArtistSummary(name: artistNameByKey[key] ?? key, trackCount: ids.count)
        }.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
        artistSummariesCache = list
        return list
    }

    /// 해당 가수(대소문자 무시)의 전체 곡을 라이브러리 순서대로 돌려준다.
    func tracks(forArtist artistName: String) -> [TrackItem] {
        let ids = tracksByArtistKey[Self.artistKey(artistName)] ?? []
        return ids.compactMap { tracksById[$0] }
    }

    // MARK: - Shuffle & Queue Playback
    func toggleShuffle() {
        shuffle.toggle()
    }

    /// 주어진 목록을 순서대로 재생한다. (셔플 끔)
    /// 목록을 복사하거나 id 사전을 만들지 않고 큐가 목록을 참조만 하므로 O(1) 로 시작한다.
    func playAll(_ list: [TrackItem]) {
        guard !list.isEmpty else { return }
        shuffle = false
        startQueueAndPlay(list, startIndex: 0)
    }

    /// 주어진 목록을 큐로 잡고 셔플 모드로 첫 랜덤 곡을 재생한다. (O(1))
    func shufflePlay(_ list: [TrackItem]) {
        guard !list.isEmpty else { return }
        shuffle = true
        startQueueAndPlay(list, startIndex: Int.random(in: 0..<list.count))
    }

    /// 전체 라이브러리(tracks)를 그대로 큐 소스로 사용해 순서대로 재생한다. (복사 없음 O(1))
    func playAllLibrary() {
        guard let first = tracks.first else { return }
        shuffle = false
        queueRef = .library
        customQueueIndex = -1
        playInternal(track: first)
    }

    /// 전체 라이브러리를 셔플 재생한다. (복사·전체 셔플 없이 O(1))
    func shufflePlayLibrary() {
        guard !tracks.isEmpty else { return }
        shuffle = true
        queueRef = .library
        customQueueIndex = -1
        playInternal(track: tracks[Int.random(in: 0..<tracks.count)])
    }

    private func startQueueAndPlay(_ list: [TrackItem], startIndex index: Int) {
        if Self.isSameStorage(list, tracks) {
            queueRef = .library
            customQueueIndex = -1
        } else {
            queueRef = .custom(list)
            customQueueIndex = index
        }
        playInternal(track: list[index])
    }

    /// 두 배열이 같은 저장 버퍼(사실상 같은 배열)를 공유하는지 O(1) 로 확인한다.
    nonisolated static func isSameStorage(_ a: [TrackItem], _ b: [TrackItem]) -> Bool {
        if a.isEmpty || b.isEmpty { return a.isEmpty && b.isEmpty }
        return a.withUnsafeBufferPointer { ab in
            b.withUnsafeBufferPointer { bb in ab.baseAddress == bb.baseAddress }
        }
    }

    private var queueCount: Int {
        switch queueRef {
        case .library: return tracks.count
        case .custom(let list): return list.count
        }
    }

    private func queueTrack(at index: Int) -> TrackItem? {
        switch queueRef {
        case .library:
            return (index >= 0 && index < tracks.count) ? tracks[index] : nil
        case .custom(let list):
            return (index >= 0 && index < list.count) ? list[index] : nil
        }
    }

    private func currentQueueIndex() -> Int? {
        guard let cur = currentTrack?.id else { return nil }
        switch queueRef {
        case .library:
            return trackIndexById[cur]
        case .custom(let list):
            if customQueueIndex >= 0, customQueueIndex < list.count, list[customQueueIndex].id == cur {
                return customQueueIndex
            }
            if let idx = list.firstIndex(where: { $0.id == cur }) {
                customQueueIndex = idx
                return idx
            }
            return nil
        }
    }

    /// 제목·아티스트·폴더 경로·파일 이름에서 검색어를 찾는다. (대소문자·로캘 표준 비교)
    /// 화면 검색과 단위 테스트가 같은 구현을 사용하도록 여기서 공유한다.
    nonisolated static func searchTracks(
        in tracks: [TrackItem],
        query rawQuery: String,
        limit: Int = 200
    ) -> (matches: [TrackItem], truncated: Bool) {
        let query = rawQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !query.isEmpty, limit > 0 else { return ([], false) }

        var matches: [TrackItem] = []
        matches.reserveCapacity(min(limit, 64))
        var truncated = false
        for track in tracks {
            if track.title.localizedStandardContains(query)
                || track.folderPath.localizedStandardContains(query)
                || track.name.localizedStandardContains(query)
                || (track.artist?.localizedStandardContains(query) ?? false) {
                if matches.count >= limit {
                    truncated = true
                    break
                }
                matches.append(track)
            }
        }
        return (matches, truncated)
    }

    /// 폴더 이름 또는 폴더 경로에 검색어가 포함된 폴더 노드를 찾는다. (트리 순서, 최대 limit 개)
    nonisolated static func searchFolders(
        in nodes: [FolderNode],
        query rawQuery: String,
        limit: Int = 50
    ) -> [FolderNode] {
        let query = rawQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !query.isEmpty, limit > 0 else { return [] }
        var out: [FolderNode] = []
        out.reserveCapacity(min(limit, 16))
        func visit(_ list: [FolderNode]) {
            for node in list {
                if out.count >= limit { return }
                if node.name.localizedStandardContains(query) || node.path.localizedStandardContains(query) {
                    out.append(node)
                    if out.count >= limit { return }
                }
                visit(node.children)
            }
        }
        visit(nodes)
        return out
    }

    /// 가수 이름에서 검색어를 찾는다. (대소문자·로캘 표준 비교, 최대 limit 명)
    nonisolated static func searchArtists(
        in artists: [ArtistSummary],
        query rawQuery: String,
        limit: Int = 50
    ) -> [ArtistSummary] {
        let query = rawQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !query.isEmpty, limit > 0 else { return [] }
        var out: [ArtistSummary] = []
        out.reserveCapacity(min(limit, 16))
        for artist in artists {
            if artist.name.localizedStandardContains(query) {
                out.append(artist)
                if out.count >= limit { break }
            }
        }
        return out
    }

    // MARK: - Artist Inference & Tag Reading
    /// 파일명(base, 확장자 제외)이 `가수 - 제목` 형태면 가수 부분을 돌려준다.
    nonisolated static func inferArtistFromFileName(_ baseName: String) -> String? {
        guard let range = baseName.range(of: " - ") else { return nil }
        let artist = baseName[..<range.lowerBound].trimmingCharacters(in: .whitespacesAndNewlines)
        let title = baseName[range.upperBound...].trimmingCharacters(in: .whitespacesAndNewlines)
        guard !artist.isEmpty, !title.isEmpty else { return nil }
        return artist
    }

    /// 아티스트 그룹 키 (앞뒤 공백 제거 + 소문자)
    nonisolated static func artistKey(_ name: String) -> String {
        name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    /// 곡 파일의 메타데이터에서 앨범 커버(.commonKeyArtwork)를 읽는다. (현재 재생 곡 1곡만)
    nonisolated static func readArtwork(from url: URL) async -> UIImage? {
        let asset = AVURLAsset(url: url)
        guard let items = try? await asset.load(.commonMetadata) else { return nil }
        for item in items where item.commonKey == .commonKeyArtwork {
            guard let data = try? await item.load(.dataValue), let image = UIImage(data: data) else { continue }
            return image
        }
        return nil
    }

    /// 곡 파일의 메타데이터 태그에서 가수명을 읽는다. (Artist 우선, 없으면 AlbumArtist)
    /// 파일 손상·접근 오류로 읽기 자체가 실패하면 failed = true.
    nonisolated static func readArtistTag(from url: URL) async -> (artist: String?, failed: Bool) {
        let asset = AVURLAsset(url: url)
        let items: [AVMetadataItem]
        do {
            items = try await asset.load(.commonMetadata)
        } catch {
            return (nil, true)
        }
        var albumArtistFallback: String?
        for item in items {
            let commonKey = item.commonKey
            let identifier = item.identifier?.rawValue.lowercased() ?? ""
            let isAlbumArtist = identifier.contains("albumartist") || identifier == "id3/tpe2"
            guard commonKey == .commonKeyArtist || isAlbumArtist else { continue }
            guard let raw = try? await item.load(.stringValue) else { continue }
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { continue }
            if commonKey == .commonKeyArtist { return (trimmed, false) }
            if albumArtistFallback == nil { albumArtistFallback = trimmed }
        }
        return (albumArtistFallback, false)
    }

    // MARK: - Bookmark Auto-Reconnect
    /// 저장된 북마크로 SSD에 다시 연결한다. 마운트가 조금 늦어 접근에 실패하면 2초 뒤 1회만 자동 재시도한다.
    func restoreSavedSSD(retryOnMountFailure: Bool = true) {
        guard let resolved = bookmarkManager.resolveBookmark() else {
            statusMessage = "저장된 SSD 폴더가 없습니다. 최초 1회 폴더를 연결해 주세요."
            return
        }
        if resolved.isStale {
            try? bookmarkManager.saveBookmark(for: resolved.url)
        }

        if connectAndScan(url: resolved.url, forceRescan: false) {
            mountRetryScheduled = false
            return
        }

        // SSD가 아직 마운트 중이라 startAccessing 이 실패한 경우 → 2초 뒤 1회 자동 재시도
        guard retryOnMountFailure, !mountRetryScheduled else { return }
        mountRetryScheduled = true
        statusMessage = "SSD 연결 대기 중입니다. 2초 뒤 자동으로 다시 시도합니다."
        Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 2_000_000_000)
            guard let self, self.mountRetryScheduled else { return }
            self.mountRetryScheduled = false
            self.restoreSavedSSD(retryOnMountFailure: false)
        }
    }

    func selectNewSSDFolder(_ url: URL) {
        do {
            try bookmarkManager.saveBookmark(for: url)
            mountRetryScheduled = false
            // 새 폴더를 고른 경우에는 그 폴더의 실제 내용으로 다시 스캔한다.
            connectAndScan(url: url, forceRescan: true)
        } catch {
            statusMessage = "폴더 북마크 저장 실패: \(error.localizedDescription)"
        }
    }

    func reconnectSSD() {
        restoreSavedSSD()
    }

    /// 곡을 추가·삭제한 뒤 사용자가 직접 누르는 수동 재스캔 (캐시 무시하고 전체 스캔)
    func rescanSSD() {
        guard let url = connectedRootURL else {
            statusMessage = "먼저 SSD 폴더를 연결해 주세요."
            return
        }
        mountRetryScheduled = false
        connectAndScan(url: url, forceRescan: true)
    }

    /// SSD 루트 폴더에 연결한다.
    /// - `forceRescan == false`: 디스크에 유효한 인덱스 캐시가 있으면 SSD를 읽지 않고(자동 전체 스캔 없이) 캐시만으로 목록·폴더 트리를 복원한다.
    /// - `forceRescan == true`: 새 폴더 선택·수동 재스캔에서만 전체 스캔을 수행한다.
    /// - Returns: 접근 권한을 얻어 연결 절차가 시작되면 `true`.
    @discardableResult
    private func connectAndScan(url: URL, forceRescan: Bool = false) -> Bool {
        guard bookmarkManager.startAccessing(url) else {
            statusMessage = "SSD가 연결되지 않았거나 접근 권한이 만료되었습니다."
            return false
        }

        connectedRootName = url.lastPathComponent
        connectedRootURL = url

        let rootPath = url.path
        if let previous = connectedRootPath, previous != rootPath {
            // 다른 SSD/폴더로 바뀐 경우 이전 라이브러리 기반 큐 초기화
            queueRef = .library
            customQueueIndex = -1
        }
        connectedRootPath = rootPath

        let audioExts = supportedAudioExts
        isScanning = true
        statusMessage = "\(url.lastPathComponent) 연결 중..."

        scanGeneration += 1
        let generation = scanGeneration

        Task.detached(priority: .userInitiated) { [weak self] in
            // 1) 캐시 우선 연결: 강제 재스캔이 아니고 유효한 캐시가 있으면 SSD I/O 없이 즉시 복원
            if !forceRescan, let cache = Self.loadIndexCache(rootURL: url), !cache.tracks.isEmpty {
                let restored = cache.tracks.map { $0.toTrackItem(rootURL: url) }
                let byFolder = Self.groupTracksByFolder(restored)
                let tree = Self.buildFolderTree(tracksByFolder: byFolder)
                let prepared = Self.prepareLibrary(tracks: restored, byFolder: byFolder, tree: tree)
                let checkedIds = Set(cache.tracks.compactMap { c -> String? in
                    (c.artist != nil || c.artistChecked == true) ? c.id : nil
                })
                let restoredSkipped = cache.skippedFiles ?? []
                await MainActor.run { [weak self] in
                    guard let self, self.scanGeneration == generation else { return }
                    self.applyPreparedLibrary(prepared, tagCheckedIds: checkedIds)
                    self.skippedFiles = restoredSkipped
                    self.isScanning = false
                    var status = "\(url.lastPathComponent) 연결됨 · \(restored.count)곡 (캐시)"
                    if !restoredSkipped.isEmpty {
                        status += " · 불량 \(restoredSkipped.count)건 스킵"
                    }
                    self.statusMessage = status
                    self.startBackgroundArtistIndexing()
                }
                return
            }

            // 2) 전체 스캔: 캐시가 없거나, 새 폴더를 골랐거나, 사용자가 재스캔을 눌렀을 때만
            await MainActor.run { [weak self] in
                guard let self, self.scanGeneration == generation else { return }
                self.statusMessage = "\(url.lastPathComponent) 스캔 중..."
            }

            guard let scanned = Self.scanFolderDetailed(rootURL: url, audioExts: audioExts, progress: { count in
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

            let scannedTracks = scanned.tracks
            let skipped = scanned.skipped
            let byFolder = Self.groupTracksByFolder(scannedTracks)
            let tree = Self.buildFolderTree(tracksByFolder: byFolder)
            let prepared = Self.prepareLibrary(tracks: scannedTracks, byFolder: byFolder, tree: tree)
            let cachedTracks = scannedTracks.map { CachedTrack(track: $0, rootPath: rootPath) }
            let lrcCount = scannedTracks.reduce(0) { $0 + ($1.lrcURL != nil ? 1 : 0) }
            let checkedIds = Set(scannedTracks.compactMap { $0.artist != nil ? $0.id : nil })

            await MainActor.run { [weak self] in
                guard let self, self.scanGeneration == generation else { return }
                self.applyPreparedLibrary(prepared, tagCheckedIds: checkedIds)
                self.skippedFiles = skipped
                self.isScanning = false
                var status = "\(url.lastPathComponent) \(scannedTracks.count)곡 스캔 완료 (LRC \(lrcCount)개)"
                if !skipped.isEmpty {
                    status += " · 불량 \(skipped.count)건 스킵"
                }
                self.statusMessage = status
                self.startBackgroundArtistIndexing()
            }

            // 3) 다음 실행을 위한 로컬 인덱스 캐시 저장 (백그라운드)
            Self.saveIndexCache(cachedTracks, rootPath: rootPath, rootName: url.lastPathComponent, skippedFiles: skipped)
        }

        return true
    }

    /// 백그라운드에서 만든 인덱스 묶음을 메인 스레드에 원자적으로 적용한다. (O(1))
    func applyPreparedLibrary(_ prepared: PreparedLibrary, tagCheckedIds checkedIds: Set<String>? = nil) {
        tracks = prepared.tracks
        tracksById = prepared.tracksById
        trackIndexById = prepared.trackIndexById
        trackIdsByFolder = prepared.trackIdsByFolder
        folderTree = prepared.folderTree
        tracksByArtistKey = prepared.tracksByArtistKey
        artistNameByKey = prepared.artistNameByKey
        artistSummariesCache = nil
        tagIndexGeneration += 1
        if let checkedIds {
            tagCheckedIds = checkedIds
        } else {
            tagCheckedIds = Set(prepared.tracks.compactMap { $0.artist != nil ? $0.id : nil })
        }
    }

    /// 테스트·기존 호출 호환용: 주어진 목록으로 인덱스·폴더 트리를 즉시 구성한다.
    func applyTracks(_ newTracks: [TrackItem], byFolder: [String: [TrackItem]], tree: [FolderNode]) {
        let prepared = Self.prepareLibrary(tracks: newTracks, byFolder: byFolder, tree: tree)
        applyPreparedLibrary(prepared)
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

    /// 상세 스캔: 0바이트·접근 불가·심볼릭 링크 등 불량 파일은 건너뛰고 [ScanResult.skipped] 에 기록한다.
    /// 어떤 파일이 불량이어도 전체 스캔은 계속된다.
    nonisolated static func scanFolderDetailed(
        rootURL: URL,
        audioExts: Set<String>,
        progress: ((Int) -> Void)? = nil
    ) -> ScanResult? {
        let fm = FileManager.default
        let rootPath = rootURL.path
        var skipped: [SkippedFile] = []

        guard let enumerator = fm.enumerator(
            at: rootURL,
            includingPropertiesForKeys: [.isRegularFileKey, .fileSizeKey, .isSymbolicLinkKey],
            options: [.skipsHiddenFiles],
            errorHandler: { url, _ in
                // 접근 권한 오류·읽기 실패가 나도 스캔을 중단하지 않고 기록 후 계속한다.
                let rel = relativePath(of: url, rootPath: rootPath)
                if !rel.isEmpty {
                    skipped.append(SkippedFile(path: rel, reason: "파일 접근 불가"))
                }
                return true
            }
        ) else { return nil }

        var audioURLs: [URL] = []
        var lrcByDirAndBase: [String: URL] = [:]
        var lrcByBase: [String: URL] = [:]
        var visitedDirs: Set<String> = []

        var lastReport = Date.distantPast
        for case let fileURL as URL in enumerator {
            let ext = fileURL.pathExtension.lowercased()
            let isAudio = audioExts.contains(ext)
            let isLrc = ext == "lrc"
            guard isAudio || isLrc else { continue }

            let name = fileURL.lastPathComponent
            if name.hasPrefix(".") { continue }
            let rel = relativePath(of: fileURL, rootPath: rootPath)

            let values: URLResourceValues
            do {
                values = try fileURL.resourceValues(forKeys: [.isRegularFileKey, .fileSizeKey, .isSymbolicLinkKey])
            } catch {
                skipped.append(SkippedFile(path: rel, reason: "파일 접근 불가"))
                continue
            }
            if values.isSymbolicLink == true {
                skipped.append(SkippedFile(path: rel, reason: "심볼릭 링크"))
                continue
            }
            if values.isRegularFile == false {
                skipped.append(SkippedFile(path: rel, reason: "일반 파일 아님"))
                continue
            }
            guard let fileSize = values.fileSize else {
                skipped.append(SkippedFile(path: rel, reason: "파일 정보 조회 실패"))
                continue
            }
            if fileSize <= 0 {
                skipped.append(SkippedFile(path: rel, reason: isLrc ? "0바이트 LRC 파일" : "0바이트 파일"))
                continue
            }

            if isAudio {
                audioURLs.append(fileURL)
                if let progress {
                    let now = Date()
                    if now.timeIntervalSince(lastReport) >= 0.5 {
                        lastReport = now
                        progress(audioURLs.count)
                    }
                }
            } else if isLrc {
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
            let baseName = url.deletingPathExtension().lastPathComponent
            let baseKey = baseName.trimmingCharacters(in: .whitespaces).lowercased()
            let matchedLrc = lrcByDirAndBase["\(dir)::\(baseKey)"] ?? lrcByBase[baseKey]

            return TrackItem(
                id: rel,
                fileURL: url,
                name: url.lastPathComponent,
                title: baseName,
                folderPath: folderPath,
                ext: url.pathExtension.uppercased(),
                lrcURL: matchedLrc,
                lrcLines: [],
                artist: inferArtistFromFileName(baseName)
            )
        }

        let sorted = items.sorted {
            if $0.folderPath != $1.folderPath {
                return $0.folderPath.localizedStandardCompare($1.folderPath) == .orderedAscending
            }
            return $0.name.localizedStandardCompare($1.name) == .orderedAscending
        }
        return ScanResult(tracks: sorted, skipped: skipped)
    }

    /// 기존 호환용 스캔 함수 (불량 파일은 건너뛴 곡 목록만 반환)
    nonisolated static func scanFolder(
        rootURL: URL,
        audioExts: Set<String>,
        progress: ((Int) -> Void)? = nil
    ) -> [TrackItem]? {
        scanFolderDetailed(rootURL: rootURL, audioExts: audioExts, progress: progress)?.tracks
    }

    nonisolated static func groupTracksByFolder(_ tracks: [TrackItem]) -> [String: [TrackItem]] {
        var dict: [String: [TrackItem]] = [:]
        dict.reserveCapacity(256)
        for track in tracks {
            dict[track.folderPath, default: []].append(track)
        }
        return dict
    }

    nonisolated static func buildFolderTree(tracksByFolder: [String: [TrackItem]]) -> [FolderNode] {
        let builder = FolderTreeBuilder()
        for (folderPath, items) in tracksByFolder {
            // 루트 직속 곡은 별도 섹션에서 보여주므로 합성 폴더 노드는 만들지 않는다.
            if folderPath == ssdRootFolderPath { continue }
            builder.addFolder(path: folderPath, directCount: items.count)
        }
        return builder.build()
    }

    /// 곡 목록에서 가수별 곡 id 목록과 표시 이름을 만든다. (id 는 라이브러리 순서)
    nonisolated static func groupTrackIdsByArtist(
        _ tracks: [TrackItem]
    ) -> (idsByKey: [String: [String]], namesByKey: [String: String]) {
        var idsByKey: [String: [String]] = [:]
        var namesByKey: [String: String] = [:]
        for track in tracks {
            guard let raw = track.artist?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else { continue }
            let key = artistKey(raw)
            if namesByKey[key] == nil { namesByKey[key] = raw }
            idsByKey[key, default: []].append(track.id)
        }
        return (idsByKey, namesByKey)
    }

    /// 라이브러리 인덱스 일괄 준비 (가수 인덱스 포함). 순수 함수라 백그라운드에서 안전하게 호출한다.
    nonisolated static func prepareLibrary(
        tracks: [TrackItem],
        byFolder: [String: [TrackItem]]? = nil,
        tree: [FolderNode]? = nil
    ) -> PreparedLibrary {
        var tracksById: [String: TrackItem] = [:]
        tracksById.reserveCapacity(tracks.count)
        var trackIndexById: [String: Int] = [:]
        trackIndexById.reserveCapacity(tracks.count)
        var tracksByArtistKey: [String: [String]] = [:]
        var artistNameByKey: [String: String] = [:]

        for (i, track) in tracks.enumerated() {
            tracksById[track.id] = track
            trackIndexById[track.id] = i
            if let raw = track.artist?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty {
                let key = artistKey(raw)
                if artistNameByKey[key] == nil { artistNameByKey[key] = raw }
                tracksByArtistKey[key, default: []].append(track.id)
            }
        }

        let folderItems: [String: [TrackItem]]
        if let byFolder {
            folderItems = byFolder
        } else {
            folderItems = groupTracksByFolder(tracks)
        }
        var trackIdsByFolder: [String: [String]] = [:]
        trackIdsByFolder.reserveCapacity(folderItems.count)
        for (folder, items) in folderItems {
            trackIdsByFolder[folder] = items.map { $0.id }
        }
        let folderTree = tree ?? buildFolderTree(tracksByFolder: folderItems)

        return PreparedLibrary(
            tracks: tracks,
            trackIdsByFolder: trackIdsByFolder,
            tracksById: tracksById,
            trackIndexById: trackIndexById,
            folderTree: folderTree,
            tracksByArtistKey: tracksByArtistKey,
            artistNameByKey: artistNameByKey
        )
    }

    // MARK: - Background Artist Tag Indexing
    /// 스캔 직후(또는 캐시 복원 후) artist 가 비어 있는 곡만 백그라운드 저우선순위로
    /// 조금씩(배치 단위) 태그를 읽어 artist 를 채운다. UI/재생을 막지 않는다.
    private func startBackgroundArtistIndexing() {
        tagIndexGeneration += 1
        let generation = tagIndexGeneration
        tagIndexTask?.cancel()
        let snapshot = tracks
        let checked = tagCheckedIds
        guard snapshot.contains(where: { $0.artist == nil && !checked.contains($0.id) }) else { return }

        tagIndexTask = Task.detached(priority: .utility) { [weak self] in
            let batchSize = 16
            let saveInterval = 5_000
            let saveMaxSeconds: TimeInterval = 120
            var batchIds: [String] = []
            var batchArtists: [String?] = []
            var batchFailedIds: [String] = []
            batchIds.reserveCapacity(batchSize)
            batchArtists.reserveCapacity(batchSize)
            var processedSinceSave = 0
            var lastSaveAt = Date()

            for track in snapshot {
                if Task.isCancelled { return }
                if track.artist != nil || checked.contains(track.id) { continue }
                let result = await Self.readArtistTag(from: track.fileURL)
                batchIds.append(track.id)
                batchArtists.append(result.artist)
                if result.failed { batchFailedIds.append(track.id) }
                guard batchIds.count >= batchSize else { continue }

                await self?.applyArtistTagBatch(ids: batchIds, artists: batchArtists, generation: generation)
                if !batchFailedIds.isEmpty {
                    await self?.recordSkippedBatch(paths: batchFailedIds, reason: "메타데이터 손상")
                }
                processedSinceSave += batchIds.count
                batchIds.removeAll(keepingCapacity: true)
                batchArtists.removeAll(keepingCapacity: true)
                batchFailedIds.removeAll(keepingCapacity: true)

                if processedSinceSave >= saveInterval || Date().timeIntervalSince(lastSaveAt) >= saveMaxSeconds {
                    processedSinceSave = 0
                    lastSaveAt = Date()
                    await self?.persistIndexCacheWithArtists(generation: generation)
                }
                try? await Task.sleep(nanoseconds: 15_000_000)
            }
            if !batchIds.isEmpty {
                await self?.applyArtistTagBatch(ids: batchIds, artists: batchArtists, generation: generation)
                if !batchFailedIds.isEmpty {
                    await self?.recordSkippedBatch(paths: batchFailedIds, reason: "메타데이터 손상")
                }
            }
            await self?.persistIndexCacheWithArtists(generation: generation)
        }
    }

    /// 백그라운드 태그 인덱싱 결과 배치를 메인 스레드에 반영한다.
    func applyArtistTagBatch(ids: [String], artists: [String?], generation: Int) {
        guard generation == tagIndexGeneration else { return }
        var updates: [(index: Int, artist: String)] = []
        for (i, id) in ids.enumerated() {
            tagCheckedIds.insert(id)
            guard let raw = artists[i]?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty,
                  let idx = trackIndexById[id], tracks[idx].artist == nil else { continue }
            updates.append((idx, raw))
        }
        guard !updates.isEmpty else { return }

        var newTracks = tracks
        var artistIndexChanged = false
        for update in updates {
            guard update.index >= 0, update.index < newTracks.count else { continue }
            guard newTracks[update.index].artist == nil else { continue }
            newTracks[update.index].artist = update.artist
            let id = newTracks[update.index].id
            if var item = tracksById[id] {
                item.artist = update.artist
                tracksById[id] = item
            }
            let key = Self.artistKey(update.artist)
            if artistNameByKey[key] == nil {
                artistNameByKey[key] = update.artist
                artistIndexChanged = true
            }
            tracksByArtistKey[key, default: []].append(id)
        }
        tracks = newTracks
        if artistIndexChanged { artistSummariesCache = nil }
        if let cur = currentTrack, let updated = tracksById[cur.id] {
            currentTrack = updated
        }
    }

    /// 현재 태그 인덱싱 세대 (테스트에서 applyArtistTagBatch 호출 시 사용)
    var currentTagIndexGeneration: Int { tagIndexGeneration }

    /// 주기적으로 아티스트 정보를 인덱스 캐시에 반영해 저장한다. (저우선순위 백그라운드)
    private func persistIndexCacheWithArtists(generation: Int) {
        guard generation == tagIndexGeneration else { return }
        guard let rootPath = connectedRootPath, let rootURL = connectedRootURL else { return }
        let snapshot = tracks
        let checked = tagCheckedIds
        let skipped = skippedFiles
        let rootName = rootURL.lastPathComponent

        Task.detached(priority: .utility) { [weak self] in
            let cached = snapshot.map { track -> CachedTrack in
                CachedTrack(
                    track: track,
                    rootPath: rootPath,
                    artistChecked: checked.contains(track.id) ? true : nil
                )
            }
            let stillValid = await MainActor.run { [weak self] in
                self?.tagIndexGeneration == generation
            }
            guard stillValid else { return }
            Self.saveIndexCache(cached, rootPath: rootPath, rootName: rootName, skippedFiles: skipped)
        }
    }

    // MARK: - Local Index Cache (Application Support JSON)
    nonisolated static func indexCacheURL() -> URL? {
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

    nonisolated static func loadIndexCache(rootURL: URL) -> LibraryIndexCache? {
        guard let url = indexCacheURL(), let data = try? Data(contentsOf: url) else { return nil }
        guard let cache = try? JSONDecoder().decode(LibraryIndexCache.self, from: data) else { return nil }
        let standardized = rootURL.standardizedFileURL.path
        if cache.rootPath == standardized || cache.rootPath == rootURL.path || cache.rootName == rootURL.lastPathComponent {
            return cache
        }
        return nil
    }

    nonisolated static func saveIndexCache(
        _ tracks: [CachedTrack],
        rootPath: String,
        rootName: String,
        skippedFiles: [SkippedFile] = []
    ) {
        guard let url = indexCacheURL() else { return }
        let payload = LibraryIndexCache(
            rootPath: rootPath,
            rootName: rootName,
            savedAt: Date(),
            tracks: tracks,
            skippedFiles: skippedFiles.isEmpty ? nil : skippedFiles
        )
        guard let data = try? JSONEncoder().encode(payload) else { return }
        try? data.write(to: url, options: [.atomic])
    }

    // MARK: - Bad File Records
    /// 같은 경로가 이미 있으면 사유만 갱신하고, 없으면 목록에 추가한다.
    func recordSkipped(path: String, reason: String) {
        if let idx = skippedFiles.firstIndex(where: { $0.path == path }) {
            if skippedFiles[idx].reason != reason {
                skippedFiles[idx] = SkippedFile(path: path, reason: reason)
            }
        } else {
            skippedFiles.append(SkippedFile(path: path, reason: reason))
        }
    }

    private func recordSkippedBatch(paths: [String], reason: String) {
        for path in paths {
            recordSkipped(path: path, reason: reason)
        }
    }

    func clearSkippedFiles() {
        skippedFiles = []
    }

    // MARK: - Playback
    /// 곡 열기(SSD 절전 해제 · 대용량 FLAC/WAV 헤더 파싱)와 LRC 파싱을 전부 백그라운드에서 수행해
    /// 메인 스레드(UI)가 멈추지 않게 한다. 연속 탭 시에는 `playGeneration` 으로 최신 요청만 재생한다.
    func play(track: TrackItem, customQueue: [TrackItem]? = nil) {
        if let q = customQueue {
            if Self.isSameStorage(q, tracks) {
                queueRef = .library
                customQueueIndex = -1
            } else {
                queueRef = .custom(q)
                customQueueIndex = q.firstIndex(where: { $0.id == track.id }) ?? 0
            }
        }
        playInternal(track: track, isAutoSkip: false)
    }

    private func playInternal(track: TrackItem, isAutoSkip: Bool = false) {
        if !isAutoSkip {
            consecutivePlaybackFailures = 0
        }
        let playable = tracksById[track.id] ?? track

        playGeneration += 1
        let generation = playGeneration

        // 이전 재생은 즉시 멈추고, 새 곡은 백그라운드에서 연다.
        audioPlayer?.stop()
        audioPlayer = nil
        stopTimer()
        isPlaying = false
        isLoadingTrack = true
        currentTrack = playable
        currentTime = 0
        duration = 0
        activeLyricIndex = -1
        statusMessage = "\(playable.title) 불러오는 중..."

        // 다른 곡으로 넘어가면 이전 앨범 커버 추출은 취소·무시한다.
        artworkTask?.cancel()
        currentArtwork = nil
        let artworkURL = playable.fileURL
        artworkTask = Task.detached(priority: .utility) { [weak self] in
            let image = await Self.readArtwork(from: artworkURL)
            if Task.isCancelled { return }
            await MainActor.run { [weak self] in
                guard let self, self.playGeneration == generation else { return }
                self.currentArtwork = image
                self.updateNowPlayingInfo()
            }
        }

        let fileURL = playable.fileURL
        let lrcURL = playable.lrcURL
        let preloadedLyrics = playable.lrcLines

        Task.detached(priority: .userInitiated) { [weak self] in
            var decodedLines = preloadedLyrics
            if decodedLines.isEmpty, let lrcURL {
                decodedLines = LrcParser.parse(url: lrcURL)
            }
            let lines = decodedLines

            let loadedPlayer: AVAudioPlayer?
            let failureMessage: String?
            do {
                let player = try AVAudioPlayer(contentsOf: fileURL)
                player.prepareToPlay()
                loadedPlayer = player
                failureMessage = nil
            } catch {
                loadedPlayer = nil
                failureMessage = error.localizedDescription
            }

            await MainActor.run { [weak self] in
                guard let self else {
                    loadedPlayer?.stop()
                    return
                }
                guard self.playGeneration == generation else {
                    // 더 최신 곡 요청이 있었으면 늦게 끝난 로딩 결과는 버린다.
                    loadedPlayer?.stop()
                    return
                }
                self.isLoadingTrack = false

                guard let player = loadedPlayer else {
                    // 손상된 파일: 경로·사유를 기록하고 다음 곡으로 자동 스킵(연속 실패 상한 있음)
                    self.isPlaying = false
                    self.recordSkipped(path: playable.id, reason: "재생 실패")
                    self.statusMessage = "재생 실패 (\(playable.ext)): \(failureMessage ?? "알 수 없는 오류")"
                    self.handlePlaybackFailure(failedTrack: playable)
                    return
                }

                player.delegate = self
                player.play()
                self.audioPlayer = player
                self.consecutivePlaybackFailures = 0

                var updated = playable
                updated.lrcLines = lines
                self.tracksById[updated.id] = updated
                self.currentTrack = updated
                self.duration = player.duration
                self.currentTime = 0
                self.activeLyricIndex = -1
                self.isPlaying = true
                self.statusMessage = "\(updated.title) 재생 중"
                self.startTimer()
                self.updateNowPlayingInfo()
            }
        }
    }

    /// 재생 실패한 곡을 건너뛰고 다음 곡을 시도한다. 연속 실패가 상한에 이르면 멈춘다.
    private func handlePlaybackFailure(failedTrack: TrackItem) {
        consecutivePlaybackFailures += 1
        let count = queueCount
        if consecutivePlaybackFailures >= Self.maxConsecutivePlaybackFailures || count <= 1 {
            consecutivePlaybackFailures = 0
            isPlaying = false
            statusMessage = "재생 실패 · 불량 파일 \(skippedFiles.count)건"
            return
        }
        let nextIndex: Int
        if shuffle, count > 1 {
            var pick = Int.random(in: 0..<count)
            if let cur = currentQueueIndex(), pick == cur {
                pick = (pick + 1) % count
            }
            nextIndex = pick
        } else if let idx = currentQueueIndex() {
            if idx + 1 < count {
                nextIndex = idx + 1
            } else if repeatMode == .off {
                consecutivePlaybackFailures = 0
                isPlaying = false
                statusMessage = "재생 실패 (\(failedTrack.id)) · 재생할 다음 곡이 없습니다."
                return
            } else {
                nextIndex = 0
            }
        } else {
            consecutivePlaybackFailures = 0
            return
        }
        guard let next = queueTrack(at: nextIndex) else {
            consecutivePlaybackFailures = 0
            return
        }
        customQueueIndex = nextIndex
        playInternal(track: next, isAutoSkip: true)
    }

    func togglePlayPause() {
        if isLoadingTrack { return }
        guard let player = audioPlayer else {
            if let current = currentTrack {
                playInternal(track: current)
            } else if let first = tracks.first {
                queueRef = .library
                customQueueIndex = -1
                playInternal(track: first)
            }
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
        let count = queueCount
        guard count > 0 else { return }
        if shuffle, count > 1 {
            // O(1) 인덱스 접근: 전체 배열을 섞거나 복사하지 않는다.
            var idx = Int.random(in: 0..<count)
            if let cur = currentQueueIndex(), idx == cur {
                idx = (idx + 1) % count
            }
            if let item = queueTrack(at: idx) {
                customQueueIndex = idx
                playInternal(track: item)
                return
            }
        }
        guard let idx = currentQueueIndex() else {
            if let first = queueTrack(at: 0) {
                customQueueIndex = 0
                playInternal(track: first)
            }
            return
        }
        if idx + 1 >= count {
            if autoEnded && repeatMode == .off {
                isPlaying = false
                seek(to: 0)
                return
            }
            if let first = queueTrack(at: 0) {
                customQueueIndex = 0
                playInternal(track: first)
            }
        } else if let next = queueTrack(at: idx + 1) {
            customQueueIndex = idx + 1
            playInternal(track: next)
        }
    }

    func playPrevious() {
        if currentTime > 3 {
            seek(to: 0)
            return
        }
        let count = queueCount
        guard count > 0, let idx = currentQueueIndex() else { return }
        let prevIdx = idx <= 0 ? count - 1 : idx - 1
        if let prev = queueTrack(at: prevIdx) {
            customQueueIndex = prevIdx
            playInternal(track: prev)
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

    func audioPlayerDecodeErrorDidOccur(_ player: AVAudioPlayer, error: Error?) {
        guard let track = currentTrack else { return }
        recordSkipped(path: track.id, reason: "재생 오류")
        handlePlaybackFailure(failedTrack: track)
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
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: track.title,
            MPMediaItemPropertyAlbumTitle: track.folderPath,
            MPMediaItemPropertyPlaybackDuration: duration,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: currentTime,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? 1.0 : 0.0
        ]
        if let artist = track.artist, !artist.isEmpty {
            info[MPMediaItemPropertyArtist] = artist
        }
        if let artwork = currentArtwork {
            info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: artwork.size) { _ in artwork }
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    // MARK: - Favorites & Playlists Persistence
    func toggleFavorite(_ trackId: String) {
        if favorites.contains(trackId) { favorites.remove(trackId) }
        else { favorites.insert(trackId) }
        saveLibrary()
    }

    @discardableResult
    func createPlaylist(name: String) -> Playlist? {
        let trimmed = name.trimmingCharacters(in: .whitespaces)
        guard !trimmed.isEmpty else { return nil }
        let playlist = Playlist(name: trimmed)
        playlists.append(playlist)
        saveLibrary()
        return playlist
    }

    func renamePlaylist(_ id: String, to newName: String) {
        let trimmed = newName.trimmingCharacters(in: .whitespaces)
        guard !trimmed.isEmpty, let idx = playlists.firstIndex(where: { $0.id == id }) else { return }
        playlists[idx].name = trimmed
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

    /// 플레이리스트에서 지정한 순번들의 곡을 삭제한다.
    func removeTrack(atOffsets offsets: IndexSet, inPlaylist playlistId: String) {
        guard let idx = playlists.firstIndex(where: { $0.id == playlistId }) else { return }
        let valid = offsets.filter { $0 >= 0 && $0 < playlists[idx].trackIds.count }.sorted(by: >)
        guard !valid.isEmpty else { return }
        for offset in valid {
            playlists[idx].trackIds.remove(at: offset)
        }
        saveLibrary()
    }

    /// 플레이리스트 안의 곡 순서를 옮긴다. (SwiftUI onMove 의 fromOffsets/toOffset 규약)
    func moveTrack(fromOffsets source: IndexSet, toOffset destination: Int, inPlaylist playlistId: String) {
        guard let idx = playlists.firstIndex(where: { $0.id == playlistId }) else { return }
        var ids = playlists[idx].trackIds
        let sortedSource = source.filter { $0 >= 0 && $0 < ids.count }.sorted()
        guard !sortedSource.isEmpty else { return }

        let moving = sortedSource.map { ids[$0] }
        for offset in sortedSource.reversed() {
            ids.remove(at: offset)
        }
        let removedBeforeDestination = sortedSource.filter { $0 < destination }.count
        let insertIndex = max(0, min(ids.count, destination - removedBeforeDestination))
        ids.insert(contentsOf: moving, at: insertIndex)
        playlists[idx].trackIds = ids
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
