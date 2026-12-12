/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip.engine

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The Rust engine against the Kotlin reference, on every case of [EngineCases]. The test is skipped
 * when `libytclip_engine` has not been built for this machine. With it, every call has to reach the
 * library (only text the bridge cannot carry is answered by Kotlin) and to come back with the
 * reference's answer.
 */
class EngineParityTest {

    @Test
    fun rustAnswersLikeTheKotlinReference() {
        val native = EngineNative.transport
        assumeTrue("libytclip_engine is not built for this machine", native != null)
        var calls = 0
        EngineNative.transport = { name, args -> calls++; native!!(name, args) }
        val fallbacks = EngineNative.failures.getAndSet(0)
        var mismatches = 0
        val report = StringBuilder()
        EngineCases.all.forEachIndexed { i, case ->
            val before = calls
            val got = EngineCalls.engine(case.fn, case.args)
            val want = EngineCalls.ref(case.fn, case.args)
            val sent = if (EngineCases.unpaired(case.args)) 0 else 1
            if (got != want || calls - before != sent) {
                mismatches++
                if (mismatches <= 20) {
                    report.append("\n#").append(i).append(' ').append(case.fn).append(' ').append(case.args)
                        .append("\n  rust:   ").append(got)
                        .append("\n  kotlin: ").append(want)
                        .append("\n  calls:  ").append(calls - before).append(", expected ").append(sent)
                }
            }
        }
        EngineNative.transport = native
        assertEquals("answers that differ from the Kotlin reference (the first 20):$report", 0, mismatches)
        assertEquals("calls that fell back to Kotlin", 0, EngineNative.failures.get() - fallbacks)
    }
}
