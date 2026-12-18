import Foundation

struct TrackItem: Identifiable, Hashable {
    let id: String              // SSD 루트 기준 상대 경로 (재연결 시 즐겨찾기/플레이리스트 매칭 키)
    let fileURL: URL
    let name: String
    let title: String
    let folderPath: String      // 예: "01_새벽_재즈/Live"
    let ext: String
    var lrcURL: URL?
    var lrcLines: [LrcLine] = []
    var artist: String? = nil   // 파일명(`가수 - 제목`) 추론 또는 백그라운드 태그 인덱싱으로 채운다
}

struct FolderNode: Identifiable {
    let id: String              // folderPath
    let name: String
    let path: String
    var trackCount: Int         // 하위 폴더 포함 총 곡 수
    var directTrackCount: Int = 0   // 이 폴더에 직접 들어 있는 곡 수
    var children: [FolderNode]
}

struct LrcLine: Identifiable, Hashable {
    let id = UUID()
    let time: TimeInterval
    let text: String
}

/// 가수 목록·검색에 쓰는 요약 한 줄 (표시 이름 + 곡 수)
struct ArtistSummary: Identifiable, Hashable {
    var id: String { Self.key(name) }
    let name: String
    let trackCount: Int

    static func key(_ name: String) -> String {
        name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }
}

/// 스캔·태그 인덱싱·재생 중 건너뛴 불량 파일 (상대 경로 + 사유)
struct SkippedFile: Codable, Hashable, Identifiable {
    let path: String
    let reason: String

    var id: String { path + "|" + reason }
}

struct Playlist: Identifiable, Codable, Equatable {
    var id: String
    var name: String
    var trackIds: [String]

    init(id: String = UUID().uuidString, name: String, trackIds: [String] = []) {
        self.id = id
        self.name = name
        self.trackIds = trackIds
    }

    enum CodingKeys: String, CodingKey { case id, name, trackIds }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? UUID().uuidString
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        trackIds = try c.decodeIfPresent([String].self, forKey: .trackIds) ?? []
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(name, forKey: .name)
        try c.encode(trackIds, forKey: .trackIds)
    }
}

struct SavedLibraryData: Codable {
    var favorites: [String] = []
    var playlists: [Playlist] = []
    var lrcOffsets: [String: Double] = [:]
}

/// SSD 루트에 저장하는 공용 보관함 파일 `SSDAudio_library.json` 스키마.
/// Android(kotlinx.serialization `SSDLibraryFile`) 과 키 이름이 100% 동일하다.
/// - version: 파일 포맷 버전 (현재 1)
/// - updatedAt: 마지막 수정 시각 (epoch seconds)
/// - favorites: SSD 루트 기준 상대 경로(track.id) 목록
/// - playlists: id / name / trackIds
struct SSDLibraryFile: Codable, Equatable {
    var version: Int
    var updatedAt: Double
    var favorites: [String]
    var playlists: [Playlist]

    init(
        version: Int = 1,
        updatedAt: Double = 0,
        favorites: [String] = [],
        playlists: [Playlist] = []
    ) {
        self.version = version
        self.updatedAt = updatedAt
        self.favorites = favorites
        self.playlists = playlists
    }

    enum CodingKeys: String, CodingKey { case version, updatedAt, favorites, playlists }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        version = try c.decodeIfPresent(Int.self, forKey: .version) ?? 1
        updatedAt = try c.decodeIfPresent(Double.self, forKey: .updatedAt) ?? 0
        favorites = try c.decodeIfPresent([String].self, forKey: .favorites) ?? []
        playlists = try c.decodeIfPresent([Playlist].self, forKey: .playlists) ?? []
    }
}

// MARK: - 로컬 인덱스 캐시 (Application Support JSON)
// 대용량 라이브러리에서 재실행 시 즉시 목록을 복원하기 위해 가벼운 메타데이터만 저장한다.
// fileURL / lrcURL 은 저장된 루트 URL과 상대 경로(id, lrcRelPath)로 다시 만든다.
// artist / artistChecked / skippedFiles 는 나중에 추가된 선택 필드라
// 기존 캐시 JSON에 키가 없어도 그대로 디코딩된다(nil).

struct CachedTrack: Codable {
    let id: String
    let name: String
    let title: String
    let folderPath: String
    let ext: String
    let lrcRelPath: String?
    let artist: String?
    let artistChecked: Bool?

    /// 증분 재스캔 등에서 메타데이터를 직접 지정해 만들 때 사용
    init(
        id: String,
        name: String,
        title: String,
        folderPath: String,
        ext: String,
        lrcRelPath: String?,
        artist: String?,
        artistChecked: Bool? = nil
    ) {
        self.id = id
        self.name = name
        self.title = title
        self.folderPath = folderPath
        self.ext = ext
        self.lrcRelPath = lrcRelPath
        self.artist = artist
        self.artistChecked = artistChecked
    }

    init(track: TrackItem, rootPath: String, artistChecked: Bool? = nil) {
        self.id = track.id
        self.name = track.name
        self.title = track.title
        self.folderPath = track.folderPath
        self.ext = track.ext
        self.artist = track.artist
        self.artistChecked = artistChecked ?? (track.artist != nil ? true : nil)
        if let lrcURL = track.lrcURL {
            let prefix = rootPath.hasSuffix("/") ? rootPath : rootPath + "/"
            if lrcURL.path.hasPrefix(prefix) {
                self.lrcRelPath = String(lrcURL.path.dropFirst(prefix.count))
            } else {
                self.lrcRelPath = nil
            }
        } else {
            self.lrcRelPath = nil
        }
    }

    func toTrackItem(rootURL: URL) -> TrackItem {
        let rootPath = rootURL.path
        let fileURL = URL(fileURLWithPath: (rootPath as NSString).appendingPathComponent(id))
        let lrcURL: URL? = lrcRelPath.map {
            URL(fileURLWithPath: (rootPath as NSString).appendingPathComponent($0))
        }
        return TrackItem(
            id: id,
            fileURL: fileURL,
            name: name,
            title: title,
            folderPath: folderPath,
            ext: ext,
            lrcURL: lrcURL,
            lrcLines: [],
            artist: artist
        )
    }
}

struct LibraryIndexCache: Codable {
    var version: Int = 1
    var rootPath: String
    var rootName: String
    var savedAt: Date
    var tracks: [CachedTrack]
    var skippedFiles: [SkippedFile]? = nil
    /// 폴더(상대 경로, 루트는 "루트")별 수정 시각(epoch seconds). 증분 재스캔 판단에 쓴다.
    /// 기존 캐시 JSON에는 없을 수 있으므로 선택적(optional)으로 둔다.
    var folderMtimes: [String: Double]? = nil
}
