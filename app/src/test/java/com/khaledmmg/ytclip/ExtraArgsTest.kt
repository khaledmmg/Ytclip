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

class ExtraArgsTest {

    @Test
    fun acceptsFlagsWithAtMostOneValue() {
        assertNull(ExtraArgs.problem(""))
        assertNull(ExtraArgs.problem("   "))
        assertNull(ExtraArgs.problem("--no-mtime"))
        assertNull(ExtraArgs.problem("--sleep-interval 2"))
        assertNull(ExtraArgs.problem("--no-mtime --sleep-interval 2"))
        assertNull(ExtraArgs.problem("--limit-rate=2M"))
    }

    @Test
    fun rejectsValuesWithoutAFlagAndExtraValues() {
        assertEquals(ExtraArgs.Problem.NeedsFlag("2"), ExtraArgs.problem("2"))
        assertEquals(ExtraArgs.Problem.TooManyValues("--sleep-interval", "3"), ExtraArgs.problem("--sleep-interval 2 3"))
    }

    @Test
    fun rejectsFlagsTheAppManagesItself() {
        assertEquals(ExtraArgs.Problem.Blocked(listOf("-o")), ExtraArgs.problem("-o /sdcard/x"))
        assertEquals(ExtraArgs.Problem.Blocked(listOf("--output")), ExtraArgs.problem("--output /sdcard/x"))
        assertEquals(ExtraArgs.Problem.Blocked(listOf("--cookies")), ExtraArgs.problem("--cookies /data/cookies.txt"))
        assertEquals(ExtraArgs.Problem.Blocked(listOf("--downloader")), ExtraArgs.problem("--downloader curl"))
        assertEquals(ExtraArgs.Problem.Blocked(listOf("--exec")), ExtraArgs.problem("--exec \"rm -rf /\""))
        assertEquals(ExtraArgs.Problem.Blocked(listOf("--exec-before-download")), ExtraArgs.problem("--exec-before-download id"))
        assertEquals(ExtraArgs.Problem.Blocked(listOf("--config-location")), ExtraArgs.problem("--config-location /sdcard/evil.conf"))
        assertEquals(ExtraArgs.Problem.Blocked(listOf("--postprocessor-args")), ExtraArgs.problem("--postprocessor-args ffmpeg:-y"))
        assertEquals(ExtraArgs.Problem.Blocked(listOf("--parse-metadata")), ExtraArgs.problem("--parse-metadata \"title:1\""))
        // the same flag written with = is refused too, and each flag is named once
        assertEquals(ExtraArgs.Problem.Blocked(listOf("--output")), ExtraArgs.problem("--output=/sdcard/x --output=/sdcard/y"))
    }
}
