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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetShareTest {
    private val sample = Preset(
        name = "Podcast MP3",
        quality = "a128",
        precise = true,
        subs = true,
        subLang = "en",
        embedSubs = false,
        subsOnly = false,
        sponsor = true
    )

    @Test
    fun jsonRoundTripPreservesAllFields() {
        val json = PresetShare.toJson(sample)
        assertEquals(sample, PresetShare.parse(json))
    }

    @Test
    fun shareCodeRoundTripPreservesAllFields() {
        val code = PresetShare.toCode(sample)
        assertTrue(code.startsWith(PresetShare.CODE_PREFIX))
        assertEquals(sample, PresetShare.parse("  $code  "))
    }

    @Test
    fun rejectsMalformedOrUnsupportedInputs() {
        assertNull(PresetShare.parse(""))
        assertNull(PresetShare.parse("not json"))
        assertNull(PresetShare.parse(PresetShare.CODE_PREFIX + "!!!invalid!!!"))
        assertNull(PresetShare.parse("""{"v":99,"preset":{"name":"X","q":"v720"}}"""))
        assertNull(PresetShare.parse("""{"v":1,"preset":{"name":"","q":"v720"}}"""))
        assertNull(PresetShare.parse("""{"v":1,"preset":{"name":"NoQ","q":""}}"""))
    }

    @Test
    fun acceptsBarePresetObject() {
        val parsed = PresetShare.parse("""{"name":"Quick 720p","q":"v720"}""")
        assertNotNull(parsed)
        assertEquals("Quick 720p", parsed!!.name)
        assertEquals("v720", parsed.quality)
        assertEquals(".*-orig", parsed.subLang)
    }
}
