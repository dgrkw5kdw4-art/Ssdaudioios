package com.ssdaudio.android.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.Charset

class LrcParserTest {

    @Test
    fun parsesUtf8MultiTimestampAndOffset() {
        val lrc = """
            [ar:테스트 아티스트]
            [ti:봄날]
            [offset:500]
            [00:01.00][00:05.50]첫 번째 가사
            [00:02.25]Second line
            [00:03.123]세 번째 줄
            [00:04.00]
        """.trimIndent()

        val lines = LrcParser.parse(lrc)

        // 다중 타임스탬프는 각각 별도 라인으로 분리되고, [offset:500] 은 모든 라인에 +0.5초 적용된다.
        assertEquals(5, lines.size)
        assertEquals(1.5, lines[0].time, 0.0001)
        assertEquals("첫 번째 가사", lines[0].text)
        assertEquals(2.75, lines[1].time, 0.0001)
        assertEquals("Second line", lines[1].text)
        assertEquals(3.623, lines[2].time, 0.0001)
        assertEquals("세 번째 줄", lines[2].text)
        assertEquals(4.5, lines[3].time, 0.0001)
        assertEquals("⋯", lines[3].text)
        assertEquals(6.0, lines[4].time, 0.0001)
        assertEquals("첫 번째 가사", lines[4].text)
    }

    @Test
    fun clampsNegativeTimesAndHandlesSingleDigitFraction() {
        val negativeOffsetLrc = """
            [offset:-500]
            [00:00.20]잘린 시간
            [00:01.00]정상 시간
            [00:02.5]한 자리 소수
        """.trimIndent()

        val lines = LrcParser.parse(negativeOffsetLrc)
        assertEquals(3, lines.size)
        assertEquals(0.0, lines[0].time, 0.0001)
        assertEquals("잘린 시간", lines[0].text)
        assertEquals(0.5, lines[1].time, 0.0001)
        assertEquals("정상 시간", lines[1].text)
        assertEquals(2.0, lines[2].time, 0.0001)
        assertEquals("한 자리 소수", lines[2].text)
    }

    @Test
    fun supportsCrLfAndColonFractionDelimiterAndCaseInsensitiveOffset() {
        val lrc = "[OFFSET: +250]\r\n[00:01:50]콜론 구분\r\n[01:00]분:초\r"
        val lines = LrcParser.parse(lrc)
        assertEquals(2, lines.size)
        assertEquals(1.75, lines[0].time, 0.0001)
        assertEquals("콜론 구분", lines[0].text)
        assertEquals(60.25, lines[1].time, 0.0001)
        assertEquals("분:초", lines[1].text)
    }

    @Test
    fun decodesUtf8WithBomAndFallsBackToCp949() {
        val korean = "[00:01.50]봄날의 가사\n[00:03.00]두 번째 줄\n"

        val utf8WithBom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            korean.toByteArray(Charsets.UTF_8)
        val utf8Lines = LrcParser.parse(utf8WithBom)
        assertEquals(2, utf8Lines.size)
        assertEquals("봄날의 가사", utf8Lines[0].text)
        assertEquals(1.5, utf8Lines[0].time, 0.0001)
        assertEquals("두 번째 줄", utf8Lines[1].text)

        // CP949(EUC-KR) 로 저장된 파일도 자동으로 읽는다.
        val cp949Bytes = korean.toByteArray(Charset.forName("x-windows-949"))
        val cp949Lines = LrcParser.parse(cp949Bytes)
        assertEquals(2, cp949Lines.size)
        assertEquals("봄날의 가사", cp949Lines[0].text)
        assertEquals("두 번째 줄", cp949Lines[1].text)
        assertEquals(3.0, cp949Lines[1].time, 0.0001)
    }

    @Test
    fun activeIndexFindsCurrentLine() {
        val lines = listOf(
            LrcLine(time = 1.5, text = "a"),
            LrcLine(time = 2.75, text = "b"),
            LrcLine(time = 3.623, text = "c")
        )
        assertEquals(-1, LrcParser.activeIndex(lines, 0.0))
        assertEquals(-1, LrcParser.activeIndex(lines, 1.49))
        assertEquals(0, LrcParser.activeIndex(lines, 1.5))
        assertEquals(1, LrcParser.activeIndex(lines, 3.0))
        assertEquals(2, LrcParser.activeIndex(lines, 100.0))
        assertEquals(-1, LrcParser.activeIndex(emptyList(), 5.0))
    }
}
