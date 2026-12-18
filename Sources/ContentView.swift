import SwiftUI
import UIKit

// MARK: - Hi-Fi 오디오 기기 스타일 팔레트 (메탈릭 다크 · 샴페인 골드)

enum HifiTheme {
    static let background = Color(red: 0x12 / 255, green: 0x12 / 255, blue: 0x14 / 255)  // 딥 매트 차콜 #121214
    static let gunmetal = Color(red: 0x1A / 255, green: 0x1B / 255, blue: 0x1E / 255)    // 건메탈 #1A1B1E
    static let brushed = Color(red: 0x22 / 255, green: 0x23 / 255, blue: 0x28 / 255)     // 브러시드 다크 그레이 #222328
    static let border = Color(red: 0x33 / 255, green: 0x35 / 255, blue: 0x3C / 255)      // 메탈릭 보더 #33353C
    static let gold = Color(red: 0xD4 / 255, green: 0xAF / 255, blue: 0x37 / 255)        // 샴페인 골드 #D4AF37
    static let champagne = Color(red: 0xC9 / 255, green: 0xA9 / 255, blue: 0x6E / 255)   // 샴페인 소프트 #C9A96E
    static let ivory = Color(red: 0xF2 / 255, green: 0xEF / 255, blue: 0xE9 / 255)       // 실버/아이보리 #F2EFE9
    static let muted = Color(red: 0x9A / 255, green: 0x9C / 255, blue: 0xA2 / 255)       // 보조 텍스트 #9A9CA2
    static let silver = Color(red: 0xB8 / 255, green: 0xBA / 255, blue: 0xC0 / 255)      // 실버 포인트
    static let roseGold = Color(red: 0xD9 / 255, green: 0xA0 / 255, blue: 0x7A / 255)    // 웜 로즈골드
    static let goldDim = Color(red: 0x3A / 255, green: 0x32 / 255, blue: 0x22 / 255)     // 골드 뱃지 배경
    static let goldGradient = LinearGradient(
        colors: [gold, border, champagne, border, gold],
        startPoint: .topLeading,
        endPoint: .bottomTrailing
    )
}

struct ContentView: View {
    @EnvironmentObject private var store: AudioPlayerStore
    @State private var showFolderPicker = false
    @State private var showNewPlaylistAlert = false
    @State private var newPlaylistName = ""
    @State private var playlistTargetTrack: TrackItem?
    @State private var showSkippedFiles = false
    @State private var showDriveMode = false
    @State private var dismissedNoticeCount = 0

    var body: some View {
        VStack(spacing: 0) {
            // 상단 SSD 상태 및 재연결 바 (매트 블랙 + 건메탈 + 샴페인 골드)
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("SSD Audio")
                        .font(.headline)
                        .foregroundColor(HifiTheme.gold)
                    Text(store.statusMessage)
                        .font(.caption2)
                        .foregroundColor(HifiTheme.muted)
                        .lineLimit(1)
                }
                Spacer()
                if !store.skippedFiles.isEmpty {
                    Button {
                        showSkippedFiles = true
                    } label: {
                        Label("불량 \(store.skippedFiles.count)", systemImage: "exclamationmark.triangle.fill")
                            .font(.caption2)
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                    .tint(.orange)
                    .accessibilityLabel("불량 파일 \(store.skippedFiles.count)건 보기")
                }
                if store.isScanning {
                    ProgressView()
                        .controlSize(.small)
                        .tint(HifiTheme.gold)
                }
                Button {
                    store.reconnectSSD()
                } label: {
                    Image(systemName: "arrow.clockwise")
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
                .tint(HifiTheme.champagne)
                .disabled(store.isScanning)
                .accessibilityLabel("재연결")

                // 운전 중 큰 버튼 전용 화면
                Button {
                    showDriveMode = true
                } label: {
                    Text("🚗")
                        .font(.subheadline)
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
                .tint(HifiTheme.champagne)
                .accessibilityLabel("드라이브 모드")

                // 곡을 추가·삭제했을 때만 직접 누르는 전체 재스캔.
                // SSD 루트에 SSDAudio_index.json 이 있으면 평소 연결·재스캔은 인덱스만 읽고,
                // 이 버튼(전체 재스캔)만 폴더 전체를 실제로 다시 읽는다.
                Button {
                    store.rescanSSD(fullScan: true)
                } label: {
                    Text("전체 재스캔")
                        .font(.caption)
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
                .tint(HifiTheme.champagne)
                .disabled(store.connectedRootName == nil || store.isScanning)
                .accessibilityLabel("SSD 전체 재스캔")

                Button("폴더 연결") {
                    showFolderPicker = true
                }
                .buttonStyle(.borderedProminent)
                .tint(HifiTheme.gold)
                .foregroundColor(HifiTheme.background)
                .controlSize(.small)
            }
            .padding(.horizontal)
            .padding(.vertical, 8)
            .background(HifiTheme.brushed)
            .overlay(alignment: .bottom) {
                Rectangle().fill(HifiTheme.border).frame(height: 1)
            }

            // 불량 파일 공지 배너: 스캔·재생 중 불량 파일이 발견되면 눈에 띄게 안내한다.
            if !store.skippedFiles.isEmpty && dismissedNoticeCount != store.skippedFiles.count {
                HStack(spacing: 8) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .foregroundColor(.orange)
                    Text("불량 파일 \(store.skippedFiles.count)건을 건너뛰었습니다")
                        .font(.caption.weight(.semibold))
                        .lineLimit(1)
                    Spacer()
                    Button("경로 확인") {
                        showSkippedFiles = true
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.small)
                    Button {
                        dismissedNoticeCount = store.skippedFiles.count
                    } label: {
                        Image(systemName: "xmark")
                            .font(.caption2)
                    }
                    .buttonStyle(.borderless)
                    .accessibilityLabel("불량 파일 공지 닫기")
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(Color.orange.opacity(0.18))
            }

            // 메인 탭
            TabView {
                FolderBrowserView(onAddPlaylist: { playlistTargetTrack = $0 })
                    .tabItem { Label("폴더", systemImage: "folder.fill") }

                LyricsView()
                    .tabItem { Label("가사", systemImage: "quote.bubble.fill") }

                LibraryView(
                    onCreatePlaylist: { showNewPlaylistAlert = true },
                    onAddPlaylist: { playlistTargetTrack = $0 }
                )
                .tabItem { Label("보관함", systemImage: "heart.fill") }
            }

            // 하단 미니 플레이어
            MiniPlayerBar()
        }
        .background(HifiTheme.background.ignoresSafeArea())
        .tint(HifiTheme.gold)
        .sheet(isPresented: $showFolderPicker) {
            FolderPicker { url in
                store.selectNewSSDFolder(url)
            }
        }
        .sheet(item: $playlistTargetTrack) { track in
            AddToPlaylistSheet(track: track)
        }
        .sheet(isPresented: $showSkippedFiles) {
            SkippedFilesSheet()
        }
        .fullScreenCover(isPresented: $showDriveMode) {
            DriveModeView()
        }
        .alert("새 플레이리스트", isPresented: $showNewPlaylistAlert) {
            TextField("이름 입력", text: $newPlaylistName)
            Button("취소", role: .cancel) { newPlaylistName = "" }
            Button("만들기") {
                store.createPlaylist(name: newPlaylistName)
                newPlaylistName = ""
            }
        }
    }
}

struct FolderBrowserView: View {
    @EnvironmentObject private var store: AudioPlayerStore
    var onAddPlaylist: (TrackItem) -> Void

    @State private var searchText = ""
    @State private var searchResults: [TrackItem] = []
    @State private var searchArtistResults: [ArtistSummary] = []
    @State private var searchFolderResults: [FolderNode] = []
    @State private var searchTruncated = false
    @State private var searchTask: Task<Void, Never>?
    @State private var smartFilter: SmartMixFilter = .lossless
    @State private var smartFilteredTracks: [TrackItem] = []
    @State private var smartCounts: [SmartMixFilter: Int] = [:]
    @State private var smartFilterTask: Task<Void, Never>?

    private let searchLimit = 200
    private let artistSearchLimit = 50
    private let folderSearchLimit = 50

    var body: some View {
        NavigationStack {
            List {
                if store.tracks.isEmpty {
                    Text("오른쪽 위 '폴더 연결' 버튼으로 최초 1회 SSD 음악 폴더를 선택하세요.\n다음 실행부터는 자동으로 연결됩니다.")
                        .font(.footnote)
                        .foregroundColor(HifiTheme.muted)
                        .padding(.vertical, 24)
                } else if isSearching {
                    searchSection
                } else {
                    browseSections
                }
            }
            .scrollContentBackground(.hidden)
            .background(HifiTheme.background)
            .searchable(text: $searchText, placement: .navigationBarDrawer(displayMode: .always), prompt: "가수·폴더·곡 제목 검색")
            .navigationTitle(store.connectedRootName ?? "폴더 탐색")
            .onAppear {
                scheduleSmartFilter()
            }
            .onChange(of: searchText) { newValue in
                scheduleSearch(newValue)
            }
            .onChange(of: smartFilter) { _ in
                scheduleSmartFilter()
            }
            .onChange(of: store.tracks.count) { _ in
                if isSearching {
                    scheduleSearch(searchText)
                }
                scheduleSmartFilter()
            }
            .onDisappear {
                searchTask?.cancel()
                smartFilterTask?.cancel()
            }
        }
    }

    private func scheduleSmartFilter() {
        smartFilterTask?.cancel()
        let snapshot = store.tracks
        let filter = smartFilter
        smartFilterTask = Task { @MainActor in
            let outcome = await Task.detached(priority: .userInitiated) { () -> ([TrackItem], [SmartMixFilter: Int]) in
                let filtered = SmartMix.filter(snapshot, filter)
                var counts: [SmartMixFilter: Int] = [:]
                for f in SmartMixFilter.allCases {
                    counts[f] = SmartMix.count(snapshot, f)
                }
                return (filtered, counts)
            }.value
            guard !Task.isCancelled else { return }
            smartFilteredTracks = outcome.0
            smartCounts = outcome.1
        }
    }

    private var isSearching: Bool {
        !searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    @ViewBuilder
    private var browseSections: some View {
        Section {
            HStack {
                Label("\(store.tracks.count)곡", systemImage: "music.note.list")
                Spacer()
                Text("대분류 \(store.folderTree.count)개")
            }
            .font(.caption)
            .foregroundColor(HifiTheme.muted)

            if !store.tracks.isEmpty {
                PlayShuffleButtons(
                    tracks: store.tracks,
                    onPlayAll: { store.playAllLibrary() },
                    onShufflePlay: { store.shufflePlayLibrary() }
                )
            }
        }

        Section("스마트 믹스") {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(SmartMixFilter.allCases) { f in
                        let selected = smartFilter == f
                        let count = smartCounts[f]
                        Button {
                            smartFilter = f
                        } label: {
                            Text(count != nil ? "\(f.label) \(count!)" : f.label)
                                .font(.caption.weight(selected ? .bold : .regular))
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .background(selected ? HifiTheme.goldDim : HifiTheme.brushed)
                                .foregroundColor(selected ? HifiTheme.gold : HifiTheme.muted)
                                .overlay(
                                    Capsule().stroke(selected ? HifiTheme.gold : HifiTheme.border, lineWidth: 1)
                                )
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.vertical, 2)
            }
            HStack {
                Text("\(smartFilteredTracks.count)곡 선택됨")
                    .font(.caption2)
                    .foregroundColor(HifiTheme.muted)
                Spacer()
            }
            PlayShuffleButtons(tracks: smartFilteredTracks)
        }

        Section("둘러보기") {
            NavigationLink {
                ArtistListView(onAddPlaylist: onAddPlaylist)
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: "music.mic").foregroundColor(HifiTheme.champagne)
                    Text("가수별로 보기")
                    Spacer()
                    Text("\(store.artistSummaries.count)명")
                        .font(.caption)
                        .foregroundColor(HifiTheme.muted)
                }
            }
        }

        Section("폴더 구조") {
            if store.folderTree.isEmpty {
                Text("하위 폴더가 없습니다.")
                    .font(.caption)
                    .foregroundColor(HifiTheme.muted)
            } else {
                ForEach(store.folderTree) { node in
                    FolderNodeRow(node: node, onAddPlaylist: onAddPlaylist)
                }
            }
        }

        let rootTracks = store.rootTracks
        if !rootTracks.isEmpty {
            Section("루트 직속 곡 (\(rootTracks.count))") {
                ForEach(rootTracks) { track in
                    TrackRowView(track: track, queue: rootTracks, onAddPlaylist: onAddPlaylist)
                }
            }
        }
    }

    @ViewBuilder
    private var searchSection: some View {
        // 표시 순서: ① 아티스트(가수) → ② 매칭 폴더 → ③ 곡 제목 검색 결과
        if !searchArtistResults.isEmpty {
            Section("가수 (\(searchArtistResults.count))") {
                ForEach(searchArtistResults) { artist in
                    NavigationLink {
                        ArtistDetailView(artistName: artist.name, onAddPlaylist: onAddPlaylist)
                    } label: {
                        HStack(spacing: 8) {
                            Image(systemName: "person.fill")
                                .foregroundColor(HifiTheme.champagne)
                            Text(artist.name)
                                .lineLimit(1)
                            Spacer()
                            Text("\(artist.trackCount)곡")
                                .font(.caption)
                                .foregroundColor(HifiTheme.muted)
                        }
                    }
                }
            }
        }

        if !searchFolderResults.isEmpty {
            Section("폴더 (\(searchFolderResults.count)개)") {
                ForEach(searchFolderResults) { node in
                    FolderNodeRow(node: node, onAddPlaylist: onAddPlaylist)
                }
            }
        }

        Section {
            if searchResults.isEmpty {
                Text("'\(searchText)' 곡 검색 결과가 없습니다.")
                    .font(.footnote)
                    .foregroundColor(HifiTheme.muted)
                    .padding(.vertical, 12)
            } else {
                ForEach(searchResults) { track in
                    TrackRowView(track: track, queue: searchResults, onAddPlaylist: onAddPlaylist)
                }
            }
        } header: {
            Text("곡 검색 결과 (\(searchResults.count)곡)")
        } footer: {
            if searchTruncated {
                Text("상위 \(searchLimit)곡만 표시합니다. 검색어를 더 입력해 결과를 좁혀보세요.")
            }
        }
    }

    private func scheduleSearch(_ text: String) {
        searchTask?.cancel()
        let query = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !query.isEmpty else {
            searchResults = []
            searchArtistResults = []
            searchFolderResults = []
            searchTruncated = false
            return
        }
        let snapshot = store.tracks
        let artistsSnapshot = store.artistSummaries
        let foldersSnapshot = store.folderTree
        let limit = searchLimit
        let artistLimit = artistSearchLimit
        let folderLimit = folderSearchLimit
        searchTask = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 250_000_000)
            guard !Task.isCancelled else { return }

            let outcome = await Task.detached(priority: .userInitiated) { () -> ([TrackItem], Bool, [ArtistSummary], [FolderNode]) in
                let trackOutcome = AudioPlayerStore.searchTracks(in: snapshot, query: query, limit: limit)
                let artistOutcome = AudioPlayerStore.searchArtists(in: artistsSnapshot, query: query, limit: artistLimit)
                let folderOutcome = AudioPlayerStore.searchFolders(in: foldersSnapshot, query: query, limit: folderLimit)
                return (trackOutcome.matches, trackOutcome.truncated, artistOutcome, folderOutcome)
            }.value

            guard !Task.isCancelled else { return }
            searchResults = outcome.0
            searchTruncated = outcome.1
            searchArtistResults = outcome.2
            searchFolderResults = outcome.3
        }
    }
}

struct FolderNodeRow: View {
    let node: FolderNode
    var onAddPlaylist: (TrackItem) -> Void

    var body: some View {
        NavigationLink {
            FolderDetailView(node: node, onAddPlaylist: onAddPlaylist)
        } label: {
            HStack(spacing: 8) {
                Image(systemName: "folder.fill").foregroundColor(HifiTheme.gold)
                VStack(alignment: .leading, spacing: 1) {
                    Text(node.name)
                        .lineLimit(1)
                    if !node.children.isEmpty {
                        Text("직속 \(node.directTrackCount)곡 · 하위 포함 \(node.trackCount)곡")
                            .font(.caption2)
                            .foregroundColor(HifiTheme.muted)
                            .lineLimit(1)
                    }
                }
                Spacer()
                Text("\(node.trackCount)곡")
                    .font(.caption)
                    .foregroundColor(HifiTheme.muted)
            }
        }
    }
}

struct FolderDetailView: View {
    @EnvironmentObject private var store: AudioPlayerStore
    let node: FolderNode
    var onAddPlaylist: (TrackItem) -> Void

    var body: some View {
        let directTracks = store.tracks(inFolder: node.path)
        let allTracks = store.tracksIncludingSubfolders(inFolder: node.path)
        List {
            Section {
                HStack {
                    Label("직속 \(directTracks.count)곡", systemImage: "music.note")
                    Spacer()
                    Text("하위 포함 \(node.trackCount)곡")
                }
                .font(.caption)
                .foregroundColor(HifiTheme.muted)

                if !allTracks.isEmpty {
                    PlayShuffleButtons(tracks: allTracks)
                }
            }

            if !node.children.isEmpty {
                Section("하위 폴더 (\(node.children.count))") {
                    ForEach(node.children) { child in
                        FolderNodeRow(node: child, onAddPlaylist: onAddPlaylist)
                    }
                }
            }

            Section("곡 (\(directTracks.count))") {
                if directTracks.isEmpty {
                    Text("이 폴더에 직접 들어 있는 곡이 없습니다.")
                        .font(.footnote)
                        .foregroundColor(HifiTheme.muted)
                        .padding(.vertical, 8)
                } else {
                    ForEach(directTracks) { track in
                        TrackRowView(track: track, queue: directTracks, onAddPlaylist: onAddPlaylist)
                    }
                }
            }
        }
        .navigationTitle(node.name)
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct TrackRowView: View {
    @EnvironmentObject private var store: AudioPlayerStore
    let track: TrackItem
    let queue: [TrackItem]
    var onAddPlaylist: (TrackItem) -> Void
    var onMoveUp: (() -> Void)? = nil
    var onMoveDown: (() -> Void)? = nil
    var canMoveUp: Bool = true
    var canMoveDown: Bool = true

    private var trackSubtitle: String {
        if let artist = track.artist, !artist.isEmpty {
            return "\(artist) · \(track.ext) · \(track.folderPath)"
        }
        return "\(track.ext) · \(track.folderPath)"
    }

    var body: some View {
        let isCurrent = store.currentTrack?.id == track.id
        let isFav = store.favorites.contains(track.id)

        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(track.title)
                        .font(.subheadline.weight(isCurrent ? .semibold : .regular))
                        .foregroundColor(isCurrent ? HifiTheme.gold : HifiTheme.ivory)
                        .lineLimit(1)
                    if track.lrcURL != nil {
                        Text("LRC")
                            .font(.system(size: 9, weight: .bold))
                            .padding(.horizontal, 5)
                            .padding(.vertical, 2)
                            .background(HifiTheme.gold.opacity(0.18))
                            .foregroundColor(HifiTheme.gold)
                            .cornerRadius(4)
                    }
                }
                Text(trackSubtitle)
                    .font(.caption2)
                    .foregroundColor(HifiTheme.muted)
                    .lineLimit(1)
            }
            Spacer()
            Button {
                store.toggleFavorite(track.id)
            } label: {
                Image(systemName: isFav ? "heart.fill" : "heart")
                    .foregroundColor(isFav ? HifiTheme.roseGold : HifiTheme.muted)
            }
            .buttonStyle(.borderless)

            if let onMoveUp {
                Button(action: onMoveUp) {
                    Image(systemName: "chevron.up")
                        .font(.caption2.weight(.semibold))
                        .padding(.horizontal, 3)
                }
                .buttonStyle(.borderless)
                .disabled(!canMoveUp)
                .accessibilityLabel("위로 이동")
            }
            if let onMoveDown {
                Button(action: onMoveDown) {
                    Image(systemName: "chevron.down")
                        .font(.caption2.weight(.semibold))
                        .padding(.horizontal, 3)
                }
                .buttonStyle(.borderless)
                .disabled(!canMoveDown)
                .accessibilityLabel("아래로 이동")
            }
            Button {
                onAddPlaylist(track)
            } label: {
                Image(systemName: "plus.circle")
                    .foregroundColor(HifiTheme.muted)
            }
            .buttonStyle(.borderless)
        }
        .contentShape(Rectangle())
        .onTapGesture {
            store.play(track: track, customQueue: queue)
        }
    }
}

struct LyricsView: View {
    @EnvironmentObject private var store: AudioPlayerStore

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if let track = store.currentTrack {
                    // 가사 상단 작은 헤더: 앨범 커버 썸네일 + 곡 정보
                    HStack(spacing: 10) {
                        ArtworkThumbnail(image: store.currentArtwork, size: 44)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(track.title)
                                .font(.subheadline.weight(.semibold))
                                .lineLimit(1)
                            Text(track.artist ?? track.folderPath)
                                .font(.caption2)
                                .foregroundColor(HifiTheme.muted)
                                .lineLimit(1)
                        }
                        Spacer()
                    }
                    .padding(.horizontal, 12)
                    .padding(.top, 8)

                    HStack {
                        Button("-0.5s") { store.nudgeLrcOffset(delta: -0.5) }
                            .buttonStyle(.bordered).controlSize(.small)
                        let offset = store.lrcOffsets[track.id] ?? 0
                        Text(String(format: "싱크 %+.1fs", offset))
                            .font(.caption.monospacedDigit())
                            .foregroundColor(HifiTheme.muted)
                        Button("+0.5s") { store.nudgeLrcOffset(delta: 0.5) }
                            .buttonStyle(.bordered).controlSize(.small)
                    }
                    .padding(.vertical, 8)

                    if track.lrcLines.isEmpty {
                        Spacer()
                        Text("이 곡과 매칭되는 .lrc 가사 파일이 없습니다.")
                            .font(.footnote)
                            .foregroundColor(HifiTheme.muted)
                        Spacer()
                    } else {
                        ScrollViewReader { proxy in
                            ScrollView {
                                LazyVStack(alignment: .leading, spacing: 14) {
                                    ForEach(Array(track.lrcLines.enumerated()), id: \.element.id) { idx, line in
                                        let active = idx == store.activeLyricIndex
                                        Text(line.text)
                                            .font(.system(size: active ? 20 : 17, weight: active ? .bold : .medium))
                                            .foregroundColor(active ? HifiTheme.gold : HifiTheme.muted.opacity(0.65))
                                            .id(idx)
                                            .onTapGesture {
                                                let off = store.lrcOffsets[track.id] ?? 0
                                                store.seek(to: max(0, line.time - off))
                                            }
                                    }
                                }
                                .padding()
                                .padding(.bottom, 80)
                            }
                            .onChange(of: store.activeLyricIndex) { newIdx in
                                if newIdx >= 0 {
                                    withAnimation(.easeInOut(duration: 0.25)) {
                                        proxy.scrollTo(newIdx, anchor: .center)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Spacer()
                    Text("곡을 재생하면 싱크 가사가 표시됩니다.")
                        .font(.footnote)
                        .foregroundColor(HifiTheme.muted)
                    Spacer()
                }
            }
            .navigationTitle(store.currentTrack?.title ?? "가사")
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

struct LibraryView: View {
    @EnvironmentObject private var store: AudioPlayerStore
    var onCreatePlaylist: () -> Void
    var onAddPlaylist: (TrackItem) -> Void

    @State private var showCleanup = false

    private static let syncFormatter: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "ko_KR")
        f.dateFormat = "M월 d일 HH:mm"
        return f
    }()

    /// SSD 인덱스 상태 한 줄 (곡 수 · 시각, 없으면 "없음")
    private var indexSummary: String {
        var parts: [String] = []
        if let count = store.lastIndexTrackCount { parts.append("\(count)곡") }
        if let date = store.lastIndexSaveAt { parts.append(Self.syncFormatter.string(from: date)) }
        return parts.isEmpty ? "없음" : parts.joined(separator: " · ")
    }

    var body: some View {
        NavigationStack {
            List {
                Section("SSD 동기화") {
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Text("SSDAudio_library.json")
                                .font(.caption.monospaced())
                                .foregroundColor(HifiTheme.champagne)
                            Spacer()
                            Text("플레이리스트 · 즐겨찾기")
                                .font(.caption2)
                                .foregroundColor(HifiTheme.muted)
                        }
                        Text("플레이리스트 · 즐겨찾기를 SSD에 저장해 아이폰·안드로이드에서 함께 씁니다.")
                            .font(.caption2)
                            .foregroundColor(HifiTheme.muted)
                        Text("최근 동기화: \(store.lastLibrarySyncAt.map { Self.syncFormatter.string(from: $0) } ?? "없음")")
                            .font(.caption2)
                            .foregroundColor(HifiTheme.champagne)
                        if let notice = store.librarySyncNotice {
                            Text(notice)
                                .font(.caption2)
                                .foregroundColor(HifiTheme.gold)
                        }
                        HStack(spacing: 10) {
                            Button {
                                store.saveLibraryToSSD()
                            } label: {
                                Label("SSD에 저장", systemImage: "square.and.arrow.down")
                                    .frame(maxWidth: .infinity)
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(HifiTheme.gold)
                            .foregroundColor(HifiTheme.background)
                            .disabled(store.connectedRootName == nil)

                            Button {
                                store.loadLibraryFromSSD()
                            } label: {
                                Label("SSD에서 불러오기", systemImage: "square.and.arrow.up")
                                    .frame(maxWidth: .infinity)
                            }
                            .buttonStyle(.bordered)
                            .tint(HifiTheme.champagne)
                            .disabled(store.connectedRootName == nil)
                        }
                        .font(.footnote.weight(.semibold))
                    }
                    .padding(.vertical, 4)

                    // ── SSD 공용 라이브러리 인덱스 (SSDAudio_index.json) ──────────────
                    // 안드로이드에서 스캔한 전체 곡 목록을 SSD에 저장해 두면,
                    // 아이폰은 폴더를 재귀 스캔하지 않고 이 파일 1개만 읽어 바로 재생한다.
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Text("SSDAudio_index.json")
                                .font(.caption.monospaced())
                                .foregroundColor(HifiTheme.champagne)
                            Spacer()
                            Text("전체 곡 인덱스")
                                .font(.caption2)
                                .foregroundColor(HifiTheme.muted)
                        }
                        Text("전체 곡 목록을 SSD에 저장해 아이폰에서 폴더 스캔 없이 1초 만에 불러옵니다.")
                            .font(.caption2)
                            .foregroundColor(HifiTheme.muted)
                        Text("인덱스: \(indexSummary)")
                            .font(.caption2)
                            .foregroundColor(HifiTheme.champagne)
                        if let notice = store.ssdIndexNotice {
                            Text(notice)
                                .font(.caption2)
                                .foregroundColor(HifiTheme.gold)
                        }
                        HStack(spacing: 10) {
                            Button {
                                store.saveIndexToSSD()
                            } label: {
                                Label("인덱스 SSD 저장", systemImage: "square.and.arrow.down")
                                    .frame(maxWidth: .infinity)
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.75)
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(HifiTheme.gold)
                            .foregroundColor(HifiTheme.background)
                            .disabled(store.connectedRootName == nil || store.tracks.isEmpty)

                            Button {
                                store.loadIndexFromSSD()
                            } label: {
                                Label("SSD 인덱스 불러오기", systemImage: "square.and.arrow.up")
                                    .frame(maxWidth: .infinity)
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.75)
                            }
                            .buttonStyle(.bordered)
                            .tint(HifiTheme.champagne)
                            .disabled(store.connectedRootName == nil || store.isScanning)
                        }
                        .font(.caption.weight(.semibold))

                        Button {
                            store.rescanSSD(fullScan: true)
                        } label: {
                            Label("전체 재스캔", systemImage: "arrow.triangle.2.circlepath")
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.bordered)
                        .tint(HifiTheme.champagne)
                        .font(.footnote.weight(.semibold))
                        .disabled(store.connectedRootName == nil || store.isScanning)
                    }
                    .padding(.vertical, 4)
                }

                Section("재생 설정") {
                    PlaybackSettingsPanel()
                        .padding(.vertical, 4)
                }

                Section {
                    Button {
                        showCleanup = true
                    } label: {
                        HStack(spacing: 10) {
                            Text("🧹").font(.title3)
                            VStack(alignment: .leading, spacing: 1) {
                                Text("라이브러리 정리 도우미")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundColor(HifiTheme.ivory)
                                Text("중복 의심 곡 · 가사/아티스트 없는 곡 · 불량 파일 통계")
                                    .font(.caption2)
                                    .foregroundColor(HifiTheme.muted)
                            }
                            Spacer()
                            Image(systemName: "chevron.right")
                                .font(.caption)
                                .foregroundColor(HifiTheme.gold)
                        }
                    }
                    .buttonStyle(.plain)
                }

                Section("즐겨찾기") {
                    let favTracks = store.favoriteTracks
                    if favTracks.isEmpty {
                        Text("하트를 눌러 즐겨찾기에 추가하세요.").font(.caption).foregroundColor(HifiTheme.muted)
                    } else {
                        PlayShuffleButtons(tracks: favTracks)
                        ForEach(favTracks) { track in
                            TrackRowView(track: track, queue: favTracks, onAddPlaylist: onAddPlaylist)
                        }
                    }
                }

                Section {
                    ForEach(store.playlists) { pl in
                        NavigationLink {
                            PlaylistDetailView(playlistId: pl.id, onAddPlaylist: onAddPlaylist)
                        } label: {
                            HStack {
                                Text(pl.name)
                                Spacer()
                                Text("\(pl.trackIds.count)곡").font(.caption).foregroundColor(HifiTheme.muted)
                            }
                        }
                    }
                    .onDelete { offsets in
                        for idx in offsets {
                            store.deletePlaylist(store.playlists[idx].id)
                        }
                    }
                } header: {
                    HStack {
                        Text("플레이리스트")
                        Spacer()
                        Button("+ 새 목록", action: onCreatePlaylist)
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .background(HifiTheme.background)
            .navigationTitle("보관함")
            .sheet(isPresented: $showCleanup) {
                LibraryCleanupSheet()
            }
        }
    }
}

/// 음량 평준화 토글 + 크로스페이드 칩 (보관함 · 풀스크린 플레이어 공용)
struct PlaybackSettingsPanel: View {
    @EnvironmentObject private var store: AudioPlayerStore

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Toggle(isOn: Binding(
                get: { store.normalizeVolume },
                set: { store.setNormalizeVolume($0) }
            )) {
                VStack(alignment: .leading, spacing: 1) {
                    Text("음량 평준화")
                        .font(.subheadline)
                        .foregroundColor(HifiTheme.ivory)
                    Text("트랙별 음압 편차를 완화합니다")
                        .font(.caption2)
                        .foregroundColor(HifiTheme.muted)
                }
            }
            .tint(HifiTheme.gold)

            Text("크로스페이드")
                .font(.caption)
                .foregroundColor(HifiTheme.muted)
            HStack(spacing: 8) {
                ForEach(Crossfade.validSeconds, id: \.self) { sec in
                    let selected = store.crossfadeSeconds == sec
                    Button {
                        store.setCrossfadeSeconds(sec)
                    } label: {
                        Text(sec == 0 ? "끔" : "\(sec)초")
                            .font(.caption.weight(.semibold))
                            .padding(.horizontal, 14)
                            .padding(.vertical, 7)
                            .background(selected ? HifiTheme.goldDim : HifiTheme.brushed)
                            .foregroundColor(selected ? HifiTheme.gold : HifiTheme.muted)
                            .overlay(
                                Capsule().stroke(selected ? HifiTheme.gold : HifiTheme.border, lineWidth: 1)
                            )
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
            if store.crossfadeSeconds > 0 {
                Text("곡 끝 \(store.crossfadeSeconds)초 전부터 부드럽게 페이드아웃 · 다음 곡은 페이드인")
                    .font(.caption2)
                    .foregroundColor(HifiTheme.muted)
            }
        }
    }
}

struct PlayShuffleButtons: View {
    @EnvironmentObject private var store: AudioPlayerStore
    let tracks: [TrackItem]
    var onPlayAll: (() -> Void)? = nil
    var onShufflePlay: (() -> Void)? = nil

    var body: some View {
        HStack(spacing: 10) {
            Button {
                if let onPlayAll { onPlayAll() } else { store.playAll(tracks) }
            } label: {
                Label("전체 재생", systemImage: "play.fill")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .tint(HifiTheme.gold)
            .foregroundColor(HifiTheme.background)
            .disabled(tracks.isEmpty)

            Button {
                if let onShufflePlay { onShufflePlay() } else { store.shufflePlay(tracks) }
            } label: {
                Label("셔플 재생", systemImage: "shuffle")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.bordered)
            .tint(HifiTheme.champagne)
            .disabled(tracks.isEmpty)
        }
        .font(.footnote.weight(.semibold))
        .padding(.vertical, 2)
    }
}

struct PlaylistDetailView: View {
    @EnvironmentObject private var store: AudioPlayerStore
    let playlistId: String
    var onAddPlaylist: (TrackItem) -> Void

    @State private var showRenameAlert = false
    @State private var renameText = ""
    @State private var dropTargetId: String?

    private var playlist: Playlist? {
        store.playlists.first { $0.id == playlistId }
    }

    var body: some View {
        let tracks = playlist.map { store.tracks(forIds: $0.trackIds) } ?? []
        List {
            Section {
                PlayShuffleButtons(tracks: tracks)
            }

            Section {
                if tracks.isEmpty {
                    Text("곡 오른쪽 + 버튼으로 이 플레이리스트에 곡을 담아 보세요.")
                        .font(.footnote)
                        .foregroundColor(HifiTheme.muted)
                } else {
                    ForEach(tracks) { track in
                        playlistTrackRow(track: track, tracks: tracks)
                    }
                    .onDelete { offsets in
                        store.removeTrack(atOffsets: offsets, inPlaylist: playlistId)
                    }
                }
            } header: {
                Text("곡 (\(tracks.count))")
            } footer: {
                if tracks.count > 1 {
                    Text("≡ 핸들을 길게 눌러 끌거나 ▲ ▼ 버튼으로 순서를 바로 바꿀 수 있습니다.")
                }
            }
        }
        .navigationTitle(playlist?.name ?? "플레이리스트")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .navigationBarTrailing) {
                Button {
                    renameText = playlist?.name ?? ""
                    showRenameAlert = true
                } label: {
                    Image(systemName: "pencil")
                }
                .accessibilityLabel("플레이리스트 이름 변경")
            }
        }
        .alert("플레이리스트 이름 변경", isPresented: $showRenameAlert) {
            TextField("이름 입력", text: $renameText)
            Button("취소", role: .cancel) {}
            Button("변경") {
                store.renamePlaylist(playlistId, to: renameText)
            }
        }
    }

    @ViewBuilder
    private func playlistTrackRow(track: TrackItem, tracks: [TrackItem]) -> some View {
        let index = tracks.firstIndex(where: { $0.id == track.id }) ?? 0
        let isDropTarget = dropTargetId == track.id
        HStack(spacing: 2) {
            // 편집 모드 없이 터치한 ≡ 핸들을 끌어 바로 순서를 바꿀 수 있다.
            Image(systemName: "line.3.horizontal")
                .font(.system(size: 16, weight: .semibold))
                .foregroundColor(HifiTheme.muted)
                .frame(width: 32, height: 44)
                .contentShape(Rectangle())
                .draggable(track.id) {
                    HStack(spacing: 6) {
                        Image(systemName: "music.note")
                        Text(track.title)
                            .font(.subheadline)
                            .lineLimit(1)
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 8)
                    .background(HifiTheme.brushed)
                    .cornerRadius(8)
                }
                .accessibilityLabel("드래그해서 순서 변경")

            TrackRowView(
                track: track,
                queue: tracks,
                onAddPlaylist: onAddPlaylist,
                onMoveUp: tracks.count > 1 ? { movePlaylistTrack(from: index, to: index - 1) } : nil,
                onMoveDown: tracks.count > 1 ? { movePlaylistTrack(from: index, to: index + 1) } : nil,
                canMoveUp: index > 0,
                canMoveDown: index < tracks.count - 1
            )
        }
        .background(isDropTarget ? HifiTheme.gold.opacity(0.15) : Color.clear)
        .dropDestination(for: String.self) { items, _ in
            guard let draggedId = items.first,
                  let from = tracks.firstIndex(where: { $0.id == draggedId }),
                  let to = tracks.firstIndex(where: { $0.id == track.id }),
                  from != to else { return false }
            movePlaylistTrack(from: from, to: to)
            dropTargetId = nil
            return true
        } isTargeted: { targeted in
            if targeted {
                dropTargetId = track.id
            } else if dropTargetId == track.id {
                dropTargetId = nil
            }
        }
    }

    /// 드래그/버튼으로 바뀐 위치를 store.moveTrack(SwiftUI onMove 규약)으로 반영한다.
    private func movePlaylistTrack(from: Int, to: Int) {
        guard from != to else { return }
        let destination = from < to ? to + 1 : to
        store.moveTrack(fromOffsets: IndexSet(integer: from), toOffset: destination, inPlaylist: playlistId)
    }
}

struct AddToPlaylistSheet: View {
    @EnvironmentObject private var store: AudioPlayerStore
    @Environment(\.dismiss) private var dismiss
    let track: TrackItem
    @State private var newPlaylistName = ""

    private var trimmedNewName: String {
        newPlaylistName.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    var body: some View {
        NavigationStack {
            List {
                Section("새 플레이리스트 만들기") {
                    HStack(spacing: 8) {
                        TextField("플레이리스트 이름", text: $newPlaylistName)
                            .textInputAutocapitalization(.never)
                            .submitLabel(.done)
                            .onSubmit(createPlaylistAndAddTrack)
                        Button(action: createPlaylistAndAddTrack) {
                            Label("만들기", systemImage: "plus.circle.fill")
                        }
                        .disabled(trimmedNewName.isEmpty)
                    }
                }

                Section("플레이리스트") {
                    if store.playlists.isEmpty {
                        Text("아직 플레이리스트가 없습니다. 위에서 새로 만들어 담아 보세요.")
                            .font(.caption)
                            .foregroundColor(HifiTheme.muted)
                    } else {
                        ForEach(store.playlists) { pl in
                            let exists = pl.trackIds.contains(track.id)
                            Button {
                                store.toggleTrack(track.id, inPlaylist: pl.id)
                            } label: {
                                HStack {
                                    Text(pl.name).foregroundColor(HifiTheme.ivory)
                                    Spacer()
                                    Image(systemName: exists ? "checkmark.circle.fill" : "circle")
                                        .foregroundColor(exists ? HifiTheme.gold : HifiTheme.muted)
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("플레이리스트에 담기")
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("완료") { dismiss() }
                }
            }
        }
    }

    private func createPlaylistAndAddTrack() {
        let name = trimmedNewName
        guard !name.isEmpty else { return }
        if let created = store.createPlaylist(name: name) {
            store.toggleTrack(track.id, inPlaylist: created.id)
        }
        newPlaylistName = ""
    }
}

struct MiniPlayerBar: View {
    @EnvironmentObject private var store: AudioPlayerStore
    @State private var showFullPlayer = false

    private var miniPlayerSubtitle: String {
        if let track = store.currentTrack {
            if let artist = track.artist, !artist.isEmpty { return artist }
            return track.folderPath
        }
        return "SSD Audio"
    }

    var body: some View {
        VStack(spacing: 6) {
            Slider(
                value: Binding(
                    get: { store.duration > 0 ? store.currentTime / store.duration : 0 },
                    set: { store.seek(to: $0 * store.duration) }
                ),
                in: 0...1
            )
            .tint(HifiTheme.gold)

            HStack {
                // 앨범커버·제목 영역을 탭하면 풀스크린 플레이어가 열린다.
                Button {
                    showFullPlayer = true
                } label: {
                    HStack(spacing: 6) {
                        ArtworkThumbnail(image: store.currentArtwork, size: 44)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(store.currentTrack?.title ?? "재생 중인 곡 없음")
                                .font(.subheadline.weight(.medium))
                                .foregroundColor(HifiTheme.ivory)
                                .lineLimit(1)
                            Text(miniPlayerSubtitle)
                                .font(.caption2)
                                .foregroundColor(HifiTheme.muted)
                                .lineLimit(1)
                        }
                        Spacer(minLength: 0)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("풀스크린 플레이어 열기")
                Button { store.toggleShuffle() } label: {
                    Image(systemName: "shuffle")
                        .foregroundColor(store.shuffle ? HifiTheme.gold : HifiTheme.muted)
                        .padding(6)
                }
                .accessibilityLabel(store.shuffle ? "셔플 끄기" : "셔플 켜기")
                Button { store.playPrevious() } label: {
                    Image(systemName: "backward.fill").padding(6)
                }
                Button { store.togglePlayPause() } label: {
                    Image(systemName: store.isPlaying ? "pause.circle.fill" : "play.circle.fill")
                        .font(.system(size: 36))
                }
                Button { store.playNext() } label: {
                    Image(systemName: "forward.fill").padding(6)
                }
                Button { store.cycleRepeat() } label: {
                    Image(systemName: store.repeatMode == .one ? "repeat.1" : "repeat")
                        .foregroundColor(store.repeatMode == .off ? HifiTheme.muted : HifiTheme.gold)
                        .padding(6)
                }
            }
        }
        .padding(.horizontal)
        .padding(.bottom, 8)
        .background(HifiTheme.brushed)
        .overlay(alignment: .top) {
            Rectangle().fill(HifiTheme.border).frame(height: 1)
        }
        .fullScreenCover(isPresented: $showFullPlayer) {
            FullPlayerView()
        }
    }
}

// MARK: - 풀스크린 플레이어

struct FullPlayerView: View {
    @EnvironmentObject private var store: AudioPlayerStore
    @Environment(\.dismiss) private var dismiss
    @State private var showLyrics = false
    @State private var showDriveMode = false
    @State private var playlistTargetTrack: TrackItem?

    var body: some View {
        ZStack {
            LinearGradient(
                colors: [HifiTheme.background, HifiTheme.gunmetal, HifiTheme.gold.opacity(0.12)],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea()

            VStack(spacing: 0) {
                HStack {
                    Button {
                        dismiss()
                    } label: {
                        Image(systemName: "chevron.down")
                            .font(.title3.weight(.semibold))
                            .foregroundColor(HifiTheme.champagne)
                            .padding(8)
                    }
                    .accessibilityLabel("플레이어 닫기")
                    Spacer()
                    Text("재생 중")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(HifiTheme.champagne)
                    Spacer()
                    Button {
                        showDriveMode = true
                    } label: {
                        Text("🚗")
                            .font(.title3)
                            .frame(width: 36, height: 36)
                    }
                    .accessibilityLabel("드라이브 모드")
                }
                .padding(.horizontal, 10)
                .padding(.top, 6)

                if let track = store.currentTrack {
                    ScrollView {
                        VStack(spacing: 14) {
                            // 큰 앨범 커버 — 얇은 골드/메탈릭 베젤 프레임
                            Group {
                                if let artwork = store.currentArtwork {
                                    Image(uiImage: artwork)
                                        .resizable()
                                        .scaledToFill()
                                        .frame(width: 270, height: 270)
                                        .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                                } else {
                                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                                        .fill(HifiTheme.brushed)
                                        .frame(width: 270, height: 270)
                                        .overlay(
                                            Image(systemName: "music.note")
                                                .font(.system(size: 84))
                                                .foregroundColor(HifiTheme.muted)
                                        )
                                }
                            }
                            .padding(5)
                            .overlay(
                                RoundedRectangle(cornerRadius: 23, style: .continuous)
                                    .stroke(HifiTheme.goldGradient, lineWidth: 1.5)
                            )
                            .shadow(color: HifiTheme.gold.opacity(0.18), radius: 14)

                            VStack(spacing: 5) {
                                Text(track.title)
                                    .font(.title2.weight(.bold))
                                    .foregroundColor(HifiTheme.ivory)
                                    .multilineTextAlignment(.center)
                                    .lineLimit(2)
                                Text(track.artist ?? "알 수 없는 가수")
                                    .font(.subheadline)
                                    .foregroundColor(HifiTheme.muted)
                                    .lineLimit(1)
                                Text(track.folderPath)
                                    .font(.caption2)
                                    .foregroundColor(HifiTheme.muted)
                                    .lineLimit(1)
                                FormatBadgeView(ext: track.ext)
                                    .padding(.top, 4)
                            }

                            // 시크바 + 현재/전체 시간
                            VStack(spacing: 2) {
                                Slider(
                                    value: Binding(
                                        get: { store.duration > 0 ? store.currentTime / store.duration : 0 },
                                        set: { store.seek(to: $0 * store.duration) }
                                    ),
                                    in: 0...1
                                )
                                .tint(HifiTheme.gold)
                                HStack {
                                    Text(Self.formatTime(store.currentTime))
                                        .font(.caption2.monospacedDigit())
                                        .foregroundColor(HifiTheme.muted)
                                    Spacer()
                                    Text(Self.formatTime(store.duration))
                                        .font(.caption2.monospacedDigit())
                                        .foregroundColor(HifiTheme.muted)
                                }
                            }

                            // 큰 컨트롤 버튼: 셔플 · 이전 · 재생/일시정지 · 다음 · 반복
                            HStack(spacing: 18) {
                                Button { store.toggleShuffle() } label: {
                                    Image(systemName: "shuffle")
                                        .font(.title3)
                                        .foregroundColor(store.shuffle ? HifiTheme.gold : HifiTheme.muted)
                                        .frame(width: 44, height: 44)
                                }
                                .accessibilityLabel(store.shuffle ? "셔플 끄기" : "셔플 켜기")
                                Button { store.playPrevious() } label: {
                                    Image(systemName: "backward.fill")
                                        .font(.title2)
                                        .foregroundColor(HifiTheme.ivory)
                                        .frame(width: 48, height: 48)
                                }
                                .accessibilityLabel("이전 곡")
                                Button { store.togglePlayPause() } label: {
                                    Image(systemName: store.isPlaying ? "pause.fill" : "play.fill")
                                        .font(.system(size: 34))
                                        .foregroundColor(HifiTheme.gold)
                                        .frame(width: 72, height: 72)
                                        .background(HifiTheme.goldDim)
                                        .clipShape(Circle())
                                        .overlay(
                                            Circle().stroke(HifiTheme.goldGradient, lineWidth: 1.5)
                                        )
                                }
                                .accessibilityLabel(store.isPlaying ? "일시정지" : "재생")
                                Button { store.playNext() } label: {
                                    Image(systemName: "forward.fill")
                                        .font(.title2)
                                        .foregroundColor(HifiTheme.ivory)
                                        .frame(width: 48, height: 48)
                                }
                                .accessibilityLabel("다음 곡")
                                Button { store.cycleRepeat() } label: {
                                    Image(systemName: store.repeatMode == .one ? "repeat.1" : "repeat")
                                        .font(.title3)
                                        .foregroundColor(store.repeatMode == .off ? HifiTheme.muted : HifiTheme.gold)
                                        .frame(width: 44, height: 44)
                                }
                                .accessibilityLabel("반복 모드")
                            }
                            .buttonStyle(.borderless)

                            // 즐겨찾기(♥) · 플레이리스트 담기(+) · 가사 보기
                            HStack(spacing: 36) {
                                let isFav = store.favorites.contains(track.id)
                                Button { store.toggleFavorite(track.id) } label: {
                                    Image(systemName: isFav ? "heart.fill" : "heart")
                                        .font(.title3)
                                        .foregroundColor(isFav ? HifiTheme.roseGold : HifiTheme.muted)
                                }
                                .accessibilityLabel(isFav ? "즐겨찾기 해제" : "즐겨찾기")
                                Button {
                                    playlistTargetTrack = track
                                } label: {
                                    Image(systemName: "plus.circle")
                                        .font(.title3)
                                        .foregroundColor(HifiTheme.muted)
                                }
                                .accessibilityLabel("플레이리스트에 담기")
                                Button {
                                    showLyrics.toggle()
                                } label: {
                                    Image(systemName: "quote.bubble")
                                        .font(.title3)
                                        .foregroundColor(showLyrics ? HifiTheme.gold : HifiTheme.muted)
                                }
                                .accessibilityLabel(showLyrics ? "가사 닫기" : "가사 보기")
                            }
                            .buttonStyle(.borderless)

                            if showLyrics {
                                lyricsPreview(track: track)
                            }

                            Divider().overlay(HifiTheme.border)
                            PlaybackSettingsPanel()
                                .padding(.horizontal, 4)
                                .padding(.top, 4)
                        }
                        .padding(.horizontal, 20)
                        .padding(.bottom, 24)
                    }
                } else {
                    Spacer()
                    Text("재생 중인 곡이 없습니다.")
                        .foregroundColor(HifiTheme.muted)
                    Spacer()
                }
            }
        }
        .sheet(item: $playlistTargetTrack) { track in
            AddToPlaylistSheet(track: track)
        }
        .fullScreenCover(isPresented: $showDriveMode) {
            DriveModeView()
        }
    }

    @ViewBuilder
    private func lyricsPreview(track: TrackItem) -> some View {
        if track.lrcLines.isEmpty {
            Text("이 곡과 매칭되는 가사가 없습니다.")
                .font(.footnote)
                .foregroundColor(HifiTheme.muted)
                .padding(.vertical, 10)
        } else {
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(spacing: 10) {
                        ForEach(Array(track.lrcLines.enumerated()), id: \.element.id) { idx, line in
                            let active = idx == store.activeLyricIndex
                            Text(line.text)
                                .font(.system(size: active ? 18 : 15, weight: active ? .bold : .medium))
                                .foregroundColor(active ? .primary : .secondary.opacity(0.7))
                                .multilineTextAlignment(.center)
                                .frame(maxWidth: .infinity)
                                .id(idx)
                                .onTapGesture {
                                    let off = store.lrcOffsets[track.id] ?? 0
                                    store.seek(to: max(0, line.time - off))
                                }
                        }
                    }
                    .padding(.vertical, 8)
                }
                .frame(maxHeight: 220)
                .onChange(of: store.activeLyricIndex) { newIdx in
                    if newIdx >= 0 {
                        withAnimation(.easeInOut(duration: 0.25)) {
                            proxy.scrollTo(newIdx, anchor: .center)
                        }
                    }
                }
            }
        }
    }

    private static func formatTime(_ time: TimeInterval) -> String {
        let total = max(0, Int(time.rounded(.down)))
        let minutes = total / 60
        let seconds = total % 60
        return String(format: "%d:%02d", minutes, seconds)
    }
}

// MARK: - 가수(아티스트) 모아보기

struct ArtistListView: View {
    @EnvironmentObject private var store: AudioPlayerStore
    var onAddPlaylist: (TrackItem) -> Void

    @State private var filterText = ""

    private var filteredArtists: [ArtistSummary] {
        let query = filterText.trimmingCharacters(in: .whitespacesAndNewlines)
        let all = store.artistSummaries
        guard !query.isEmpty else { return all }
        return all.filter { $0.name.localizedStandardContains(query) }
    }

    var body: some View {
        let artists = filteredArtists
        List {
            if artists.isEmpty {
                Text("가수 정보가 없습니다. 파일명이 '가수 - 제목' 형태이거나 메타데이터 태그에 가수가 있으면 여기에 표시됩니다.")
                    .font(.footnote)
                    .foregroundColor(HifiTheme.muted)
                    .padding(.vertical, 12)
            } else {
                ForEach(artists) { artist in
                    NavigationLink {
                        ArtistDetailView(artistName: artist.name, onAddPlaylist: onAddPlaylist)
                    } label: {
                        HStack(spacing: 8) {
                            Image(systemName: "person.fill").foregroundColor(HifiTheme.champagne)
                            Text(artist.name).lineLimit(1)
                            Spacer()
                            Text("\(artist.trackCount)곡")
                                .font(.caption)
                                .foregroundColor(HifiTheme.muted)
                        }
                    }
                }
            }
        }
        .searchable(text: $filterText, placement: .navigationBarDrawer(displayMode: .automatic), prompt: "가수 검색")
        .navigationTitle("가수 (\(store.artistSummaries.count)명)")
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct ArtistDetailView: View {
    @EnvironmentObject private var store: AudioPlayerStore
    let artistName: String
    var onAddPlaylist: (TrackItem) -> Void

    var body: some View {
        let tracks = store.tracks(forArtist: artistName)
        List {
            Section {
                HStack {
                    Label("\(tracks.count)곡", systemImage: "music.note.list")
                    Spacer()
                    Text("가수").font(.caption).foregroundColor(HifiTheme.muted)
                }
                .font(.caption)
                .foregroundColor(HifiTheme.muted)

                if !tracks.isEmpty {
                    PlayShuffleButtons(tracks: tracks)
                }
            }

            Section("곡 (\(tracks.count))") {
                if tracks.isEmpty {
                    Text("이 가수의 곡이 없습니다.")
                        .font(.footnote)
                        .foregroundColor(HifiTheme.muted)
                        .padding(.vertical, 8)
                } else {
                    ForEach(tracks) { track in
                        TrackRowView(track: track, queue: tracks, onAddPlaylist: onAddPlaylist)
                    }
                }
            }
        }
        .navigationTitle(artistName)
        .navigationBarTitleDisplayMode(.inline)
    }
}

// MARK: - 불량 파일 경로 목록

struct SkippedFilesSheet: View {
    @EnvironmentObject private var store: AudioPlayerStore
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                if store.skippedFiles.isEmpty {
                    Text("불량 파일이 없습니다.")
                        .font(.footnote)
                        .foregroundColor(HifiTheme.muted)
                } else {
                    Section {
                        Button {
                            copyToPasteboard(allPathsText)
                        } label: {
                            Label("전체 경로 복사", systemImage: "doc.on.doc")
                        }
                    }
                    Section("불량 파일 \(store.skippedFiles.count)건") {
                        ForEach(store.skippedFiles) { file in
                            VStack(alignment: .leading, spacing: 2) {
                                Text(file.path)
                                    .font(.footnote.monospaced())
                                    .textSelection(.enabled)
                                Text(file.reason)
                                    .font(.caption2)
                                    .foregroundColor(.orange)
                            }
                            .contextMenu {
                                Button("경로 복사") { copyToPasteboard(file.path) }
                            }
                            .swipeActions {
                                Button("복사") { copyToPasteboard(file.path) }
                            }
                        }
                    }
                }
            }
            .navigationTitle("불량 파일")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("닫기") { dismiss() }
                }
            }
        }
    }

    private var allPathsText: String {
        store.skippedFiles.map { "\($0.path) — \($0.reason)" }.joined(separator: "\n")
    }

    private func copyToPasteboard(_ text: String) {
        UIPasteboard.general.string = text
    }
}

// MARK: - 앨범 커버 썸네일

struct ArtworkThumbnail: View {
    let image: UIImage?
    var size: CGFloat = 44

    var body: some View {
        Group {
            if let image {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFill()
            } else {
                Image(systemName: "music.note")
                    .font(.system(size: size * 0.42))
                    .foregroundColor(HifiTheme.muted)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(HifiTheme.gunmetal)
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
        .accessibilityLabel("앨범 커버")
    }
}

// MARK: - 오디오 포맷 뱃지 (Hi-Fi)

struct FormatBadgeView: View {
    let ext: String

    private var upper: String { ext.uppercased() }
    private var isHiRes: Bool {
        let e = upper
        return e == "FLAC" || e == "WAV" || e == "ALAC" || e == "AIFF"
    }

    var body: some View {
        HStack(spacing: 6) {
            Text(upper.isEmpty ? "AUDIO" : upper)
                .font(.system(size: 11, weight: .bold))
                .foregroundColor(HifiTheme.gold)
                .padding(.horizontal, 8)
                .padding(.vertical, 3)
                .background(HifiTheme.goldDim)
                .overlay(
                    RoundedRectangle(cornerRadius: 5, style: .continuous)
                        .stroke(HifiTheme.gold.opacity(0.55), lineWidth: 1)
                )
                .clipShape(RoundedRectangle(cornerRadius: 5, style: .continuous))
            if isHiRes {
                Text(upper == "WAV" ? "무손실" : "HI-RES")
                    .font(.system(size: 11, weight: .bold))
                    .foregroundColor(HifiTheme.ivory)
                    .padding(.horizontal, 8)
                    .padding(.vertical, 3)
                    .background(Color(red: 0x2B / 255, green: 0x2A / 255, blue: 0x26 / 255))
                    .overlay(
                        RoundedRectangle(cornerRadius: 5, style: .continuous)
                            .stroke(HifiTheme.champagne.opacity(0.5), lineWidth: 1)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 5, style: .continuous))
            }
        }
    }
}

// MARK: - 라이브러리 정리 도우미 (중복 의심 곡 · 통계)

struct LibraryCleanupSheet: View {
    @EnvironmentObject private var store: AudioPlayerStore
    @Environment(\.dismiss) private var dismiss
    @State private var analysis: LibraryAnalysis?
    @State private var isLoading = true

    var body: some View {
        NavigationStack {
            List {
                if isLoading || analysis == nil {
                    Section {
                        HStack(spacing: 10) {
                            ProgressView().tint(HifiTheme.gold)
                            Text("라이브러리 분석 중...")
                                .font(.footnote)
                                .foregroundColor(HifiTheme.muted)
                        }
                    }
                } else if let analysis {
                    Section("정리 통계") {
                        statRow("가사(.lrc) 없는 곡", value: analysis.noLyricsCount)
                        statRow("아티스트 정보 없는 곡", value: analysis.noArtistCount)
                        statRow("불량 스킵 파일", value: analysis.skippedCount)
                    }

                    Section {
                        if analysis.duplicateGroups.isEmpty {
                            Text("중복 의심 곡이 없습니다.")
                                .font(.footnote)
                                .foregroundColor(HifiTheme.muted)
                        } else {
                            ForEach(analysis.duplicateGroups) { group in
                                NavigationLink {
                                    DuplicateGroupDetailView(group: group)
                                } label: {
                                    HStack(spacing: 8) {
                                        Text(group.displayTitle)
                                            .font(.subheadline)
                                            .foregroundColor(HifiTheme.ivory)
                                            .lineLimit(1)
                                        Spacer()
                                        Text("\(group.count)개")
                                            .font(.caption)
                                            .foregroundColor(HifiTheme.champagne)
                                    }
                                }
                            }
                        }
                    } header: {
                        let suffix = analysis.totalDuplicateGroups > analysis.duplicateGroups.count
                            ? " · 상위 \(analysis.duplicateGroups.count)개 표시"
                            : ""
                        Text("중복 의심 곡 그룹 \(analysis.totalDuplicateGroups)개\(suffix)")
                    } footer: {
                        Text("제목을 공백·특수문자·대소문자 정리 후 비교한 결과입니다. 그룹을 눌러 각 파일의 폴더 경로·확장자를 확인하고 바로 재생하세요. (총 \(analysis.totalDuplicateTracks)곡)")
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .background(HifiTheme.background)
            .navigationTitle("라이브러리 정리 도우미")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("닫기") { dismiss() }
                }
            }
            .task {
                let tracks = store.tracks
                let skipped = store.skippedFiles.count
                let result = await Task.detached(priority: .userInitiated) {
                    LibraryAnalyzer.analyze(tracks: tracks, skippedCount: skipped)
                }.value
                analysis = result
                isLoading = false
            }
        }
    }

    private func statRow(_ label: String, value: Int) -> some View {
        HStack {
            Text(label)
                .font(.subheadline)
                .foregroundColor(HifiTheme.ivory)
            Spacer()
            Text("\(value)")
                .font(.subheadline.weight(.bold))
                .foregroundColor(HifiTheme.gold)
        }
    }
}

struct DuplicateGroupDetailView: View {
    @EnvironmentObject private var store: AudioPlayerStore
    let group: DuplicateGroup

    var body: some View {
        List {
            Section("같은 제목 \(group.count)개 파일") {
                ForEach(group.tracks) { track in
                    Button {
                        store.play(track: track, customQueue: group.tracks)
                    } label: {
                        HStack(spacing: 10) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(track.title)
                                    .font(.subheadline)
                                    .foregroundColor(HifiTheme.ivory)
                                    .lineLimit(1)
                                Text("\(track.folderPath) · \(track.ext)")
                                    .font(.caption2)
                                    .foregroundColor(HifiTheme.muted)
                                    .lineLimit(1)
                            }
                            Spacer()
                            Image(systemName: "play.fill")
                                .foregroundColor(HifiTheme.gold)
                        }
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .scrollContentBackground(.hidden)
        .background(HifiTheme.background)
        .navigationTitle(group.displayTitle)
        .navigationBarTitleDisplayMode(.inline)
    }
}

// MARK: - 드라이브 모드 (운전 중 초대형 버튼 화면)

struct DriveModeView: View {
    @EnvironmentObject private var store: AudioPlayerStore
    @Environment(\.dismiss) private var dismiss

    private var currentLyricLine: String? {
        guard let track = store.currentTrack else { return nil }
        let lines = track.lrcLines
        let idx = store.activeLyricIndex
        if idx >= 0, idx < lines.count { return lines[idx].text }
        return lines.first?.text
    }

    private var nextLyricLine: String? {
        guard let track = store.currentTrack else { return nil }
        let lines = track.lrcLines
        let idx = store.activeLyricIndex
        if idx >= 0, idx + 1 < lines.count { return lines[idx + 1].text }
        return nil
    }

    var body: some View {
        ZStack {
            LinearGradient(
                colors: [Color(red: 0x0D / 255, green: 0x0D / 255, blue: 0x0F / 255), HifiTheme.gunmetal],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea()

            VStack(spacing: 0) {
                HStack {
                    Text("🚗 드라이브 모드")
                        .font(.headline)
                        .foregroundColor(HifiTheme.gold)
                    Spacer()
                    Button {
                        dismiss()
                    } label: {
                        Label("닫기", systemImage: "xmark")
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(HifiTheme.silver)
                            .padding(8)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 8)

                Spacer()

                if let track = store.currentTrack {
                    Text(track.title)
                        .font(.system(size: 34, weight: .bold))
                        .foregroundColor(HifiTheme.ivory)
                        .multilineTextAlignment(.center)
                        .lineLimit(2)
                        .padding(.horizontal, 16)
                    Text(track.artist ?? track.folderPath)
                        .font(.title3)
                        .foregroundColor(HifiTheme.muted)
                        .lineLimit(1)
                        .padding(.top, 6)
                    FormatBadgeView(ext: track.ext)
                        .padding(.top, 8)

                    Spacer().frame(height: 26)

                    if let line = currentLyricLine, !line.isEmpty {
                        Text(line)
                            .font(.system(size: 30, weight: .bold))
                            .foregroundColor(HifiTheme.gold)
                            .multilineTextAlignment(.center)
                            .lineLimit(2)
                            .padding(.horizontal, 16)
                    }
                    if let next = nextLyricLine, !next.isEmpty {
                        Text(next)
                            .font(.title3)
                            .foregroundColor(HifiTheme.muted.opacity(0.75))
                            .multilineTextAlignment(.center)
                            .lineLimit(2)
                            .padding(.top, 8)
                            .padding(.horizontal, 16)
                    }
                } else {
                    Text("재생 중인 곡이 없습니다.")
                        .font(.title3)
                        .foregroundColor(HifiTheme.muted)
                }

                Spacer()

                HStack(spacing: 40) {
                    Button {
                        store.toggleShuffle()
                    } label: {
                        VStack(spacing: 4) {
                            Image(systemName: "shuffle").font(.title2)
                            Text(store.shuffle ? "셔플 켬" : "셔플 끔").font(.caption2)
                        }
                        .foregroundColor(store.shuffle ? HifiTheme.gold : HifiTheme.muted)
                        .frame(minWidth: 90, minHeight: 64)
                    }
                    Button {
                        store.cycleRepeat()
                    } label: {
                        VStack(spacing: 4) {
                            Image(systemName: store.repeatMode == .one ? "repeat.1" : "repeat").font(.title2)
                            Text(store.repeatMode == .off ? "반복 끔" : (store.repeatMode == .one ? "한 곡 반복" : "전체 반복"))
                                .font(.caption2)
                        }
                        .foregroundColor(store.repeatMode == .off ? HifiTheme.muted : HifiTheme.gold)
                        .frame(minWidth: 90, minHeight: 64)
                    }
                }
                .buttonStyle(.plain)
                .padding(.bottom, 14)

                HStack(spacing: 14) {
                    Button {
                        store.playPrevious()
                    } label: {
                        Image(systemName: "backward.fill")
                            .font(.system(size: 42))
                            .foregroundColor(HifiTheme.ivory)
                            .frame(width: 104, height: 104)
                            .background(HifiTheme.brushed)
                            .clipShape(Circle())
                            .overlay(Circle().stroke(HifiTheme.border, lineWidth: 1))
                    }
                    .accessibilityLabel("이전 곡")

                    Button {
                        store.togglePlayPause()
                    } label: {
                        Image(systemName: store.isPlaying ? "pause.fill" : "play.fill")
                            .font(.system(size: 50))
                            .foregroundColor(HifiTheme.gold)
                            .frame(width: 140, height: 140)
                            .background(HifiTheme.goldDim)
                            .clipShape(Circle())
                            .overlay(Circle().stroke(HifiTheme.goldGradient, lineWidth: 2))
                    }
                    .accessibilityLabel(store.isPlaying ? "일시정지" : "재생")

                    Button {
                        store.playNext()
                    } label: {
                        Image(systemName: "forward.fill")
                            .font(.system(size: 42))
                            .foregroundColor(HifiTheme.ivory)
                            .frame(width: 104, height: 104)
                            .background(HifiTheme.brushed)
                            .clipShape(Circle())
                            .overlay(Circle().stroke(HifiTheme.border, lineWidth: 1))
                    }
                    .accessibilityLabel("다음 곡")
                }
                .buttonStyle(.plain)
                .padding(.bottom, 30)
            }
        }
        .onAppear {
            UIApplication.shared.isIdleTimerDisabled = true
        }
        .onDisappear {
            UIApplication.shared.isIdleTimerDisabled = false
        }
    }
}
