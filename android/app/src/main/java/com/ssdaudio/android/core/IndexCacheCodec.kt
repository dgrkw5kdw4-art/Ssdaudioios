package com.ssdaudio.android.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** library_index_v1.json 및 보관함(즐겨찾기·플레이리스트·가사 오프셋) JSON 직렬화 */
object IndexCacheCodec {
    private val json = Json {
        // 기존 캐시 JSON(artist/artistChecked 등 새 키 없음)도 그대로 읽을 수 있게 한다.
        ignoreUnknownKeys = true
        encodeDefaults = true
        // 널 필드는 생략해 수십만 곡 캐시 파일 크기를 줄인다. (디코딩 시 기본값 null 사용)
        explicitNulls = false
    }

    fun encode(cache: LibraryIndexCache): String = json.encodeToString(cache)

    fun decode(text: String): LibraryIndexCache? = try {
        json.decodeFromString<LibraryIndexCache>(text)
    } catch (e: Exception) {
        null
    }

    fun encodeSaved(data: SavedLibraryData): String = json.encodeToString(data)

    fun decodeSaved(text: String?): SavedLibraryData? {
        if (text.isNullOrBlank()) return null
        return try {
            json.decodeFromString<SavedLibraryData>(text)
        } catch (e: Exception) {
            null
        }
    }
}
