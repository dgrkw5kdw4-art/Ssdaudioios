import Foundation
import XCTest
@testable import SSDAudioiOS

final class SSDAudioiOSTests: XCTestCase {

    private let supportedAudioExts: Set<String> = ["mp3", "m4a", "wav", "flac", "alac", "aac", "aiff", "caf"]

    // MARK: - Helpers

    private func makeTempDirectory(prefix: String) throws -> URL {
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("\(prefix)-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    @discardableResult
    private func writeDummyFile(_ relativePath: String, in root: URL) throws -> URL {
        let url = root.appendingPathComponent(relativePath)
        let dir = url.deletingLastPathComponent()
        if !FileManager.default.fileExists(atPath: dir.path) {
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        }
        try Data([0x00, 0x01, 0x02, 0x03]).write(to: url)
        return url
    }

    @discardableResult
    private func writeTextFile(_ text: String, _ relativePath: String, in root: URL) throws -> URL {
        let url = root.appendingPathComponent(relativePath)
        let dir = url.deletingLastPathComponent()
        if !FileManager.default.fileExists(atPath: dir.path) {
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        }
        try text.write(to: url, atomically: true, encoding: .utf8)
        return url
    }

    private func totalNodeCount(_ nodes: [FolderNode]) -> Int {
        nodes.reduce(0) { $0 + 1 + totalNodeCount($1.children) }
    }

    private func makeTrack(relativePath: String, folderPath: String, rootPath: String) -> TrackItem {
        let fileName = (relativePath as NSString).lastPathComponent
        let title = (fileName as NSString).deletingPathExtension
        let ext = (fileName as NSString).pathExtension.uppercased()
        return TrackItem(
            id: relativePath,
            fileURL: URL(fileURLWithPath: rootPath + "/" + relativePath),
            name: fileName,
            title: title,
            folderPath: folderPath,
            ext: ext,
            lrcURL: nil,
            lrcLines: []
        )
    }

    // MARK: - LRC Parser

    func testLrcParserUTF8AndMultiTimestampAndOffset() throws {
        let root = try makeTempDirectory(prefix: "LrcParser")
        defer { try? FileManager.default.removeItem(at: root) }

        let lrc = """
        [ar:테스트 아티스트]
        [ti:봄날]
        [offset:500]
        [00:01.00][00:05.50]첫 번째 가사
        [00:02.25]Second line
        [00:03.123]세 번째 줄
        [00:04.00]
        """
        let lrcURL = root.appendingPathComponent("utf8.lrc")
        try lrc.write(to: lrcURL, atomically: true, encoding: .utf8)

        let lines = LrcParser.parse(url: lrcURL)

        // 다중 타임스탬프는 각각 별도 라인으로 분리되고, [offset:500] 은 모든 라인에 +0.5초 적용된다.
        XCTAssertEqual(lines.count, 5)
        XCTAssertEqual(lines[0].time, 1.5, accuracy: 0.0001)
        XCTAssertEqual(lines[0].text, "첫 번째 가사")
        XCTAssertEqual(lines[1].time, 2.75, accuracy: 0.0001)
        XCTAssertEqual(lines[1].text, "Second line")
        XCTAssertEqual(lines[2].time, 3.623, accuracy: 0.0001)
        XCTAssertEqual(lines[2].text, "세 번째 줄")
        XCTAssertEqual(lines[3].time, 4.5, accuracy: 0.0001)
        XCTAssertEqual(lines[3].text, "⋯")
        XCTAssertEqual(lines[4].time, 6.0, accuracy: 0.0001)
        XCTAssertEqual(lines[4].text, "첫 번째 가사")

        // 음수 offset 으로 0 이하가 되는 시간은 0 으로 보정되고, 한 자리 소수(0.5초)도 처리된다.
        let negativeOffsetLRC = """
        [offset:-500]
        [00:00.20]잘린 시간
        [00:01.00]정상 시간
        [00:02.5]한 자리 소수
        """
        let clamped = LrcParser.parse(raw: negativeOffsetLRC)
        XCTAssertEqual(clamped.count, 3)
        XCTAssertEqual(clamped[0].time, 0, accuracy: 0.0001)
        XCTAssertEqual(clamped[0].text, "잘린 시간")
        XCTAssertEqual(clamped[1].time, 0.5, accuracy: 0.0001)
        XCTAssertEqual(clamped[1].text, "정상 시간")
        XCTAssertEqual(clamped[2].time, 2.0, accuracy: 0.0001)
        XCTAssertEqual(clamped[2].text, "한 자리 소수")
    }

    // MARK: - Folder Scan & LRC Matching

    func testScanFolderAndLrcMatching() throws {
        let root = try makeTempDirectory(prefix: "ScanFolder")
        defer { try? FileManager.default.removeItem(at: root) }

        // 오디오 더미 파일 (scanFolder 는 파일 내용을 읽지 않는다)
        try writeDummyFile("RootSong.m4a", in: root)
        try writeDummyFile("AlbumA/First Track.mp3", in: root)
        try writeDummyFile("AlbumA/MixedCase.MP3", in: root)
        try writeDummyFile("AlbumA/NoLrc.wav", in: root)
        try writeDummyFile("AlbumA/Disc1/Fallback.flac", in: root)
        try writeDummyFile("AlbumB/Shared.mp3", in: root)
        try writeDummyFile("AlbumB/notes.txt", in: root)
        try writeDummyFile("AlbumA/.hidden.mp3", in: root)

        // 같은 폴더의 LRC (파일명 대소문자·확장자 대소문자 무시)
        try writeTextFile("[00:01.00]First\n", "AlbumA/First Track.lrc", in: root)
        try writeTextFile("[00:02.00]Mixed\n", "AlbumA/mixedcase.LRC", in: root)
        // 같은 base 이름이 여러 폴더에 있을 때는 같은 폴더의 LRC 가 우선한다.
        try writeTextFile("[00:03.00]AlbumA Shared\n", "AlbumA/Shared.lrc", in: root)
        try writeTextFile("[00:04.00]AlbumB Shared\n", "AlbumB/Shared.lrc", in: root)
        // 같은 폴더에 LRC 가 없으면 다른 폴더의 동일 base 이름 LRC 로 폴백한다.
        try writeTextFile("[00:05.00]Fallback\n", "AlbumB/Fallback.lrc", in: root)

        var progressCounts: [Int] = []
        let scanned = AudioPlayerStore.scanFolder(rootURL: root, audioExts: supportedAudioExts, progress: {
            progressCounts.append($0)
        })

        guard let tracks = scanned else {
            XCTFail("scanFolder returned nil")
            return
        }

        // 오디오가 아닌 파일(notes.txt), 숨김 파일(.hidden.mp3)은 제외된다.
        XCTAssertEqual(tracks.count, 6)
        XCTAssertEqual(progressCounts.last, 6)

        let byId = Dictionary(uniqueKeysWithValues: tracks.map { ($0.id, $0) })

        let rootSong = byId["RootSong.m4a"]
        XCTAssertNotNil(rootSong)
        XCTAssertEqual(rootSong?.folderPath, ssdRootFolderPath)
        XCTAssertEqual(rootSong?.title, "RootSong")
        XCTAssertEqual(rootSong?.ext, "M4A")
        XCTAssertNil(rootSong?.lrcURL)

        let firstTrack = byId["AlbumA/First Track.mp3"]
        XCTAssertEqual(firstTrack?.folderPath, "AlbumA")
        XCTAssertEqual(firstTrack?.title, "First Track")
        XCTAssertEqual(firstTrack?.ext, "MP3")
        XCTAssertEqual(firstTrack?.lrcURL?.lastPathComponent, "First Track.lrc")

        let mixedCase = byId["AlbumA/MixedCase.MP3"]
        XCTAssertEqual(mixedCase?.title, "MixedCase")
        XCTAssertEqual(mixedCase?.ext, "MP3")
        XCTAssertEqual(mixedCase?.lrcURL?.lastPathComponent.lowercased(), "mixedcase.lrc")

        let noLrc = byId["AlbumA/NoLrc.wav"]
        XCTAssertEqual(noLrc?.folderPath, "AlbumA")
        XCTAssertNil(noLrc?.lrcURL)

        let fallback = byId["AlbumA/Disc1/Fallback.flac"]
        XCTAssertEqual(fallback?.folderPath, "AlbumA/Disc1")
        XCTAssertEqual(fallback?.title, "Fallback")
        XCTAssertEqual(fallback?.ext, "FLAC")
        XCTAssertEqual(fallback?.lrcURL?.lastPathComponent, "Fallback.lrc")
        XCTAssertEqual(fallback?.lrcURL?.deletingLastPathComponent().lastPathComponent, "AlbumB")

        let sharedInB = byId["AlbumB/Shared.mp3"]
        XCTAssertEqual(sharedInB?.folderPath, "AlbumB")
        XCTAssertEqual(sharedInB?.lrcURL?.lastPathComponent, "Shared.lrc")
        XCTAssertEqual(sharedInB?.lrcURL?.deletingLastPathComponent().lastPathComponent, "AlbumB")

        // 같은 폴더 LRC 우선 규칙: AlbumA/Shared.lrc 는 AlbumB/Shared.mp3 에 매칭되면 안 된다.
        XCTAssertNotEqual(sharedInB?.lrcURL?.deletingLastPathComponent().lastPathComponent, "AlbumA")

        // 정렬: folderPath → name 순으로 localizedStandardCompare 오름차순
        for idx in 1..<tracks.count {
            let prev = tracks[idx - 1]
            let cur = tracks[idx]
            if prev.folderPath == cur.folderPath {
                XCTAssertNotEqual(prev.name.localizedStandardCompare(cur.name), .orderedDescending)
            } else {
                XCTAssertNotEqual(prev.folderPath.localizedStandardCompare(cur.folderPath), .orderedDescending)
            }
        }

        // 스캔 결과로 폴더 트리 구성: "루트" 는 별도 합성 노드를 만들지 않는다.
        let byFolder = AudioPlayerStore.groupTracksByFolder(tracks)
        let tree = AudioPlayerStore.buildFolderTree(tracksByFolder: byFolder)
        XCTAssertEqual(tree.map { $0.name }, ["AlbumA", "AlbumB"])
        XCTAssertEqual(tree.first { $0.name == "AlbumA" }?.trackCount, 4)
        XCTAssertEqual(tree.first { $0.name == "AlbumA" }?.directTrackCount, 3)
        XCTAssertEqual(tree.first { $0.name == "AlbumA" }?.children.map { $0.name }, ["Disc1"])
        XCTAssertEqual(tree.first { $0.name == "AlbumA" }?.children.first?.trackCount, 1)
        XCTAssertEqual(tree.first { $0.name == "AlbumB" }?.trackCount, 1)
    }

    // MARK: - 100k Tracks Performance & Index Cache

    func test100kTracksFolderTreeAndCachePerformance() throws {
        let fm = FileManager.default
        let virtualRoot = fm.temporaryDirectory
            .appendingPathComponent("SSDAudio100kVirtualSSD", isDirectory: true)
        let rootPath = virtualRoot.path

        // 10개 대분류 × 10개 아티스트 × 20개 앨범 = 2,000개 폴더, 폴더당 50곡 = 100,000곡
        let genreCount = 10
        let artistCount = 10
        let albumCount = 20
        let tracksPerFolder = 50
        let totalFolderCount = genreCount * artistCount * albumCount
        let totalTrackCount = totalFolderCount * tracksPerFolder
        XCTAssertEqual(totalFolderCount, 2_000)
        XCTAssertEqual(totalTrackCount, 100_000)

        var folderPaths: [String] = []
        folderPaths.reserveCapacity(totalFolderCount)
        for g in 0..<genreCount {
            for a in 0..<artistCount {
                for b in 0..<albumCount {
                    folderPaths.append("장르\(g)/아티스트\(a)/앨범\(b)")
                }
            }
        }

        var tracks: [TrackItem] = []
        tracks.reserveCapacity(totalTrackCount)
        for folderPath in folderPaths {
            for t in 0..<tracksPerFolder {
                let fileName = "Track\(t).flac"
                let id = folderPath + "/" + fileName
                let lrcURL: URL? = (t % 10 == 0)
                    ? URL(fileURLWithPath: rootPath + "/" + folderPath + "/Track\(t).lrc")
                    : nil
                tracks.append(TrackItem(
                    id: id,
                    fileURL: URL(fileURLWithPath: rootPath + "/" + id),
                    name: fileName,
                    title: "Track\(t)",
                    folderPath: folderPath,
                    ext: "FLAC",
                    lrcURL: lrcURL,
                    lrcLines: []
                ))
            }
        }
        XCTAssertEqual(tracks.count, totalTrackCount)

        // 1) 폴더별 그룹화 + 폴더 트리 생성
        let groupStart = CFAbsoluteTimeGetCurrent()
        let byFolder = AudioPlayerStore.groupTracksByFolder(tracks)
        let groupElapsed = CFAbsoluteTimeGetCurrent() - groupStart
        XCTAssertEqual(byFolder.count, totalFolderCount)

        let treeStart = CFAbsoluteTimeGetCurrent()
        let tree = AudioPlayerStore.buildFolderTree(tracksByFolder: byFolder)
        let treeElapsed = CFAbsoluteTimeGetCurrent() - treeStart

        XCTAssertEqual(tree.count, genreCount)
        XCTAssertEqual(tree.reduce(0) { $0 + $1.trackCount }, totalTrackCount)
        XCTAssertEqual(tree[0].name, "장르0")
        XCTAssertEqual(tree[0].trackCount, artistCount * albumCount * tracksPerFolder)
        XCTAssertEqual(tree[0].directTrackCount, 0)
        XCTAssertEqual(tree[0].children.count, artistCount)
        XCTAssertEqual(tree[0].children[0].name, "아티스트0")
        XCTAssertEqual(tree[0].children[0].trackCount, albumCount * tracksPerFolder)
        XCTAssertEqual(tree[0].children[0].children.count, albumCount)
        let leaf = tree[0].children[0].children[0]
        XCTAssertEqual(leaf.name, "앨범0")
        XCTAssertEqual(leaf.path, "장르0/아티스트0/앨범0")
        XCTAssertEqual(leaf.directTrackCount, tracksPerFolder)
        XCTAssertEqual(leaf.trackCount, tracksPerFolder)
        XCTAssertTrue(leaf.children.isEmpty)
        XCTAssertEqual(totalNodeCount(tree), genreCount + genreCount * artistCount + totalFolderCount)

        // 2) LibraryIndexCache JSON 인코딩/디코딩
        let cachedStart = CFAbsoluteTimeGetCurrent()
        let cachedTracks = tracks.map { CachedTrack(track: $0, rootPath: rootPath) }
        let cachedElapsed = CFAbsoluteTimeGetCurrent() - cachedStart

        let savedAt = Date(timeIntervalSince1970: 1_800_000_000)
        let cache = LibraryIndexCache(
            rootPath: rootPath,
            rootName: virtualRoot.lastPathComponent,
            savedAt: savedAt,
            tracks: cachedTracks
        )

        let encoder = JSONEncoder()
        let encodeStart = CFAbsoluteTimeGetCurrent()
        let data = try encoder.encode(cache)
        let encodeElapsed = CFAbsoluteTimeGetCurrent() - encodeStart
        XCTAssertGreaterThan(data.count, 0)

        let decoder = JSONDecoder()
        let decodeStart = CFAbsoluteTimeGetCurrent()
        let decoded = try decoder.decode(LibraryIndexCache.self, from: data)
        let decodeElapsed = CFAbsoluteTimeGetCurrent() - decodeStart

        XCTAssertEqual(decoded.version, 1)
        XCTAssertEqual(decoded.rootPath, rootPath)
        XCTAssertEqual(decoded.rootName, virtualRoot.lastPathComponent)
        XCTAssertEqual(decoded.savedAt.timeIntervalSince1970, savedAt.timeIntervalSince1970, accuracy: 0.001)
        XCTAssertEqual(decoded.tracks.count, totalTrackCount)
        XCTAssertEqual(
            decoded.tracks.reduce(0) { $0 + ($1.lrcRelPath != nil ? 1 : 0) },
            totalTrackCount / 10
        )

        // 100,000곡 전체가 같은 순서·내용으로 왕복되는지 샘플과 경계를 확인한다.
        let sampleIndices = [0, 1, 9, 10, 49, 50, 12_345, totalTrackCount - 1]
        for i in sampleIndices {
            let original = cachedTracks[i]
            let restored = decoded.tracks[i]
            XCTAssertEqual(restored.id, original.id, "index \(i)")
            XCTAssertEqual(restored.name, original.name, "index \(i)")
            XCTAssertEqual(restored.title, original.title, "index \(i)")
            XCTAssertEqual(restored.folderPath, original.folderPath, "index \(i)")
            XCTAssertEqual(restored.ext, original.ext, "index \(i)")
            XCTAssertEqual(restored.lrcRelPath, original.lrcRelPath, "index \(i)")
        }
        XCTAssertEqual(decoded.tracks[0].lrcRelPath, "장르0/아티스트0/앨범0/Track0.lrc")
        XCTAssertNil(decoded.tracks[1].lrcRelPath)
        XCTAssertEqual(decoded.tracks[10].lrcRelPath, "장르0/아티스트0/앨범0/Track10.lrc")
        XCTAssertNil(decoded.tracks[9].lrcRelPath)

        // 상대 경로 메타데이터로 fileURL/lrcURL 을 다시 만든다.
        let restoredRootURL = URL(fileURLWithPath: "/Volumes/RestoredSSD", isDirectory: true)
        let restoredTrack = decoded.tracks[10].toTrackItem(rootURL: restoredRootURL)
        XCTAssertEqual(restoredTrack.id, "장르0/아티스트0/앨범0/Track10.flac")
        XCTAssertEqual(restoredTrack.fileURL.path, "/Volumes/RestoredSSD/장르0/아티스트0/앨범0/Track10.flac")
        XCTAssertEqual(restoredTrack.name, "Track10.flac")
        XCTAssertEqual(restoredTrack.title, "Track10")
        XCTAssertEqual(restoredTrack.folderPath, "장르0/아티스트0/앨범0")
        XCTAssertEqual(restoredTrack.ext, "FLAC")
        XCTAssertEqual(restoredTrack.lrcURL?.path, "/Volumes/RestoredSSD/장르0/아티스트0/앨범0/Track10.lrc")
        XCTAssertTrue(restoredTrack.lrcLines.isEmpty)
        XCTAssertNil(decoded.tracks[1].toTrackItem(rootURL: restoredRootURL).lrcURL)

        // 3) 실제 파일 저장/복원 정합성
        let cacheDir = try makeTempDirectory(prefix: "IndexCache100k")
        defer { try? fm.removeItem(at: cacheDir) }
        let tempCacheFile = cacheDir.appendingPathComponent("library_index_v1.json")

        let fileRoundTripStart = CFAbsoluteTimeGetCurrent()
        try data.write(to: tempCacheFile, options: [.atomic])
        let fileData = try Data(contentsOf: tempCacheFile)
        let decodedFromFile = try decoder.decode(LibraryIndexCache.self, from: fileData)
        let fileRoundTripElapsed = CFAbsoluteTimeGetCurrent() - fileRoundTripStart

        XCTAssertEqual(fileData.count, data.count)
        XCTAssertEqual(decodedFromFile.tracks.count, totalTrackCount)
        XCTAssertEqual(decodedFromFile.tracks.first?.id, cachedTracks.first?.id)
        XCTAssertEqual(decodedFromFile.tracks.last?.id, cachedTracks.last?.id)
        XCTAssertEqual(decodedFromFile.rootPath, rootPath)

        // 4) AudioPlayerStore 의 실제 인덱스 캐시 저장/복원 함수 확인
        //    (시뮬레이터 앱 컨테이너의 기존 캐시 파일은 백업 후 되돌린다.)
        let realCacheURL = AudioPlayerStore.indexCacheURL()
        let originalCacheData = realCacheURL.flatMap { try? Data(contentsOf: $0) }
        defer {
            if let realCacheURL {
                if let originalCacheData {
                    try? originalCacheData.write(to: realCacheURL, options: [.atomic])
                } else {
                    try? fm.removeItem(at: realCacheURL)
                }
            }
        }

        let saveStart = CFAbsoluteTimeGetCurrent()
        AudioPlayerStore.saveIndexCache(cachedTracks, rootPath: rootPath, rootName: virtualRoot.lastPathComponent)
        let saveElapsed = CFAbsoluteTimeGetCurrent() - saveStart

        let loadStart = CFAbsoluteTimeGetCurrent()
        let loaded = AudioPlayerStore.loadIndexCache(rootURL: virtualRoot)
        let loadElapsed = CFAbsoluteTimeGetCurrent() - loadStart

        XCTAssertNotNil(loaded)
        XCTAssertEqual(loaded?.tracks.count, totalTrackCount)
        XCTAssertEqual(loaded?.tracks[10].id, decoded.tracks[10].id)
        XCTAssertEqual(loaded?.tracks[10].lrcRelPath, decoded.tracks[10].lrcRelPath)
        XCTAssertEqual(loaded?.rootPath, rootPath)
        XCTAssertEqual(loaded?.rootName, virtualRoot.lastPathComponent)
        XCTAssertNil(AudioPlayerStore.loadIndexCache(rootURL: URL(fileURLWithPath: "/tmp/OtherSSD", isDirectory: true)))

        print("[100k] group=\(groupElapsed)s tree=\(treeElapsed)s cached=\(cachedElapsed)s encode=\(encodeElapsed)s decode=\(decodeElapsed)s fileRoundTrip=\(fileRoundTripElapsed)s save=\(saveElapsed)s load=\(loadElapsed)s bytes=\(data.count)")

        // 대용량에서도 선형 시간으로 유지되는지 확인할 여유 있는 상한
        XCTAssertLessThan(groupElapsed, 5.0, "groupTracksByFolder too slow: \(groupElapsed)s")
        XCTAssertLessThan(treeElapsed, 5.0, "buildFolderTree too slow: \(treeElapsed)s")
        XCTAssertLessThan(encodeElapsed, 15.0, "JSON encode too slow: \(encodeElapsed)s")
        XCTAssertLessThan(decodeElapsed, 15.0, "JSON decode too slow: \(decodeElapsed)s")
        XCTAssertLessThan(fileRoundTripElapsed, 20.0, "file round trip too slow: \(fileRoundTripElapsed)s")
        XCTAssertLessThan(saveElapsed, 20.0, "saveIndexCache too slow: \(saveElapsed)s")
        XCTAssertLessThan(loadElapsed, 15.0, "loadIndexCache too slow: \(loadElapsed)s")
    }

    // MARK: - Folder & Search Lookup

    @MainActor
    func testFolderAndSearchLookup() async {
        let rootURL = URL(fileURLWithPath: "/tmp/SSDAudioLookupSSD", isDirectory: true)
        let rootPath = rootURL.path

        let tracks: [TrackItem] = [
            makeTrack(relativePath: "Jazz/Ballad/Blue Moon.mp3", folderPath: "Jazz/Ballad", rootPath: rootPath),
            makeTrack(relativePath: "Jazz/Ballad/Autumn Leaves.flac", folderPath: "Jazz/Ballad", rootPath: rootPath),
            makeTrack(relativePath: "Jazz/Upbeat/Sunny.wav", folderPath: "Jazz/Upbeat", rootPath: rootPath),
            makeTrack(relativePath: "Jazz/Upbeat/Take Five.mp3", folderPath: "Jazz/Upbeat", rootPath: rootPath),
            makeTrack(relativePath: "Classical/Piano/Moonlight Sonata.mp3", folderPath: "Classical/Piano", rootPath: rootPath),
            makeTrack(relativePath: "Classical/Piano/봄의 노래.mp3", folderPath: "Classical/Piano", rootPath: rootPath),
            makeTrack(relativePath: "K-Pop/봄날.m4a", folderPath: "K-Pop", rootPath: rootPath),
            makeTrack(relativePath: "RootSong.m4a", folderPath: ssdRootFolderPath, rootPath: rootPath)
        ]

        let byFolder = AudioPlayerStore.groupTracksByFolder(tracks)
        let tree = AudioPlayerStore.buildFolderTree(tracksByFolder: byFolder)

        let store = AudioPlayerStore()
        store.applyTracks(tracks, byFolder: byFolder, tree: tree)

        // 인덱스 조회
        XCTAssertEqual(store.tracks.count, tracks.count)
        XCTAssertEqual(store.tracksById.count, tracks.count)
        XCTAssertEqual(store.tracksByFolder.count, 5) // Jazz/Ballad, Jazz/Upbeat, Classical/Piano, K-Pop, 루트
        XCTAssertEqual(store.rootTracks.map { $0.id }, ["RootSong.m4a"])
        XCTAssertEqual(store.tracks(inFolder: "Jazz/Ballad").map { $0.id }, ["Jazz/Ballad/Blue Moon.mp3", "Jazz/Ballad/Autumn Leaves.flac"])
        XCTAssertEqual(store.tracks(inFolder: "Classical/Piano").count, 2)
        XCTAssertEqual(store.tracks(inFolder: "K-Pop").map { $0.id }, ["K-Pop/봄날.m4a"])
        XCTAssertTrue(store.tracks(inFolder: "Jazz").isEmpty)          // 상위 폴더에는 직속 곡이 없음
        XCTAssertTrue(store.tracks(inFolder: "Unknown/Folder").isEmpty)
        XCTAssertEqual(store.track(id: "K-Pop/봄날.m4a")?.title, "봄날")
        XCTAssertNil(store.track(id: "missing.mp3"))
        XCTAssertEqual(store.tracksIncludingSubfolders(inFolder: "Jazz").map { $0.id }, [
            "Jazz/Ballad/Blue Moon.mp3",
            "Jazz/Ballad/Autumn Leaves.flac",
            "Jazz/Upbeat/Sunny.wav",
            "Jazz/Upbeat/Take Five.mp3"
        ])
        XCTAssertEqual(store.tracksIncludingSubfolders(inFolder: "Jazz/Ballad").map { $0.id }, [
            "Jazz/Ballad/Blue Moon.mp3",
            "Jazz/Ballad/Autumn Leaves.flac"
        ])
        XCTAssertTrue(store.tracksIncludingSubfolders(inFolder: "Unknown").isEmpty)
        XCTAssertEqual(
            store.tracks(forIds: ["Jazz/Upbeat/Sunny.wav", "missing.mp3", "RootSong.m4a"]).map { $0.id },
            ["Jazz/Upbeat/Sunny.wav", "RootSong.m4a"]
        )

        // 폴더 트리 조회: 합성 "루트" 노드는 제외되고, 정렬·직속/총 곡 수가 맞아야 한다.
        XCTAssertEqual(store.folderTree.map { $0.name }, ["Classical", "Jazz", "K-Pop"])
        XCTAssertEqual(store.folderTree.first { $0.name == "Jazz" }?.trackCount, 4)
        XCTAssertEqual(store.folderTree.first { $0.name == "Jazz" }?.directTrackCount, 0)
        XCTAssertEqual(store.folderTree.first { $0.name == "Jazz" }?.children.map { $0.name }, ["Ballad", "Upbeat"])
        XCTAssertEqual(store.folderTree.first { $0.name == "Jazz" }?.children.first { $0.name == "Ballad" }?.directTrackCount, 2)
        XCTAssertEqual(store.folderTree.first { $0.name == "Jazz" }?.children.first { $0.name == "Ballad" }?.trackCount, 2)
        XCTAssertEqual(store.folderTree.first { $0.name == "Classical" }?.trackCount, 2)
        XCTAssertEqual(store.folderTree.first { $0.name == "K-Pop" }?.trackCount, 1)

        // 검색: 곡 검색(searchTracks)은 곡 제목(title)에만 반영한다. (대소문자/로캘 표준 비교)
        let titleResult = AudioPlayerStore.searchTracks(in: store.tracks, query: "blue", limit: 200)
        XCTAssertEqual(titleResult.matches.map { $0.id }, ["Jazz/Ballad/Blue Moon.mp3"])
        XCTAssertFalse(titleResult.truncated)

        // 폴더 경로·확장자명만 맞는 곡은 곡 섹션에 섞이지 않는다. (폴더는 searchFolders 가 담당)
        let folderResult = AudioPlayerStore.searchTracks(in: store.tracks, query: "jazz/ballad", limit: 200)
        XCTAssertTrue(folderResult.matches.isEmpty)
        XCTAssertFalse(folderResult.truncated)

        let koreanResult = AudioPlayerStore.searchTracks(in: store.tracks, query: "봄", limit: 200)
        XCTAssertEqual(
            Set(koreanResult.matches.map { $0.id }),
            Set(["Classical/Piano/봄의 노래.mp3", "K-Pop/봄날.m4a"])
        )

        let nameResult = AudioPlayerStore.searchTracks(in: store.tracks, query: ".flac", limit: 200)
        XCTAssertTrue(nameResult.matches.isEmpty)

        // "n" 은 Blue Moon, Autumn Leaves, Sunny, Moonlight Sonata, RootSong 5곡 제목에 들어간다.
        let limited = AudioPlayerStore.searchTracks(in: store.tracks, query: "n", limit: 2)
        XCTAssertEqual(limited.matches.map { $0.id }, ["Jazz/Ballad/Blue Moon.mp3", "Jazz/Ballad/Autumn Leaves.flac"])
        XCTAssertTrue(limited.truncated)

        let exact = AudioPlayerStore.searchTracks(in: store.tracks, query: "n", limit: 5)
        XCTAssertEqual(exact.matches.count, 5)
        XCTAssertFalse(exact.truncated)

        let none = AudioPlayerStore.searchTracks(in: store.tracks, query: "존재하지않는검색어", limit: 200)
        XCTAssertTrue(none.matches.isEmpty)
        XCTAssertFalse(none.truncated)

        let blank = AudioPlayerStore.searchTracks(in: store.tracks, query: "   \n", limit: 200)
        XCTAssertTrue(blank.matches.isEmpty)
        XCTAssertFalse(blank.truncated)
    }

    // MARK: - Shuffle Playback & Queue

    @MainActor
    func testShufflePlaybackAndQueue() async {
        let rootURL = URL(fileURLWithPath: "/tmp/SSDAudioShuffleSSD", isDirectory: true)
        let rootPath = rootURL.path
        let tracks = (0..<5).map { i in
            makeTrack(relativePath: "Mix/Track\(i).mp3", folderPath: "Mix", rootPath: rootPath)
        }
        let byFolder = AudioPlayerStore.groupTracksByFolder(tracks)
        let tree = AudioPlayerStore.buildFolderTree(tracksByFolder: byFolder)

        let store = AudioPlayerStore()
        store.applyTracks(tracks, byFolder: byFolder, tree: tree)
        store.currentTrack = nil

        // 전체 재생: 셔플을 끄고 목록 순서대로 첫 곡을 재생하며 큐를 채운다.
        store.shuffle = true
        store.playAll(tracks)
        XCTAssertFalse(store.shuffle)
        XCTAssertEqual(store.currentTrack?.id, "Mix/Track0.mp3")
        XCTAssertEqual(store.queue, tracks.map { $0.id })

        store.playNext()
        XCTAssertEqual(store.currentTrack?.id, "Mix/Track1.mp3")
        store.playNext()
        XCTAssertEqual(store.currentTrack?.id, "Mix/Track2.mp3")
        store.playPrevious()
        XCTAssertEqual(store.currentTrack?.id, "Mix/Track1.mp3")

        // 셔플 토글
        let before = store.shuffle
        store.toggleShuffle()
        XCTAssertEqual(store.shuffle, !before)
        store.toggleShuffle()
        XCTAssertEqual(store.shuffle, before)

        // 셔플 재생: shuffle = true, 목록 전체가 큐, 첫 곡은 목록 안의 무작위 곡
        store.shufflePlay(tracks)
        XCTAssertTrue(store.shuffle)
        XCTAssertEqual(store.queue, tracks.map { $0.id })
        let idSet = Set(tracks.map { $0.id })
        let first = store.currentTrack?.id
        XCTAssertNotNil(first)
        XCTAssertTrue(idSet.contains(first ?? ""))

        // 셔플 상태에서 다음 곡은 항상 큐 안에 있고 바로 이전 곡과 다르다.
        var previous = first
        for _ in 0..<20 {
            store.playNext()
            let current = store.currentTrack?.id
            XCTAssertNotNil(current)
            XCTAssertTrue(idSet.contains(current ?? ""))
            XCTAssertNotEqual(current, previous)
            previous = current
        }

        // 빈 목록은 아무것도 바꾸지 않는다.
        let lastTrack = store.currentTrack?.id
        let lastShuffle = store.shuffle
        store.playAll([])
        XCTAssertEqual(store.currentTrack?.id, lastTrack)
        store.shufflePlay([])
        XCTAssertEqual(store.shuffle, lastShuffle)
        XCTAssertEqual(store.currentTrack?.id, lastTrack)
    }

    // MARK: - Playlist CRUD & Reorder

    @MainActor
    func testPlaylistCRUDAndReorder() async {
        let store = AudioPlayerStore()
        let defaults = UserDefaults.standard
        let key = store.libraryStorageKey
        let originalData = defaults.data(forKey: key)
        defer {
            if let originalData {
                defaults.set(originalData, forKey: key)
            } else {
                defaults.removeObject(forKey: key)
            }
        }
        defaults.removeObject(forKey: key)
        store.playlists.removeAll()
        store.favorites.removeAll()
        store.lrcOffsets.removeAll()

        // 빈 이름은 만들지 않는다.
        XCTAssertNil(store.createPlaylist(name: "   "))
        XCTAssertTrue(store.playlists.isEmpty)

        guard let roadTrip = store.createPlaylist(name: "  드라이브  ") else {
            XCTFail("playlist creation failed")
            return
        }
        XCTAssertEqual(roadTrip.name, "드라이브")
        XCTAssertTrue(roadTrip.trackIds.isEmpty)
        guard let focus = store.createPlaylist(name: "작업") else {
            XCTFail("playlist creation failed")
            return
        }
        XCTAssertEqual(store.playlists.map { $0.name }, ["드라이브", "작업"])

        // 곡 담기/빼기 (토글)
        store.toggleTrack("A.mp3", inPlaylist: roadTrip.id)
        store.toggleTrack("B.mp3", inPlaylist: roadTrip.id)
        store.toggleTrack("C.mp3", inPlaylist: roadTrip.id)
        store.toggleTrack("D.mp3", inPlaylist: roadTrip.id)
        XCTAssertEqual(store.playlists.first { $0.id == roadTrip.id }?.trackIds, ["A.mp3", "B.mp3", "C.mp3", "D.mp3"])
        store.toggleTrack("B.mp3", inPlaylist: roadTrip.id)
        XCTAssertEqual(store.playlists.first { $0.id == roadTrip.id }?.trackIds, ["A.mp3", "C.mp3", "D.mp3"])

        // 없는 플레이리스트는 무시된다.
        store.toggleTrack("X.mp3", inPlaylist: "no-such-playlist")
        XCTAssertEqual(store.playlists.first { $0.id == focus.id }?.trackIds, [])

        // 순서 변경: [A, C, D] 에서 D(2)를 맨 앞으로 -> [D, A, C]
        store.moveTrack(fromOffsets: IndexSet(integer: 2), toOffset: 0, inPlaylist: roadTrip.id)
        XCTAssertEqual(store.playlists.first { $0.id == roadTrip.id }?.trackIds, ["D.mp3", "A.mp3", "C.mp3"])

        // [D, A, C] 에서 D(0)를 offset 2로 -> [A, D, C] (SwiftUI onMove 규약)
        store.moveTrack(fromOffsets: IndexSet(integer: 0), toOffset: 2, inPlaylist: roadTrip.id)
        XCTAssertEqual(store.playlists.first { $0.id == roadTrip.id }?.trackIds, ["A.mp3", "D.mp3", "C.mp3"])

        // 여러 항목 이동: [A, D, C] 에서 index 0과 2를 맨 뒤(offset 3)로 -> [D, A, C]
        store.moveTrack(fromOffsets: IndexSet([0, 2]), toOffset: 3, inPlaylist: roadTrip.id)
        XCTAssertEqual(store.playlists.first { $0.id == roadTrip.id }?.trackIds, ["D.mp3", "A.mp3", "C.mp3"])

        // 스와이프 삭제: [D, A, C] 에서 index 1 삭제 -> [D, C]
        store.removeTrack(atOffsets: IndexSet(integer: 1), inPlaylist: roadTrip.id)
        XCTAssertEqual(store.playlists.first { $0.id == roadTrip.id }?.trackIds, ["D.mp3", "C.mp3"])
        // 범위를 벗어난 삭제는 무시한다.
        store.removeTrack(atOffsets: IndexSet(integer: 10), inPlaylist: roadTrip.id)
        XCTAssertEqual(store.playlists.first { $0.id == roadTrip.id }?.trackIds, ["D.mp3", "C.mp3"])

        // 이름 변경 (공백 제거, 빈 이름·없는 id는 무시)
        store.renamePlaylist(roadTrip.id, to: "  주말 드라이브  ")
        XCTAssertEqual(store.playlists.first { $0.id == roadTrip.id }?.name, "주말 드라이브")
        store.renamePlaylist(roadTrip.id, to: "   ")
        XCTAssertEqual(store.playlists.first { $0.id == roadTrip.id }?.name, "주말 드라이브")
        store.renamePlaylist("missing-id", to: "무시")
        XCTAssertEqual(store.playlists.map { $0.name }, ["주말 드라이브", "작업"])

        // 저장된 내용이 UserDefaults에서 다시 로드되는지 확인
        let reloaded = AudioPlayerStore()
        XCTAssertEqual(reloaded.playlists.first { $0.id == roadTrip.id }?.name, "주말 드라이브")
        XCTAssertEqual(reloaded.playlists.first { $0.id == roadTrip.id }?.trackIds, ["D.mp3", "C.mp3"])
        XCTAssertEqual(reloaded.playlists.first { $0.id == focus.id }?.name, "작업")

        // 플레이리스트 삭제
        store.deletePlaylist(focus.id)
        XCTAssertEqual(store.playlists.map { $0.id }, [roadTrip.id])
    }

    // MARK: - Artist Inference, Search & Grouping

    func testArtistFilenameInference() {
        XCTAssertEqual(AudioPlayerStore.inferArtistFromFileName("BTS - Dynamite"), "BTS")
        XCTAssertEqual(AudioPlayerStore.inferArtistFromFileName("아이유 - 밤편지"), "아이유")
        XCTAssertEqual(AudioPlayerStore.inferArtistFromFileName("A - B - C"), "A")
        XCTAssertNil(AudioPlayerStore.inferArtistFromFileName("Track01"))
        XCTAssertNil(AudioPlayerStore.inferArtistFromFileName("가수-제목"))
        XCTAssertNil(AudioPlayerStore.inferArtistFromFileName(" - 제목"))
        XCTAssertNil(AudioPlayerStore.inferArtistFromFileName("가수 - "))
        XCTAssertNil(AudioPlayerStore.inferArtistFromFileName(""))
    }

    private func makeArtistTrack(
        relativePath: String,
        folderPath: String,
        rootPath: String,
        artist: String?
    ) -> TrackItem {
        var track = makeTrack(relativePath: relativePath, folderPath: folderPath, rootPath: rootPath)
        track.artist = artist
        return track
    }

    @MainActor
    func testArtistSearchAndGrouping() {
        let rootURL = URL(fileURLWithPath: "/tmp/SSDAudioArtistSSD", isDirectory: true)
        let rootPath = rootURL.path
        let tracks: [TrackItem] = [
            makeArtistTrack(relativePath: "K-Pop/a.mp3", folderPath: "K-Pop", rootPath: rootPath, artist: "BTS"),
            makeArtistTrack(relativePath: "K-Pop/b.mp3", folderPath: "K-Pop", rootPath: rootPath, artist: "bts"),
            makeArtistTrack(relativePath: "K-Pop/c.mp3", folderPath: "K-Pop", rootPath: rootPath, artist: "아이유"),
            makeArtistTrack(relativePath: "Jazz/d.mp3", folderPath: "Jazz", rootPath: rootPath, artist: "Miles Davis"),
            makeArtistTrack(relativePath: "Jazz/e.mp3", folderPath: "Jazz", rootPath: rootPath, artist: nil)
        ]

        // 1) 곡 검색(searchTracks)은 제목에만 반영: 아티스트명·폴더명만 맞는 곡은 곡 섹션에 섞이지 않는다.
        let btsResult = AudioPlayerStore.searchTracks(in: tracks, query: "bts", limit: 200)
        XCTAssertTrue(btsResult.matches.isEmpty)
        XCTAssertTrue(AudioPlayerStore.searchTracks(in: tracks, query: "아이유", limit: 200).matches.isEmpty)
        XCTAssertTrue(AudioPlayerStore.searchTracks(in: tracks, query: "davis", limit: 200).matches.isEmpty)
        XCTAssertTrue(AudioPlayerStore.searchTracks(in: tracks, query: "k-pop", limit: 200).matches.isEmpty)
        // 제목 매칭은 그대로 동작한다. (K-Pop/a.mp3 -> title "a")
        XCTAssertEqual(AudioPlayerStore.searchTracks(in: tracks, query: "a", limit: 200).matches.map { $0.id }, ["K-Pop/a.mp3"])

        // 2) 가수별 그룹핑(대소문자 무시) 및 집계
        let grouped = AudioPlayerStore.groupTrackIdsByArtist(tracks)
        let btsKey = AudioPlayerStore.artistKey("BTS")
        XCTAssertEqual(grouped.idsByKey[btsKey], ["K-Pop/a.mp3", "K-Pop/b.mp3"])
        XCTAssertEqual(grouped.namesByKey[btsKey], "BTS")
        XCTAssertEqual(grouped.idsByKey.count, 3) // BTS, 아이유, Miles Davis (nil 제외)

        let byFolder = AudioPlayerStore.groupTracksByFolder(tracks)
        let tree = AudioPlayerStore.buildFolderTree(tracksByFolder: byFolder)
        let store = AudioPlayerStore()
        store.applyTracks(tracks, byFolder: byFolder, tree: tree)

        let summaries = store.artistSummaries
        XCTAssertEqual(summaries.count, 3)
        XCTAssertEqual(summaries.first { $0.name == "BTS" }?.trackCount, 2)
        XCTAssertEqual(summaries.first { $0.name == "아이유" }?.trackCount, 1)
        XCTAssertEqual(store.tracks(forArtist: "bts").map { $0.id }, ["K-Pop/a.mp3", "K-Pop/b.mp3"])
        XCTAssertEqual(store.tracks(forArtist: "miles davis").map { $0.id }, ["Jazz/d.mp3"])
        XCTAssertTrue(store.tracks(forArtist: "없는 가수").isEmpty)

        // 3) 가수 이름 검색 (대소문자 무시 + limit) — 검색 결과에서 가수 섹션을 담당
        XCTAssertEqual(AudioPlayerStore.searchArtists(in: summaries, query: "bts", limit: 10).map { $0.name }, ["BTS"])
        XCTAssertTrue(AudioPlayerStore.searchArtists(in: summaries, query: "   ", limit: 10).isEmpty)
        XCTAssertTrue(AudioPlayerStore.searchArtists(in: summaries, query: "b", limit: 0).isEmpty)
        XCTAssertEqual(AudioPlayerStore.searchArtists(in: summaries, query: "아이유", limit: 10).map { $0.name }, ["아이유"])

        // 가수 폴더는 폴더 검색(searchFolders)에서 찾을 수 있다.
        XCTAssertEqual(AudioPlayerStore.searchFolders(in: tree, query: "k-pop", limit: 50).map { $0.path }, ["K-Pop"])
        XCTAssertEqual(AudioPlayerStore.searchFolders(in: tree, query: "jazz", limit: 50).map { $0.path }, ["Jazz"])
    }

    @MainActor
    func testLibrarySearchOrdersArtistFolderThenArtistTracksBeforeTitleMatches() {
        let rootURL = URL(fileURLWithPath: "/tmp/SSDAudioSearchOrderSSD", isDirectory: true)
        let rootPath = rootURL.path
        let tracks: [TrackItem] = [
            makeArtistTrack(relativePath: "BTS/앨범1/봄날.mp3", folderPath: "BTS/앨범1", rootPath: rootPath, artist: "BTS"),
            makeArtistTrack(relativePath: "BTS/앨범1/Dynamite.mp3", folderPath: "BTS/앨범1", rootPath: rootPath, artist: "BTS"),
            makeArtistTrack(relativePath: "기타/bts 커버 모음.mp3", folderPath: "기타", rootPath: rootPath, artist: "다른가수"),
            makeArtistTrack(relativePath: "기타/평범한 곡.mp3", folderPath: "기타", rootPath: rootPath, artist: nil)
        ]
        let byFolder = AudioPlayerStore.groupTracksByFolder(tracks)
        let tree = AudioPlayerStore.buildFolderTree(tracksByFolder: byFolder)
        let store = AudioPlayerStore()
        store.applyTracks(tracks, byFolder: byFolder, tree: tree)
        let summaries = store.artistSummaries

        let result = AudioPlayerStore.searchLibrary(
            tracks: tracks,
            artists: summaries,
            folderTree: tree,
            query: "bts"
        )

        // ① 가수 폴더: 가수 요약 + 가수 폴더 노드가 먼저 잡힌다.
        XCTAssertEqual(result.artists.map { $0.name }, ["BTS"])
        XCTAssertEqual(result.folders.map { $0.path }, ["BTS", "BTS/앨범1"])
        XCTAssertGreaterThan(result.artistFolderCount, 0)

        // ② 가수 곡: 아티스트 일치 곡이 제목 일치 곡보다 앞에 온다.
        XCTAssertEqual(result.artistTracks.map { $0.id }, ["BTS/앨범1/봄날.mp3", "BTS/앨범1/Dynamite.mp3"])
        XCTAssertEqual(result.titleTracks.map { $0.id }, ["기타/bts 커버 모음.mp3"])
        XCTAssertEqual(
            result.tracks.map { $0.id },
            ["BTS/앨범1/봄날.mp3", "BTS/앨범1/Dynamite.mp3", "기타/bts 커버 모음.mp3"]
        )

        // 빈 검색어 / limit 절단
        XCTAssertTrue(AudioPlayerStore.searchLibrary(tracks: tracks, artists: summaries, folderTree: tree, query: "   ").tracks.isEmpty)
        let limited = AudioPlayerStore.searchLibrary(tracks: tracks, artists: summaries, folderTree: tree, query: "bts", trackLimit: 1)
        XCTAssertEqual(limited.tracks.count, 1)
        XCTAssertTrue(limited.truncated)
    }

    func testScanFolderDetailedEmitsProgressTicksWithFolderAndTrackCounts() throws {
        let root = try makeTempDirectory(prefix: "ScanTick")
        defer { try? FileManager.default.removeItem(at: root) }
        try writeDummyFile("ArtistA/one.mp3", in: root)
        try writeDummyFile("ArtistA/two.mp3", in: root)
        try writeDummyFile("ArtistB/three.mp3", in: root)

        var ticks: [ScanTick] = []
        let scanned = AudioPlayerStore.scanFolderDetailed(
            rootURL: root,
            audioExts: supportedAudioExts,
            progress: nil,
            onTick: { ticks.append($0) }
        )
        XCTAssertNotNil(scanned)
        XCTAssertEqual(scanned?.tracks.count, 3)
        XCTAssertFalse(ticks.isEmpty)
        // 마지막 틱은 최종 곡 수와 폴더 수(루트 + ArtistA + ArtistB)를 담는다.
        XCTAssertEqual(ticks.last?.trackCount, 3)
        XCTAssertEqual(ticks.last?.folderCount, 3)
        XCTAssertEqual(ticks.last?.skippedCount, 0)
        // 중간 틱에는 현재 탐색 중인 폴더명이 들어간다.
        XCTAssertTrue(ticks.contains { !$0.currentFolder.isEmpty && $0.trackCount > 0 })
    }

    func testCachedTrackArtistBackwardCompatibility() throws {
        // artist / artistChecked / skippedFiles 키가 없는 기존 캐시 JSON
        let legacy = """
        {
          "version": 1,
          "rootPath": "/Volumes/SSD",
          "rootName": "SSD",
          "savedAt": 0,
          "tracks": [
            {
              "id": "Pop/Song.mp3",
              "name": "Song.mp3",
              "title": "Song",
              "folderPath": "Pop",
              "ext": "MP3"
            }
          ]
        }
        """
        let decoded = try JSONDecoder().decode(LibraryIndexCache.self, from: Data(legacy.utf8))
        XCTAssertEqual(decoded.tracks.count, 1)
        XCTAssertEqual(decoded.tracks[0].id, "Pop/Song.mp3")
        XCTAssertNil(decoded.tracks[0].artist)
        XCTAssertNil(decoded.tracks[0].artistChecked)
        XCTAssertNil(decoded.skippedFiles)

        let restored = decoded.tracks[0].toTrackItem(rootURL: URL(fileURLWithPath: "/Volumes/NewSSD", isDirectory: true))
        XCTAssertEqual(restored.fileURL.path, "/Volumes/NewSSD/Pop/Song.mp3")
        XCTAssertNil(restored.artist)

        // artist 가 있는 캐시는 그대로 저장/복원된다.
        let withArtist = CachedTrack(
            track: TrackItem(
                id: "Pop/BTS - Dynamite.mp3",
                fileURL: URL(fileURLWithPath: "/Volumes/SSD/Pop/BTS - Dynamite.mp3"),
                name: "BTS - Dynamite.mp3",
                title: "BTS - Dynamite",
                folderPath: "Pop",
                ext: "MP3",
                lrcURL: nil,
                lrcLines: [],
                artist: "BTS"
            ),
            rootPath: "/Volumes/SSD"
        )
        let cache = LibraryIndexCache(
            rootPath: "/Volumes/SSD",
            rootName: "SSD",
            savedAt: Date(timeIntervalSince1970: 0),
            tracks: [withArtist],
            skippedFiles: [SkippedFile(path: "Pop/broken.mp3", reason: "0바이트 파일")]
        )
        let data = try JSONEncoder().encode(cache)
        let roundTrip = try JSONDecoder().decode(LibraryIndexCache.self, from: data)
        XCTAssertEqual(roundTrip.tracks[0].artist, "BTS")
        XCTAssertEqual(roundTrip.tracks[0].artistChecked, true)
        XCTAssertEqual(roundTrip.skippedFiles, [SkippedFile(path: "Pop/broken.mp3", reason: "0바이트 파일")])
    }

    @MainActor
    func testArtistTagBatchUpdateAndSkippedRecords() {
        let rootURL = URL(fileURLWithPath: "/tmp/SSDAudioTagSSD", isDirectory: true)
        let rootPath = rootURL.path
        let tracks: [TrackItem] = [
            makeArtistTrack(relativePath: "Pop/plain1.mp3", folderPath: "Pop", rootPath: rootPath, artist: nil),
            makeArtistTrack(relativePath: "Pop/plain2.mp3", folderPath: "Pop", rootPath: rootPath, artist: nil),
            makeArtistTrack(relativePath: "Pop/BTS - Dynamite.mp3", folderPath: "Pop", rootPath: rootPath, artist: "BTS")
        ]
        let byFolder = AudioPlayerStore.groupTracksByFolder(tracks)
        let tree = AudioPlayerStore.buildFolderTree(tracksByFolder: byFolder)
        let store = AudioPlayerStore()
        store.applyTracks(tracks, byFolder: byFolder, tree: tree)

        // 백그라운드 태그 인덱싱 배치가 artist 를 채운다.
        let generation = store.currentTagIndexGeneration
        store.applyArtistTagBatch(ids: ["Pop/plain1.mp3"], artists: ["IU"], generation: generation)
        store.applyArtistTagBatch(ids: ["Pop/plain2.mp3"], artists: [nil], generation: generation)

        XCTAssertEqual(store.track(id: "Pop/plain1.mp3")?.artist, "IU")
        XCTAssertNil(store.track(id: "Pop/plain2.mp3")?.artist)
        XCTAssertEqual(store.tracks(forArtist: "iu").map { $0.id }, ["Pop/plain1.mp3"])
        XCTAssertEqual(store.artistSummaries.first { $0.name == "IU" }?.trackCount, 1)
        // 이미 파일명으로 가수가 있는 곡은 그대로 유지된다.
        XCTAssertEqual(store.track(id: "Pop/BTS - Dynamite.mp3")?.artist, "BTS")

        // 오래된 세대의 배치는 무시된다.
        store.applyArtistTagBatch(ids: ["Pop/plain2.mp3"], artists: ["Late"], generation: generation - 1)
        XCTAssertNil(store.track(id: "Pop/plain2.mp3")?.artist)

        // 불량 파일 기록은 같은 경로면 중복 없이 사유만 갱신한다.
        store.recordSkipped(path: "Pop/plain1.mp3", reason: "메타데이터 손상")
        store.recordSkipped(path: "Pop/plain1.mp3", reason: "메타데이터 손상")
        XCTAssertEqual(store.skippedFiles.count, 1)
        store.recordSkipped(path: "Pop/plain1.mp3", reason: "재생 실패")
        XCTAssertEqual(store.skippedFiles.count, 1)
        XCTAssertEqual(store.skippedFiles.first?.reason, "재생 실패")
    }

    // MARK: - Folder Search (검색 결과 폴더 섹션)

    func testSearchFoldersFindsArtistFoldersByNameAndPath() {
        let rootPath = "/tmp/SSDAudioFolderSearchSSD"
        let tracks: [TrackItem] = [
            makeArtistTrack(relativePath: "BTS/앨범1/01.mp3", folderPath: "BTS/앨범1", rootPath: rootPath, artist: "BTS"),
            makeArtistTrack(relativePath: "BTS/앨범2/02.mp3", folderPath: "BTS/앨범2", rootPath: rootPath, artist: "BTS"),
            makeArtistTrack(relativePath: "Jazz/Ballad/a.mp3", folderPath: "Jazz/Ballad", rootPath: rootPath, artist: "Miles Davis"),
            makeArtistTrack(relativePath: "Classical/Piano/b.mp3", folderPath: "Classical/Piano", rootPath: rootPath, artist: "Bach")
        ]
        let byFolder = AudioPlayerStore.groupTracksByFolder(tracks)
        let tree = AudioPlayerStore.buildFolderTree(tracksByFolder: byFolder)

        // 가수 이름 폴더와 하위 폴더(경로에 가수명 포함)가 함께 찾아진다.
        XCTAssertEqual(
            AudioPlayerStore.searchFolders(in: tree, query: "bts", limit: 50).map { $0.path },
            ["BTS", "BTS/앨범1", "BTS/앨범2"]
        )

        // 폴더 '이름' 매칭 (Jazz/Ballad 의 Ballad)
        XCTAssertEqual(
            AudioPlayerStore.searchFolders(in: tree, query: "ballad", limit: 50).map { $0.path },
            ["Jazz/Ballad"]
        )

        // 폴더 '경로' 매칭 (jazz/b)
        XCTAssertEqual(
            AudioPlayerStore.searchFolders(in: tree, query: "jazz/b", limit: 50).map { $0.path },
            ["Jazz/Ballad"]
        )

        // 대소문자 무시 + 상한
        XCTAssertEqual(
            AudioPlayerStore.searchFolders(in: tree, query: "JAZZ", limit: 1).map { $0.path },
            ["Jazz"]
        )
        XCTAssertEqual(
            AudioPlayerStore.searchFolders(in: tree, query: "JAZZ", limit: 50).map { $0.path },
            ["Jazz", "Jazz/Ballad"]
        )

        XCTAssertTrue(AudioPlayerStore.searchFolders(in: tree, query: "   ", limit: 50).isEmpty)
        XCTAssertTrue(AudioPlayerStore.searchFolders(in: tree, query: "jazz", limit: 0).isEmpty)
        XCTAssertTrue(AudioPlayerStore.searchFolders(in: tree, query: "없는폴더", limit: 50).isEmpty)
    }

    // MARK: - Bad File Scan Skip

    func testScanFolderSkipsBadFilesAndRecordsPaths() throws {
        let root = try makeTempDirectory(prefix: "ScanBadFiles")
        defer { try? FileManager.default.removeItem(at: root) }

        // 정상 파일과 파일명에서 가수를 추론할 수 있는 파일
        try writeDummyFile("Pop/good1.mp3", in: root)
        try writeDummyFile("Pop/BTS - Dynamite.mp3", in: root)
        try writeTextFile("[00:01.00]hi\n", "Pop/good1.lrc", in: root)

        // 불량 파일: 0바이트 오디오 / 0바이트 LRC
        let emptyAudio = root.appendingPathComponent("Pop/broken.mp3")
        try Data().write(to: emptyAudio)
        let emptyLrc = root.appendingPathComponent("Pop/empty.lrc")
        try Data().write(to: emptyLrc)

        // 심볼릭 링크(가능한 환경이면 생성)
        let linkURL = root.appendingPathComponent("Pop/link.mp3")
        let linkCreated = (try? FileManager.default.createSymbolicLink(
            atPath: linkURL.path,
            withDestinationPath: root.appendingPathComponent("Pop/good1.mp3").path
        )) != nil

        let result = AudioPlayerStore.scanFolderDetailed(rootURL: root, audioExts: supportedAudioExts)
        guard let scan = result else {
            XCTFail("scanFolderDetailed returned nil")
            return
        }

        // 정상 곡은 모두 로드되고, 불량 파일은 스킵되어 경로·사유가 기록된다.
        XCTAssertEqual(Set(scan.tracks.map { $0.id }), Set(["Pop/good1.mp3", "Pop/BTS - Dynamite.mp3"]))

        let skippedByPath = Dictionary(uniqueKeysWithValues: scan.skipped.map { ($0.path, $0.reason) })
        XCTAssertEqual(skippedByPath["Pop/broken.mp3"], "0바이트 파일")
        XCTAssertEqual(skippedByPath["Pop/empty.lrc"], "0바이트 LRC 파일")
        if linkCreated {
            XCTAssertEqual(skippedByPath["Pop/link.mp3"], "심볼릭 링크")
        }
        XCTAssertNil(scan.tracks.first { $0.id == "Pop/broken.mp3" })

        // 파일명 `가수 - 제목` 에서 가수를 추론한다.
        let bts = scan.tracks.first { $0.id == "Pop/BTS - Dynamite.mp3" }
        XCTAssertEqual(bts?.artist, "BTS")
        XCTAssertEqual(bts?.title, "BTS - Dynamite")
        let good = scan.tracks.first { $0.id == "Pop/good1.mp3" }
        XCTAssertNil(good?.artist)
        XCTAssertEqual(good?.lrcURL?.lastPathComponent, "good1.lrc")

        // 기존 scanFolder 래퍼도 정상 곡 목록만 돌려준다.
        let wrapped = AudioPlayerStore.scanFolder(rootURL: root, audioExts: supportedAudioExts)
        XCTAssertEqual(Set((wrapped ?? []).map { $0.id }), Set(["Pop/good1.mp3", "Pop/BTS - Dynamite.mp3"]))
    }

    // MARK: - Incremental Rescan (바뀐 폴더만 재스캔)

    func testIncrementalScanReusesUnchangedFoldersAndRescansChangedOnes() throws {
        let root = try makeTempDirectory(prefix: "IncrementalScan")
        defer { try? FileManager.default.removeItem(at: root) }
        let fm = FileManager.default

        try writeDummyFile("A/a1.mp3", in: root)
        try writeDummyFile("A/a2.mp3", in: root)
        try writeDummyFile("B/b1.mp3", in: root)
        try writeTextFile("[00:01.00]hi\n", "A/a1.lrc", in: root)

        // 폴더 수정 시각을 고정해 증분 판단을 결정적으로 만든다.
        let folderA = root.appendingPathComponent("A")
        let folderB = root.appendingPathComponent("B")
        let t0 = Date(timeIntervalSince1970: 1_700_000_000)
        let t1 = Date(timeIntervalSince1970: 1_700_000_060)
        try fm.setAttributes([.modificationDate: t0], ofItemAtPath: folderA.path)
        try fm.setAttributes([.modificationDate: t0], ofItemAtPath: folderB.path)

        // 첫 전체 스캔 → 캐시 메타데이터 + 폴더 수정 시각
        guard let first = AudioPlayerStore.scanFolderDetailed(rootURL: root, audioExts: supportedAudioExts) else {
            XCTFail("first scan failed")
            return
        }
        XCTAssertEqual(first.folderMtimes["A"] ?? 0, t0.timeIntervalSince1970, accuracy: 1.0)
        XCTAssertEqual(first.folderMtimes["B"] ?? 0, t0.timeIntervalSince1970, accuracy: 1.0)
        let cachedFirst = first.tracks.map { CachedTrack(track: $0, rootPath: root.path) }

        // B 폴더만 변경: 기존 곡 삭제 + 새 곡 추가 + B 수정 시각 갱신
        try fm.removeItem(at: folderB.appendingPathComponent("b1.mp3"))
        try writeDummyFile("B/BTS - New.mp3", in: root)
        try fm.setAttributes([.modificationDate: t1], ofItemAtPath: folderB.path)

        guard let inc = AudioPlayerStore.scanFolderIncremental(
            rootURL: root,
            audioExts: supportedAudioExts,
            previousTracks: cachedFirst,
            previousMtimes: first.folderMtimes,
            previousSkipped: first.skipped
        ) else {
            XCTFail("incremental scan failed")
            return
        }

        // 수정 시각이 바뀐 B 폴더만 다시 스캔하고, A 폴더는 캐시를 재사용한다.
        XCTAssertEqual(inc.rescannedFolders, ["B"])
        XCTAssertTrue(inc.reusedFolders.contains("A"))
        XCTAssertEqual(
            Set(inc.tracks.map { $0.id }),
            Set(["A/a1.mp3", "A/a2.mp3", "B/BTS - New.mp3"])
        )
        // 삭제된 b1 은 정리되고, 새 곡은 파일명에서 가수를 추론하며, A 의 기존 정보는 유지된다.
        XCTAssertNil(inc.tracks.first { $0.id == "B/b1.mp3" })
        XCTAssertEqual(inc.tracks.first { $0.id == "B/BTS - New.mp3" }?.artist, "BTS")
        let a1 = inc.tracks.first { $0.id == "A/a1.mp3" }
        XCTAssertEqual(a1?.lrcURL?.lastPathComponent, "a1.lrc")
        XCTAssertEqual(inc.folderMtimes["B"] ?? 0, t1.timeIntervalSince1970, accuracy: 1.0)
        XCTAssertEqual(inc.folderMtimes["A"] ?? 0, t0.timeIntervalSince1970, accuracy: 1.0)

        // 캐시가 없는 첫 스캔에서는 모든 폴더를 다시 읽는다.
        guard let noCache = AudioPlayerStore.scanFolderIncremental(
            rootURL: root,
            audioExts: supportedAudioExts,
            previousTracks: [],
            previousMtimes: [:],
            previousSkipped: []
        ) else {
            XCTFail("incremental scan without cache failed")
            return
        }
        XCTAssertTrue(Set(noCache.rescannedFolders).isSuperset(of: ["A", "B"]))
        XCTAssertEqual(Set(noCache.tracks.map { $0.id }), Set(["A/a1.mp3", "A/a2.mp3", "B/BTS - New.mp3"]))
    }

    func testIndexCacheDecodesLegacyWithoutFolderMtimes() throws {
        let legacy = """
        {
          "version": 1,
          "rootPath": "/Volumes/SSD",
          "rootName": "SSD",
          "savedAt": 0,
          "tracks": []
        }
        """
        let decoded = try JSONDecoder().decode(LibraryIndexCache.self, from: Data(legacy.utf8))
        XCTAssertNil(decoded.folderMtimes)
    }

    // MARK: - 100k Shuffle/PlayAll Performance (멈춤 방지)

    @MainActor
    func test100kShufflePlayAndPlayNextPerformance() async {
        let total = 100_000
        let rootPath = "/tmp/SSDAudio100kShuffleSSD"
        var tracks: [TrackItem] = []
        tracks.reserveCapacity(total)
        for i in 0..<total {
            let folder = "장르\(i % 10)/아티스트\(i % 100)"
            let fileName = "Track\(i).mp3"
            let id = folder + "/" + fileName
            tracks.append(TrackItem(
                id: id,
                fileURL: URL(fileURLWithPath: rootPath + "/" + id),
                name: fileName,
                title: "Track\(i)",
                folderPath: folder,
                ext: "MP3",
                lrcURL: nil,
                lrcLines: [],
                artist: "Artist \(i % 100)"
            ))
        }

        let store = AudioPlayerStore()
        let byFolder = AudioPlayerStore.groupTracksByFolder(tracks)
        let tree = AudioPlayerStore.buildFolderTree(tracksByFolder: byFolder)
        store.applyTracks(tracks, byFolder: byFolder, tree: tree)

        // 전체 라이브러리 셔플 재생: O(1) 로 즉시 시작 (id 배열 복사·전체 셔플 없음)
        let shuffleStart = CFAbsoluteTimeGetCurrent()
        store.shufflePlay(tracks)
        let shuffleElapsed = CFAbsoluteTimeGetCurrent() - shuffleStart

        XCTAssertTrue(store.shuffle)
        XCTAssertNotNil(store.currentTrack)
        let idSet = Set(tracks.map { $0.id })
        XCTAssertTrue(idSet.contains(store.currentTrack?.id ?? ""))

        // 연속 playNext: 셔플 상태에서도 O(1) 인덱스 접근이어야 한다.
        let steps = 200
        var previous = store.currentTrack?.id
        let nextStart = CFAbsoluteTimeGetCurrent()
        for _ in 0..<steps {
            store.playNext()
            let current = store.currentTrack?.id
            XCTAssertNotNil(current)
            XCTAssertTrue(idSet.contains(current ?? ""))
            XCTAssertNotEqual(current, previous)
            previous = current
        }
        let nextElapsed = CFAbsoluteTimeGetCurrent() - nextStart

        // 전체 재생도 같은 방식으로 O(1) 시작한다.
        let playAllStart = CFAbsoluteTimeGetCurrent()
        store.playAll(tracks)
        let playAllElapsed = CFAbsoluteTimeGetCurrent() - playAllStart
        XCTAssertFalse(store.shuffle)
        XCTAssertEqual(store.currentTrack?.id, tracks.first?.id)

        print("[100k-shuffle] shufflePlay=\(shuffleElapsed)s playNext x\(steps)=\(nextElapsed)s playAll=\(playAllElapsed)s")
        XCTAssertLessThan(shuffleElapsed, 0.2, "shufflePlay too slow: \(shuffleElapsed)s")
        XCTAssertLessThan(nextElapsed, 2.0, "playNext x\(steps) too slow: \(nextElapsed)s")
        XCTAssertLessThan(playAllElapsed, 0.2, "playAll too slow: \(playAllElapsed)s")
    }

    // MARK: - SSD 보관함 공통 JSON (SSDAudio_library.json)

    func testLibrarySyncJSONFormatAndMerge() throws {
        let file = SSDLibraryFile(
            version: 1,
            updatedAt: 1_790_000_000.5,
            favorites: ["A/a.mp3", "B/b.flac"],
            playlists: [
                Playlist(id: "pl-1", name: "드라이브", trackIds: ["A/a.mp3", "B/b.flac"]),
                Playlist(id: "pl-2", name: "작업", trackIds: [])
            ]
        )
        let data = try XCTUnwrap(LibrarySync.encode(file))
        let root = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])

        // Android kotlinx.serialization 과 100% 호환되는 키 이름/타입
        XCTAssertEqual(root["version"] as? Int, 1)
        XCTAssertEqual(root["updatedAt"] as? Double ?? -1, 1_790_000_000.5, accuracy: 0.0001)
        let favorites = try XCTUnwrap(root["favorites"] as? [String])
        XCTAssertEqual(favorites, ["A/a.mp3", "B/b.flac"])
        let playlists = try XCTUnwrap(root["playlists"] as? [[String: Any]])
        XCTAssertEqual(playlists.count, 2)
        XCTAssertEqual(playlists[0]["id"] as? String, "pl-1")
        XCTAssertEqual(playlists[0]["name"] as? String, "드라이브")
        XCTAssertEqual(playlists[0]["trackIds"] as? [String], ["A/a.mp3", "B/b.flac"])
        XCTAssertEqual(playlists[1]["trackIds"] as? [String], [])

        // 라운드트립
        let decoded = try XCTUnwrap(LibrarySync.decode(data))
        XCTAssertEqual(decoded, file)

        // Android(kotlinx.serialization) 이 쓴 것과 같은 JSON (키 순서만 다름)
        let androidJSON = """
        {"version":1,"updatedAt":1790000123.25,"favorites":["Pop/BTS - Dynamite.mp3","Jazz/a.flac"],"playlists":[{"id":"android-pl-1","name":"출근길","trackIds":["Pop/BTS - Dynamite.mp3"]}]}
        """
        let fromAndroid = try XCTUnwrap(LibrarySync.decode(androidJSON))
        XCTAssertEqual(fromAndroid.version, 1)
        XCTAssertEqual(fromAndroid.updatedAt, 1_790_000_123.25, accuracy: 0.0001)
        XCTAssertEqual(fromAndroid.favorites, ["Pop/BTS - Dynamite.mp3", "Jazz/a.flac"])
        XCTAssertEqual(fromAndroid.playlists.first?.id, "android-pl-1")
        XCTAssertEqual(fromAndroid.playlists.first?.trackIds, ["Pop/BTS - Dynamite.mp3"])

        // 필드가 빠진 최소 JSON도 기본값으로 디코딩된다.
        let minimal = try XCTUnwrap(LibrarySync.decode("{}"))
        XCTAssertEqual(minimal.version, 1)
        XCTAssertEqual(minimal.updatedAt, 0, accuracy: 0)
        XCTAssertTrue(minimal.favorites.isEmpty)
        XCTAssertTrue(minimal.playlists.isEmpty)
        XCTAssertNil(LibrarySync.decode("not json"))
        XCTAssertNil(LibrarySync.decode("   "))

        // 합집합 병합
        let local = SSDLibraryFile(
            version: 1,
            updatedAt: 100,
            favorites: ["A.mp3", "B.mp3"],
            playlists: [
                Playlist(id: "p1", name: "드라이브", trackIds: ["A.mp3", "B.mp3"]),
                Playlist(id: "p2", name: "작업", trackIds: ["C.mp3"])
            ]
        )
        let remote = SSDLibraryFile(
            version: 1,
            updatedAt: 200,
            favorites: ["B.mp3", "D.mp3"],
            playlists: [
                Playlist(id: "p1", name: "출근길", trackIds: ["C.mp3", "A.mp3"]),
                Playlist(id: "p3", name: "밤", trackIds: ["D.mp3"])
            ]
        )
        let merged = LibrarySync.merge(local: local, remote: remote, now: 300)
        XCTAssertEqual(merged.version, 1)
        XCTAssertEqual(merged.updatedAt, 300, accuracy: 0)
        XCTAssertEqual(merged.favorites, ["A.mp3", "B.mp3", "D.mp3"])
        XCTAssertEqual(merged.playlists.map { $0.id }, ["p1", "p2", "p3"])
        let p1 = merged.playlists.first { $0.id == "p1" }
        XCTAssertEqual(p1?.name, "드라이브")
        XCTAssertEqual(p1?.trackIds, ["A.mp3", "B.mp3", "C.mp3"])
        XCTAssertEqual(merged.playlists.first { $0.id == "p3" }?.trackIds, ["D.mp3"])

        // 자동 불러오기 판단
        let older = SSDLibraryFile(version: 1, updatedAt: 50, favorites: ["B.mp3"], playlists: [])
        let newer = SSDLibraryFile(version: 1, updatedAt: 150, favorites: ["B.mp3"], playlists: [])
        let same = SSDLibraryFile(version: 1, updatedAt: 100, favorites: ["B.mp3"], playlists: [])
        XCTAssertFalse(LibrarySync.shouldLoadRemote(local: local, remote: older, localIsEmpty: false))
        XCTAssertFalse(LibrarySync.shouldLoadRemote(local: local, remote: same, localIsEmpty: false))
        XCTAssertTrue(LibrarySync.shouldLoadRemote(local: local, remote: newer, localIsEmpty: false))
        XCTAssertTrue(LibrarySync.shouldLoadRemote(local: local, remote: older, localIsEmpty: true))
        XCTAssertTrue(LibrarySync.shouldLoadRemote(local: SSDLibraryFile(), remote: older, localIsEmpty: true))
        XCTAssertTrue(LibrarySync.isEmpty(SSDLibraryFile()))
        XCTAssertFalse(LibrarySync.isEmpty(local))

        // 실제 파일 읽기/쓰기 (SSD 루트의 SSDAudio_library.json, 숨김 파일 아님)
        let syncDir = try makeTempDirectory(prefix: "LibrarySync")
        defer { try? FileManager.default.removeItem(at: syncDir) }
        XCTAssertNil(LibrarySync.read(from: syncDir))
        XCTAssertTrue(LibrarySync.write(merged, to: syncDir))
        let fileURL = syncDir.appendingPathComponent("SSDAudio_library.json")
        XCTAssertTrue(FileManager.default.fileExists(atPath: fileURL.path))
        XCTAssertFalse(fileURL.lastPathComponent.hasPrefix("."))
        let readBack = try XCTUnwrap(LibrarySync.read(from: syncDir))
        XCTAssertEqual(readBack, merged)
    }

    // MARK: - 라이브러리 정리 도우미 (중복 곡 · 통계 · 10만 곡 성능)

    func testLibraryAnalyzerDuplicatesStatsAnd100kPerformance() {
        XCTAssertEqual(LibraryAnalyzer.normalizeTitle("01. Love Me - Remaster"), "01lovemeremaster")
        XCTAssertEqual(LibraryAnalyzer.normalizeTitle("  봄 날! "), "봄날")
        XCTAssertEqual(LibraryAnalyzer.normalizeTitle("TRACK__2"), "track2")
        XCTAssertEqual(LibraryAnalyzer.normalizeTitle(" ... "), "")

        let rootPath = "/tmp/SSDAudioAnalyzerSSD"
        func track(_ rel: String, folder: String, artist: String? = nil, lrc: Bool = false, title: String? = nil) -> TrackItem {
            let fileName = (rel as NSString).lastPathComponent
            let base = title ?? (fileName as NSString).deletingPathExtension
            return TrackItem(
                id: rel,
                fileURL: URL(fileURLWithPath: rootPath + "/" + rel),
                name: fileName,
                title: base,
                folderPath: folder,
                ext: (fileName as NSString).pathExtension.uppercased(),
                lrcURL: lrc ? URL(fileURLWithPath: rootPath + "/" + rel + ".lrc") : nil,
                lrcLines: [],
                artist: artist
            )
        }

        let tracks = [
            track("A/Love Me.mp3", folder: "A", artist: "IU", lrc: true),
            track("B/LOVE ME.flac", folder: "B", artist: nil, lrc: false),
            track("C/love me (Remaster).wav", folder: "C", artist: "IU", lrc: true),
            track("A/Unique1.mp3", folder: "A", artist: "BTS", lrc: true),
            track("A/Unique2.flac", folder: "A", artist: "BTS", lrc: false),
            track("D/봄날.mp3", folder: "D", artist: "BTS", lrc: true),
            track("E/봄 날!.m4a", folder: "E", artist: "BTS", lrc: true),
            track("A/Unique3.mp3", folder: "A", artist: "BTS", lrc: true)
        ]
        let analysis = LibraryAnalyzer.analyze(tracks: tracks, skippedCount: 2)
        XCTAssertEqual(analysis.totalTracks, 8)
        XCTAssertEqual(analysis.totalDuplicateGroups, 2)
        XCTAssertEqual(analysis.totalDuplicateTracks, 4)
        XCTAssertEqual(analysis.duplicateGroups.count, 2)
        let love = analysis.duplicateGroups.first { $0.normalizedTitle == "loveme" }
        XCTAssertEqual(love?.count, 2)
        XCTAssertEqual(love?.tracks.map { $0.folderPath }, ["A", "B"])
        XCTAssertEqual(love?.tracks.map { $0.ext }, ["MP3", "FLAC"])
        let spring = analysis.duplicateGroups.first { $0.normalizedTitle == "봄날" }
        XCTAssertEqual(spring?.tracks.map { $0.id }, ["D/봄날.mp3", "E/봄 날!.m4a"])
        XCTAssertEqual(analysis.noLyricsCount, 2)
        XCTAssertEqual(analysis.noArtistCount, 1)
        XCTAssertEqual(analysis.skippedCount, 2)

        // 상위 100그룹 제한 + 전체 건수 표기
        var many: [TrackItem] = []
        for i in 0..<150 {
            many.append(track("G\(i)/dup\(i).mp3", folder: "G\(i)"))
            many.append(track("H\(i)/DUP \(i).flac", folder: "H\(i)"))
        }
        let limited = LibraryAnalyzer.analyze(tracks: many)
        XCTAssertEqual(limited.totalDuplicateGroups, 150)
        XCTAssertEqual(limited.totalDuplicateTracks, 300)
        XCTAssertEqual(limited.duplicateGroups.count, 100)
        XCTAssertEqual(LibraryAnalyzer.analyze(tracks: many, maxGroups: 10).duplicateGroups.count, 10)

        // 10만 곡 O(N) 성능
        let total = 100_000
        var big: [TrackItem] = []
        big.reserveCapacity(total)
        for i in 0..<total {
            let folder = "장르\(i % 10)/아티스트\(i % 100)"
            let title = i < 98_000 ? "Song \(i % 4900)" : "Unique \(i)"
            let rel = folder + "/" + title + ".mp3"
            big.append(TrackItem(
                id: rel,
                fileURL: URL(fileURLWithPath: rootPath + "/" + rel),
                name: title + ".mp3",
                title: title,
                folderPath: folder,
                ext: "MP3",
                lrcURL: (i % 5 == 0) ? URL(fileURLWithPath: rootPath + "/" + folder + "/" + title + ".lrc") : nil,
                lrcLines: [],
                artist: (i % 3 == 0) ? nil : "Artist \(i % 100)"
            ))
        }
        let start = CFAbsoluteTimeGetCurrent()
        let bigResult = LibraryAnalyzer.analyze(tracks: big, skippedCount: 7)
        let elapsed = CFAbsoluteTimeGetCurrent() - start
        XCTAssertEqual(bigResult.totalTracks, total)
        XCTAssertEqual(bigResult.totalDuplicateGroups, 4_900)
        XCTAssertEqual(bigResult.totalDuplicateTracks, 98_000)
        XCTAssertEqual(bigResult.duplicateGroups.count, 100)
        XCTAssertEqual(bigResult.duplicateGroups.first?.count, 20)
        XCTAssertEqual(bigResult.noLyricsCount, 80_000)
        XCTAssertEqual(bigResult.noArtistCount, 33_334)
        XCTAssertEqual(bigResult.skippedCount, 7)
        print("[100k-analyzer-ios] elapsed=\(elapsed)s groups=\(bigResult.totalDuplicateGroups)")
        XCTAssertLessThan(elapsed, 1.5, "LibraryAnalyzer too slow: \(elapsed)s")
    }

    // MARK: - 스마트 믹스 조건 필터 · 크로스페이드 엔벨로프

    func testSmartMixFiltersAndCrossfadeEnvelope() {
        let rootPath = "/tmp/SSDAudioSmartMixSSD"
        func track(_ rel: String, artist: String? = nil, lrc: Bool = false) -> TrackItem {
            let fileName = (rel as NSString).lastPathComponent
            return TrackItem(
                id: rel,
                fileURL: URL(fileURLWithPath: rootPath + "/" + rel),
                name: fileName,
                title: (fileName as NSString).deletingPathExtension,
                folderPath: "A",
                ext: (fileName as NSString).pathExtension.uppercased(),
                lrcURL: lrc ? URL(fileURLWithPath: rootPath + "/" + rel + ".lrc") : nil,
                lrcLines: [],
                artist: artist
            )
        }
        let tracks = [
            track("A/1.flac", artist: "IU", lrc: true),
            track("A/2.wav", artist: nil, lrc: false),
            track("A/3.mp3", artist: "BTS", lrc: true),
            track("A/4.m4a", artist: "  ", lrc: false),
            track("A/5.FLAC", artist: "IU", lrc: false),
            track("A/6.Mp3", artist: "IU", lrc: true)
        ]
        XCTAssertEqual(SmartMix.filter(tracks, .all).map { $0.id }, tracks.map { $0.id })
        XCTAssertEqual(SmartMix.filter(tracks, .lossless).map { $0.id }, ["A/1.flac", "A/2.wav", "A/5.FLAC"])
        XCTAssertEqual(SmartMix.filter(tracks, .hasLyrics).map { $0.id }, ["A/1.flac", "A/3.mp3", "A/6.Mp3"])
        XCTAssertEqual(SmartMix.filter(tracks, .hasArtist).map { $0.id }, ["A/1.flac", "A/3.mp3", "A/5.FLAC", "A/6.Mp3"])
        XCTAssertEqual(SmartMix.filter(tracks, .mp3).map { $0.id }, ["A/3.mp3", "A/6.Mp3"])
        XCTAssertEqual(SmartMix.filter(tracks, .flac).map { $0.id }, ["A/1.flac", "A/5.FLAC"])
        XCTAssertEqual(SmartMix.filter(tracks, .m4a).map { $0.id }, ["A/4.m4a"])
        for f in SmartMixFilter.allCases {
            XCTAssertEqual(SmartMix.filter(tracks, f).count, SmartMix.count(tracks, f))
        }

        // 10만 곡 필터 성능
        let exts = ["FLAC", "WAV", "MP3", "M4A", "AAC"]
        var big: [TrackItem] = []
        big.reserveCapacity(100_000)
        for i in 0..<100_000 {
            let ext = exts[i % exts.count]
            let rel = "F\(i % 50)/T\(i).\(ext.lowercased())"
            big.append(TrackItem(
                id: rel,
                fileURL: URL(fileURLWithPath: rootPath + "/" + rel),
                name: "T\(i).\(ext.lowercased())",
                title: "T\(i)",
                folderPath: "F\(i % 50)",
                ext: ext,
                lrcURL: (i % 4 == 0) ? URL(fileURLWithPath: rootPath + "/" + rel + ".lrc") : nil,
                lrcLines: [],
                artist: (i % 2 == 0) ? "Artist \(i % 10)" : nil
            ))
        }
        let start = CFAbsoluteTimeGetCurrent()
        let lossless = SmartMix.filter(big, .lossless)
        let lyrics = SmartMix.filter(big, .hasLyrics)
        let flac = SmartMix.filter(big, .flac)
        let elapsed = CFAbsoluteTimeGetCurrent() - start
        XCTAssertEqual(lossless.count, 40_000)
        XCTAssertEqual(lyrics.count, 25_000)
        XCTAssertEqual(flac.count, 20_000)
        XCTAssertLessThan(elapsed, 1.0, "SmartMix too slow: \(elapsed)s")

        // 크로스페이드 엔벨로프
        XCTAssertEqual(Crossfade.validSeconds, [0, 2, 4, 6])
        XCTAssertEqual(Crossfade.normalizeSeconds(4), 4)
        XCTAssertEqual(Crossfade.normalizeSeconds(3), 0)
        XCTAssertEqual(Crossfade.normalizeSeconds(-2), 0)
        XCTAssertEqual(Crossfade.fadeOut(remaining: 2, duration: 2), 1, accuracy: 0.0001)
        XCTAssertEqual(Crossfade.fadeOut(remaining: 1, duration: 2), 0.5, accuracy: 0.0001)
        XCTAssertEqual(Crossfade.fadeOut(remaining: 0, duration: 2), 0, accuracy: 0.0001)
        XCTAssertEqual(Crossfade.fadeOut(remaining: 5, duration: 2), 1, accuracy: 0.0001)
        XCTAssertEqual(Crossfade.fadeOut(remaining: 0.1, duration: 0), 1, accuracy: 0.0001)
        XCTAssertEqual(Crossfade.fadeIn(elapsed: 0, duration: 2), 0, accuracy: 0.0001)
        XCTAssertEqual(Crossfade.fadeIn(elapsed: 1, duration: 2), 0.5, accuracy: 0.0001)
        XCTAssertEqual(Crossfade.fadeIn(elapsed: 2, duration: 2), 1, accuracy: 0.0001)
        XCTAssertEqual(Crossfade.fadeIn(elapsed: 10, duration: 2), 1, accuracy: 0.0001)
        XCTAssertEqual(Crossfade.effectiveVolume(base: 0.9, fadeIn: 1, fadeOut: 0.5), 0.45, accuracy: 0.0001)
        XCTAssertEqual(Crossfade.effectiveVolume(base: 1.0, fadeIn: 0.2, fadeOut: 0.5), 0.2, accuracy: 0.0001)
        XCTAssertEqual(Crossfade.effectiveVolume(base: 0.9), 0.9, accuracy: 0.0001)
    }

    // MARK: - 재생 설정 저장 (음량 평준화 · 크로스페이드)

    @MainActor
    func testPlaybackSettingsPersistInUserDefaults() async {
        let defaults = UserDefaults.standard
        let origNormalize = defaults.object(forKey: AudioPlayerStore.normalizeVolumeKey)
        let origCrossfade = defaults.object(forKey: AudioPlayerStore.crossfadeSecondsKey)
        defer {
            if let origNormalize { defaults.set(origNormalize, forKey: AudioPlayerStore.normalizeVolumeKey) }
            else { defaults.removeObject(forKey: AudioPlayerStore.normalizeVolumeKey) }
            if let origCrossfade { defaults.set(origCrossfade, forKey: AudioPlayerStore.crossfadeSecondsKey) }
            else { defaults.removeObject(forKey: AudioPlayerStore.crossfadeSecondsKey) }
        }

        let store = AudioPlayerStore()
        store.setNormalizeVolume(true)
        store.setCrossfadeSeconds(4)
        XCTAssertTrue(store.normalizeVolume)
        XCTAssertEqual(store.crossfadeSeconds, 4)
        XCTAssertEqual(store.baseVolume, 0.90, accuracy: 0.0001)

        let reloaded = AudioPlayerStore()
        XCTAssertTrue(reloaded.normalizeVolume)
        XCTAssertEqual(reloaded.crossfadeSeconds, 4)
        XCTAssertEqual(reloaded.baseVolume, 0.90, accuracy: 0.0001)

        // 허용되지 않은 값(3초)은 끔(0)으로 저장, 끄면 기본 볼륨 1.0
        store.setCrossfadeSeconds(3)
        XCTAssertEqual(store.crossfadeSeconds, 0)
        store.setNormalizeVolume(false)
        XCTAssertEqual(store.baseVolume, 1.0, accuracy: 0.0001)
        let reloadedOff = AudioPlayerStore()
        XCTAssertFalse(reloadedOff.normalizeVolume)
        XCTAssertEqual(reloadedOff.crossfadeSeconds, 0)
        XCTAssertEqual(reloadedOff.baseVolume, 1.0, accuracy: 0.0001)
    }

    // MARK: - SSD 공용 라이브러리 인덱스 (SSDAudio_index.json)

    func testSSDIndexJSONFormatAndCrossPlatformCompat() throws {
        let file = SSDIndexFile(
            version: 1,
            updatedAt: 1_790_000_000.5,
            tracks: [
                SSDIndexTrack(
                    id: "가요/ㄱ/김광석/서른즈음에.mp3",
                    name: "서른즈음에.mp3",
                    title: "서른즈음에",
                    artist: "김광석",
                    ext: "MP3",
                    folderPath: "가요/ㄱ/김광석",
                    hasLrc: true,
                    lrcPath: "가요/ㄱ/김광석/서른즈음에.lrc"
                ),
                SSDIndexTrack(
                    id: "Pop/BTS - Dynamite.flac",
                    name: "BTS - Dynamite.flac",
                    title: "BTS - Dynamite",
                    artist: nil,
                    ext: "FLAC",
                    folderPath: "Pop",
                    hasLrc: false,
                    lrcPath: nil
                )
            ],
            skippedFiles: ["가요/손상된 파일.mp3"],
            folderMtimes: ["루트": 1_790_000_000.25, "가요/ㄱ/김광석": 1_789_999_000.5]
        )
        let data = try XCTUnwrap(SSDIndexSync.encode(file))
        let root = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])

        // Android kotlinx.serialization `SsdIndexFile` 과 100% 호환되는 키 이름/타입
        XCTAssertEqual(root["version"] as? Int, 1)
        XCTAssertEqual(root["updatedAt"] as? Double ?? -1, 1_790_000_000.5, accuracy: 0.0001)
        let tracks = try XCTUnwrap(root["tracks"] as? [[String: Any]])
        XCTAssertEqual(tracks.count, 2)
        XCTAssertEqual(tracks[0]["id"] as? String, "가요/ㄱ/김광석/서른즈음에.mp3")
        XCTAssertEqual(tracks[0]["name"] as? String, "서른즈음에.mp3")
        XCTAssertEqual(tracks[0]["title"] as? String, "서른즈음에")
        XCTAssertEqual(tracks[0]["artist"] as? String, "김광석")
        XCTAssertEqual(tracks[0]["ext"] as? String, "MP3")
        XCTAssertEqual(tracks[0]["folderPath"] as? String, "가요/ㄱ/김광석")
        XCTAssertEqual(tracks[0]["hasLrc"] as? Bool, true)
        XCTAssertEqual(tracks[0]["lrcPath"] as? String, "가요/ㄱ/김광석/서른즈음에.lrc")
        XCTAssertEqual(tracks[1]["id"] as? String, "Pop/BTS - Dynamite.flac")
        XCTAssertEqual(tracks[1]["hasLrc"] as? Bool, false)
        // 값이 없는 선택 필드(artist, lrcPath)는 JSON 에서 생략된다.
        XCTAssertNil(tracks[1]["artist"])
        XCTAssertNil(tracks[1]["lrcPath"])
        XCTAssertEqual(root["skippedFiles"] as? [String], ["가요/손상된 파일.mp3"])
        let mtimes = try XCTUnwrap(root["folderMtimes"] as? [String: Any])
        XCTAssertEqual(mtimes.count, 2)

        // 라운드트립
        let decoded = try XCTUnwrap(SSDIndexSync.decode(data))
        XCTAssertEqual(decoded, file)

        // Android(kotlinx.serialization) 이 쓴 것과 같은 JSON (키 순서·선택 필드 생략)
        let androidJSON = """
        {"version":1,"updatedAt":1790000123.25,"tracks":[{"id":"가요/ㄱ/김광석/서른즈음에.mp3","name":"서른즈음에.mp3","title":"서른즈음에","artist":"김광석","ext":"MP3","folderPath":"가요/ㄱ/김광석","hasLrc":true,"lrcPath":"가요/ㄱ/김광석/서른즈음에.lrc"},{"id":"Pop/BTS - Dynamite.flac","name":"BTS - Dynamite.flac","title":"BTS - Dynamite","ext":"FLAC","folderPath":"Pop","hasLrc":false}],"skippedFiles":["가요/손상된 파일.mp3"],"folderMtimes":{"루트":1790000000.5,"가요/ㄱ/김광석":1789999000.25}}
        """
        let fromAndroid = try XCTUnwrap(SSDIndexSync.decode(androidJSON))
        XCTAssertEqual(fromAndroid.version, 1)
        XCTAssertEqual(fromAndroid.updatedAt, 1_790_000_123.25, accuracy: 0.0001)
        XCTAssertEqual(fromAndroid.tracks.count, 2)
        XCTAssertEqual(fromAndroid.tracks[0].artist, "김광석")
        XCTAssertTrue(fromAndroid.tracks[0].hasLrc)
        XCTAssertEqual(fromAndroid.tracks[0].lrcPath, "가요/ㄱ/김광석/서른즈음에.lrc")
        XCTAssertNil(fromAndroid.tracks[1].artist)
        XCTAssertFalse(fromAndroid.tracks[1].hasLrc)
        XCTAssertNil(fromAndroid.tracks[1].lrcPath)
        XCTAssertEqual(fromAndroid.skippedFiles, ["가요/손상된 파일.mp3"])
        XCTAssertEqual(fromAndroid.folderMtimes["루트"] ?? -1, 1_790_000_000.5, accuracy: 0.0001)

        // 필드가 빠진 최소 JSON 도 기본값으로 디코딩된다. (hasLrc 가 없으면 lrcPath 유무로 판단)
        let minimal = try XCTUnwrap(SSDIndexSync.decode("{}"))
        XCTAssertEqual(minimal.version, 1)
        XCTAssertEqual(minimal.updatedAt, 0, accuracy: 0)
        XCTAssertTrue(minimal.tracks.isEmpty)
        XCTAssertTrue(minimal.skippedFiles.isEmpty)
        XCTAssertTrue(minimal.folderMtimes.isEmpty)
        let lrcOnly = try XCTUnwrap(SSDIndexSync.decode("{\"tracks\":[{\"id\":\"A/a.mp3\",\"lrcPath\":\"A/a.lrc\"}]}"))
        XCTAssertEqual(lrcOnly.tracks.count, 1)
        XCTAssertTrue(lrcOnly.tracks[0].hasLrc)
        XCTAssertEqual(lrcOnly.tracks[0].lrcPath, "A/a.lrc")
        XCTAssertEqual(lrcOnly.tracks[0].folderPath, "루트")
        XCTAssertNil(SSDIndexSync.decode("not json"))
        XCTAssertNil(SSDIndexSync.decode("   "))
    }

    func testSSDIndexRestoreTracksFolderTreeArtistsAndCache() throws {
        let root = try makeTempDirectory(prefix: "SSDIndexRestore")
        defer { try? FileManager.default.removeItem(at: root) }

        let index = SSDIndexFile(
            version: 1,
            updatedAt: 1_790_000_000,
            tracks: [
                SSDIndexTrack(
                    id: "가요/ㄱ/김광석/서른즈음에.mp3",
                    name: "서른즈음에.mp3",
                    title: "서른즈음에",
                    artist: "김광석",
                    ext: "MP3",
                    folderPath: "가요/ㄱ/김광석",
                    hasLrc: true,
                    lrcPath: "가요/ㄱ/김광석/서른즈음에.lrc"
                ),
                SSDIndexTrack(
                    id: "가요/ㄱ/김광석/먼지가 되어.flac",
                    name: "먼지가 되어.flac",
                    title: "먼지가 되어",
                    artist: nil,
                    ext: "FLAC",
                    folderPath: "가요/ㄱ/김광석",
                    hasLrc: false,
                    lrcPath: nil
                ),
                SSDIndexTrack(
                    id: "Pop/BTS - Dynamite.m4a",
                    name: "BTS - Dynamite.m4a",
                    title: "BTS - Dynamite",
                    artist: "BTS",
                    ext: "M4A",
                    folderPath: "Pop",
                    hasLrc: true,
                    lrcPath: "Pop/BTS - Dynamite.lrc"
                ),
                SSDIndexTrack(
                    id: "루트곡.mp3",
                    name: "루트곡.mp3",
                    title: "루트곡",
                    artist: nil,
                    ext: "MP3",
                    folderPath: "루트",
                    hasLrc: false,
                    lrcPath: nil
                )
            ],
            skippedFiles: ["Pop/0바이트.mp3"],
            folderMtimes: ["루트": 1_790_000_000, "가요/ㄱ/김광석": 1_789_999_000]
        )

        // 1) 상대 경로 + rootURL 로 실제 파일 URL/TrackItem 복원
        let tracks = SSDIndexSync.restoreTracks(index, rootURL: root)
        XCTAssertEqual(tracks.count, 4)
        XCTAssertEqual(tracks.map { $0.id }, index.tracks.map { $0.id })
        XCTAssertEqual(
            tracks[0].fileURL.standardizedFileURL.path,
            root.appendingPathComponent("가요/ㄱ/김광석/서른즈음에.mp3").standardizedFileURL.path
        )
        XCTAssertEqual(
            tracks[0].lrcURL?.standardizedFileURL.path,
            root.appendingPathComponent("가요/ㄱ/김광석/서른즈음에.lrc").standardizedFileURL.path
        )
        XCTAssertNil(tracks[1].lrcURL)
        XCTAssertEqual(tracks[0].artist, "김광석")
        XCTAssertNil(tracks[1].artist)
        XCTAssertEqual(tracks[2].folderPath, "Pop")
        XCTAssertEqual(tracks[2].ext, "M4A")
        XCTAssertEqual(tracks[3].folderPath, "루트")

        // 2) 폴더 트리 · 가수 인덱스 · 로컬 캐시용 메타데이터 복원
        let restored = AudioPlayerStore.buildLibrary(fromSSDIndex: index, rootURL: root)
        XCTAssertEqual(restored.tracks.count, 4)
        XCTAssertEqual(restored.prepared.tracksById.count, 4)
        XCTAssertEqual(restored.prepared.trackIdsByFolder["가요/ㄱ/김광석"]?.count, 2)
        XCTAssertEqual(restored.prepared.trackIdsByFolder["Pop"]?.count, 1)
        XCTAssertEqual(restored.prepared.trackIdsByFolder["루트"]?.count, 1)

        let tree = restored.prepared.folderTree
        XCTAssertEqual(tree.count, 2)
        let korean = try XCTUnwrap(tree.first { $0.path == "가요" })
        XCTAssertEqual(korean.trackCount, 2)
        XCTAssertEqual(korean.directTrackCount, 0)
        let genre = try XCTUnwrap(korean.children.first)
        XCTAssertEqual(genre.path, "가요/ㄱ")
        XCTAssertEqual(genre.name, "ㄱ")
        XCTAssertEqual(genre.trackCount, 2)
        XCTAssertEqual(genre.directTrackCount, 0)
        let gwangseok = try XCTUnwrap(genre.children.first)
        XCTAssertEqual(gwangseok.path, "가요/ㄱ/김광석")
        XCTAssertEqual(gwangseok.name, "김광석")
        XCTAssertEqual(gwangseok.trackCount, 2)
        XCTAssertEqual(gwangseok.directTrackCount, 2)
        // 루트 직속 곡은 합성 폴더 노드를 만들지 않는다.
        XCTAssertNil(tree.first { $0.path == "루트" })

        // 가수 인덱스: artist 가 있는 곡만 가수별로 묶인다.
        XCTAssertEqual(restored.prepared.artistNameByKey["김광석"], "김광석")
        XCTAssertEqual(AudioPlayerStore.artistKey("BTS"), "bts")
        XCTAssertEqual(restored.prepared.tracksByArtistKey["김광석"]?.count, 1)
        XCTAssertEqual(restored.prepared.tracksByArtistKey["bts"]?.count, 1)
        XCTAssertEqual(restored.checkedIds, ["가요/ㄱ/김광석/서른즈음에.mp3", "Pop/BTS - Dynamite.m4a"])

        // 로컬 인덱스 캐시 메타데이터
        XCTAssertEqual(restored.cachedTracks.count, 4)
        XCTAssertEqual(restored.cachedTracks[0].lrcRelPath, "가요/ㄱ/김광석/서른즈음에.lrc")
        XCTAssertEqual(restored.cachedTracks[0].artistChecked, true)
        XCTAssertNil(restored.cachedTracks[1].lrcRelPath)
        XCTAssertNil(restored.cachedTracks[1].artistChecked)
        XCTAssertEqual(restored.cachedTracks[2].title, "BTS - Dynamite")
        // 복원한 캐시는 그대로 로컬 캐시 파일로 저장·재로딩할 수 있다.
        AudioPlayerStore.saveIndexCache(
            restored.cachedTracks,
            rootPath: root.path,
            rootName: root.lastPathComponent,
            skippedFiles: restored.skipped,
            folderMtimes: restored.folderMtimes
        )
        let cache = try XCTUnwrap(AudioPlayerStore.loadIndexCache(rootURL: root))
        XCTAssertEqual(cache.tracks.count, 4)
        XCTAssertEqual(cache.tracks[0].lrcRelPath, "가요/ㄱ/김광석/서른즈음에.lrc")
        XCTAssertEqual(cache.folderMtimes?["가요/ㄱ/김광석"] ?? -1, 1_789_999_000, accuracy: 0.0001)
        XCTAssertEqual(cache.skippedFiles?.first?.path, "Pop/0바이트.mp3")

        // 불량 파일(경로 문자열)은 기본 사유와 함께 복원된다.
        XCTAssertEqual(restored.skipped.map { $0.path }, ["Pop/0바이트.mp3"])
        XCTAssertEqual(restored.skipped.first?.reason, SSDIndexSync.skippedReasonFromIndex)
        XCTAssertEqual(restored.folderMtimes["루트"] ?? -1, 1_790_000_000, accuracy: 0.0001)
    }

    func testSSDIndexWriteReadAndMakeFileFromTracks() throws {
        let root = try makeTempDirectory(prefix: "SSDIndexFile")
        defer { try? FileManager.default.removeItem(at: root) }
        let outside = try makeTempDirectory(prefix: "SSDIndexOutside")
        defer { try? FileManager.default.removeItem(at: outside) }

        func track(_ rel: String, folder: String, artist: String? = nil, lrcRel: String? = nil) -> TrackItem {
            let name = (rel as NSString).lastPathComponent
            let base = (name as NSString).deletingPathExtension
            let ext = (name as NSString).pathExtension.uppercased()
            var lrcURL: URL? = nil
            if let lrcRel {
                lrcURL = root.appendingPathComponent(lrcRel)
            }
            return TrackItem(
                id: rel,
                fileURL: root.appendingPathComponent(rel),
                name: name,
                title: base,
                folderPath: folder,
                ext: ext,
                lrcURL: lrcURL,
                lrcLines: [],
                artist: artist
            )
        }

        let tracks = [
            track("가요/ㄱ/김광석/서른즈음에.mp3", folder: "가요/ㄱ/김광석", artist: "김광석", lrcRel: "가요/ㄱ/김광석/서른즈음에.lrc"),
            track("가요/ㄱ/김광석/먼지가 되어.flac", folder: "가요/ㄱ/김광석"),
            track("Pop/BTS - Dynamite.m4a", folder: "Pop", artist: "BTS"),
            track("루트곡.mp3", folder: "루트")
        ]
        let skipped = [
            SkippedFile(path: "Pop/0바이트.mp3", reason: "0바이트 파일"),
            SkippedFile(path: "Pop/링크.mp3", reason: "심볼릭 링크")
        ]
        let mtimes: [String: Double] = ["루트": 1_790_000_000.5, "Pop": 1_789_999_000.25]
        let file = SSDIndexSync.makeFile(
            tracks: tracks,
            skipped: skipped,
            folderMtimes: mtimes,
            rootPath: root.path,
            updatedAt: 1_790_000_001.0
        )
        XCTAssertEqual(file.version, 1)
        XCTAssertEqual(file.updatedAt, 1_790_000_001.0, accuracy: 0)
        XCTAssertEqual(file.tracks.count, 4)
        XCTAssertEqual(file.tracks[0].id, "가요/ㄱ/김광석/서른즈음에.mp3")
        XCTAssertEqual(file.tracks[0].folderPath, "가요/ㄱ/김광석")
        XCTAssertEqual(file.tracks[0].ext, "MP3")
        XCTAssertEqual(file.tracks[0].artist, "김광석")
        XCTAssertTrue(file.tracks[0].hasLrc)
        XCTAssertEqual(file.tracks[0].lrcPath, "가요/ㄱ/김광석/서른즈음에.lrc")
        XCTAssertFalse(file.tracks[1].hasLrc)
        XCTAssertNil(file.tracks[1].lrcPath)
        XCTAssertFalse(file.tracks[2].hasLrc)
        XCTAssertEqual(file.tracks[3].folderPath, "루트")
        XCTAssertEqual(file.skippedFiles, ["Pop/0바이트.mp3", "Pop/링크.mp3"])
        XCTAssertEqual(file.folderMtimes["Pop"] ?? -1, 1_789_999_000.25, accuracy: 0.0001)

        // SSD 루트 밖의 lrcURL 은 상대 경로를 만들 수 없으므로 hasLrc=false 로 기록된다.
        var outsideTrack = tracks[1]
        outsideTrack.lrcURL = outside.appendingPathComponent("먼지가 되어.lrc")
        let fileOutside = SSDIndexSync.makeFile(
            tracks: [outsideTrack], skipped: [], folderMtimes: [:], rootPath: root.path, updatedAt: 1
        )
        XCTAssertFalse(fileOutside.tracks[0].hasLrc)
        XCTAssertNil(fileOutside.tracks[0].lrcPath)

        // 실제 파일 쓰기/읽기 (SSD 루트의 SSDAudio_index.json, 숨김 파일 아님)
        XCTAssertNil(SSDIndexSync.read(from: root))
        XCTAssertTrue(SSDIndexSync.write(file, to: root))
        let fileURL = root.appendingPathComponent("SSDAudio_index.json")
        XCTAssertTrue(FileManager.default.fileExists(atPath: fileURL.path))
        XCTAssertFalse(fileURL.lastPathComponent.hasPrefix("."))
        let readBack = try XCTUnwrap(SSDIndexSync.read(from: root))
        XCTAssertEqual(readBack, file)

        // 파일에서 복원한 TrackItem 의 URL 은 원래 경로와 같아 바로 재생·가사 로드가 가능하다.
        let restored = SSDIndexSync.restoreTracks(readBack, rootURL: root)
        XCTAssertEqual(restored[0].fileURL.standardizedFileURL.path, tracks[0].fileURL.standardizedFileURL.path)
        XCTAssertEqual(restored[0].lrcURL?.standardizedFileURL.path, tracks[0].lrcURL?.standardizedFileURL.path)
        XCTAssertNil(restored[1].lrcURL)
    }
}
