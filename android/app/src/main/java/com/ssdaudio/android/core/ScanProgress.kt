package com.ssdaudio.android.core

import java.util.Locale
import kotlin.math.roundToInt

/** 스캔 단계 (상단 스캔 진행 배너 표시용) */
enum class ScanPhase {
    IDLE,
    CONNECTING,
    SCANNING,
    FINISHED,
    FAILED
}

/**
 * 라이브러리 스캔 진행 상황.
 * 스캔·재스캔 중에는 실시간 곡 수/폴더 수/불량 수와 현재 탐색 중인 폴더를,
 * 끝난 뒤에는 최종 합계(총 곡 수·폴더 수·불량 파일 수)를 담는다.
 *
 * @param totalFolders 전체 폴더 수를 미리 알 수 있을 때(증분 재스캔 등) 그 값. 모르면 0 → 진행 바는 indeterminate.
 * @param startedAtMs 스캔 시작 시각(epoch ms). 0이면 경과 시간을 표시하지 않는다.
 */
data class ScanProgress(
    val phase: ScanPhase = ScanPhase.IDLE,
    val currentFolder: String = "",
    val trackCount: Int = 0,
    val folderCount: Int = 0,
    val skippedCount: Int = 0,
    val incremental: Boolean = false,
    val totalFolders: Int = 0,
    val startedAtMs: Long = 0L
) {
    val isActive: Boolean
        get() = phase == ScanPhase.CONNECTING || phase == ScanPhase.SCANNING

    /** 전체 폴더 수를 미리 알고 있는지 */
    val hasKnownTotal: Boolean
        get() = totalFolders > 0

    /** 0..1 진행률. 전체 폴더 수를 모르면 null (indeterminate) */
    val fraction: Float?
        get() = if (totalFolders > 0) {
            (folderCount.toFloat() / totalFolders.toFloat()).coerceIn(0f, 1f)
        } else null
}

/** SAF 트리 탐색 중 주기적으로 전달되는 진행 틱 (폴더 순회 중간 집계) */
data class ScanTick(
    val currentFolder: String,
    val trackCount: Int,
    val folderCount: Int,
    val skippedCount: Int,
    /** 전체 폴더 수를 미리 알 수 있을 때 그 값, 모르면 0 */
    val totalFolders: Int = 0
)

/**
 * 스캔 진행도 UI 전용 순수 포맷터.
 * Compose UI와 분리해 단위 테스트로 숫자 표기·경과 시간·진행률·헤더 상태를 검증한다.
 */
object ScanProgressFormat {
    /** 천 단위 콤마: 12345 → "12,345" */
    fun count(n: Int): String = String.format(Locale.US, "%,d", n)

    /** 경과 시간: 83,000ms → "01:23", 3,661,000ms → "1:01:01" */
    fun elapsed(elapsedMs: Long): String {
        val totalSec = (elapsedMs.coerceAtLeast(0L) / 1000L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    /** 폴더 수 표기: 전체를 알면 "폴더 48 / 320", 모르면 "폴더 48개" */
    fun folderLine(progress: ScanProgress): String =
        if (progress.totalFolders > 0) {
            "폴더 ${count(progress.folderCount)} / ${count(progress.totalFolders)}"
        } else {
            "폴더 ${count(progress.folderCount)}개"
        }

    /** 진행률(%) — 전체 폴더 수를 모르면 null */
    fun percent(progress: ScanProgress): Int? =
        progress.fraction?.let { (it * 100f).roundToInt() }

    /** 완료 요약 한 줄: "스캔 완료 · 총 12,345곡 · 320폴더 · 불량 3건" */
    fun summary(progress: ScanProgress): String {
        val head = if (progress.incremental) "재스캔 완료" else "스캔 완료"
        val body = "$head · 총 ${count(progress.trackCount)}곡 · ${count(progress.folderCount)}폴더"
        return if (progress.skippedCount > 0) {
            "$body · 불량 ${count(progress.skippedCount)}건"
        } else body
    }

    /**
     * 상단 헤더에 넣는 짧은 상태 문구.
     * 헤더는 버튼들과 같은 줄이라 숫자·긴 문구를 넣으면 잘리므로,
     * 스캔 중에는 기기명과 단계만 짧게 보여 주고 실시간 수치는 바로 아래 배너가 담당한다.
     */
    fun headerStatus(
        rootName: String?,
        scanning: Boolean,
        progress: ScanProgress,
        statusMessage: String
    ): String {
        val root = rootName?.takeIf { it.isNotBlank() }
        val disconnected = statusMessage.contains("연결되지 않았") ||
            statusMessage.contains("권한이 없") ||
            statusMessage.contains("저장된 SSD 폴더가 없")
        return when {
            scanning && progress.incremental && root != null -> "$root · 재스캔 중"
            scanning && root != null -> "$root · 스캔 중"
            scanning -> "SSD 스캔 중"
            progress.phase == ScanPhase.FAILED -> "스캔 실패"
            disconnected -> statusMessage
            progress.phase == ScanPhase.CONNECTING && root != null -> "$root 연결 중"
            progress.phase == ScanPhase.FINISHED && root != null -> "$root 연결됨"
            else -> statusMessage
        }
    }
}
