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

class StorageUsageTest {
    @Test
    fun categorizesLibraryItemsByMime() {
        val items = listOf(
            "video/mp4" to 100L,
            "VIDEO/webm" to 50L,
            "audio/mpeg" to 30L,
            "audio/mp4" to 20L,
            "application/x-subrip" to 5L,
            "video/mp4" to 0L
        )
        val b = StorageUsage.fromLibrary(items)
        assertEquals(150L, b.videosBytes)
        assertEquals(50L, b.audioBytes)
        assertEquals(5L, b.subtitlesBytes)
        assertEquals(205L, b.libraryBytes)
        assertEquals(0L, b.cleanableBytes)
        assertEquals(205L, b.totalBytes)
    }
}
