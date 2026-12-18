package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanBuilderTest {

    private val audioExts = setOf("mp3", "m4a", "wav", "flac", "aac", "ogg", "opus")

    private fun file(docId: String, relPath: String): ScannedFile {
        val name = relPath.substringAfterLast('/')
        return ScannedFile(docId = docId, relPath = relPath, name = name)
    }

    @Test
    fun matchesSameFolderLrcFirstAndFallsBackByBaseName() {
        val files = listOf(
            file("d-root", "RootSong.m4a"),
            file("d-first", "AlbumA/First Track.mp3"),
            file("d-mixed", "AlbumA/MixedCase.MP3"),
            file("d-nolrc", "AlbumA/NoLrc.wav"),
            file("d-shared-a", "AlbumA/Shared.mp3"),
            file("d-fallback", "AlbumA/Disc1/Fallback.flac"),
            file("d-shared-b", "AlbumB/Shared.mp3"),
            file("d-notes", "AlbumB/notes.txt"),
            file("d-hidden", "AlbumA/.hidden.mp3"),
            // 같은 폴더의 LRC (파일명 대소문자·확장자 대소문자 무시)
            file("l-first", "AlbumA/First Track.lrc"),
            file("l-mixed", "AlbumA/mixedcase.LRC"),
            // 같은 base 이름이 여러 폴더에 있을 때는 같은 폴더의 LRC 가 우선한다.
            file("l-shared-a", "AlbumA/Shared.lrc"),
            file("l-shared-b", "AlbumB/Shared.lrc"),
            // 같은 폴더에 LRC 가 없으면 다른 폴더의 동일 base 이름 LRC 로 폴백한다.
            file("l-fallback", "AlbumB/Fallback.lrc")
        )

        val outcome = ScanBuilder.build(
            files = files,
            audioExts = audioExts,
            uriFor = { docId -> "content://ssd/$docId" }
        )
        val tracks = outcome.tracks

        // 오디오가 아닌 파일(notes.txt), 숨김 파일(.hidden.mp3)은 제외된다.
        assertEquals(7, tracks.size)
        assertEquals(5, outcome.lrcCount)

        val byId = tracks.associateBy { it.id }

        val rootSong = byId["RootSong.m4a"]
        assertNotNull(rootSong)
        assertEquals(SSD_ROOT_FOLDER_PATH, rootSong?.folderPath)
        assertEquals("RootSong", rootSong?.title)
        assertEquals("M4A", rootSong?.ext)
        assertNull(rootSong?.lrcUri)
        assertEquals("content://ssd/d-root", rootSong?.uri)

        val firstTrack = byId["AlbumA/First Track.mp3"]
        assertEquals("AlbumA", firstTrack?.folderPath)
        assertEquals("First Track", firstTrack?.title)
        assertEquals("MP3", firstTrack?.ext)
        assertEquals("content://ssd/l-first", firstTrack?.lrcUri)

        val mixedCase = byId["AlbumA/MixedCase.MP3"]
        assertEquals("MixedCase", mixedCase?.title)
        assertEquals("MP3", mixedCase?.ext)
        assertEquals("content://ssd/l-mixed", mixedCase?.lrcUri)

        val noLrc = byId["AlbumA/NoLrc.wav"]
        assertEquals("AlbumA", noLrc?.folderPath)
        assertNull(noLrc?.lrcUri)

        val sharedA = byId["AlbumA/Shared.mp3"]
        assertEquals("content://ssd/l-shared-a", sharedA?.lrcUri)

        val sharedB = byId["AlbumB/Shared.mp3"]
        assertEquals("AlbumB", sharedB?.folderPath)
        assertEquals("content://ssd/l-shared-b", sharedB?.lrcUri)
        // 같은 폴더 LRC 우선 규칙: AlbumA/Shared.lrc 가 AlbumB/Shared.mp3 에 매칭되면 안 된다.
        assertNotEquals("content://ssd/l-shared-a", sharedB?.lrcUri)

        val fallback = byId["AlbumA/Disc1/Fallback.flac"]
        assertEquals("AlbumA/Disc1", fallback?.folderPath)
        assertEquals("Fallback", fallback?.title)
        assertEquals("FLAC", fallback?.ext)
        assertEquals("content://ssd/l-fallback", fallback?.lrcUri)

        // 정렬: folderPath → name 자연 정렬 오름차순
        for (idx in 1 until tracks.size) {
            val prev = tracks[idx - 1]
            val cur = tracks[idx]
            val cmp = if (prev.folderPath == cur.folderPath) {
                FolderTree.naturalCompare(prev.name, cur.name)
            } else {
                FolderTree.naturalCompare(prev.folderPath, cur.folderPath)
            }
            assertTrue("정렬 위반: ${prev.id} -> ${cur.id}", cmp <= 0)
        }

        // 캐시 메타데이터도 같은 순서·내용으로 만들어진다.
        assertEquals(tracks.map { it.id }, outcome.cachedTracks.map { it.id })
        val cachedFallback = outcome.cachedTracks.first { it.id == "AlbumA/Disc1/Fallback.flac" }
        assertEquals("d-fallback", cachedFallback.docId)
        assertEquals("l-fallback", cachedFallback.lrcDocId)
        assertEquals("AlbumB/Fallback.lrc", cachedFallback.lrcRelPath)
        val cachedRoot = outcome.cachedTracks.first { it.id == "RootSong.m4a" }
        assertNull(cachedRoot.lrcDocId)
        assertNull(cachedRoot.lrcRelPath)

        // 스캔 결과로 폴더 트리 구성: "루트" 는 별도 합성 노드를 만들지 않는다.
        val byFolder = FolderTree.groupTracksByFolder(tracks)
        val tree = FolderTree.buildFolderTree(byFolder)
        assertEquals(listOf("AlbumA", "AlbumB"), tree.map { it.name })
        val albumA = tree.first { it.name == "AlbumA" }
        assertEquals(5, albumA.trackCount) // First, MixedCase, NoLrc, Shared + Disc1/Fallback
        assertEquals(4, albumA.directTrackCount)
        assertEquals(listOf("Disc1"), albumA.children.map { it.name })
        assertEquals(1, albumA.children.first().trackCount)
        assertEquals(1, tree.first { it.name == "AlbumB" }.trackCount)
    }
}
