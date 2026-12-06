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

    @Test
    fun allUrlsFindsEveryLinkOnce() {
        assertEquals(listOf("https://a.b/c", "http://d.e/f"), allUrls("see https://a.b/c and http://d.e/f"))
        assertEquals(listOf("https://a.b/c"), allUrls("https://a.b/c https://a.b/c"))
        assertEquals(emptyList<String>(), allUrls("no links here"))
        assertEquals(emptyList<String>(), allUrls(""))
    }

    @Test
    fun videoKeyIsTheSameForEveryLinkOfAYouTubeVideo() {
        assertEquals("dQw4w9WgXcQ", videoKey("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", videoKey("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", videoKey("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", videoKey("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", videoKey("https://m.youtube.com/watch?v=dQw4w9WgXcQ&t=42s"))
        assertEquals("dQw4w9WgXcQ", videoKey(" https://www.youtube.com/watch?v=dQw4w9WgXcQ#comments "))
        // other sites: the link itself, without its fragment and trailing slash
        assertEquals("https://www.tiktok.com/@user/video/1", videoKey("https://www.tiktok.com/@user/video/1/#top"))
        assertEquals("https://www.tiktok.com/@user/video/1", videoKey("https://www.tiktok.com/@user/video/1/"))
        assertEquals("", videoKey(""))
        assertEquals("", videoKey("   "))
    }

    @Test
    fun cleanFileNameRemovesWhatAFileNameCannotHold() {
        assertEquals("My clip 1", cleanFileName("  My   clip/1  "))
        assertEquals("a b c d e f g h i", cleanFileName("a\\b:c*?d\"e<f>g|h%i"))
        assertEquals("100 percent", cleanFileName("100% percent"))
        assertEquals("no control", cleanFileName("no\ncontrol\t"))
        assertEquals(120, cleanFileName("x".repeat(300)).length)
        assertEquals("", cleanFileName("///"))
    }

    @Test
    fun csvCellQuotesAndDoublesInnerQuotes() {
        assertEquals("\"plain\"", csvCell("plain"))
        assertEquals("\"say \"\"hi\"\"\"", csvCell("say \"hi\""))
        assertEquals("\"a,b\"", csvCell("a,b"))
        assertEquals("\"\"", csvCell(""))
    }
}
