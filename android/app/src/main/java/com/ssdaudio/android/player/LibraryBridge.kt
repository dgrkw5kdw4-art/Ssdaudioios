package com.ssdaudio.android.player

/**
 * Android Auto / 외부 미디어 브라우저(MediaLibraryService)가 라이브러리를 탐색할 수 있도록
 * PlayerViewModel 이 제공하는 조회·재생 핸들러 브리지.
 *
 * PlaybackService(MediaLibrarySession)는 라이브러리 데이터를 직접 갖지 않으므로
 * ViewModel 이 [provider] 를 등록해 가수·즐겨찾기·플레이리스트·곡 목록을 읽고
 * 외부에서 선택된 곡을 앱 큐로 재생하게 한다.
 */
object LibraryBridge {

    const val ROOT_ID = "root"
    const val ARTISTS_ID = "artists"
    const val FAVORITES_ID = "favorites"
    const val PLAYLISTS_ID = "playlists"
    const val ARTIST_PREFIX = "artist:"
    const val PLAYLIST_PREFIX = "playlist:"
    const val TRACK_PREFIX = "track:"

    /** Auto 브라우징용 곡 요약 (재생 가능한 SAF URI 가 있는 곡만 노출) */
    data class AutoTrack(
        val id: String,
        val title: String,
        val artist: String?,
        val uri: String,
        val ext: String,
        val folderPath: String
    )

    interface Provider {
        fun artists(): List<Pair<String, Int>>
        fun artistTracks(artistName: String): List<AutoTrack>
        fun favorites(): List<AutoTrack>
        fun playlists(): List<Pair<String, String>>
        fun playlistTracks(playlistId: String): List<AutoTrack>
        fun track(id: String): AutoTrack?
        fun search(query: String, limit: Int): List<AutoTrack>
        /** 마지막 재생 곡과 위치(ms) — Auto "재생 재개"에 사용 */
        fun lastPlayed(): Pair<AutoTrack, Long>?
        /** 외부(Auto)에서 곡 목록/인덱스/시작 위치를 선택했을 때 앱 큐로 재생 */
        fun onExternalPlay(mediaIds: List<String>, index: Int, positionMs: Long)
    }

    @Volatile
    var provider: Provider? = null
}
