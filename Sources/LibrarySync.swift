import Foundation

/// SSD 루트의 공용 보관함 파일 `SSDAudio_library.json` 동기화 순수 함수 모음.
/// Android(kotlinx.serialization `LibrarySync`) 와 같은 JSON 파일을 주고받는다.
enum LibrarySync {
    static let fileName = "SSDAudio_library.json"
    static let currentVersion = 1

    /// 현재 보관함 상태를 공통 파일 형식으로 만든다. (즐겨찾기는 정렬해 결정적으로 기록)
    nonisolated static func makeFile(
        favorites: Set<String>,
        playlists: [Playlist],
        updatedAt: Double
    ) -> SSDLibraryFile {
        SSDLibraryFile(
            version: currentVersion,
            updatedAt: updatedAt,
            favorites: favorites.sorted(),
            playlists: playlists
        )
    }

    nonisolated static func encode(_ file: SSDLibraryFile) -> Data? {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        return try? encoder.encode(file)
    }

    nonisolated static func decode(_ data: Data?) -> SSDLibraryFile? {
        guard let data else { return nil }
        return try? JSONDecoder().decode(SSDLibraryFile.self, from: data)
    }

    nonisolated static func decode(_ text: String?) -> SSDLibraryFile? {
        guard let text, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        return decode(Data(text.utf8))
    }

    /// 로컬과 SSD 파일을 합집합 병합한다.
    /// - 즐겨찾기: 로컬 순서 유지 + 원격에만 있는 항목을 뒤에 추가
    /// - 플레이리스트: 같은 id 는 곡 목록을 합집합(로컬 순서 + 원격 신규), 이름은 로컬 우선(비면 원격)
    ///   원격에만 있는 플레이리스트는 뒤에 추가
    /// - updatedAt 은 `now` 로 갱신
    nonisolated static func merge(local: SSDLibraryFile, remote: SSDLibraryFile, now: Double) -> SSDLibraryFile {
        var seenFav = Set<String>()
        var favorites: [String] = []
        favorites.reserveCapacity(local.favorites.count + remote.favorites.count)
        for f in local.favorites where seenFav.insert(f).inserted { favorites.append(f) }
        for f in remote.favorites where seenFav.insert(f).inserted { favorites.append(f) }

        var merged: [Playlist] = []
        merged.reserveCapacity(local.playlists.count + remote.playlists.count)
        var indexById: [String: Int] = [:]
        for p in local.playlists {
            indexById[p.id] = merged.count
            merged.append(Playlist(id: p.id, name: p.name, trackIds: distinct(p.trackIds)))
        }
        for rp in remote.playlists {
            if let idx = indexById[rp.id] {
                let current = merged[idx]
                var seen = Set(current.trackIds)
                var ids = current.trackIds
                for id in rp.trackIds where seen.insert(id).inserted { ids.append(id) }
                let trimmed = current.name.trimmingCharacters(in: .whitespacesAndNewlines)
                let name = trimmed.isEmpty ? rp.name : current.name
                merged[idx] = Playlist(id: current.id, name: name, trackIds: ids)
            } else {
                indexById[rp.id] = merged.count
                merged.append(Playlist(id: rp.id, name: rp.name, trackIds: distinct(rp.trackIds)))
            }
        }

        return SSDLibraryFile(
            version: currentVersion,
            updatedAt: now,
            favorites: favorites,
            playlists: merged
        )
    }

    nonisolated private static func distinct(_ ids: [String]) -> [String] {
        if ids.count <= 1 { return ids }
        var seen = Set<String>()
        var out: [String] = []
        out.reserveCapacity(ids.count)
        for id in ids where seen.insert(id).inserted { out.append(id) }
        return out
    }

    /// SSD 파일을 자동으로 불러와 병합해야 하는지 판단한다.
    /// - SSD 파일이 로컬보다 최신이거나(`remote.updatedAt > local.updatedAt`)
    /// - 로컬 보관함이 비어 있으면(첫 설치·새 기기) 불러온다.
    nonisolated static func shouldLoadRemote(
        local: SSDLibraryFile,
        remote: SSDLibraryFile,
        localIsEmpty: Bool
    ) -> Bool {
        if localIsEmpty { return true }
        return remote.updatedAt > local.updatedAt
    }

    nonisolated static func isEmpty(_ file: SSDLibraryFile) -> Bool {
        file.favorites.isEmpty && file.playlists.isEmpty
    }

    nonisolated static func read(from rootURL: URL) -> SSDLibraryFile? {
        let url = rootURL.appendingPathComponent(fileName)
        guard let data = try? Data(contentsOf: url) else { return nil }
        return decode(data)
    }

    /// SSD 루트에 파일을 쓴다. 읽기 전용 SSD 등으로 쓸 수 없으면 예외 없이 false.
    nonisolated static func write(_ file: SSDLibraryFile, to rootURL: URL) -> Bool {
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
}
