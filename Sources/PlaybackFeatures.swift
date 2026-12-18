import Foundation

// MARK: - 3. 중복 곡 · 정리 도우미 (O(N) 분석)

/// 제목이 정규화 결과 같은 중복 의심 곡 그룹
struct DuplicateGroup: Identifiable, Equatable {
    var id: String { normalizedTitle }
    let normalizedTitle: String
    let displayTitle: String
    let tracks: [TrackItem]
    var count: Int { tracks.count }
}

/// 라이브러리 정리 도우미 분석 결과
struct LibraryAnalysis: Equatable {
    /// 상위 `LibraryAnalyzer.defaultMaxGroups` 개 그룹만 (표시용)
    let duplicateGroups: [DuplicateGroup]
    let totalDuplicateGroups: Int
    let totalDuplicateTracks: Int
    let noLyricsCount: Int
    let noArtistCount: Int
    let skippedCount: Int
    let totalTracks: Int
}

/// 2TB(수십만 곡) 라이브러리에서도 수백 ms 이내에 끝나는 O(N) 정리 도우미.
/// `tracks` 를 딱 한 번 순회해 중복 의심 그룹과 정리 통계를 함께 산출한다.
/// 반드시 백그라운드(`Task.detached`)에서 호출한다.
enum LibraryAnalyzer {
    static let defaultMaxGroups = 100

    /// 중복 비교용 제목 정규화: 소문자로 바꾸고 공백·문장부호 등 특수문자를 제거해
    /// 글자/숫자만 남긴다. (한글·영문·숫자 유지, 예: "01. Love Me - Remaster" -> "01lovemeremaster")
    nonisolated static func normalizeTitle(_ title: String) -> String {
        if title.isEmpty { return "" }
        var view = String.UnicodeScalarView()
        view.reserveCapacity(title.unicodeScalars.count)
        for scalar in title.lowercased().unicodeScalars {
            let v = scalar.value
            if v < 128 {
                // ASCII 빠른 경로: 0-9, a-z 만 유지
                if (v >= 48 && v <= 57) || (v >= 97 && v <= 122) {
                    view.append(scalar)
                }
            } else if CharacterSet.alphanumerics.contains(scalar) {
                view.append(scalar)
            }
        }
        return String(view)
    }

    nonisolated static func analyze(
        tracks: [TrackItem],
        skippedCount: Int = 0,
        maxGroups: Int = defaultMaxGroups
    ) -> LibraryAnalysis {
        var byKey: [String: [TrackItem]] = [:]
        byKey.reserveCapacity(min(tracks.count, 4096))
        var noLyrics = 0
        var noArtist = 0

        for track in tracks {
            if track.lrcURL == nil { noLyrics += 1 }
            if (track.artist ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { noArtist += 1 }
            let key = normalizeTitle(track.title)
            if key.isEmpty { continue }
            byKey[key, default: []].append(track)
        }

        var groups: [DuplicateGroup] = []
        var totalDuplicateTracks = 0
        for (key, list) in byKey where list.count >= 2 {
            totalDuplicateTracks += list.count
            groups.append(DuplicateGroup(
                normalizedTitle: key,
                displayTitle: list[0].title,
                tracks: list
            ))
        }
        groups.sort { a, b in
            if a.count != b.count { return a.count > b.count }
            let cmp = a.displayTitle.localizedCaseInsensitiveCompare(b.displayTitle)
            if cmp != .orderedSame { return cmp == .orderedAscending }
            return a.normalizedTitle < b.normalizedTitle
        }

        let total = groups.count
        let top: [DuplicateGroup]
        if maxGroups <= 0 {
            top = []
        } else if groups.count <= maxGroups {
            top = groups
        } else {
            top = Array(groups.prefix(maxGroups))
        }

        return LibraryAnalysis(
            duplicateGroups: top,
            totalDuplicateGroups: total,
            totalDuplicateTracks: totalDuplicateTracks,
            noLyricsCount: noLyrics,
            noArtistCount: noArtist,
            skippedCount: skippedCount,
            totalTracks: tracks.count
        )
    }
}

// MARK: - 4. 스마트 조건 재생 (스마트 믹스)

enum SmartMixFilter: String, CaseIterable, Identifiable {
    case all
    case lossless
    case hasLyrics
    case hasArtist
    case mp3
    case flac
    case m4a

    var id: String { rawValue }

    var label: String {
        switch self {
        case .all: return "전체"
        case .lossless: return "무손실 (FLAC/WAV)"
        case .hasLyrics: return "가사 있는 곡"
        case .hasArtist: return "아티스트 있는 곡"
        case .mp3: return "MP3"
        case .flac: return "FLAC"
        case .m4a: return "M4A"
        }
    }
}

/// 스마트 조건 필터 (무손실만 / 가사 있는 곡만 / 아티스트 있는 곡만 / 확장자별).
/// 라이브러리 순서를 그대로 유지하며 10만 곡도 O(N) 한 번의 순회로 골라낸다.
enum SmartMix {
    nonisolated private static func extEquals(_ ext: String, _ target: String) -> Bool {
        ext == target || ext.caseInsensitiveCompare(target) == .orderedSame
    }

    nonisolated static func filter(_ tracks: [TrackItem], _ filter: SmartMixFilter) -> [TrackItem] {
        if filter == .all { return tracks }
        var out: [TrackItem] = []
        out.reserveCapacity(min(tracks.count, 1024))
        for track in tracks {
            let include: Bool
            switch filter {
            case .all:
                include = true
            case .lossless:
                include = extEquals(track.ext, "FLAC") || extEquals(track.ext, "WAV")
            case .hasLyrics:
                include = track.lrcURL != nil
            case .hasArtist:
                include = !(track.artist ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            case .mp3:
                include = extEquals(track.ext, "MP3")
            case .flac:
                include = extEquals(track.ext, "FLAC")
            case .m4a:
                include = extEquals(track.ext, "M4A")
            }
            if include { out.append(track) }
        }
        return out
    }

    nonisolated static func count(_ tracks: [TrackItem], _ filter: SmartMixFilter) -> Int {
        if filter == .all { return tracks.count }
        var count = 0
        for track in tracks {
            let include: Bool
            switch filter {
            case .all:
                include = true
            case .lossless:
                include = extEquals(track.ext, "FLAC") || extEquals(track.ext, "WAV")
            case .hasLyrics:
                include = track.lrcURL != nil
            case .hasArtist:
                include = !(track.artist ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            case .mp3:
                include = extEquals(track.ext, "MP3")
            case .flac:
                include = extEquals(track.ext, "FLAC")
            case .m4a:
                include = extEquals(track.ext, "M4A")
            }
            if include { count += 1 }
        }
        return count
    }
}

// MARK: - 2. 크로스페이드 볼륨 엔벨로프

/// 곡 종료 `crossfadeSeconds` 전부터 볼륨을 부드럽게 0 까지 페이드아웃하고
/// 다음 곡 시작 시 0 -> 1 로 페이드인하는 순수 함수.
/// (수동 다음/이전·새 곡 선택은 즉시 기본 볼륨으로 전환한다.)
enum Crossfade {
    static let validSeconds: [Int] = [0, 2, 4, 6]

    nonisolated static func normalizeSeconds(_ seconds: Int) -> Int {
        validSeconds.contains(seconds) ? seconds : 0
    }

    /// 남은 재생 시간(초) 기준 페이드아웃 계수 (0...1). 구간 밖이면 1.
    nonisolated static func fadeOut(remaining: TimeInterval, duration: TimeInterval) -> Double {
        if duration <= 0 { return 1 }
        if remaining <= 0 { return 0 }
        if remaining >= duration { return 1 }
        return min(1, max(0, remaining / duration))
    }

    /// 곡 시작 후 경과 시간(초) 기준 페이드인 계수 (0...1). 구간 후면 1.
    nonisolated static func fadeIn(elapsed: TimeInterval, duration: TimeInterval) -> Double {
        if duration <= 0 { return 1 }
        if elapsed <= 0 { return 0 }
        if elapsed >= duration { return 1 }
        return min(1, max(0, elapsed / duration))
    }

    /// 기본 볼륨(음량 평준화 시 0.90, 아니면 1.0)에 페이드 계수를 곱한 실제 출력 볼륨
    nonisolated static func effectiveVolume(base: Float, fadeIn: Double = 1, fadeOut: Double = 1) -> Float {
        let factor = min(fadeIn, fadeOut)
        return Float(min(1, max(0, Double(base) * factor)))
    }
}
