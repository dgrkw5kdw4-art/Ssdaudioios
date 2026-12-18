package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FolderTree100kTest {

    private fun totalNodeCount(nodes: List<FolderNode>): Int =
        nodes.sumOf { 1 + totalNodeCount(it.children) }

    @Test
    fun handles100kTracksFolderTreeAndIndexCache() {
        // 10개 대분류 × 10개 아티스트 × 20개 앨범 = 2,000개 폴더, 폴더당 50곡 = 100,000곡
        val genreCount = 10
        val artistCount = 10
        val albumCount = 20
        val tracksPerFolder = 50
        val totalFolderCount = genreCount * artistCount * albumCount
        val totalTrackCount = totalFolderCount * tracksPerFolder
        assertEquals(2_000, totalFolderCount)
        assertEquals(100_000, totalTrackCount)

        val rootTreeUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic"
        val rootDocId = "primary:Music"
        val rootName = "Music"

        val folderPaths = ArrayList<String>(totalFolderCount)
        for (g in 0 until genreCount) {
            for (a in 0 until artistCount) {
                for (b in 0 until albumCount) {
                    folderPaths.add("장르$g/아티스트$a/앨범$b")
                }
            }
        }

        val tracks = ArrayList<TrackItem>(totalTrackCount)
        val cachedTracks = ArrayList<CachedTrack>(totalTrackCount)
        var docCounter = 0
        for (folderPath in folderPaths) {
            for (t in 0 until tracksPerFolder) {
                val fileName = "Track$t.flac"
                val id = "$folderPath/$fileName"
                val docId = "doc-${docCounter++}"
                val lrcId = if (t % 10 == 0) "lrc-$docCounter" else null
                val lrcDocId = if (lrcId != null) "ldoc-$docCounter" else null
                tracks.add(
                    TrackItem(
                        id = id,
                        uri = "content://ssd/$docId",
                        name = fileName,
                        title = "Track$t",
                        folderPath = folderPath,
                        ext = "FLAC",
                        lrcUri = lrcDocId?.let { "content://ssd/$it" },
                        lrcLines = emptyList()
                    )
                )
                cachedTracks.add(
                    CachedTrack(
                        id = id,
                        docId = docId,
                        name = fileName,
                        title = "Track$t",
                        folderPath = folderPath,
                        ext = "FLAC",
                        lrcRelPath = lrcId?.let { "${folderPath}/Track$t.lrc" },
                        lrcDocId = lrcDocId
                    )
                )
            }
        }
        assertEquals(totalTrackCount, tracks.size)

        // 1) 폴더별 그룹화 + 폴더 트리 생성
        val groupStart = System.nanoTime()
        val byFolder = FolderTree.groupTracksByFolder(tracks)
        val groupElapsed = (System.nanoTime() - groupStart) / 1_000_000_000.0
        assertEquals(totalFolderCount, byFolder.size)

        val treeStart = System.nanoTime()
        val tree = FolderTree.buildFolderTree(byFolder)
        val treeElapsed = (System.nanoTime() - treeStart) / 1_000_000_000.0

        assertEquals(genreCount, tree.size)
        assertEquals(totalTrackCount, tree.sumOf { it.trackCount })
        assertEquals("장르0", tree[0].name)
        assertEquals(artistCount * albumCount * tracksPerFolder, tree[0].trackCount)
        assertEquals(0, tree[0].directTrackCount)
        assertEquals(artistCount, tree[0].children.size)
        assertEquals("아티스트0", tree[0].children[0].name)
        assertEquals(albumCount * tracksPerFolder, tree[0].children[0].trackCount)
        assertEquals(albumCount, tree[0].children[0].children.size)
        val leaf = tree[0].children[0].children[0]
        assertEquals("앨범0", leaf.name)
        assertEquals("장르0/아티스트0/앨범0", leaf.path)
        assertEquals(tracksPerFolder, leaf.directTrackCount)
        assertEquals(tracksPerFolder, leaf.trackCount)
        assertTrue(leaf.children.isEmpty())
        assertEquals(genreCount + genreCount * artistCount + totalFolderCount, totalNodeCount(tree))

        // 자연 정렬: 앨범0, 앨범1, 앨범2 ... 앨범19 (사전순 아님)
        val albums = tree[0].children[0].children
        assertEquals(listOf("앨범0", "앨범1", "앨범2"), albums.take(3).map { it.name })
        assertEquals("앨범19", albums.last().name)
        assertEquals(listOf("장르0", "장르1"), tree.take(2).map { it.name })

        // 2) LibraryIndexCache JSON 인코딩/디코딩
        val savedAt = 1_800_000_000_000L
        val cache = LibraryIndexCache(
            rootTreeUri = rootTreeUri,
            rootDocId = rootDocId,
            rootName = rootName,
            savedAt = savedAt,
            tracks = cachedTracks
        )

        val encodeStart = System.nanoTime()
        val encoded = IndexCacheCodec.encode(cache)
        val encodeElapsed = (System.nanoTime() - encodeStart) / 1_000_000_000.0
        assertTrue(encoded.isNotEmpty())

        val decodeStart = System.nanoTime()
        val decoded = IndexCacheCodec.decode(encoded)
        val decodeElapsed = (System.nanoTime() - decodeStart) / 1_000_000_000.0
        assertNotNull(decoded)

        val restoredCache = decoded!!
        assertEquals(1, restoredCache.version)
        assertEquals(rootTreeUri, restoredCache.rootTreeUri)
        assertEquals(rootDocId, restoredCache.rootDocId)
        assertEquals(rootName, restoredCache.rootName)
        assertEquals(savedAt, restoredCache.savedAt)
        assertEquals(totalTrackCount, restoredCache.tracks.size)
        assertEquals(totalTrackCount / 10, restoredCache.tracks.count { it.lrcDocId != null })

        // 100,000곡 전체가 같은 순서·내용으로 왕복되는지 샘플과 경계를 확인한다.
        val sampleIndices = listOf(0, 1, 9, 10, 49, 50, 12_345, totalTrackCount - 1)
        for (i in sampleIndices) {
            val original = cachedTracks[i]
            val restored = restoredCache.tracks[i]
            assertEquals("index $i", original.id, restored.id)
            assertEquals("index $i", original.docId, restored.docId)
            assertEquals("index $i", original.name, restored.name)
            assertEquals("index $i", original.title, restored.title)
            assertEquals("index $i", original.folderPath, restored.folderPath)
            assertEquals("index $i", original.ext, restored.ext)
            assertEquals("index $i", original.lrcRelPath, restored.lrcRelPath)
            assertEquals("index $i", original.lrcDocId, restored.lrcDocId)
        }
        assertEquals("장르0/아티스트0/앨범0/Track0.lrc", restoredCache.tracks[0].lrcRelPath)
        assertNull(restoredCache.tracks[1].lrcDocId)
        assertEquals("장르0/아티스트0/앨범0/Track10.lrc", restoredCache.tracks[10].lrcRelPath)
        assertNull(restoredCache.tracks[9].lrcRelPath)

        // 3) 실제 파일 저장/복원 정합성 (library_index_v1.json)
        val tempDir = Files.createTempDirectory("SSDAudioIndexCache100k").toFile()
        try {
            val cacheFile = File(tempDir, "library_index_v1.json")
            val fileStart = System.nanoTime()
            cacheFile.writeText(encoded, Charsets.UTF_8)
            val text = cacheFile.readText(Charsets.UTF_8)
            val decodedFromFile = IndexCacheCodec.decode(text)
            val fileElapsed = (System.nanoTime() - fileStart) / 1_000_000_000.0

            assertNotNull(decodedFromFile)
            assertEquals(totalTrackCount, decodedFromFile!!.tracks.size)
            assertEquals(cachedTracks.first().id, decodedFromFile.tracks.first().id)
            assertEquals(cachedTracks.last().id, decodedFromFile.tracks.last().id)
            assertEquals(rootTreeUri, decodedFromFile.rootTreeUri)
            assertEquals(encoded.length, text.length)

            println(
                "[100k] group=${groupElapsed}s tree=${treeElapsed}s encode=${encodeElapsed}s " +
                    "decode=${decodeElapsed}s file=${fileElapsed}s bytes=${encoded.length}"
            )

            // 대용량에서도 선형 시간으로 유지되는지 확인할 여유 있는 상한
            assertTrue("group too slow: ${groupElapsed}s", groupElapsed < 5.0)
            assertTrue("tree too slow: ${treeElapsed}s", treeElapsed < 5.0)
            assertTrue("encode too slow: ${encodeElapsed}s", encodeElapsed < 15.0)
            assertTrue("decode too slow: ${decodeElapsed}s", decodeElapsed < 15.0)
            assertTrue("file roundtrip too slow: ${fileElapsed}s", fileElapsed < 20.0)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun naturalCompareHandlesNumbersAndKorean() {
        assertTrue(FolderTree.naturalCompare("Track2", "Track10") < 0)
        assertTrue(FolderTree.naturalCompare("앨범2", "앨범10") < 0)
        assertTrue(FolderTree.naturalCompare("AlbumA", "AlbumB") < 0)
        assertEquals(0, FolderTree.naturalCompare("Track10", "track10"))
        assertTrue(FolderTree.naturalCompare("01", "1") == 0 || FolderTree.naturalCompare("01", "1") < 0)
    }
}
