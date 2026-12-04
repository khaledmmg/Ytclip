/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

/**
 * Readers for the progress lines printed by FFmpeg, yt-dlp and aria2c.
 * Pure Kotlin (no Android classes), so they are covered by unit tests.
 */
object ProgressParse {

    /** FFmpeg's "time=00:01:23.45". */
    val timeRe = Regex("""time=(\d+):(\d+):(\d+)""")

    /** yt-dlp's "at  2.35MiB/s". */
    val speedRe = Regex("""at\s+([\d.]+\s?\w+/s)""")

    /** aria2c's "[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]". */
    val ariaRe = Regex("""\[#\w+\s+[\d.]+\w+/[\d.]+\w+\((\d+)%\)\s+CN:\d+\s+DL:([\d.]+\w+)(?:\s+ETA:(\S+?))?\]""")

    /** "1h2m3s" → 3723. Null, blank or text without a time → -1 (no ETA). */
    fun etaSecs(s: String?): Long {
        if (s.isNullOrEmpty()) return -1L
        var t = 0L
        var found = false
        Regex("""(\d+)([hms])""").findAll(s).forEach { m ->
            found = true
            val v = m.groupValues[1].toLong()
            t += when (m.groupValues[2]) { "h" -> v * 3600; "m" -> v * 60; else -> v }
        }
        return if (found) t else -1L
    }
}
