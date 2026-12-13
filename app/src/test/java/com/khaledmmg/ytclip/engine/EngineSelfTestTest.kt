/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The self-test the app runs on the device: it has to ask every function, to pass with the native
 * library built for this machine, and to report a library that is not there, that answers
 * differently or that fails.
 */
class EngineSelfTestTest {

    @Test
    fun asksEveryFunction() {
        val functions = EngineCases.all.map { it.fn }.toSet()
        val asked = EngineSelfTest.cases.map { it.fn }
        assertEquals("functions the self-test never asks", emptySet<String>(), functions - asked.toSet())
        assertEquals("self-test cases for functions that do not exist", emptySet<String>(), asked.toSet() - functions)
        for (fn in functions) {
            val n = asked.count { it == fn }
            // blockedFlags takes no arguments: one call is all of it
            assertTrue("$fn has only $n self-test case(s)", if (fn == "blockedFlags") n == 1 else n >= 5)
        }
        assertTrue("the self-test has to stay small enough for a phone start: ${asked.size}", asked.size <= 600)
        assertTrue("a case holds text the bridge cannot carry", EngineSelfTest.cases.none { EngineCases.unpaired(it.args) })
    }

    @Test
    fun rustAnswersLikeTheKotlinReference() {
        val native = EngineNative.transport
        assumeTrue("libytclip_engine is not built for this machine", native != null)
        val report = EngineSelfTest.run()
        assertTrue("the self-test did not reach the library", report.native)
        assertEquals(EngineSelfTest.cases.size, report.cases)
        assertEquals("answers that differ from the Kotlin reference: ${report.details}", 0, report.mismatches)
        assertSame(report, EngineSelfTest.result)
    }

    @Test
    fun saysSoWhenTheLibraryIsNotUsed() {
        val native = EngineNative.transport
        try {
            EngineNative.transport = null
            val report = EngineSelfTest.run()
            assertFalse(report.native)
            assertEquals(0, report.cases)
            assertEquals(0, report.mismatches)
        } finally {
            EngineNative.transport = native
        }
    }

    @Test
    fun reportsTheAnswersThatDiffer() {
        val native = EngineNative.transport
        try {
            // a library that answers like the reference everywhere but on fmt
            EngineNative.transport = { name, args ->
                val want = EngineSelfTest.cases.first { it.fn == name && EngineJson.array(it.args) == args }.want()
                val value = EngineJson.array(listOf(want))!!.removeSurrounding("[", "]")
                if (name == "fmt") "{\"ok\":\"wrong\"}" else "{\"ok\":$value}"
            }
            val report = EngineSelfTest.run()
            assertTrue(report.native)
            assertEquals(EngineSelfTest.cases.size, report.cases)
            assertEquals(EngineSelfTest.cases.count { it.fn == "fmt" }, report.mismatches)
            assertTrue("the first differences are described: ${report.details}", report.details.all { it.startsWith("fmt") })
        } finally {
            EngineNative.transport = native
        }
    }

    @Test
    fun reportsAFailingCall() {
        val native = EngineNative.transport
        try {
            EngineNative.transport = { name, _ -> if (name == "fmt") "{\"panic\":\"boom\"}" else "{\"ok\":null}" }
            val report = EngineSelfTest.run()
            assertTrue(report.native)
            assertEquals(EngineSelfTest.cases.size, report.mismatches)
            assertTrue("the failures are described: ${report.details}", report.details.all { it.startsWith("fmt") && it.contains("panic") })
        } finally {
            EngineNative.transport = native
        }
    }
}
