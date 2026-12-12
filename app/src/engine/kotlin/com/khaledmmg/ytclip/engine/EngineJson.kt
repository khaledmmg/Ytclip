/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip.engine

/**
 * The little JSON the engine bridge needs: the arguments of a call as a JSON array, and the answer
 * of the native library as `{"ok": …}`. Written by hand, so the engine depends on nothing but
 * Kotlin and behaves the same on a device and on a development machine.
 */
internal object EngineJson {

    private const val HEX = "0123456789abcdef"

    /**
     * [values] as a JSON array, or null when a string holds half of a surrogate pair: JSON text
     * cannot carry it, so such a call stays in Kotlin.
     */
    fun array(values: List<Any?>): String? {
        val out = StringBuilder("[")
        for ((i, value) in values.withIndex()) {
            if (i > 0) out.append(',')
            if (!write(out, value)) return null
        }
        return out.append(']').toString()
    }

    /** The value of an answer `{"ok": …}`; anything else (an error, a panic, unreadable text) throws. */
    fun ok(answer: String): Any? {
        val reader = Reader(answer)
        reader.ws()
        val value = reader.value()
        reader.ws()
        if (!reader.atEnd() || value !is Map<*, *> || value.size != 1) reader.fail()
        val entry = value.entries.first()
        return when (entry.key) {
            "ok" -> entry.value
            "error" -> throw IllegalStateException("engine: ${entry.value}")
            "panic" -> throw IllegalStateException("engine panic: ${entry.value}")
            else -> reader.fail()
        }
    }

    private fun write(out: StringBuilder, value: Any?): Boolean = when (value) {
        null -> { out.append("null"); true }
        is String -> string(out, value)
        is Boolean -> { out.append(value); true }
        is Int -> { out.append(value); true }
        is Long -> { out.append(value); true }
        is Double -> { number(out, value); true }
        is List<*> -> {
            out.append('[')
            var ok = true
            for ((i, item) in value.withIndex()) {
                if (i > 0) out.append(',')
                ok = write(out, item) && ok
            }
            out.append(']')
            ok
        }
        else -> false
    }

    /** JSON has no NaN and no infinities: they travel as the marker the Rust side reads. */
    private fun number(out: StringBuilder, x: Double) = when {
        x.isNaN() -> out.append("{\"\$num\":\"NaN\"}")
        x == Double.POSITIVE_INFINITY -> out.append("{\"\$num\":\"Infinity\"}")
        x == Double.NEGATIVE_INFINITY -> out.append("{\"\$num\":\"-Infinity\"}")
        else -> out.append(x.toString())
    }

    /** ASCII only: everything outside printable ASCII is written as `\uXXXX`, a pair as its two units. */
    private fun string(out: StringBuilder, s: String): Boolean {
        out.append('"')
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\b' -> out.append("\\b")
                c == '\u000C' -> out.append("\\f")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' || c >= '\u007F' -> {
                    if (c.isHighSurrogate()) {
                        val next = if (i + 1 < s.length) s[i + 1] else ' '
                        if (!next.isLowSurrogate()) return false
                        out.append(escape(c)).append(escape(next))
                        i++
                    } else if (c.isLowSurrogate()) {
                        return false
                    } else {
                        out.append(escape(c))
                    }
                }
                else -> out.append(c)
            }
            i++
        }
        out.append('"')
        return true
    }

    private fun escape(c: Char): String {
        val code = c.code
        return StringBuilder("\\u")
            .append(HEX[code shr 12]).append(HEX[(code shr 8) and 15])
            .append(HEX[(code shr 4) and 15]).append(HEX[code and 15])
            .toString()
    }

    /** A reader for the answers of the native library: objects, arrays, strings, numbers, true, false, null. */
    private class Reader(private val s: String) {
        private var i = 0

        fun atEnd(): Boolean = i >= s.length

        fun fail(): Nothing = throw IllegalStateException("unreadable answer at $i")

        fun ws() {
            while (i < s.length && s[i] <= ' ') i++
        }

        fun value(): Any? {
            if (atEnd()) fail()
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                '-', in '0'..'9' -> num()
                else -> fail()
            }
        }

        private fun literal(text: String, value: Any?): Any? {
            if (!s.startsWith(text, i)) fail()
            i += text.length
            return value
        }

        private fun obj(): Map<String, Any?> {
            i++ // '{'
            val out = LinkedHashMap<String, Any?>()
            if (take('}')) return out
            while (true) {
                ws()
                if (atEnd() || s[i] != '"') fail()
                val key = str()
                ws()
                if (!take(':')) fail()
                ws()
                out[key] = value()
                ws()
                if (take(',')) continue
                if (take('}')) return out
                fail()
            }
        }

        private fun arr(): List<Any?> {
            i++ // '['
            val out = ArrayList<Any?>()
            if (take(']')) return out
            while (true) {
                ws()
                out.add(value())
                ws()
                if (take(',')) continue
                if (take(']')) return out
                fail()
            }
        }

        private fun take(c: Char): Boolean {
            if (i < s.length && s[i] == c) {
                i++
                return true
            }
            return false
        }

        private fun str(): String {
            i++ // '"'
            val out = StringBuilder()
            while (true) {
                if (atEnd()) fail()
                when (val c = s[i++]) {
                    '"' -> {
                        val text = out.toString()
                        if (loneSurrogate(text)) fail()
                        return text
                    }
                    '\\' -> {
                        if (atEnd()) fail()
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) fail()
                                val code = s.substring(i, i + 4).toIntOrNull(16) ?: fail()
                                out.append(code.toChar())
                                i += 4
                            }
                            else -> fail()
                        }
                    }
                    else -> {
                        if (c < ' ') fail()
                        out.append(c)
                    }
                }
            }
        }

        private fun num(): Any {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && s[i] in '0'..'9') i++
            var float = false
            if (i < s.length && s[i] == '.') {
                float = true
                i++
                while (i < s.length && s[i] in '0'..'9') i++
            }
            if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                float = true
                i++
                if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                while (i < s.length && s[i] in '0'..'9') i++
            }
            val text = s.substring(start, i)
            if (text.isEmpty() || text == "-") fail()
            return if (float) text.toDoubleOrNull() ?: fail() else text.toLongOrNull() ?: text.toDoubleOrNull() ?: fail()
        }
    }

    /** True when [s] holds a high surrogate without its low one, or a low one without its high one. */
    private fun loneSurrogate(s: String): Boolean {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c.isHighSurrogate()) {
                if (i + 1 >= s.length || !s[i + 1].isLowSurrogate()) return true
                i++
            } else if (c.isLowSurrogate()) {
                return true
            }
            i++
        }
        return false
    }
}
