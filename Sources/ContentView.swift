import SwiftUI

struct ContentView: View {
    @EnvironmentObject private var store: AudioPlayerStore
    @State private var showFolderPicker = false
    @State private var showNewPlaylistAlert = false
    @State private var newPlaylistName = ""
    @State private var playlistTargetTrack: TrackItem?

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
    @State private var searchTruncated = false
    @State private var searchTask: Task<Void, Never>?

    private let searchLimit = 200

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
            .searchable(text: $searchText, placement: .navigationBarDrawer(displayMode: .always), prompt: "곡 제목·폴더 검색")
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
                PlayShuffleButtons(tracks: store.tracks)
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
        Section {
            if searchResults.isEmpty {
                Text("'\(searchText)' 검색 결과가 없습니다.")
                    .font(.footnote)
                    .foregroundColor(.secondary)
                    .padding(.vertical, 12)
            } else {
                ForEach(searchResults) { track in
                    TrackRowView(track: track, queue: searchResults, onAddPlaylist: onAddPlaylist)
                }
            }
        } header: {
            Text("검색 결과 (\(searchResults.count)곡)")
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
            searchTruncated = false
            return
        }
        let snapshot = store.tracks
        let limit = searchLimit
        searchTask = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 250_000_000)
            guard !Task.isCancelled else { return }

            let outcome = await Task.detached(priority: .userInitiated) { () -> ([TrackItem], Bool) in
                AudioPlayerStore.searchTracks(in: snapshot, query: query, limit: limit)
            }.value

            guard !Task.isCancelled else { return }
            searchResults = outcome.0
            searchTruncated = outcome.1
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
                Text("\(track.ext) · \(track.folderPath)")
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

    var body: some View {
        HStack(spacing: 10) {
            Button {
                store.playAll(tracks)
            } label: {
                Label("전체 재생", systemImage: "play.fill")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .disabled(tracks.isEmpty)

            Button {
                store.shufflePlay(tracks)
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

    private var playlist: Playlist? {
        store.playlists.first { $0.id == playlistId }
    }

    var body: some View {
        let tracks = playlist.map { store.tracks(forIds: $0.trackIds) } ?? []
        List {
            Section {
                PlayShuffleButtons(tracks: tracks)
            }

            Section("곡 (\(tracks.count))") {
                if tracks.isEmpty {
                    Text("곡 오른쪽 + 버튼으로 이 플레이리스트에 곡을 담아 보세요.")
                        .font(.footnote)
                        .foregroundColor(.secondary)
                } else {
                    ForEach(tracks) { track in
                        TrackRowView(track: track, queue: tracks, onAddPlaylist: onAddPlaylist)
                    }
                    .onDelete { offsets in
                        store.removeTrack(atOffsets: offsets, inPlaylist: playlistId)
                    }
                    .onMove { source, destination in
                        store.moveTrack(fromOffsets: source, toOffset: destination, inPlaylist: playlistId)
                    }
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

                EditButton()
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
                VStack(alignment: .leading, spacing: 1) {
                    Text(store.currentTrack?.title ?? "재생 중인 곡 없음")
                        .font(.subheadline.weight(.medium))
                        .lineLimit(1)
                    Text(store.currentTrack?.folderPath ?? "SSD Audio")
                        .font(.caption2)
                        .foregroundColor(.secondary)
                        .lineLimit(1)
                }
                Spacer()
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
    }
}
