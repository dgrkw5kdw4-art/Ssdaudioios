package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SearchAndQueueTest {

    private fun makeTrack(relativePath: String, folderPath: String): TrackItem {
        val fileName = relativePath.substringAfterLast('/')
        val title = if (fileName.contains('.')) fileName.substringBeforeLast('.') else fileName
        val ext = if (fileName.contains('.')) fileName.substringAfterLast('.').uppercase() else ""
        return TrackItem(
            id = relativePath,
            uri = "content://ssd/$relativePath",
            name = fileName,
            title = title,
            folderPath = folderPath,
            ext = ext,
            lrcUri = null,
            lrcLines = emptyList()
        )
    }

    private fun sampleTracks(): List<TrackItem> = listOf(
        makeTrack("Jazz/Ballad/Blue Moon.mp3", "Jazz/Ballad"),
        makeTrack("Jazz/Ballad/Autumn Leaves.flac", "Jazz/Ballad"),
        makeTrack("Jazz/Upbeat/Sunny.wav", "Jazz/Upbeat"),
        makeTrack("Jazz/Upbeat/Take Five.mp3", "Jazz/Upbeat"),
        makeTrack("Classical/Piano/Moonlight Sonata.mp3", "Classical/Piano"),
        makeTrack("Classical/Piano/봄의 노래.mp3", "Classical/Piano"),
        makeTrack("K-Pop/봄날.m4a", "K-Pop"),
        makeTrack("RootSong.m4a", SSD_ROOT_FOLDER_PATH)
    )

    @Test
    fun groupsTracksAndBuildsFolderTree() {
        val tracks = sampleTracks()
        val byFolder = FolderTree.groupTracksByFolder(tracks)
        val tree = FolderTree.buildFolderTree(byFolder)

        assertEquals(5, byFolder.size) // Jazz/Ballad, Jazz/Upbeat, Classical/Piano, K-Pop, 루트
        assertEquals(listOf("Classical", "Jazz", "K-Pop"), tree.map { it.name })

        val jazz = tree.first { it.name == "Jazz" }
        assertEquals(4, jazz.trackCount)
        assertEquals(0, jazz.directTrackCount)
        assertEquals(listOf("Ballad", "Upbeat"), jazz.children.map { it.name })
        assertEquals(2, jazz.children.first { it.name == "Ballad" }.directTrackCount)
        assertEquals(2, jazz.children.first { it.name == "Ballad" }.trackCount)
        assertEquals(2, tree.first { it.name == "Classical" }.trackCount)
        assertEquals(1, tree.first { it.name == "K-Pop" }.trackCount)

        assertEquals(
            listOf("Jazz/Ballad/Blue Moon.mp3", "Jazz/Ballad/Autumn Leaves.flac"),
            FolderTree.tracksIncludingSubfolders(tracks, "Jazz/Ballad").map { it.id }
        )
        assertEquals(
            listOf(
                "Jazz/Ballad/Blue Moon.mp3",
                "Jazz/Ballad/Autumn Leaves.flac",
                "Jazz/Upbeat/Sunny.wav",
                "Jazz/Upbeat/Take Five.mp3"
            ),
            FolderTree.tracksIncludingSubfolders(tracks, "Jazz").map { it.id }
        )
        assertTrue(FolderTree.tracksIncludingSubfolders(tracks, "Unknown").isEmpty())
        assertEquals("Jazz/Ballad", FolderTree.findNode(tree, "Jazz/Ballad")?.path)
        assertEquals(null, FolderTree.findNode(tree, "No/Such/Folder"))
    }

    @Test
    fun searchesTrackTitleOnlyWithLimitAndTruncatedFlag() {
        val tracks = sampleTracks()

        // 곡 검색(searchTracks)은 곡 제목(track.title)에만 반영한다.
        val titleResult = FolderTree.searchTracks(tracks, "blue", 200)
        assertEquals(listOf("Jazz/Ballad/Blue Moon.mp3"), titleResult.first.map { it.id })
        assertFalse(titleResult.second)

        val koreanResult = FolderTree.searchTracks(tracks, "봄", 200)
        assertEquals(
            setOf("Classical/Piano/봄의 노래.mp3", "K-Pop/봄날.m4a"),
            koreanResult.first.map { it.id }.toSet()
        )
        assertFalse(koreanResult.second)

        // 폴더 경로·확장자명만 맞는 곡은 곡 섹션에 섞이지 않는다 (폴더는 searchFolders 가 담당).
        assertTrue(FolderTree.searchTracks(tracks, "jazz/ballad", 200).first.isEmpty())
        assertTrue(FolderTree.searchTracks(tracks, ".flac", 200).first.isEmpty())
        assertTrue(FolderTree.searchTracks(tracks, "jazz", 200).first.isEmpty())

        // "n" 은 Blue Moon, Autumn Leaves, Sunny, Moonlight Sonata, RootSong 5곡의 제목에 들어간다.
        val limited = FolderTree.searchTracks(tracks, "n", 2)
        assertEquals(
            listOf("Jazz/Ballad/Blue Moon.mp3", "Jazz/Ballad/Autumn Leaves.flac"),
            limited.first.map { it.id }
        )
        assertTrue(limited.second)

        val exact = FolderTree.searchTracks(tracks, "n", 5)
        assertEquals(5, exact.first.size)
        assertFalse(exact.second)

        val none = FolderTree.searchTracks(tracks, "존재하지않는검색어", 200)
        assertTrue(none.first.isEmpty())
        assertFalse(none.second)

        val blank = FolderTree.searchTracks(tracks, "   \n", 200)
        assertTrue(blank.first.isEmpty())
        assertFalse(blank.second)
    }

    @Test
    fun playbackQueueHandlesPlayAllNextPreviousRepeat() {
        val ids = (0 until 5).map { "Mix/Track$it.mp3" }
        val queue = PlaybackQueue(Random(42))

        // 전체 재생: 셔플을 끄고 목록 순서대로 첫 곡부터
        queue.setRepeatMode(RepeatMode.OFF)
        val start = queue.playAll(ids)
        assertEquals(0, start)
        assertFalse(queue.shuffle)
        assertEquals(ids, queue.orderIds)
        assertEquals("Mix/Track0.mp3", queue.currentId)

        // 다음 곡
        val next1 = queue.nextIndex(autoEnded = false)
        assertEquals(1, next1)
        queue.syncIndex(next1)
        assertEquals("Mix/Track1.mp3", queue.currentId)
        val next2 = queue.nextIndex(autoEnded = false)
        assertEquals(2, next2)
        queue.syncIndex(next2)

        // 3초 이내 이전 곡 -> 앞 곡 / 3초 초과 -> 현재 곡 처음부터
        assertEquals(1, queue.previousIndex(1_000L))
        assertEquals(2, queue.previousIndex(3_001L))
        queue.syncIndex(1)
        assertEquals("Mix/Track1.mp3", queue.currentId)

        // 첫 곡에서 이전 곡 -> 마지막 곡으로 감쌈
        queue.syncIndex(0)
        assertEquals(4, queue.previousIndex(1_000L))

        // 끝 곡에서 수동 다음 곡 -> 처음 곡으로 감쌈
        queue.syncIndex(4)
        assertEquals(0, queue.nextIndex(autoEnded = false))
        // 끝 곡에서 곡이 끝나 자동 전환: 반복 끔이면 -1(정지), 전체 반복이면 처음 곡
        assertEquals(-1, queue.nextIndex(autoEnded = true))
        queue.cycleRepeat()
        assertEquals(RepeatMode.ALL, queue.repeatMode)
        assertEquals(0, queue.nextIndex(autoEnded = true))
        queue.cycleRepeat()
        assertEquals(RepeatMode.ONE, queue.repeatMode)
        assertEquals(0, queue.nextIndex(autoEnded = true))
        queue.cycleRepeat()
        assertEquals(RepeatMode.OFF, queue.repeatMode)

        // 빈 목록은 아무것도 바꾸지 않는다.
        assertEquals(-1, queue.playAll(emptyList()))
        assertEquals(null, queue.currentId)
        assertEquals(-1, queue.nextIndex())
        assertEquals(-1, queue.previousIndex(0L))
    }

    @Test
    fun shufflePlayProducesPermutationWithoutRepeatsUntilExhausted() {
        val ids = (0 until 20).map { "S/Track$it.mp3" }
        val queue = PlaybackQueue(Random(7))

        val start = queue.shufflePlay(ids)
        assertEquals(0, start)
        assertTrue(queue.shuffle)
        assertEquals(ids.size, queue.orderIds.size)
        assertEquals(ids.toSet(), queue.orderIds.toSet())
        assertTrue(queue.currentId in ids)

        // 셔플 상태에서 다음 곡을 끝까지 따라가면 20곡이 한 번씩 모두 나온다.
        val seen = ArrayList<String>()
        seen.add(queue.currentId!!)
        for (i in 0 until ids.size - 1) {
            val next = queue.nextIndex(autoEnded = false)
            assertTrue(next in ids.indices)
            queue.syncIndex(next)
            seen.add(queue.currentId!!)
        }
        assertEquals(ids.size, seen.toSet().size)
        assertEquals(ids.toSet(), seen.toSet())
        for (i in 1 until seen.size) assertNotEquals(seen[i - 1], seen[i])

        // 같은 시드는 같은 셔플 순서를 만든다.
        val q1 = PlaybackQueue(Random(123))
        val q2 = PlaybackQueue(Random(123))
        q1.shufflePlay(ids)
        q2.shufflePlay(ids)
        assertEquals(q1.orderIds, q2.orderIds)
    }

    @Test
    fun toggleShuffleKeepsCurrentTrackAndRestoresOriginalOrder() {
        val ids = (0 until 6).map { "D/Track$it.mp3" }
        val queue = PlaybackQueue(Random(99))
        queue.playAll(ids)
        queue.syncIndex(2)
        assertEquals("D/Track2.mp3", queue.currentId)

        // 셔플 켬: 현재 곡이 맨 앞(인덱스 0)에 오고 나머지는 무작위
        val shuffledIndex = queue.toggleShuffle()
        assertTrue(queue.shuffle)
        assertEquals(0, shuffledIndex)
        assertEquals("D/Track2.mp3", queue.currentId)
        assertEquals(ids.toSet(), queue.orderIds.toSet())
        assertEquals(ids.size, queue.orderIds.size)

        // 셔플 끔: 원래 순서로 돌아오고 현재 곡의 원래 위치(2)로 인덱스가 맞춰진다.
        val restoredIndex = queue.toggleShuffle()
        assertFalse(queue.shuffle)
        assertEquals(2, restoredIndex)
        assertEquals(ids, queue.orderIds)
        assertEquals("D/Track2.mp3", queue.currentId)

        // 빈 큐에서도 토글은 상태만 바꾼다.
        val emptyQueue = PlaybackQueue(Random(1))
        assertFalse(emptyQueue.shuffle)
        assertEquals(-1, emptyQueue.toggleShuffle())
        assertTrue(emptyQueue.shuffle)
    }

    @Test
    fun playAtRespectsShuffleState() {
        val ids = (0 until 5).map { "P/Track$it.mp3" }
        val queue = PlaybackQueue(Random(5))

        // 셔플 끔: 누른 곡 위치부터 원래 순서대로
        val idx = queue.playAt(ids, "P/Track3.mp3")
        assertEquals(3, idx)
        assertFalse(queue.shuffle)
        assertEquals(ids, queue.orderIds)
        assertEquals("P/Track3.mp3", queue.currentId)

        // 셔플 켬: 누른 곡을 맨 앞에 두고 나머지를 무작위로 섞는다.
        queue.shufflePlay(ids)
        assertTrue(queue.shuffle)
        val idx2 = queue.playAt(ids, "P/Track4.mp3")
        assertEquals(0, idx2)
        assertTrue(queue.shuffle)
        assertEquals("P/Track4.mp3", queue.currentId)
        assertEquals(ids.toSet(), queue.orderIds.toSet())
        assertEquals(ids.size, queue.orderIds.size)
        assertEquals("P/Track4.mp3", queue.orderIds.first())

        // 빈 목록은 -1
        assertEquals(-1, queue.playAt(emptyList(), "X"))
        assertNotNull(queue.currentId)
    }
}
