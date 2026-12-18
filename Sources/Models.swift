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
}

struct FolderNode: Identifiable {
    let id: String              // folderPath
    let name: String
    let path: String
    var trackCount: Int
    var children: [FolderNode]
}

struct LrcLine: Identifiable, Hashable {
    let id = UUID()
    let time: TimeInterval
    let text: String
}

struct Playlist: Identifiable, Codable, Equatable {
    var id: String = UUID().uuidString
    var name: String
    var trackIds: [String] = []
}

struct SavedLibraryData: Codable {
    var favorites: [String] = []
    var playlists: [Playlist] = []
    var lrcOffsets: [String: Double] = [:]
}
