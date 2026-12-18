package com.ssdaudio.android.core

import kotlin.math.round

/**
 * 즐겨찾기·플레이리스트·가사 싱크 오프셋에 대한 순수 상태 변경 함수.
 * ViewModel 과 단위 테스트가 같은 구현을 사용한다.
 */
object LibraryOps {

    /** 공백을 제거한 이름이 비어 있으면 만들지 않는다. */
    fun createPlaylist(playlists: List<Playlist>, name: String): Pair<List<Playlist>, Playlist?> {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return Pair(playlists, null)
        val playlist = Playlist(name = trimmed)
        return Pair(playlists + playlist, playlist)
    }

    fun renamePlaylist(playlists: List<Playlist>, id: String, newName: String): List<Playlist> {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return playlists
        if (playlists.none { it.id == id }) return playlists
        return playlists.map { if (it.id == id) it.copy(name = trimmed) else it }
    }

    fun deletePlaylist(playlists: List<Playlist>, id: String): List<Playlist> =
        playlists.filterNot { it.id == id }

    /** 곡이 플레이리스트에 있으면 빼고, 없으면 맨 뒤에 담는다. */
    fun toggleTrack(playlists: List<Playlist>, trackId: String, playlistId: String): List<Playlist> =
        playlists.map { playlist ->
            if (playlist.id != playlistId) playlist
            else if (playlist.trackIds.contains(trackId)) {
                playlist.copy(trackIds = playlist.trackIds.filterNot { it == trackId })
            } else {
                playlist.copy(trackIds = playlist.trackIds + trackId)
            }
        }

    fun removeTrackAt(playlists: List<Playlist>, playlistId: String, index: Int): List<Playlist> =
        playlists.map { playlist ->
            if (playlist.id != playlistId || index !in playlist.trackIds.indices) playlist
            else playlist.copy(trackIds = playlist.trackIds.toMutableList().also { it.removeAt(index) })
        }

    /** [fromIndex] 의 곡을 [toIndex] 위치로 옮긴다. 범위를 벗어나면 무시한다. */
    fun moveTrack(
        playlists: List<Playlist>,
        playlistId: String,
        fromIndex: Int,
        toIndex: Int
    ): List<Playlist> = playlists.map { playlist ->
        if (playlist.id != playlistId) return@map playlist
        val ids = playlist.trackIds.toMutableList()
        if (fromIndex !in ids.indices || toIndex !in ids.indices || fromIndex == toIndex) return@map playlist
        val moved = ids.removeAt(fromIndex)
        ids.add(toIndex, moved)
        playlist.copy(trackIds = ids)
    }

    fun toggleFavorite(favorites: Set<String>, trackId: String): Set<String> =
        if (favorites.contains(trackId)) favorites - trackId else favorites + trackId

    /** 가사 싱크 오프셋을 delta 만큼 조정하고 0.1초 단위로 반올림한다. */
    fun nudgeLrcOffset(
        offsets: Map<String, Double>,
        trackId: String,
        delta: Double
    ): Map<String, Double> {
        val next = (offsets[trackId] ?: 0.0) + delta
        val rounded = round(next * 10.0) / 10.0
        return offsets + (trackId to rounded)
    }
}
