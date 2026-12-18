package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PlaybackQueuePerfTest {

    @Test
    fun shufflePlayAndSequentialNextAreFastOn100kTracks() {
        val count = 100_000
        val ids = ArrayList<String>(count)
        for (i in 0 until count) ids.add("장르${i % 10}/아티스트${i % 100}/Track$i.flac")

        val queue = PlaybackQueue(Random(42))

        val start = System.nanoTime()
        val startIndex = queue.shufflePlay(ids)
        val shuffleElapsedMs = (System.nanoTime() - start) / 1_000_000.0

        assertEquals(0, startIndex)
        assertTrue(queue.shuffle)
        assertEquals(count, queue.size)

        // 셔플 후 연속 playNext: nextIndex + syncIndex + currentId 가 O(1) 이어야 한다.
        // (orderIds 처럼 전체 순열을 만드는 접근자는 쓰지 않는다.)
        val steps = 1_000
        val seen = HashSet<String>(steps * 2)
        val nextStart = System.nanoTime()
        var current = queue.currentId!!
        seen.add(current)
        for (i in 0 until steps - 1) {
            val next = queue.nextIndex(autoEnded = false)
            assertTrue(next in 0 until count)
            queue.syncIndex(next)
            val id = queue.currentId!!
            assertTrue(seen.add(id))   // 순열이므로 연속 구간에서 중복이 없어야 한다.
            assertFalse(id == current) // 바로 이전 곡과 다름
            current = id
        }
        val nextElapsedMs = (System.nanoTime() - nextStart) / 1_000_000.0

        println(
            "[100k-queue] shufflePlay=${"%.2f".format(shuffleElapsedMs)}ms " +
                "playNext x$steps=${"%.2f".format(nextElapsedMs)}ms"
        )
        assertTrue("shufflePlay too slow: ${shuffleElapsedMs}ms", shuffleElapsedMs < 100.0)
        assertTrue("shuffle playNext x$steps too slow: ${nextElapsedMs}ms", nextElapsedMs < 500.0)
    }

    @Test
    fun playAllIsInstantOn100kTracks() {
        val count = 100_000
        val ids = (0 until count).map { "Folder${it % 50}/Track$it.mp3" }
        val queue = PlaybackQueue(Random(1))

        val start = System.nanoTime()
        val idx = queue.playAll(ids)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000.0

        assertEquals(0, idx)
        assertFalse(queue.shuffle)
        assertEquals("Folder0/Track0.mp3", queue.currentId)
        println("[100k-queue] playAll=${"%.2f".format(elapsedMs)}ms")
        assertTrue("playAll too slow: ${elapsedMs}ms", elapsedMs < 100.0)
    }

    @Test
    fun lazyShuffleCoversAllTracksWhenMaterialized() {
        val ids = (0 until 50).map { "T/Track$it.mp3" }
        val queue = PlaybackQueue(Random(7))
        queue.shufflePlay(ids)

        // 일부만 진행한 뒤 전체 순열을 요청해도 중복·누락 없이 전체를 덮어야 한다.
        for (i in 0 until 10) {
            queue.syncIndex(queue.nextIndex(autoEnded = false))
        }
        val order = queue.orderIds
        assertEquals(ids.size, order.size)
        assertEquals(ids.toSet(), order.toSet())
        assertEquals(queue.currentId, order[queue.currentIndex])
    }
}
