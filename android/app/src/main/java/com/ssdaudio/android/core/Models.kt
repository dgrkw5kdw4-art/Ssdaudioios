package com.ssdaudio.android.core

import kotlinx.serialization.Serializable
import java.util.UUID

/** 루트(SSD 최상위) 바로 아래에 있는 곡들의 folderPath 표기 (iOS 버전과 동일) */
const val SSD_ROOT_FOLDER_PATH = "루트"

/**
 * 라이브러리의 한 곡.
 * - [id]: SSD 루트 기준 상대 경로 (캐시·즐겨찾기·플레이리스트 매칭 키)
 * - [uri]: SAF document URI 문자열 (content://...)
 * - [lrcUri]: 같은 폴더/파일명으로 매칭된 .lrc 문서 URI 문자열
 * - [artist]: 가수명. 스캔 시 파일명(`가수 - 제목.ext`)에서 추론하거나,
 *   백그라운드 태그 인덱싱이 메타데이터(Artist/AlbumArtist)에서 채운다. 모르면 null.
 */
data class TrackItem(
    val id: String,
    val uri: String,
    val name: String,
    val title: String,
    val folderPath: String,
    val ext: String,
    val lrcUri: String? = null,
    val lrcLines: List<LrcLine> = emptyList(),
    val artist: String? = null,
    /**
     * SSDAudio_index.json 에서 복원한 곡처럼 SAF 문서 URI 를 아직 모를 때의 .lrc 상대 경로.
     * 재생 시점에 상대 경로로 DocumentFile URI 를 찾아 lrcUri 로 채운다.
     */
    val lrcRelPath: String? = null
)

/** 폴더 트리 노드. [trackCount] 는 하위 폴더 포함 총 곡 수, [directTrackCount] 는 이 폴더 직속 곡 수 */
data class FolderNode(
    val id: String,
    val name: String,
    val path: String,
    val trackCount: Int,
    val directTrackCount: Int = 0,
    val children: List<FolderNode>
)

/** 싱크 가사 한 줄 (초 단위 시간 + 텍스트) */
data class LrcLine(
    val time: Double,
    val text: String
)

/** 스캔·태그 인덱싱·재생 중 건너뛴 불량 파일 (상대 경로 + 사유) */
@Serializable
data class SkippedFile(
    val path: String,
    val reason: String
)

@Serializable
data class Playlist(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val trackIds: List<String> = emptyList()
)

/** SharedPreferences 에 JSON 으로 저장되는 사용자 보관함 데이터 */
@Serializable
data class SavedLibraryData(
    val favorites: List<String> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val lrcOffsets: Map<String, Double> = emptyMap()
)

/**
 * 로컬 인덱스 캐시(library_index_v1.json)에 저장되는 가벼운 곡 메타데이터.
 * SAF 문서는 상대 경로만으로 다시 열 수 없으므로 [docId] / [lrcDocId] 도 함께 저장한다.
 * - [artist]: 태그/파일명에서 얻은 가수명 (기존 캐시 JSON에는 없을 수 있으므로 기본값 null)
 * - [artistChecked]: 태그 인덱싱을 이미 시도했는지 여부. 태그가 없는 곡을 다음 실행에서
 *   다시 열지 않도록 기록한다. (기존 캐시에는 없을 수 있으므로 기본값 false)
 */
@Serializable
data class CachedTrack(
    val id: String,
    val docId: String = "",
    val name: String,
    val title: String,
    val folderPath: String,
    val ext: String,
    val lrcRelPath: String? = null,
    val lrcDocId: String? = null,
    val artist: String? = null,
    val artistChecked: Boolean = false
)

@Serializable
data class LibraryIndexCache(
    val version: Int = 1,
    val rootTreeUri: String,
    val rootDocId: String = "",
    val rootName: String,
    val savedAt: Long,
    val tracks: List<CachedTrack>,
    val skippedFiles: List<SkippedFile> = emptyList(),
    /** 폴더(상대 경로, 루트는 "루트")별 마지막 수정 시각(ms). 증분 재스캔 판단에 쓴다. 기존 캐시에는 없을 수 있다. */
    val folderMtimes: Map<String, Long> = emptyMap()
)
