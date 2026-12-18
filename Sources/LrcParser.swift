import Foundation

enum LrcParser {
    private static let timeRegex = try? NSRegularExpression(
        pattern: #"\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?\]"#
    )
    private static let offsetRegex = try? NSRegularExpression(
        pattern: #"^\[offset:\s*([+-]?\d+)\s*\]$"#,
        options: [.caseInsensitive]
    )

    static func parse(url: URL) -> [LrcLine] {
        // UTF-8 우선, 실패 시 CP949(EUC-KR) 폴백
        let raw: String
        if let utf8 = try? String(contentsOf: url, encoding: .utf8) {
            raw = utf8
        } else if let data = try? Data(contentsOf: url),
                  let cp949 = String(data: data, encoding: String.Encoding(rawValue: CFStringConvertEncodingToNSStringEncoding(CFStringEncoding(CFStringEncodings.EUC_KR.rawValue)))) {
            raw = cp949
        } else {
            return []
        }
        return parse(raw: raw)
    }

    static func parse(raw: String) -> [LrcLine] {
        let lines = raw
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
            .components(separatedBy: "\n")

        var result: [LrcLine] = []
        var fileOffsetMs: Double = 0

        for line in lines {
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            let range = NSRange(trimmed.startIndex..<trimmed.endIndex, in: trimmed)

            if let offMatch = offsetRegex?.firstMatch(in: trimmed, range: range),
               let r = Range(offMatch.range(at: 1), in: trimmed),
               let ms = Double(trimmed[r]) {
                fileOffsetMs = ms
                continue
            }

            guard let matches = timeRegex?.matches(in: trimmed, range: range), !matches.isEmpty else {
                continue
            }

            let text = timeRegex?.stringByReplacingMatches(in: trimmed, range: range, withTemplate: "")
                .trimmingCharacters(in: .whitespaces) ?? ""

            for m in matches {
                guard let minR = Range(m.range(at: 1), in: trimmed),
                      let secR = Range(m.range(at: 2), in: trimmed),
                      let min = Double(trimmed[minR]),
                      let sec = Double(trimmed[secR]) else { continue }

                var frac: Double = 0
                if m.range(at: 3).location != NSNotFound,
                   let fracR = Range(m.range(at: 3), in: trimmed) {
                    let s = String(trimmed[fracR])
                    if s.count == 1 { frac = (Double(s) ?? 0) / 10.0 }
                    else if s.count == 2 { frac = (Double(s) ?? 0) / 100.0 }
                    else { frac = (Double(s) ?? 0) / 1000.0 }
                }

                let t = max(0, min * 60 + sec + frac + fileOffsetMs / 1000.0)
                result.append(LrcLine(time: t, text: text.isEmpty ? "⋯" : text))
            }
        }

        return result.sorted { $0.time < $1.time }
    }
}
