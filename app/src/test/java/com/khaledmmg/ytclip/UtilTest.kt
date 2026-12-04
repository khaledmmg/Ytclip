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

class UtilTest {

    @Test
    fun fmtShowsHoursOnlyWhenNeeded() {
        assertEquals("0:00", fmt(0))
        assertEquals("0:09", fmt(9))
        assertEquals("1:05", fmt(65))
        assertEquals("1:01:01", fmt(3661))
        assertEquals("3:10:40", fmt(3 * 3600 + 10 * 60 + 40))
    }

    @Test
    fun fmtSizeUsesBinaryUnits() {
        assertEquals("1 KB", fmtSize(1))
        assertEquals("1 KB", fmtSize(1024))
        assertEquals("1.0 MB", fmtSize(1048576))
        assertEquals("1.5 MB", fmtSize(1572864))
        assertEquals("1.0 GB", fmtSize(1073741824))
    }

    @Test
    fun fmtSpeedFormatsBytesPerSecond() {
        assertEquals("0 B/s", fmtSpeed(0))
        assertEquals("512 B/s", fmtSpeed(512))
        assertEquals("1.0 KB/s", fmtSpeed(1024))
        assertEquals("1.0 MB/s", fmtSpeed(1048576))
    }

    @Test
    fun extractUrlTakesTheFirstLink() {
        assertEquals("https://youtu.be/abc", extractUrl("look at https://youtu.be/abc !"))
        assertEquals("http://a.b/c", extractUrl("x http://a.b/c"))
        assertEquals("", extractUrl("no link here"))
    }

    @Test
    fun parseSpeedReadsTheUnit() {
        assertEquals(800L, parseSpeed("800B/s"))
        assertEquals(1024L, parseSpeed("1KiB/s"))
        assertEquals(524288L, parseSpeed("512KiB/s"))
        assertEquals(2097152L, parseSpeed("2.0MiB/s"))
        assertEquals(1572864L, parseSpeed("1.5MB/s"))
        assertEquals(2147483648L, parseSpeed("2GB/s"))
        assertEquals(0L, parseSpeed("unknown"))
    }

    @Test
    fun splitArgsKeepsQuotedValuesTogether() {
        assertEquals(listOf("--a", "b", "--c"), splitArgs("  --a   b  --c "))
        assertEquals(listOf("--header", "Accept: text/html"), splitArgs("--header \"Accept: text/html\""))
        assertEquals(listOf("it's here"), splitArgs("\"it's here\""))
        assertEquals(listOf("a b", "c"), splitArgs("'a b' c"))
        assertEquals(emptyList<String>(), splitArgs("   "))
    }

    @Test
    fun siteOfNormalisesTheHost() {
        assertEquals("youtube.com", siteOf("https://www.youtube.com/watch?v=abcdefghijk"))
        assertEquals("youtube.com", siteOf("https://m.youtube.com/shorts/abcdefghijk"))
        assertEquals("youtube.com", siteOf("HTTPS://WWW.YouTube.com/watch?v=abcdefghijk"))
        assertEquals("youtu.be", siteOf("youtu.be/abcdefghijk"))
        assertEquals("tiktok.com", siteOf(" https://www.tiktok.com/@user/video/1 "))
        assertEquals("soundcloud.com", siteOf("https://soundcloud.com:443/artist/track"))
        assertEquals("", siteOf(""))
        assertEquals("", siteOf("not a link"))
    }
}
