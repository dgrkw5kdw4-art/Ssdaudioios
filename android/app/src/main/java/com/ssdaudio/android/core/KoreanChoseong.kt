package com.ssdaudio.android.core

/**
 * 한글 초성 검색 순수 유틸.
 *
 * - 한글 음절(가~힣)에서 초성(ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ)을 뽑는다.
 * - 검색어가 초성 문자로만 이뤄져 있으면(예: `ㅇㅇ`, `ㄱㄱ`) 대상 문자열의 초성에서 찾는다.
 * - 일반/혼합 검색어(예: `아이유`, `아이ㅇ`, `IU`, `BTS 1`)는 기존처럼 부분 문자열 검색을 한다.
 *
 * Android 프레임워크에 의존하지 않으므로 JVM 단위 테스트에서 그대로 검증한다.
 */
object KoreanChoseong {

    /** 유니코드 호환용 한글 자모 초성 19자 (가나다순) */
    private val CHOSEONG = charArrayOf(
        'ㄱ', 'ㄲ', 'ㄴ', 'ㄷ', 'ㄸ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅃ', 'ㅅ',
        'ㅆ', 'ㅇ', 'ㅈ', 'ㅉ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ'
    )

    private val CHOSEONG_SET: Set<Char> = CHOSEONG.toSet()

    private const val HANGUL_START = 0xAC00
    private const val HANGUL_END = 0xD7A3
    private const val CHOSEONG_UNIT = 21 * 28 // 중성 21 × 종성 28 = 588

    /** 초성 전용 쿼리에 쓸 수 있는 호환용 자모(초성 19자)인지 */
    fun isChoseongChar(c: Char): Boolean = c in CHOSEONG_SET

    /** 한글 음절 한 글자의 초성을 돌려준다. 한글 음절이 아니면 null. */
    fun choseongOf(c: Char): Char? {
        val code = c.code
        if (code < HANGUL_START || code > HANGUL_END) return null
        return CHOSEONG[(code - HANGUL_START) / CHOSEONG_UNIT]
    }

    /**
     * 문자열을 초성 문자열로 바꾼다.
     * - 한글 음절 → 초성 1글자
     * - 그 밖의 문자(영어·숫자·기호·공백)는 그대로 둔다.
     */
    fun toChoseong(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) {
            val cho = choseongOf(c)
            if (cho != null) sb.append(cho) else sb.append(c)
        }
        return sb.toString()
    }

    /**
     * 검색어가 "초성만"으로 이뤄져 있는지 판별한다.
     * 공백은 무시하며, 초성 문자가 최소 1개 있어야 true. (영어·숫자·일반 한글·모음 자모가 섞이면 false)
     */
    fun isChoseongQuery(rawQuery: String): Boolean {
        val q = rawQuery.trim()
        if (q.isEmpty()) return false
        var hasChoseong = false
        for (c in q) {
            if (c.isWhitespace()) continue
            if (!isChoseongChar(c)) return false
            hasChoseong = true
        }
        return hasChoseong
    }

    /**
     * 검색어가 [text]에 매칭되는지 판별한다.
     * - 초성 전용 검색어: [text]의 초성에서 부분 일치 (공백 무시, 영문/숫자 소문자 비교)
     * - 그 외 검색어: 기존처럼 대소문자 무시 부분 문자열 검색
     */
    fun matches(rawQuery: String, text: String?): Boolean {
        if (text.isNullOrEmpty()) return false
        val q = rawQuery.trim()
        if (q.isEmpty()) return false
        if (isChoseongQuery(q)) {
            val needle = q.filterNot { it.isWhitespace() }
            val haystack = toChoseong(text).filterNot { it.isWhitespace() }
            return haystack.contains(needle, ignoreCase = true)
        }
        return text.contains(q, ignoreCase = true)
    }
}
