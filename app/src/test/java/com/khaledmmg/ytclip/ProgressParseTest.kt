/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressParseTest {

    @Test
    fun readsFfmpegTime() {
        val m = ProgressParse.timeRe.find("frame=  120 fps= 30 q=28.0 size=  1024kB time=00:01:23.45 bitrate= 100.0kbits/s")
        assertEquals(listOf("00", "01", "23"), m?.groupValues?.drop(1))
    }

    @Test
    fun readsYtDlpSpeed() {
        val m = ProgressParse.speedRe.find("[download]  12.3% of 10.00MiB at  2.35MiB/s ETA 00:03")
        assertEquals("2.35MiB/s", m?.groupValues?.get(1))
    }

    @Test
    fun readsAria2ProgressSpeedAndEta() {
        val m = ProgressParse.ariaRe.find("[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]")
        assertEquals("45", m?.groupValues?.get(1))
        assertEquals("1.2MiB", m?.groupValues?.get(2))
        assertEquals("4s", m?.groupValues?.get(3))
    }

    @Test
    fun ariaLineWithoutEtaHasNoEta() {
        val m = ProgressParse.ariaRe.find("[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB]")
        assertEquals("", m?.groupValues?.get(3))
    }

    @Test
    fun etaSeconds() {
        assertEquals(3723L, ProgressParse.etaSecs("1h2m3s"))
        assertEquals(120L, ProgressParse.etaSecs("2m"))
        assertEquals(4L, ProgressParse.etaSecs("4s"))
        assertEquals(-1L, ProgressParse.etaSecs(null))
        assertEquals(-1L, ProgressParse.etaSecs(""))
        assertEquals(-1L, ProgressParse.etaSecs("?"))
    }
}
