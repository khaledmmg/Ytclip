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

/**
 * Checks the "Extra yt-dlp options" text from Settings. The rules live in the engine ([Engine]).
 */
object ExtraArgs {

    /** What is wrong with the text; the UI turns it into a message in the user's language. */
    sealed class Problem {
        /** Flags the app sets itself. */
        data class Blocked(val flags: List<String>) : Problem()

        /** A value with no flag in front of it. */
        data class NeedsFlag(val token: String) : Problem()

        /** A second value after a flag that takes one value. */
        data class TooManyValues(val flag: String, val token: String) : Problem()
    }

    /**
     * Returns what is wrong with the text, or null when it is usable.
     * Each flag takes at most one value (a token after it), or use --flag=value.
     */
    fun problem(text: String): Problem? {
        val p = Engine.extraArgsProblem(text)
        if (p.isEmpty()) return null
        return when (p[0]) {
            "blocked" -> Problem.Blocked(p.drop(1))
            "needs-flag" -> Problem.NeedsFlag(p[1])
            else -> Problem.TooManyValues(p[1], p[2])
        }
    }
}
