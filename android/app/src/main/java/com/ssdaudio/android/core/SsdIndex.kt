package com.ssdaudio.android.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.StringWriter
import java.io.Writer

/**
 * SSD 루트에 저장하는 공용 라이브러리 인덱스 `SSDAudio_index.json` 의 스키마.
 * iOS 의 Codable(`SSDIndexFile` / `SSDIndexTrack`) 과 키 이름·타입이 100% 동일하다.
 *
 * ```json
 * {
 *   "version": 1,
 *   "updatedAt": 1790000000.0,
 *   "tracks": [
 *     {"id": "가요/ㄱ/김광석/서른즈음에.mp3", "name": "서른즈음에.mp3", "title": "서른즈음에",
 *      "artist": "김광석", "ext": "MP3", "folderPath": "가요/ㄱ/김광석",
 *      "hasLrc": true, "lrcPath": "가요/ㄱ/김광석/서른즈음에.lrc"}
 *   ],
 *   "skippedFiles": ["가요/손상된 파일.mp3"],
 *   "folderMtimes": {"루트": 1790000000.0, "가요": 1789999000.0}
 * }
 * ```
 * - [SsdIndexTrack.id] / [SsdIndexTrack.lrcPath] 는 SSD 루트 기준 상대 경로다.
 * - [SsdIndexTrack.artist] / [SsdIndexTrack.lrcPath] 는 값이 없으면 JSON 에서 생략된다.
 * - [SsdIndexFile.skippedFiles] 는 건너뛴 불량 파일의 상대 경로 목록,
 *   [SsdIndexFile.folderMtimes] 는 폴더별 수정 시각(epoch seconds)이다.
 */
@Serializable
data class SsdIndexTrack(
    val id: String = "",
    val name: String = "",
    val title: String = "",
    val artist: String? = null,
    val ext: String = "",
    val folderPath: String = SSD_ROOT_FOLDER_PATH,
    val hasLrc: Boolean = false,
    val lrcPath: String? = null
)

@Serializable
data class SsdIndexFile(
    val version: Int = 1,
    val updatedAt: Double = 0.0,
    val tracks: List<SsdIndexTrack> = emptyList(),
    val skippedFiles: List<String> = emptyList(),
    val folderMtimes: Map<String, Double> = emptyMap()
)

/**
 * SSD 공용 인덱스(`SSDAudio_index.json`) 직렬화/역직렬화 및 상대 경로 기반 복원 순수 함수 모음.
 * Android(kotlinx.serialization)와 iOS(JSONEncoder/Decoder)가 같은 JSON 파일을 주고받는다.
 */
object SsdIndexSync {
    const val FILE_NAME = "SSDAudio_index.json"
    const val CURRENT_VERSION = 1
    /** 공용 인덱스의 skippedFiles(경로 문자열)를 복원할 때 붙이는 기본 사유 (iOS 와 동일) */
    const val SKIPPED_REASON_FROM_INDEX = "스캔 시 건너뜀"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        // 널 필드(artist, lrcPath)는 생략해 파일 크기를 줄인다. (iOS JSONEncoder 와 동일한 동작)
        explicitNulls = false
    }

    fun encode(file: SsdIndexFile): String {
        val sw = StringWriter(256)
        writeTo(sw, file)
        return sw.toString()
    }

    /**
     * 대용량 공용 인덱스(수십만 곡)를 거대한 JSON 문자열로 만들지 않고 [out] 에 흘려 쓴다.
     * kotlinx.serialization 기본 직렬화와 같은 키·생략 규칙(널 artist/lrcPath 생략)을 따른다.
     */
    fun writeIndex(
        out: Writer,
        tracks: List<CachedTrack>,
        skippedPaths: List<String>,
        folderMtimesMs: Map<String, Long>,
        updatedAt: Double
    ) {
        out.write("{\"version\":")
        out.write(CURRENT_VERSION.toString())
        out.write(",\"updatedAt\":")
        JsonStream.writeDouble(out, updatedAt)
        out.write(",\"tracks\":[")
        for (i in tracks.indices) {
            val t = tracks[i]
            if (i > 0) out.write(','.code)
            val lrcPath = t.lrcRelPath?.takeIf { it.isNotEmpty() }
            val artist = t.artist?.takeIf { it.isNotBlank() }
            out.write("{\"id\":")
            JsonStream.writeString(out, t.id)
            out.write(",\"name\":")
            JsonStream.writeString(out, t.name)
            out.write(",\"title\":")
            JsonStream.writeString(out, t.title)
            if (artist != null) {
                out.write(",\"artist\":")
                JsonStream.writeString(out, artist)
            }
            out.write(",\"ext\":")
            JsonStream.writeString(out, t.ext)
            out.write(",\"folderPath\":")
            JsonStream.writeString(out, t.folderPath)
            out.write(",\"hasLrc\":")
            out.write(if (lrcPath != null) "true" else "false")
            if (lrcPath != null) {
                out.write(",\"lrcPath\":")
                JsonStream.writeString(out, lrcPath)
            }
            out.write('}'.code)
        }
        out.write("],\"skippedFiles\":[")
        for (i in skippedPaths.indices) {
            if (i > 0) out.write(','.code)
            JsonStream.writeString(out, skippedPaths[i])
        }
        out.write("],\"folderMtimes\":{")
        var first = true
        for ((key, valueMs) in folderMtimesMs) {
            if (!first) out.write(','.code)
            first = false
            JsonStream.writeString(out, key)
            out.write(':'.code)
            JsonStream.writeDouble(out, valueMs / 1000.0)
        }
        out.write("}}")
    }

    /** 이미 만들어진 [SsdIndexFile] 을 스트리밍 직렬화한다. (테스트·호환용) */
    fun writeTo(out: Writer, file: SsdIndexFile) {
        out.write("{\"version\":")
        out.write(file.version.toString())
        out.write(",\"updatedAt\":")
        JsonStream.writeDouble(out, file.updatedAt)
        out.write(",\"tracks\":[")
        for (i in file.tracks.indices) {
            val t = file.tracks[i]
            if (i > 0) out.write(','.code)
            out.write("{\"id\":")
            JsonStream.writeString(out, t.id)
            out.write(",\"name\":")
            JsonStream.writeString(out, t.name)
            out.write(",\"title\":")
            JsonStream.writeString(out, t.title)
            if (t.artist != null) {
                out.write(",\"artist\":")
                JsonStream.writeString(out, t.artist)
            }
            out.write(",\"ext\":")
            JsonStream.writeString(out, t.ext)
            out.write(",\"folderPath\":")
            JsonStream.writeString(out, t.folderPath)
            out.write(",\"hasLrc\":")
            out.write(if (t.hasLrc) "true" else "false")
            if (t.lrcPath != null) {
                out.write(",\"lrcPath\":")
                JsonStream.writeString(out, t.lrcPath)
            }
            out.write('}'.code)
        }
        out.write("],\"skippedFiles\":[")
        for (i in file.skippedFiles.indices) {
            if (i > 0) out.write(','.code)
            JsonStream.writeString(out, file.skippedFiles[i])
        }
        out.write("],\"folderMtimes\":{")
        var first = true
        for ((k, v) in file.folderMtimes) {
            if (!first) out.write(','.code)
            first = false
            JsonStream.writeString(out, k)
            out.write(':'.code)
            JsonStream.writeDouble(out, v)
        }
        out.write("}}")
    }

    fun decode(text: String?): SsdIndexFile? {
        if (text.isNullOrBlank()) return null
        val decoded = try {
            json.decodeFromString<SsdIndexFile>(text)
        } catch (t: Throwable) {
            // OOM 등 Error 도 포함해 앱이 꺼지지 않게 null 로 처리
            null
        } ?: return null
        // iOS 디코더와 동일하게: hasLrc 가 없어도 lrcPath 가 있으면 가사 있음으로 본다.
        if (decoded.tracks.none { !it.hasLrc && !it.lrcPath.isNullOrEmpty() }) return decoded
        return decoded.copy(
            tracks = decoded.tracks.map { t ->
                if (!t.hasLrc && !t.lrcPath.isNullOrEmpty()) t.copy(hasLrc = true) else t
            }
        )
    }

    /**
     * 현재 라이브러리(캐시 메타데이터)에서 공통 인덱스 파일을 만든다.
     * - `hasLrc` / `lrcPath` 는 `lrcRelPath` 가 있을 때만 기록한다.
     * - [folderMtimesMs] 는 ms 단위(Long)이므로 공용 스키마에 맞춰 초(Double)로 바꿔 기록한다.
     */
    fun makeFile(
        tracks: List<CachedTrack>,
        skippedPaths: List<String>,
        folderMtimesMs: Map<String, Long>,
        updatedAt: Double
    ): SsdIndexFile {
        val items = ArrayList<SsdIndexTrack>(tracks.size)
        for (t in tracks) {
            val lrcPath = t.lrcRelPath?.takeIf { it.isNotEmpty() }
            items.add(
                SsdIndexTrack(
                    id = t.id,
                    name = t.name,
                    title = t.title,
                    artist = t.artist?.takeIf { it.isNotBlank() },
                    ext = t.ext,
                    folderPath = t.folderPath,
                    hasLrc = lrcPath != null,
                    lrcPath = lrcPath
                )
            )
        }
        val mtimes = HashMap<String, Double>(folderMtimesMs.size)
        for ((key, value) in folderMtimesMs) mtimes[key] = value / 1000.0
        return SsdIndexFile(
            version = CURRENT_VERSION,
            updatedAt = updatedAt,
            tracks = items,
            skippedFiles = skippedPaths,
            folderMtimes = mtimes
        )
    }

    /** 공용 인덱스의 곡 목록을 로컬 캐시 메타데이터(`CachedTrack`)로 바꾼다. (docId 는 비어 있음) */
    fun cachedTracks(from: SsdIndexFile): List<CachedTrack> = from.tracks.map { t ->
        val lrcPath = if (t.hasLrc) t.lrcPath?.takeIf { it.isNotEmpty() } else null
        CachedTrack(
            id = t.id,
            docId = "",
            name = t.name,
            title = t.title,
            folderPath = t.folderPath,
            ext = t.ext,
            lrcRelPath = lrcPath,
            lrcDocId = null,
            artist = t.artist?.takeIf { it.isNotBlank() },
            artistChecked = !t.artist.isNullOrBlank()
        )
    }

    /**
     * 공용 인덱스에서 곡 목록을 복원한다. SAF 문서 ID(docId)는 인덱스에 없으므로
     * [TrackItem.uri] 는 비워 두고, 재생 시점에 상대 경로로 DocumentFile URI 를 찾아 캐싱한다.
     */
    fun toTrackItems(from: SsdIndexFile): List<TrackItem> = from.tracks.map { t ->
        val lrcPath = if (t.hasLrc) t.lrcPath?.takeIf { it.isNotEmpty() } else null
        TrackItem(
            id = t.id,
            uri = "",
            name = t.name,
            title = t.title,
            folderPath = t.folderPath,
            ext = t.ext,
            lrcUri = null,
            lrcLines = emptyList(),
            artist = t.artist?.takeIf { it.isNotBlank() },
            lrcRelPath = lrcPath
        )
    }

    /** 공용 인덱스의 folderMtimes(초)를 Android 내부 캐시 단위(ms)로 바꾼다. */
    fun folderMtimesMs(from: SsdIndexFile): Map<String, Long> {
        if (from.folderMtimes.isEmpty()) return emptyMap()
        val out = HashMap<String, Long>(from.folderMtimes.size)
        for ((key, value) in from.folderMtimes) out[key] = (value * 1000.0).toLong()
        return out
    }

    fun skippedFiles(from: SsdIndexFile): List<SkippedFile> =
        from.skippedFiles.map { SkippedFile(it, SKIPPED_REASON_FROM_INDEX) }
}
