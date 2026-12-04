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
import org.junit.Assert.assertNull
import org.junit.Test

class FastMetaTest {

    @Test
    fun videoIdFromEveryLinkShape() {
        assertEquals("dQw4w9WgXcQ", FastMeta.videoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", FastMeta.videoId("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", FastMeta.videoId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", FastMeta.videoId("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", FastMeta.videoId("https://m.youtube.com/watch?v=dQw4w9WgXcQ&t=42s"))
    }

    @Test
    fun noVideoIdForOtherLinks() {
        assertNull(FastMeta.videoId("https://example.com/video"))
        assertNull(FastMeta.videoId(""))
    }
}
