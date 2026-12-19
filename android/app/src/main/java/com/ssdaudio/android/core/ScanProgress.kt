package com.ssdaudio.android.core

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
 */
data class ScanProgress(
    val phase: ScanPhase = ScanPhase.IDLE,
    val currentFolder: String = "",
    val trackCount: Int = 0,
    val folderCount: Int = 0,
    val skippedCount: Int = 0,
    val incremental: Boolean = false
) {
    val isActive: Boolean
        get() = phase == ScanPhase.CONNECTING || phase == ScanPhase.SCANNING
}

/** SAF 트리 탐색 중 주기적으로 전달되는 진행 틱 (폴더 순회 중간 집계) */
data class ScanTick(
    val currentFolder: String,
    val trackCount: Int,
    val folderCount: Int,
    val skippedCount: Int
)
