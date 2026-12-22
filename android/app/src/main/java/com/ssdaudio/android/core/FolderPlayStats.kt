package com.ssdaudio.android.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random

/** 폴더 하나(대분류)의 마지막 재생 시각(ms)과 재생 횟수 */
@Serializable
data class FolderPlayRecord(
    val lastPlayedAt: Long = 0L,
    val playCount: Int = 0
)

/** 폴더 재생 기록 전체 (SharedPreferences 에 JSON 으로 저장) */
@Serializable
data class FolderPlayStats(
    val records: Map<String, FolderPlayRecord> = emptyMap()
)

/**
 * "안 들어본 폴더 랜덤 추천(오늘의 숨은 폴더)" 순수 로직.
 * - 아직 재생 기록이 없는 폴더가 있으면 그중에서 랜덤으로 하나 고른다.
 * - 모든 폴더에 기록이 있으면 마지막 재생 시각이 가장 오래된 폴더(동률이면 랜덤)를 고른다.
 */
object FolderPlayHistory {

    /** 기록이 너무 커지지 않도록 유지할 최대 항목 수 */
    const val MAX_ENTRIES = 2000

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** 곡의 folderPath("가수/아이유" 등)에서 폴더 탭 대분류 키(첫 경로 조각)를 뽑는다. 루트 직속 곡은 null. */
    fun topLevelFolderKey(folderPath: String): String? {
        val trimmed = folderPath.trim()
        if (trimmed.isEmpty() || trimmed == SSD_ROOT_FOLDER_PATH) return null
        val top = trimmed.substringBefore('/').trim()
        return top.takeIf { it.isNotEmpty() }
    }

    fun record(stats: FolderPlayStats, folderKey: String, nowMs: Long): FolderPlayStats {
        val key = folderKey.trim()
        if (key.isEmpty()) return stats
        val old = stats.records[key]
        val updated = FolderPlayRecord(
            lastPlayedAt = nowMs,
            playCount = ((old?.playCount ?: 0) + 1).coerceAtLeast(1)
        )
        val next = stats.records.toMutableMap()
        next[key] = updated
        if (next.size > MAX_ENTRIES) {
            // 가장 오래된 기록부터 정리한다.
            val oldestKeys = next.entries
                .sortedBy { it.value.lastPlayedAt }
                .take(next.size - MAX_ENTRIES)
                .map { it.key }
            for (k in oldestKeys) next.remove(k)
        }
        return FolderPlayStats(next)
    }

    /**
     * 추천 폴더 하나를 고른다.
     * @param folderPaths 폴더 탭 대분류(루트 노드) 경로 목록
     */
    fun recommend(
        folderPaths: List<String>,
        stats: FolderPlayStats,
        random: Random = Random.Default
    ): String? {
        if (folderPaths.isEmpty()) return null
        val unique = folderPaths.distinct()
        val unplayed = unique.filter { (stats.records[it]?.playCount ?: 0) <= 0 }
        if (unplayed.isNotEmpty()) {
            return unplayed[random.nextInt(unplayed.size)]
        }
        val oldestAt = unique.minOf { stats.records[it]?.lastPlayedAt ?: 0L }
        val oldest = unique.filter { (stats.records[it]?.lastPlayedAt ?: 0L) == oldestAt }
        return oldest[random.nextInt(oldest.size)]
    }

    /** 아직 한 번도 재생하지 않은 폴더 수 */
    fun unplayedCount(folderPaths: List<String>, stats: FolderPlayStats): Int =
        folderPaths.distinct().count { (stats.records[it]?.playCount ?: 0) <= 0 }

    fun encode(stats: FolderPlayStats): String = runCatching { json.encodeToString(stats) }.getOrDefault("")

    fun decode(text: String?): FolderPlayStats {
        if (text.isNullOrBlank()) return FolderPlayStats()
        return runCatching { json.decodeFromString<FolderPlayStats>(text) }
            .getOrDefault(FolderPlayStats())
    }
}
