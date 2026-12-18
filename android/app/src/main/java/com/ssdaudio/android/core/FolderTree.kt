package com.ssdaudio.android.core

/**
 * 대용량(수십만 곡) 라이브러리를 위한 폴더 그룹화·폴더 트리 빌드·검색 순수 함수 모음.
 * Android 프레임워크에 의존하지 않으므로 JVM 단위 테스트에서 그대로 검증한다.
 */
object FolderTree {

    /** 폴더 경로별로 곡을 묶는다. */
    fun groupTracksByFolder(tracks: List<TrackItem>): Map<String, List<TrackItem>> {
        val dict = HashMap<String, MutableList<TrackItem>>(256)
        for (track in tracks) {
            dict.getOrPut(track.folderPath) { ArrayList() }.add(track)
        }
        return dict
    }

    /**
     * 참조 기반 폴더 트리 빌더. 고유 폴더 경로마다 노드를 한 번만 만들고
     * 직속 곡 수를 상위 노드로 누적하므로 O(N) 에 가깝게 동작한다.
     * 루트 직속 곡("루트")은 별도 섹션에서 보여주므로 합성 노드를 만들지 않는다.
     */
    fun buildFolderTree(tracksByFolder: Map<String, List<TrackItem>>): List<FolderNode> {
        class Node(val name: String, val path: String) {
            var total: Int = 0
            var direct: Int = 0
            val children = LinkedHashMap<String, Node>()
        }

        val root = Node("", "")

        for ((folderPath, items) in tracksByFolder) {
            if (folderPath == SSD_ROOT_FOLDER_PATH) continue
            val parts = folderPath.split('/').filter { it.isNotEmpty() }
            if (parts.isEmpty()) continue

            var node = root
            var builtPath = ""
            val chain = ArrayList<Node>(parts.size)
            for (part in parts) {
                builtPath = if (builtPath.isEmpty()) part else "$builtPath/$part"
                val child = node.children.getOrPut(builtPath) { Node(part, builtPath) }
                node = child
                chain.add(node)
            }
            node.direct += items.size
            for (n in chain) n.total += items.size
        }

        fun convert(nodes: Collection<Node>): List<FolderNode> =
            nodes.sortedWith { a, b -> naturalCompare(a.name, b.name) }.map { node ->
                FolderNode(
                    id = node.path,
                    name = node.name,
                    path = node.path,
                    trackCount = node.total,
                    directTrackCount = node.direct,
                    children = convert(node.children.values)
                )
            }

        return convert(root.children.values)
    }

    /**
     * 제목·아티스트·폴더 경로·파일 이름에서 검색어를 찾는다. (대소문자 무시)
     * 결과는 최대 [limit] 곡으로 제한하고, 잘렸는지 여부를 함께 돌려준다.
     */
    fun searchTracks(
        tracks: List<TrackItem>,
        rawQuery: String,
        limit: Int = 200
    ): Pair<List<TrackItem>, Boolean> {
        val query = rawQuery.trim()
        if (query.isEmpty() || limit <= 0) return Pair(emptyList(), false)

        val matches = ArrayList<TrackItem>(minOf(limit, 64))
        var truncated = false
        for (track in tracks) {
            if (track.title.contains(query, ignoreCase = true) ||
                track.folderPath.contains(query, ignoreCase = true) ||
                track.name.contains(query, ignoreCase = true) ||
                track.artist?.contains(query, ignoreCase = true) == true
            ) {
                if (matches.size >= limit) {
                    truncated = true
                    break
                }
                matches.add(track)
            }
        }
        return Pair(matches, truncated)
    }

    /** 해당 폴더의 직속 곡과 모든 하위 폴더 곡을 라이브러리 순서 그대로 돌려준다. */
    fun tracksIncludingSubfolders(tracks: List<TrackItem>, folderPath: String): List<TrackItem> {
        val prefix = "$folderPath/"
        return tracks.filter { it.folderPath == folderPath || it.folderPath.startsWith(prefix) }
    }

    /** 폴더 트리에서 경로로 노드를 찾는다. */
    fun findNode(nodes: List<FolderNode>, path: String): FolderNode? {
        for (node in nodes) {
            if (node.path == path) return node
            val found = findNode(node.children, path)
            if (found != null) return found
        }
        return null
    }

    /**
     * 폴더 이름 또는 폴더 경로에 검색어가 포함된 폴더 노드를 트리 순서대로 찾는다.
     * (대소문자 무시, 최대 [limit] 개)
     */
    fun searchFolders(
        nodes: List<FolderNode>,
        rawQuery: String,
        limit: Int = 50
    ): List<FolderNode> {
        val query = rawQuery.trim()
        if (query.isEmpty() || limit <= 0) return emptyList()
        val out = ArrayList<FolderNode>(minOf(limit, 16))
        fun visit(list: List<FolderNode>) {
            for (node in list) {
                if (out.size >= limit) return
                if (node.name.contains(query, ignoreCase = true) ||
                    node.path.contains(query, ignoreCase = true)
                ) {
                    out.add(node)
                    if (out.size >= limit) return
                }
                visit(node.children)
            }
        }
        visit(nodes)
        return out
    }

    /**
     * 문자열 자연 정렬 비교 (대소문자 무시, 숫자 구간은 수치 비교).
     * 예: "Track2" < "Track10", "앨범2" < "앨범10".
     */
    fun naturalCompare(a: String, b: String): Int {
        val sa = a.lowercase()
        val sb = b.lowercase()
        var i = 0
        var j = 0
        while (i < sa.length && j < sb.length) {
            val da = sa[i].isDigit()
            val db = sb[j].isDigit()
            if (da && db) {
                var i2 = i
                while (i2 < sa.length && sa[i2].isDigit()) i2++
                var j2 = j
                while (j2 < sb.length && sb[j2].isDigit()) j2++
                val na = sa.substring(i, i2).trimStart('0')
                val nb = sb.substring(j, j2).trimStart('0')
                if (na.length != nb.length) return na.length - nb.length
                val cmp = na.compareTo(nb)
                if (cmp != 0) return cmp
                i = i2
                j = j2
            } else {
                if (sa[i] != sb[j]) return sa[i].compareTo(sb[j])
                i++
                j++
            }
        }
        return (sa.length - i) - (sb.length - j)
    }
}
