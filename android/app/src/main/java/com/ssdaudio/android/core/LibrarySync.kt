package com.ssdaudio.android.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * SSD 루트에 저장하는 공통 보관함 파일 `SSDAudio_library.json` 의 스키마.
 * iOS 의 Codable(`SSDLibraryFile`) 과 키 이름이 100% 동일하다.
 *
 * ```json
 * {
 *   "version": 1,
 *   "updatedAt": 1790000000.0,
 *   "favorites": ["A/a.mp3"],
 *   "playlists": [{ "id": "...", "name": "드라이브", "trackIds": ["A/a.mp3"] }]
 * }
 * ```
 * - [version]: 파일 포맷 버전 (현재 1)
 * - [updatedAt]: 마지막 수정 시각 (epoch seconds)
 * - [favorites]: SSD 루트 기준 상대 경로(track.id) 목록
 * - [playlists]: 플레이리스트 목록 (id / name / trackIds)
 */
@Serializable
data class SSDLibraryFile(
    val version: Int = 1,
    val updatedAt: Double = 0.0,
    val favorites: List<String> = emptyList(),
    val playlists: List<Playlist> = emptyList()
)

/**
 * SSD 보관함(즐겨찾기·플레이리스트) 동기화 순수 함수 모음.
 * Android(kotlinx.serialization)와 iOS(JSONEncoder/Decoder)가 같은 JSON 파일을 주고받는다.
 */
object LibrarySync {
    const val FILE_NAME = "SSDAudio_library.json"
    const val CURRENT_VERSION = 1

    /** 숨김 파일이 아닌 일반 JSON 파일 (SAF·iOS 파일 접근 모두 호환) */
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun encode(file: SSDLibraryFile): String = json.encodeToString(file)

    fun decode(text: String?): SSDLibraryFile? {
        if (text.isNullOrBlank()) return null
        return try {
            json.decodeFromString<SSDLibraryFile>(text)
        } catch (e: Exception) {
            null
        }
    }

    /** 현재 보관함 상태를 공통 파일 형식으로 만든다. (즐겨찾기는 정렬해 결정적으로 기록) */
    fun makeFile(
        favorites: Collection<String>,
        playlists: List<Playlist>,
        updatedAt: Double
    ): SSDLibraryFile = SSDLibraryFile(
        version = CURRENT_VERSION,
        updatedAt = updatedAt,
        favorites = favorites.sorted(),
        playlists = playlists
    )

    /**
     * 로컬과 SSD 파일을 합집합 병합한다.
     * - 즐겨찾기: 로컬 순서 유지 + 원격에만 있는 항목을 뒤에 추가
     * - 플레이리스트: 같은 id 는 곡 목록을 합집합(로컬 순서 + 원격 신규 추가)하고 이름은 로컬 우선(비면 원격)
     *   원격에만 있는 플레이리스트는 뒤에 그대로 추가
     * - updatedAt 은 [now] 로 갱신
     */
    fun merge(local: SSDLibraryFile, remote: SSDLibraryFile, now: Double): SSDLibraryFile {
        val seenFav = HashSet<String>(local.favorites.size + remote.favorites.size)
        val favorites = ArrayList<String>(local.favorites.size + remote.favorites.size)
        for (f in local.favorites) if (seenFav.add(f)) favorites.add(f)
        for (f in remote.favorites) if (seenFav.add(f)) favorites.add(f)

        val mergedPlaylists = ArrayList<Playlist>(local.playlists.size + remote.playlists.size)
        val indexById = HashMap<String, Int>(local.playlists.size)
        for (p in local.playlists) {
            indexById[p.id] = mergedPlaylists.size
            mergedPlaylists.add(p.copy(trackIds = distinct(p.trackIds)))
        }
        for (rp in remote.playlists) {
            val idx = indexById[rp.id]
            if (idx == null) {
                indexById[rp.id] = mergedPlaylists.size
                mergedPlaylists.add(rp.copy(trackIds = distinct(rp.trackIds)))
            } else {
                val current = mergedPlaylists[idx]
                val ids = ArrayList<String>(current.trackIds.size + rp.trackIds.size)
                val seen = HashSet<String>(current.trackIds.size + rp.trackIds.size)
                for (id in current.trackIds) if (seen.add(id)) ids.add(id)
                for (id in rp.trackIds) if (seen.add(id)) ids.add(id)
                val name = current.name.ifBlank { rp.name }
                mergedPlaylists[idx] = current.copy(name = name, trackIds = ids)
            }
        }

        return SSDLibraryFile(
            version = CURRENT_VERSION,
            updatedAt = now,
            favorites = favorites,
            playlists = mergedPlaylists
        )
    }

    private fun distinct(ids: List<String>): List<String> {
        if (ids.size <= 1) return ids
        val seen = HashSet<String>(ids.size)
        val out = ArrayList<String>(ids.size)
        for (id in ids) if (seen.add(id)) out.add(id)
        return out
    }

    /**
     * SSD 파일을 자동으로 불러와 병합해야 하는지 판단한다.
     * - SSD 파일이 로컬보다 최신(`remote.updatedAt > local.updatedAt`)이거나
     * - 로컬 보관함이 비어 있으면(첫 설치·새 기기) SSD 내용을 불러온다.
     */
    fun shouldLoadRemote(local: SSDLibraryFile, remote: SSDLibraryFile, localIsEmpty: Boolean): Boolean {
        if (localIsEmpty) return true
        return remote.updatedAt > local.updatedAt
    }

    /** 공통 파일 내용이 비어 있는지 (병합할 내용이 전혀 없는지) */
    fun isEmpty(file: SSDLibraryFile): Boolean = file.favorites.isEmpty() && file.playlists.isEmpty()
}
