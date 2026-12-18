import Foundation

/// SSD 루트에 저장하는 공용 라이브러리 인덱스 `SSDAudio_index.json` 스키마.
/// Android(kotlinx.serialization `SsdIndexFile`) 와 키 이름·타입이 100% 동일하다.
///
/// ```json
/// {
///   "version": 1,
///   "updatedAt": 1790000000.0,
///   "tracks": [
///     {"id": "가요/ㄱ/김광석/서른즈음에.mp3", "name": "서른즈음에.mp3", "title": "서른즈음에",
///      "artist": "김광석", "ext": "MP3", "folderPath": "가요/ㄱ/김광석",
///      "hasLrc": true, "lrcPath": "가요/ㄱ/김광석/서른즈음에.lrc"}
///   ],
///   "skippedFiles": ["가요/손상된 파일.mp3"],
///   "folderMtimes": {"루트": 1790000000.0, "가요": 1789999000.0}
/// }
/// ```
/// - 모든 경로(`id`, `lrcPath`)는 SSD 루트 기준 상대 경로다. iOS 는 `rootURL.appendingPathComponent(id)` 로
///   실제 파일 URL 을 바로 만들 수 있어 폴더 전체를 열지 않고도 해당 곡만 재생·가사 로드·앨범커버 읽기가 된다.
/// - `artist` / `lrcPath` 는 값이 없으면 JSON 에서 생략된다.
/// - `skippedFiles` 는 건너뛴 불량 파일의 상대 경로 목록, `folderMtimes` 는 폴더별 수정 시각(epoch seconds).
struct SSDIndexTrack: Codable, Equatable {
    var id: String
    var name: String
    var title: String
    var artist: String?
    var ext: String
    var folderPath: String
    var hasLrc: Bool
    var lrcPath: String?

    init(
        id: String,
        name: String,
        title: String,
        artist: String? = nil,
        ext: String,
        folderPath: String,
        hasLrc: Bool = false,
        lrcPath: String? = nil
    ) {
        self.id = id
        self.name = name
        self.title = title
        self.artist = artist
        self.ext = ext
        self.folderPath = folderPath
        self.hasLrc = hasLrc
        self.lrcPath = lrcPath
    }

    enum CodingKeys: String, CodingKey {
        case id, name, title, artist, ext, folderPath, hasLrc, lrcPath
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? ""
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        artist = try c.decodeIfPresent(String.self, forKey: .artist)
        ext = try c.decodeIfPresent(String.self, forKey: .ext) ?? ""
        folderPath = try c.decodeIfPresent(String.self, forKey: .folderPath) ?? ssdRootFolderPath
        lrcPath = try c.decodeIfPresent(String.self, forKey: .lrcPath)
        hasLrc = try c.decodeIfPresent(Bool.self, forKey: .hasLrc) ?? (lrcPath != nil)
    }
}

struct SSDIndexFile: Codable, Equatable {
    var version: Int
    var updatedAt: Double
    var tracks: [SSDIndexTrack]
    var skippedFiles: [String]
    var folderMtimes: [String: Double]

    init(
        version: Int = 1,
        updatedAt: Double = 0,
        tracks: [SSDIndexTrack] = [],
        skippedFiles: [String] = [],
        folderMtimes: [String: Double] = [:]
    ) {
        self.version = version
        self.updatedAt = updatedAt
        self.tracks = tracks
        self.skippedFiles = skippedFiles
        self.folderMtimes = folderMtimes
    }

    enum CodingKeys: String, CodingKey {
        case version, updatedAt, tracks, skippedFiles, folderMtimes
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        version = try c.decodeIfPresent(Int.self, forKey: .version) ?? 1
        updatedAt = try c.decodeIfPresent(Double.self, forKey: .updatedAt) ?? 0
        tracks = try c.decodeIfPresent([SSDIndexTrack].self, forKey: .tracks) ?? []
        skippedFiles = try c.decodeIfPresent([String].self, forKey: .skippedFiles) ?? []
        folderMtimes = try c.decodeIfPresent([String: Double].self, forKey: .folderMtimes) ?? [:]
    }
}

/// SSD 공용 인덱스 `SSDAudio_index.json` 직렬화/역직렬화 및 상대 경로 기반 복원 순수 함수 모음.
/// Android(kotlinx.serialization `SsdIndexSync`) 와 같은 JSON 파일을 주고받는다.
enum SSDIndexSync {
    static let fileName = "SSDAudio_index.json"
    static let currentVersion = 1
    /// 공용 인덱스의 `skippedFiles`(경로 문자열 목록)를 복원할 때 붙이는 기본 사유
    static let skippedReasonFromIndex = "스캔 시 건너뜀"

    /// 현재 라이브러리에서 공통 인덱스 파일을 만든다.
    /// `lrcURL` 이 SSD 루트 밖이면 상대 경로를 만들 수 없으므로 `hasLrc = false` 로 기록한다.
    nonisolated static func makeFile(
        tracks: [TrackItem],
        skipped: [SkippedFile],
        folderMtimes: [String: Double],
        rootPath: String,
        updatedAt: Double
    ) -> SSDIndexFile {
        let prefix = rootPath.hasSuffix("/") ? rootPath : rootPath + "/"
        var items: [SSDIndexTrack] = []
        items.reserveCapacity(tracks.count)
        for track in tracks {
            var lrcPath: String? = nil
            if let lrcURL = track.lrcURL {
                let path = lrcURL.path
                if path.hasPrefix(prefix) {
                    let rel = String(path.dropFirst(prefix.count))
                    if !rel.isEmpty { lrcPath = rel }
                }
            }
            items.append(
                SSDIndexTrack(
                    id: track.id,
                    name: track.name,
                    title: track.title,
                    artist: track.artist,
                    ext: track.ext,
                    folderPath: track.folderPath,
                    hasLrc: lrcPath != nil,
                    lrcPath: lrcPath
                )
            )
        }
        return SSDIndexFile(
            version: currentVersion,
            updatedAt: updatedAt,
            tracks: items,
            skippedFiles: skipped.map { $0.path },
            folderMtimes: folderMtimes
        )
    }

    nonisolated static func encode(_ file: SSDIndexFile) -> Data? {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        return try? encoder.encode(file)
    }

    nonisolated static func decode(_ data: Data?) -> SSDIndexFile? {
        guard let data else { return nil }
        return try? JSONDecoder().decode(SSDIndexFile.self, from: data)
    }

    nonisolated static func decode(_ text: String?) -> SSDIndexFile? {
        guard let text, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        return decode(Data(text.utf8))
    }

    nonisolated static func read(from rootURL: URL) -> SSDIndexFile? {
        let url = rootURL.appendingPathComponent(fileName)
        guard let data = try? Data(contentsOf: url) else { return nil }
        return decode(data)
    }

    /// SSD 루트에 `SSDAudio_index.json` 을 쓴다. 읽기 전용 SSD 등으로 쓸 수 없으면 예외 없이 false.
    nonisolated static func write(_ file: SSDIndexFile, to rootURL: URL) -> Bool {
        let url = rootURL.appendingPathComponent(fileName)
        guard let data = encode(file) else { return false }
        do {
            try data.write(to: url, options: [.atomic])
            return true
        } catch {
            // atomic 쓰기(임시 파일 생성)가 거부되는 매체는 일반 쓰기로 한 번 더 시도한다.
            do {
                try data.write(to: url, options: [])
                return true
            } catch {
                return false
            }
        }
    }

    /// 상대 경로(`id`, `lrcPath`)를 SSD 루트 URL 과 합쳐 실제 파일 URL 을 가진 `TrackItem` 목록으로 복원한다.
    nonisolated static func restoreTracks(_ file: SSDIndexFile, rootURL: URL) -> [TrackItem] {
        let rootPath = rootURL.path
        return file.tracks.map { item in
            let fileURL = URL(fileURLWithPath: (rootPath as NSString).appendingPathComponent(item.id))
            var lrcURL: URL? = nil
            if item.hasLrc, let lrcPath = item.lrcPath, !lrcPath.isEmpty {
                lrcURL = URL(fileURLWithPath: (rootPath as NSString).appendingPathComponent(lrcPath))
            }
            return TrackItem(
                id: item.id,
                fileURL: fileURL,
                name: item.name,
                title: item.title,
                folderPath: item.folderPath,
                ext: item.ext,
                lrcURL: lrcURL,
                lrcLines: [],
                artist: item.artist
            )
        }
    }

    /// 공용 인덱스의 곡 목록을 로컬 인덱스 캐시(`library_index_v1.json`)용 메타데이터로 바꾼다.
    /// 가수 정보가 있는 곡은 태그 인덱싱을 이미 마친 것으로 표시한다.
    nonisolated static func cachedTracks(from file: SSDIndexFile) -> [CachedTrack] {
        file.tracks.map { item in
            CachedTrack(
                id: item.id,
                name: item.name,
                title: item.title,
                folderPath: item.folderPath,
                ext: item.ext,
                lrcRelPath: item.hasLrc ? item.lrcPath : nil,
                artist: item.artist,
                artistChecked: item.artist != nil ? true : nil
            )
        }
    }

    nonisolated static func skippedFiles(from file: SSDIndexFile) -> [SkippedFile] {
        file.skippedFiles.map { SkippedFile(path: $0, reason: skippedReasonFromIndex) }
    }
}
