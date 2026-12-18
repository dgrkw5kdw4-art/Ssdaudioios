package com.ssdaudio.android.core

import kotlin.random.Random

enum class RepeatMode { OFF, ALL, ONE }

/**
 * 재생 순서(큐)와 셔플·반복 정책을 담당하는 순수 클래스.
 *
 * - [originalIds] 는 목록이 들어온 원래 순서, [orderIds] 는 실제 재생 순서다.
 * - 셔플을 켜면 현재 곡을 맨 앞에 두고 나머지를 무작위 순서로 섞어 [orderIds] 를 만든다.
 *   (재생 중 셔플을 켜도 현재 곡이 끊기지 않는다.)
 * - 셔플을 끄면 [originalIds] 순서로 되돌리고 현재 곡의 원래 위치로 인덱스를 맞춘다.
 */
class PlaybackQueue(private val random: Random = Random.Default) {

    var originalIds: List<String> = emptyList()
        private set
    var orderIds: List<String> = emptyList()
        private set
    var currentIndex: Int = -1
        private set
    var shuffle: Boolean = false
        private set
    var repeatMode: RepeatMode = RepeatMode.OFF
        private set

    val currentId: String?
        get() = orderIds.getOrNull(currentIndex)

    /** 주어진 목록을 순서대로 재생한다. (셔플 끔) */
    fun playAll(ids: List<String>): Int {
        shuffle = false
        originalIds = ids
        orderIds = ids
        currentIndex = if (ids.isEmpty()) -1 else 0
        return currentIndex
    }

    /** 주어진 목록을 무작위 순서로 섞어 첫 곡부터 재생한다. (셔플 켬) */
    fun shufflePlay(ids: List<String>): Int {
        if (ids.isEmpty()) return -1
        shuffle = true
        originalIds = ids
        orderIds = shuffleList(ids, random)
        currentIndex = 0
        return currentIndex
    }

    /**
     * 목록에서 특정 곡을 눌러 재생한다. 셔플 상태는 유지된다.
     * - 셔플 끔: 목록 원래 순서에서 해당 곡 위치부터 재생
     * - 셔플 켬: 누른 곡을 맨 앞에 두고 나머지를 무작위로 섞는다
     */
    fun playAt(ids: List<String>, trackId: String): Int {
        if (ids.isEmpty()) return -1
        originalIds = ids
        if (shuffle) {
            orderIds = listOf(trackId) + shuffleList(ids.filter { it != trackId }, random)
            currentIndex = 0
        } else {
            orderIds = ids
            val idx = ids.indexOf(trackId)
            currentIndex = if (idx >= 0) idx else 0
        }
        return currentIndex
    }

    /** 셔플을 토글하고 현재 곡의 새 인덱스를 돌려준다. */
    fun toggleShuffle(): Int {
        if (orderIds.isEmpty()) {
            shuffle = !shuffle
            return -1
        }
        val current = currentId
        shuffle = !shuffle
        if (shuffle) {
            orderIds = if (current != null) {
                listOf(current) + shuffleList(originalIds.filter { it != current }, random)
            } else {
                shuffleList(originalIds, random)
            }
            currentIndex = 0
        } else {
            orderIds = originalIds
            val idx = current?.let { originalIds.indexOf(it) } ?: -1
            currentIndex = if (idx >= 0) idx else 0
        }
        return currentIndex
    }

    fun cycleRepeat(): RepeatMode {
        repeatMode = when (repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        return repeatMode
    }

    fun setRepeatMode(mode: RepeatMode) {
        repeatMode = mode
    }

    /** 플레이어의 현재 미디어 인덱스와 큐를 동기화한다. */
    fun syncIndex(index: Int) {
        if (index in orderIds.indices) currentIndex = index
    }

    /** 프로세스 재생성 등으로 큐를 미디어 목록에서 복원한다. */
    fun restoreOrder(ids: List<String>, index: Int) {
        originalIds = ids
        orderIds = ids
        currentIndex = if (ids.isEmpty()) -1 else index.coerceIn(0, ids.lastIndex)
    }

    /**
     * 다음 곡 인덱스.
     * @param autoEnded true 이면 곡이 끝나서 자동으로 넘어가는 상황(반복 끔이면 -1 = 정지).
     *                  수동 '다음 곡' 버튼(autoEnded = false)은 끝에서 처음으로 감싼다.
     */
    fun nextIndex(autoEnded: Boolean = false): Int {
        if (orderIds.isEmpty()) return -1
        if (currentIndex < 0) return 0
        if (currentIndex + 1 < orderIds.size) return currentIndex + 1
        if (autoEnded && repeatMode == RepeatMode.OFF) return -1
        return 0
    }

    /**
     * 이전 곡 인덱스. 3초를 넘겨 듣고 있었으면 현재 곡을 처음부터 다시 재생한다.
     * 첫 곡에서 누르면 마지막 곡으로 감싼다.
     */
    fun previousIndex(positionMs: Long): Int {
        if (orderIds.isEmpty()) return -1
        if (positionMs > RESTART_THRESHOLD_MS) return currentIndex.coerceAtLeast(0)
        if (currentIndex <= 0) return orderIds.size - 1
        return currentIndex - 1
    }

    companion object {
        const val RESTART_THRESHOLD_MS = 3_000L

        /** Fisher-Yates 셔플 */
        fun shuffleList(ids: List<String>, random: Random = Random.Default): List<String> {
            val list = ids.toMutableList()
            for (i in list.lastIndex downTo 1) {
                val j = random.nextInt(i + 1)
                val tmp = list[i]
                list[i] = list[j]
                list[j] = tmp
            }
            return list
        }
    }
}
