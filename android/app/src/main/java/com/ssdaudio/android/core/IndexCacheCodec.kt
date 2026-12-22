package com.ssdaudio.android.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.StringWriter
import java.io.Writer

/** library_index_v1.json 및 보관함(즐겨찾기·플레이리스트·가사 오프셋) JSON 직렬화 */
object IndexCacheCodec {
    private val json = Json {
        // 기존 캐시 JSON(artist/artistChecked 등 새 키 없음)도 그대로 읽을 수 있게 한다.
        ignoreUnknownKeys = true
        encodeDefaults = true
        // 널 필드는 생략해 수십만 곡 캐시 파일 크기를 줄인다. (디코딩 시 기본값 null 사용)
        explicitNulls = false
    }

    fun encode(cache: LibraryIndexCache): String {
        val sw = StringWriter(256)
        writeTo(sw, cache)
        return sw.toString()
    }

    /**
     * 대용량 캐시(수십만 곡)를 거대한 문자열로 만들지 않고 [out] 에 조금씩 흘려 쓴다.
     * kotlinx.serialization 기본 직렬화와 같은 키·생략 규칙(널 필드 생략)을 따른다.
     */
    fun writeTo(out: Writer, cache: LibraryIndexCache) {
        out.write("{")
        out.write("\"version\":"); out.write(cache.version.toString())
        out.write(",\"rootTreeUri\":"); JsonStream.writeString(out, cache.rootTreeUri)
        out.write(",\"rootDocId\":"); JsonStream.writeString(out, cache.rootDocId)
        out.write(",\"rootName\":"); JsonStream.writeString(out, cache.rootName)
        out.write(",\"savedAt\":"); out.write(cache.savedAt.toString())
        out.write(",\"tracks\":[")
        val tracks = cache.tracks
        for (i in tracks.indices) {
            val t = tracks[i]
            if (i > 0) out.write(','.code)
            out.write("{\"id\":"); JsonStream.writeString(out, t.id)
            out.write(",\"docId\":"); JsonStream.writeString(out, t.docId)
            out.write(",\"name\":"); JsonStream.writeString(out, t.name)
            out.write(",\"title\":"); JsonStream.writeString(out, t.title)
            out.write(",\"folderPath\":"); JsonStream.writeString(out, t.folderPath)
            out.write(",\"ext\":"); JsonStream.writeString(out, t.ext)
            if (t.lrcRelPath != null) {
                out.write(",\"lrcRelPath\":"); JsonStream.writeString(out, t.lrcRelPath)
            }
            if (t.lrcDocId != null) {
                out.write(",\"lrcDocId\":"); JsonStream.writeString(out, t.lrcDocId)
            }
            if (t.artist != null) {
                out.write(",\"artist\":"); JsonStream.writeString(out, t.artist)
            }
            out.write(",\"artistChecked\":"); out.write(if (t.artistChecked) "true" else "false")
            out.write('}'.code)
        }
        out.write("],\"skippedFiles\":[")
        val skipped = cache.skippedFiles
        for (i in skipped.indices) {
            val s = skipped[i]
            if (i > 0) out.write(','.code)
            out.write("{\"path\":"); JsonStream.writeString(out, s.path)
            out.write(",\"reason\":"); JsonStream.writeString(out, s.reason)
            out.write('}'.code)
        }
        out.write("],\"folderMtimes\":{")
        var first = true
        for ((k, v) in cache.folderMtimes) {
            if (!first) out.write(','.code)
            first = false
            JsonStream.writeString(out, k)
            out.write(':'.code)
            out.write(v.toString())
        }
        out.write("}}")
    }

    fun decode(text: String): LibraryIndexCache? = try {
        json.decodeFromString<LibraryIndexCache>(text)
    } catch (t: Throwable) {
        // OOM·StackOverflow 등 Error 도 포함해 앱이 꺼지지 않게 null 로 처리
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
