package com.ssdaudio.android.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** library_index_v1.json 및 보관함(즐겨찾기·플레이리스트·가사 오프셋) JSON 직렬화 */
object IndexCacheCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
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
