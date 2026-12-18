package com.ssdaudio.android.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * .lrc 싱크 가사 파서.
 * - 다중 타임스탬프(`[00:01.00][00:05.50]가사`)를 각각 별도 라인으로 분리
 * - `[offset:ms]` 를 파일 전체 라인에 반영 (양수/음수, 0 미만은 0으로 보정)
 * - 텍스트 인코딩: UTF-8 우선, 실패 시 CP949(EUC-KR / x-windows-949) 폴백 (iOS 버전과 동일)
 */
object LrcParser {
    private val TIME_REGEX = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val OFFSET_REGEX = Regex("""^\[offset:\s*([+-]?\d+)\s*]$""", RegexOption.IGNORE_CASE)

    fun parse(text: String): List<LrcLine> {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val result = ArrayList<LrcLine>()
        var fileOffsetMs = 0.0

        for (line in normalized.split('\n')) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            val offsetMatch = OFFSET_REGEX.matchEntire(trimmed)
            if (offsetMatch != null) {
                offsetMatch.groupValues[1].toDoubleOrNull()?.let { fileOffsetMs = it }
                continue
            }

            val matches = TIME_REGEX.findAll(trimmed).toList()
            if (matches.isEmpty()) continue

            val lyricText = TIME_REGEX.replace(trimmed, "").trim().ifEmpty { "⋯" }

            for (m in matches) {
                val minutes = m.groupValues[1].toDoubleOrNull() ?: continue
                val seconds = m.groupValues[2].toDoubleOrNull() ?: continue
                val fracString = m.groupValues[3]
                val fraction = when (fracString.length) {
                    1 -> (fracString.toDoubleOrNull() ?: 0.0) / 10.0
                    2 -> (fracString.toDoubleOrNull() ?: 0.0) / 100.0
                    3 -> (fracString.toDoubleOrNull() ?: 0.0) / 1000.0
                    else -> 0.0
                }
                val time = maxOf(0.0, minutes * 60.0 + seconds + fraction + fileOffsetMs / 1000.0)
                result.add(LrcLine(time = time, text = lyricText))
            }
        }

        return result.sortedBy { it.time }
    }

    fun parse(bytes: ByteArray): List<LrcLine> = parse(decodeText(bytes))

    /** UTF-8 우선 디코딩, 실패 시 CP949/MS949(EUC-KR) 로 폴백 */
    fun decodeText(bytes: ByteArray): String {
        val utf8 = strictDecode(bytes, Charsets.UTF_8)
        if (utf8 != null) return utf8.removePrefix("\uFEFF")

        val cp949 = strictDecode(bytes, Charset.forName("x-windows-949"))
            ?: strictDecode(bytes, Charset.forName("EUC-KR"))
        if (cp949 != null) return cp949.removePrefix("\uFEFF")

        return String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
    }

    private fun strictDecode(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: CharacterCodingException) {
        null
    } catch (e: Exception) {
        null
    }

    /** [positionSeconds] 시점에 활성화된 가사 라인 인덱스 (없으면 -1) */
    fun activeIndex(lines: List<LrcLine>, positionSeconds: Double): Int {
        if (lines.isEmpty()) return -1
        var found = -1
        for (i in lines.indices) {
            if (positionSeconds >= lines[i].time) found = i else break
        }
        return found
    }
}
