/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import com.khaledmmg.ytclip.engine.Engine
import org.junit.Assert.assertEquals
import org.junit.Test

/** The readers for the progress lines of FFmpeg, yt-dlp and aria2c (the engine's progress functions). */
class ProgressParseTest {

    @Test
    fun readsFfmpegTime() {
        assertEquals(83L, Engine.ffmpegTime("frame=  120 fps= 30 q=28.0 size=  1024kB time=00:01:23.45 bitrate= 100.0kbits/s"))
        assertEquals(3723L, Engine.ffmpegTime("time=1:2:3"))
        assertEquals(-1L, Engine.ffmpegTime("frame=  120 fps= 30 q=28.0 size=  1024kB"))
    }

    @Test
    fun readsYtDlpSpeed() {
        assertEquals("2.35MiB/s", Engine.ytDlpSpeed("[download]  12.3% of 10.00MiB at  2.35MiB/s ETA 00:03"))
        assertEquals("", Engine.ytDlpSpeed("[download]  12.3% of 10.00MiB"))
    }

    @Test
    fun readsAria2ProgressSpeedAndEta() {
        assertEquals(listOf("45", "1.2MiB", "4s"), Engine.aria2cLine("[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]"))
    }

    @Test
    fun ariaLineWithoutEtaHasNoEta() {
        assertEquals(listOf("45", "1.2MiB", ""), Engine.aria2cLine("[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB]"))
        assertEquals(emptyList<String>(), Engine.aria2cLine("[download]  12.3% of 10.00MiB at  2.35MiB/s ETA 00:03"))
    }

    @Test
    fun etaSeconds() {
        assertEquals(3723L, Engine.etaSecs("1h2m3s"))
        assertEquals(120L, Engine.etaSecs("2m"))
        assertEquals(4L, Engine.etaSecs("4s"))
        assertEquals(-1L, Engine.etaSecs(null))
        assertEquals(-1L, Engine.etaSecs(""))
        assertEquals(-1L, Engine.etaSecs("?"))
    }
}
