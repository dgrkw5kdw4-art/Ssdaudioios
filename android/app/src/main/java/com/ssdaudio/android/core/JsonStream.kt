package com.ssdaudio.android.core

import java.io.Writer
import java.util.Locale

/**
 * 대용량 인덱스 JSON(library_index_v1.json / SSDAudio_index.json)을 문자열로 한 번에 만들지 않고
 * [Writer] 로 흘려보내기 위한 최소 JSON 스트리밍 유틸.
 * - 수십만 곡(수십 MB)을 encodeToString 으로 한 번에 문자열로 만들면 메모리 피크가 2~3배로 커져
 *   스캔 완료 직후 OOM 으로 앱이 꺼질 수 있으므로 BufferedWriter 로 조금씩 기록한다.
 */
internal object JsonStream {

    fun writeString(out: Writer, value: String) {
        out.write('"'.code)
        var last = 0
        for (i in value.indices) {
            val c = value[i]
            val esc: String? = when (c) {
                '"' -> "\\\""
                '\\' -> "\\\\"
                '\n' -> "\\n"
                '\r' -> "\\r"
                '\t' -> "\\t"
                '\b' -> "\\b"
                '\u000C' -> "\\f"
                else -> if (c < ' ') String.format(Locale.US, "\\u%04x", c.code) else null
            }
            if (esc != null) {
                if (i > last) out.write(value, last, i - last)
                out.write(esc)
                last = i + 1
            }
        }
        if (last < value.length) out.write(value, last, value.length - last)
        out.write('"'.code)
    }

    fun writeDouble(out: Writer, value: Double) {
        if (value.isNaN() || value.isInfinite()) out.write("0.0") else out.write(value.toString())
    }

    fun writeKey(out: Writer, key: String) {
        writeString(out, key)
        out.write(':'.code)
    }

    /**
     * [write] 를 실행하고 성공 여부를 돌려준다.
     * IOException·SecurityException 뿐 아니라 OutOfMemoryError 같은 Error 까지 삼켜
     * 스캔 완료 직후 저장 실패가 앱 종료로 이어지지 않게 한다.
     */
    fun writeSafely(write: () -> Unit): Boolean = try {
        write()
        true
    } catch (t: Throwable) {
        false
    }
}
