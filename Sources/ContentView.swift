import SwiftUI
import UIKit

struct ContentView: View {
    @EnvironmentObject private var store: AudioPlayerStore
    @State private var showFolderPicker = false
    @State private var showNewPlaylistAlert = false
    @State private var newPlaylistName = ""
    @State private var playlistTargetTrack: TrackItem?
    @State private var showSkippedFiles = false
    @State private var dismissedNoticeCount = 0

    var body: some View {
        VStack(spacing: 0) {
            // 상단 SSD 상태 및 재연결 바
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("SSD Audio")
                        .font(.headline)
                    Text(store.statusMessage)
                        .font(.caption2)
                        .foregroundColor(.secondary)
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
                }
                Button {
                    store.reconnectSSD()
                } label: {
                    Image(systemName: "arrow.clockwise")
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
                .disabled(store.isScanning)
                .accessibilityLabel("재연결")

                // 곡을 추가·삭제했을 때만 직접 누르는 수동 재스캔 (평소 연결은 캐시만 사용)
                Button {
                    store.rescanSSD()
                } label: {
                    Text("재스캔")
                        .font(.caption)
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
                .disabled(store.connectedRootName == nil || store.isScanning)
                .accessibilityLabel("SSD 다시 스캔")

                Button("폴더 연결") {
                    showFolderPicker = true
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.small)
            }
            .padding(.horizontal)
            .padding(.vertical, 8)
            .background(Color(.secondarySystemBackground).opacity(0.6))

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

    private let searchLimit = 200
    private let artistSearchLimit = 50
    private let folderSearchLimit = 50

    var body: some View {
        NavigationStack {
            List {
                if store.tracks.isEmpty {
                    Text("오른쪽 위 '폴더 연결' 버튼으로 최초 1회 SSD 음악 폴더를 선택하세요.\n다음 실행부터는 자동으로 연결됩니다.")
                        .font(.footnote)
                        .foregroundColor(.secondary)
                        .padding(.vertical, 24)
                } else if isSearching {
                    searchSection
                } else {
                    browseSections
                }
            }
            .searchable(text: $searchText, placement: .navigationBarDrawer(displayMode: .always), prompt: "가수·폴더·곡 제목 검색")
            .navigationTitle(store.connectedRootName ?? "폴더 탐색")
            .onChange(of: searchText) { newValue in
                scheduleSearch(newValue)
            }
            .onChange(of: store.tracks.count) { _ in
                if isSearching {
                    scheduleSearch(searchText)
                }
            }
            .onDisappear {
                searchTask?.cancel()
            }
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
            .foregroundColor(.secondary)

            if !store.tracks.isEmpty {
                PlayShuffleButtons(
                    tracks: store.tracks,
                    onPlayAll: { store.playAllLibrary() },
                    onShufflePlay: { store.shufflePlayLibrary() }
                )
            }
        }

        Section("둘러보기") {
            NavigationLink {
                ArtistListView(onAddPlaylist: onAddPlaylist)
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: "music.mic").foregroundColor(.purple)
                    Text("가수별로 보기")
                    Spacer()
                    Text("\(store.artistSummaries.count)명")
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
            }
        }

        Section("폴더 구조") {
            if store.folderTree.isEmpty {
                Text("하위 폴더가 없습니다.")
                    .font(.caption)
                    .foregroundColor(.secondary)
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
                                .foregroundColor(.purple)
                            Text(artist.name)
                                .lineLimit(1)
                            Spacer()
                            Text("\(artist.trackCount)곡")
                                .font(.caption)
                                .foregroundColor(.secondary)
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
                    .foregroundColor(.secondary)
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
                Image(systemName: "folder.fill").foregroundColor(.yellow)
                VStack(alignment: .leading, spacing: 1) {
                    Text(node.name)
                        .lineLimit(1)
                    if !node.children.isEmpty {
                        Text("직속 \(node.directTrackCount)곡 · 하위 포함 \(node.trackCount)곡")
                            .font(.caption2)
                            .foregroundColor(.secondary)
                            .lineLimit(1)
                    }
                }
                Spacer()
                Text("\(node.trackCount)곡")
                    .font(.caption)
                    .foregroundColor(.secondary)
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
                .foregroundColor(.secondary)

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
                        .foregroundColor(.secondary)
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
                        .foregroundColor(isCurrent ? .indigo : .primary)
                        .lineLimit(1)
                    if track.lrcURL != nil {
                        Text("LRC")
                            .font(.system(size: 9, weight: .bold))
                            .padding(.horizontal, 5)
                            .padding(.vertical, 2)
                            .background(Color.green.opacity(0.2))
                            .foregroundColor(.green)
                            .cornerRadius(4)
                    }
                }
                Text(trackSubtitle)
                    .font(.caption2)
                    .foregroundColor(.secondary)
                    .lineLimit(1)
            }
            Spacer()
            Button {
                store.toggleFavorite(track.id)
            } label: {
                Image(systemName: isFav ? "heart.fill" : "heart")
                    .foregroundColor(isFav ? .pink : .secondary)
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
                    .foregroundColor(.secondary)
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
                                .foregroundColor(.secondary)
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
                            .foregroundColor(.secondary)
                        Button("+0.5s") { store.nudgeLrcOffset(delta: 0.5) }
                            .buttonStyle(.bordered).controlSize(.small)
                    }
                    .padding(.vertical, 8)

                    if track.lrcLines.isEmpty {
                        Spacer()
                        Text("이 곡과 매칭되는 .lrc 가사 파일이 없습니다.")
                            .font(.footnote)
                            .foregroundColor(.secondary)
                        Spacer()
                    } else {
                        ScrollViewReader { proxy in
                            ScrollView {
                                LazyVStack(alignment: .leading, spacing: 14) {
                                    ForEach(Array(track.lrcLines.enumerated()), id: \.element.id) { idx, line in
                                        let active = idx == store.activeLyricIndex
                                        Text(line.text)
                                            .font(.system(size: active ? 20 : 17, weight: active ? .bold : .medium))
                                            .foregroundColor(active ? .white : .secondary.opacity(0.65))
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
                        .foregroundColor(.secondary)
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

    var body: some View {
        NavigationStack {
            List {
                Section("즐겨찾기") {
                    let favTracks = store.favoriteTracks
                    if favTracks.isEmpty {
                        Text("하트를 눌러 즐겨찾기에 추가하세요.").font(.caption).foregroundColor(.secondary)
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
                                Text("\(pl.trackIds.count)곡").font(.caption).foregroundColor(.secondary)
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
            .navigationTitle("보관함")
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
            .disabled(tracks.isEmpty)

            Button {
                if let onShufflePlay { onShufflePlay() } else { store.shufflePlay(tracks) }
            } label: {
                Label("셔플 재생", systemImage: "shuffle")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.bordered)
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
                        .foregroundColor(.secondary)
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
                .foregroundColor(.secondary)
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
                    .background(Color(.secondarySystemBackground))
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
        .background(isDropTarget ? Color.indigo.opacity(0.15) : Color.clear)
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
                            .foregroundColor(.secondary)
                    } else {
                        ForEach(store.playlists) { pl in
                            let exists = pl.trackIds.contains(track.id)
                            Button {
                                store.toggleTrack(track.id, inPlaylist: pl.id)
                            } label: {
                                HStack {
                                    Text(pl.name).foregroundColor(.primary)
                                    Spacer()
                                    Image(systemName: exists ? "checkmark.circle.fill" : "circle")
                                        .foregroundColor(exists ? .indigo : .secondary)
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
            .tint(.indigo)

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
                                .foregroundColor(.primary)
                                .lineLimit(1)
                            Text(miniPlayerSubtitle)
                                .font(.caption2)
                                .foregroundColor(.secondary)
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
                        .foregroundColor(store.shuffle ? .indigo : .secondary)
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
                        .foregroundColor(store.repeatMode == .off ? .secondary : .indigo)
                        .padding(6)
                }
            }
        }
        .padding(.horizontal)
        .padding(.bottom, 8)
        .background(Color(.secondarySystemBackground).opacity(0.95))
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
    @State private var playlistTargetTrack: TrackItem?

    var body: some View {
        ZStack {
            LinearGradient(
                colors: [Color(.systemBackground), Color.indigo.opacity(0.18)],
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
                            .padding(8)
                    }
                    .accessibilityLabel("플레이어 닫기")
                    Spacer()
                    Text("재생 중")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(.secondary)
                    Spacer()
                    Color.clear.frame(width: 36, height: 36)
                }
                .padding(.horizontal, 10)
                .padding(.top, 6)

                if let track = store.currentTrack {
                    ScrollView {
                        VStack(spacing: 14) {
                            // 큰 앨범 커버 (없으면 음표 플레이스홀더)
                            if let artwork = store.currentArtwork {
                                Image(uiImage: artwork)
                                    .resizable()
                                    .scaledToFill()
                                    .frame(width: 280, height: 280)
                                    .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
                                    .shadow(radius: 12)
                            } else {
                                RoundedRectangle(cornerRadius: 22, style: .continuous)
                                    .fill(Color(.secondarySystemBackground))
                                    .frame(width: 280, height: 280)
                                    .overlay(
                                        Image(systemName: "music.note")
                                            .font(.system(size: 84))
                                            .foregroundColor(.secondary)
                                    )
                            }

                            VStack(spacing: 4) {
                                Text(track.title)
                                    .font(.title2.weight(.bold))
                                    .multilineTextAlignment(.center)
                                    .lineLimit(2)
                                Text(track.artist ?? "알 수 없는 가수")
                                    .font(.subheadline)
                                    .foregroundColor(.secondary)
                                    .lineLimit(1)
                                Text(track.folderPath)
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                                    .lineLimit(1)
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
                                .tint(.indigo)
                                HStack {
                                    Text(Self.formatTime(store.currentTime))
                                        .font(.caption2.monospacedDigit())
                                        .foregroundColor(.secondary)
                                    Spacer()
                                    Text(Self.formatTime(store.duration))
                                        .font(.caption2.monospacedDigit())
                                        .foregroundColor(.secondary)
                                }
                            }

                            // 큰 컨트롤 버튼: 셔플 · 이전 · 재생/일시정지 · 다음 · 반복
                            HStack(spacing: 18) {
                                Button { store.toggleShuffle() } label: {
                                    Image(systemName: "shuffle")
                                        .font(.title3)
                                        .foregroundColor(store.shuffle ? .indigo : .secondary)
                                        .frame(width: 44, height: 44)
                                }
                                .accessibilityLabel(store.shuffle ? "셔플 끄기" : "셔플 켜기")
                                Button { store.playPrevious() } label: {
                                    Image(systemName: "backward.fill")
                                        .font(.title2)
                                        .frame(width: 48, height: 48)
                                }
                                .accessibilityLabel("이전 곡")
                                Button { store.togglePlayPause() } label: {
                                    Image(systemName: store.isPlaying ? "pause.circle.fill" : "play.circle.fill")
                                        .font(.system(size: 64))
                                }
                                .accessibilityLabel(store.isPlaying ? "일시정지" : "재생")
                                Button { store.playNext() } label: {
                                    Image(systemName: "forward.fill")
                                        .font(.title2)
                                        .frame(width: 48, height: 48)
                                }
                                .accessibilityLabel("다음 곡")
                                Button { store.cycleRepeat() } label: {
                                    Image(systemName: store.repeatMode == .one ? "repeat.1" : "repeat")
                                        .font(.title3)
                                        .foregroundColor(store.repeatMode == .off ? .secondary : .indigo)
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
                                        .foregroundColor(isFav ? .pink : .secondary)
                                }
                                .accessibilityLabel(isFav ? "즐겨찾기 해제" : "즐겨찾기")
                                Button {
                                    playlistTargetTrack = track
                                } label: {
                                    Image(systemName: "plus.circle")
                                        .font(.title3)
                                        .foregroundColor(.secondary)
                                }
                                .accessibilityLabel("플레이리스트에 담기")
                                Button {
                                    showLyrics.toggle()
                                } label: {
                                    Image(systemName: "quote.bubble")
                                        .font(.title3)
                                        .foregroundColor(showLyrics ? .indigo : .secondary)
                                }
                                .accessibilityLabel(showLyrics ? "가사 닫기" : "가사 보기")
                            }
                            .buttonStyle(.borderless)

                            if showLyrics {
                                lyricsPreview(track: track)
                            }
                        }
                        .padding(.horizontal, 20)
                        .padding(.bottom, 24)
                    }
                } else {
                    Spacer()
                    Text("재생 중인 곡이 없습니다.")
                        .foregroundColor(.secondary)
                    Spacer()
                }
            }
        }
        .sheet(item: $playlistTargetTrack) { track in
            AddToPlaylistSheet(track: track)
        }
    }

    @ViewBuilder
    private func lyricsPreview(track: TrackItem) -> some View {
        if track.lrcLines.isEmpty {
            Text("이 곡과 매칭되는 가사가 없습니다.")
                .font(.footnote)
                .foregroundColor(.secondary)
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
                    .foregroundColor(.secondary)
                    .padding(.vertical, 12)
            } else {
                ForEach(artists) { artist in
                    NavigationLink {
                        ArtistDetailView(artistName: artist.name, onAddPlaylist: onAddPlaylist)
                    } label: {
                        HStack(spacing: 8) {
                            Image(systemName: "person.fill").foregroundColor(.purple)
                            Text(artist.name).lineLimit(1)
                            Spacer()
                            Text("\(artist.trackCount)곡")
                                .font(.caption)
                                .foregroundColor(.secondary)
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
                    Text("가수").font(.caption).foregroundColor(.secondary)
                }
                .font(.caption)
                .foregroundColor(.secondary)

                if !tracks.isEmpty {
                    PlayShuffleButtons(tracks: tracks)
                }
            }

            Section("곡 (\(tracks.count))") {
                if tracks.isEmpty {
                    Text("이 가수의 곡이 없습니다.")
                        .font(.footnote)
                        .foregroundColor(.secondary)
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
                        .foregroundColor(.secondary)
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
                    .foregroundColor(.secondary)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Color(.tertiarySystemFill))
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
        .accessibilityLabel("앨범 커버")
    }
}
