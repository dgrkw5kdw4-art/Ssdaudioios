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
 */
data class TrackItem(
    val id: String,
    val uri: String,
    val name: String,
    val title: String,
    val folderPath: String,
    val ext: String,
    val lrcUri: String? = null,
    val lrcLines: List<LrcLine> = emptyList()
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

@Serializable
data class Playlist(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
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
    val lrcDocId: String? = null
)

@Serializable
data class LibraryIndexCache(
    val version: Int = 1,
    val rootTreeUri: String,
    val rootDocId: String = "",
    val rootName: String,
    val savedAt: Long,
    val tracks: List<CachedTrack>
)
