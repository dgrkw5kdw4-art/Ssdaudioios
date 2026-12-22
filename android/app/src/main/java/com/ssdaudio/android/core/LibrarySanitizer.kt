package com.ssdaudio.android.core

/**
 * 스캔 완료 후 라이브러리 목록의 중복 항목을 정리하는 순수 함수 모음.
 *
 * Compose LazyColumn 의 `key = { it.id }` / `key = { it.path }` 는 같은 키가 두 번 들어오면
 * `IllegalArgumentException: Key ... was already used` 로 화면이 그려지는 순간 앱이 죽는다.
 * SAF 트리·병합 인덱스·이전 캐시에서 같은 상대 경로가 중복으로 들어올 수 있으므로
 * 화면에 올리기 전에 여기서 한 번 걸러 첫 번째 항목만 유지한다.
 */
object LibrarySanitizer {

    /** 곡 목록에서 중복 id(상대 경로)를 제거한다. 중복이 없으면 원본 리스트를 그대로 돌려준다. */
    fun uniqueTracks(tracks: List<TrackItem>): List<TrackItem> {
        if (tracks.size <= 1) return tracks
        val seen = HashSet<String>(tracks.size * 2)
        var hasDuplicate = false
        for (t in tracks) {
            if (!seen.add(t.id)) {
                hasDuplicate = true
                break
            }
        }
        if (!hasDuplicate) return tracks
        val out = ArrayList<TrackItem>(tracks.size)
        val seenAgain = HashSet<String>(tracks.size * 2)
        for (t in tracks) if (seenAgain.add(t.id)) out.add(t)
        return out
    }

    /** 불량 파일 목록에서 중복 경로를 제거한다. */
    fun uniqueSkipped(list: List<SkippedFile>): List<SkippedFile> {
        if (list.size <= 1) return list
        val seen = HashSet<String>(list.size * 2)
        var hasDuplicate = false
        for (s in list) {
            if (!seen.add(s.path)) {
                hasDuplicate = true
                break
            }
        }
        if (!hasDuplicate) return list
        val out = ArrayList<SkippedFile>(list.size)
        val seenAgain = HashSet<String>(list.size * 2)
        for (s in list) if (seenAgain.add(s.path)) out.add(s)
        return out
    }

    /** 플레이리스트 목록에서 중복 id 를 제거한다. (SSD 병합 시 같은 id 가 겹칠 수 있음) */
    fun uniquePlaylists(list: List<Playlist>): List<Playlist> {
        if (list.size <= 1) return list
        val seen = HashSet<String>(list.size * 2)
        var hasDuplicate = false
        for (p in list) {
            if (!seen.add(p.id)) {
                hasDuplicate = true
                break
            }
        }
        if (!hasDuplicate) return list
        val out = ArrayList<Playlist>(list.size)
        val seenAgain = HashSet<String>(list.size * 2)
        for (p in list) if (seenAgain.add(p.id)) out.add(p)
        return out
    }

    /** 목록 키로 쓸 id 들이 모두 고유한지 확인한다. (테스트·검증용) */
    fun hasDuplicateKeys(keys: List<String>): Boolean {
        val seen = HashSet<String>(keys.size * 2)
        for (k in keys) if (!seen.add(k)) return true
        return false
    }
}
