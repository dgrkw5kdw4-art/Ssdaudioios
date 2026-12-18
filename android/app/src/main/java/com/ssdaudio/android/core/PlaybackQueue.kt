package com.ssdaudio.android.core

import kotlin.random.Random

enum class RepeatMode { OFF, ALL, ONE }

/**
 * 재생 순서(큐)와 셔플·반복 정책을 담당하는 순수 클래스.
 *
 * 대용량(수십만 곡) 라이브러리에서도 전체 재생/셔플 재생이 O(1)에 즉시 시작되도록
 * **게으른 Fisher–Yates 순열**(lazy shuffle)을 사용한다.
 * - 재생 목록 id 리스트는 복사하지 않고 참조만 보관한다.
 * - 셔플 순열은 곡이 실제로 필요해질 때(다음 곡으로 넘어갈 때) 한 칸씩만 생성한다.
 *   `perm[pos]` 는 아직 확정되지 않았으면 -1 이고, -1 이면 원래 인덱스 pos 를 뜻한다.
 * - 셔플을 켜면 현재 곡을 순열의 첫 위치(0)로 고정하고 나머지를 무작위 순서로 채운다.
 *   (재생 중 셔플을 켜도 현재 곡이 끊기지 않는다.)
 * - 셔플을 끄면 원래 순서로 되돌리고 현재 곡의 원래 위치로 인덱스를 맞춘다.
 *
 * `orderIds` 는 전체 순열을 만들어 돌려주는 호환용 접근자다(O(N)). 재생 경로(ViewModel)는
 * `idAt`/`currentId`/`nextIndex`/`syncIndex` 만 사용해 O(1) 로 동작해야 한다.
 */
class PlaybackQueue(private val random: Random = Random.Default) {

    var originalIds: List<String> = emptyList()
        private set
    var shuffle: Boolean = false
        private set
    var repeatMode: RepeatMode = RepeatMode.OFF
        private set

    /** 현재 재생 위치. 셔플이면 순열 위치, 아니면 originalIds 인덱스 */
    var currentIndex: Int = -1
        private set

    // 셔플 순열: perm[pos] = originalIds 인덱스 (-1 은 아직 미확정 = pos 그대로)
    private var perm: IntArray? = null
    private var generatedCount: Int = 0

    val size: Int
        get() = originalIds.size

    val currentId: String?
        get() = idAt(currentIndex)

    /**
     * 현재 재생 순서 전체. 셔플이면 남은 순열을 전부 생성하므로 O(N) 이다.
     * (단위 테스트·호환용. 재생 경로에서는 쓰지 않는다.)
     */
    val orderIds: List<String>
        get() {
            if (!shuffle) return originalIds
            val n = originalIds.size
            if (n == 0) return emptyList()
            ensureGenerated(n - 1)
            val out = ArrayList<String>(n)
            val p = perm!!
            for (pos in 0 until n) {
                val idx = p[pos]
                out.add(originalIds[if (idx >= 0) idx else pos])
            }
            return out
        }

    /** 주어진 목록을 순서대로 재생한다. (셔플 끔, 복사 없음 O(1)) */
    fun playAll(ids: List<String>): Int {
        originalIds = ids
        shuffle = false
        perm = null
        generatedCount = 0
        currentIndex = if (ids.isEmpty()) -1 else 0
        return currentIndex
    }

    /** 주어진 목록을 무작위 순서로 섞어 재생한다. (셔플 켬, 첫 곡만 뽑고 나머지는 지연 생성 O(1)) */
    fun shufflePlay(ids: List<String>): Int {
        if (ids.isEmpty()) return -1
        originalIds = ids
        shuffle = true
        perm = IntArray(ids.size) { -1 }
        generatedCount = 0
        swapStep(0)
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
        val idx = ids.indexOf(trackId)
        return playAtIndex(ids, if (idx >= 0) idx else 0)
    }

    /** [index] 위치의 곡을 눌러 재생한다. (호출자가 미리 인덱스를 구해 두면 큰 목록에서도 빠르다) */
    fun playAtIndex(ids: List<String>, index: Int): Int {
        if (ids.isEmpty()) return -1
        originalIds = ids
        val start = index.coerceIn(0, ids.size - 1)
        if (shuffle) {
            perm = IntArray(ids.size) { -1 }
            if (start != 0) {
                perm!![0] = start
                perm!![start] = 0
            }
            generatedCount = 1
            currentIndex = 0
        } else {
            perm = null
            generatedCount = 0
            currentIndex = start
        }
        return currentIndex
    }

    /** 셔플을 토글하고 현재 곡의 새 인덱스를 돌려준다. */
    fun toggleShuffle(): Int {
        val n = size
        if (n == 0) {
            shuffle = !shuffle
            return -1
        }
        if (!shuffle) {
            val curOrig = currentIndex.coerceIn(0, n - 1)
            shuffle = true
            perm = IntArray(n) { -1 }
            if (curOrig != 0) {
                perm!![0] = curOrig
                perm!![curOrig] = 0
            }
            generatedCount = 1
            currentIndex = 0
        } else {
            val curOrig = originalIndexOfCurrent()
            shuffle = false
            perm = null
            generatedCount = 0
            currentIndex = if (curOrig >= 0) curOrig else 0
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

    /** 셔플 순열 [index] 위치에 해당하는 곡 id (필요한 만큼만 순열을 만든다) */
    fun idAt(index: Int): String? {
        val n = size
        if (index !in 0 until n) return null
        if (!shuffle) return originalIds[index]
        ensureGenerated(index)
        val p = perm ?: return originalIds[index]
        val idx = p[index]
        return originalIds[if (idx >= 0) idx else index]
    }

    /** 플레이어의 현재 위치와 큐를 동기화한다. (셔플이면 해당 위치까지 순열을 생성) */
    fun syncIndex(index: Int) {
        if (index !in 0 until size) return
        if (shuffle) ensureGenerated(index)
        currentIndex = index
    }

    /** 프로세스 재생성 등으로 큐를 미디어 목록에서 복원한다. */
    fun restoreOrder(ids: List<String>, index: Int) {
        originalIds = ids
        shuffle = false
        perm = null
        generatedCount = 0
        currentIndex = if (ids.isEmpty()) -1 else index.coerceIn(0, ids.lastIndex)
    }

    /**
     * 다음 곡 인덱스.
     * @param autoEnded true 이면 곡이 끝나서 자동으로 넘어가는 상황(반복 끔이면 -1 = 정지).
     *                  수동 '다음 곡' 버튼(autoEnded = false)은 끝에서 처음으로 감싼다.
     */
    fun nextIndex(autoEnded: Boolean = false): Int {
        val n = size
        if (n == 0) return -1
        if (currentIndex < 0) return 0
        if (currentIndex + 1 < n) return currentIndex + 1
        if (autoEnded && repeatMode == RepeatMode.OFF) return -1
        return 0
    }

    /**
     * 이전 곡 인덱스. 3초를 넘겨 듣고 있었으면 현재 곡을 처음부터 다시 재생한다.
     * 첫 곡에서 누르면 마지막 곡으로 감싼다.
     */
    fun previousIndex(positionMs: Long): Int {
        val n = size
        if (n == 0) return -1
        if (positionMs > RESTART_THRESHOLD_MS) return currentIndex.coerceAtLeast(0)
        if (currentIndex <= 0) return n - 1
        return currentIndex - 1
    }

    // ── 게으른 Fisher–Yates 순열 ────────────────────────────────────────

    private fun valueAt(pos: Int): Int {
        val p = perm
        val v = if (p != null && pos < p.size) p[pos] else -1
        return if (v >= 0) v else pos
    }

    private fun swapStep(t: Int) {
        val n = size
        val p = perm ?: IntArray(n) { -1 }.also { perm = it }
        val r = t + random.nextInt(n - t)
        val vr = if (p[r] >= 0) p[r] else r
        val vt = if (p[t] >= 0) p[t] else t
        p[t] = vr
        p[r] = vt
        generatedCount = t + 1
    }

    private fun ensureGenerated(target: Int) {
        val n = size
        if (n == 0) return
        val clamped = target.coerceIn(0, n - 1)
        while (generatedCount <= clamped) swapStep(generatedCount)
    }

    private fun originalIndexOfCurrent(): Int {
        val pos = currentIndex
        if (pos !in 0 until size) return -1
        if (!shuffle) return pos
        ensureGenerated(pos)
        val v = perm?.getOrNull(pos) ?: -1
        return if (v >= 0) v else pos
    }

    companion object {
        const val RESTART_THRESHOLD_MS = 3_000L

        /** Fisher-Yates 셔플 (전체 순서를 즉시 필요한 경우용) */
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
