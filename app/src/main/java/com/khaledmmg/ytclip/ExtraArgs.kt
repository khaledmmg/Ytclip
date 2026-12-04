/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

/**
 * Checks the "Extra yt-dlp options" text from Settings.
 * Pure Kotlin (no Android classes), so it is covered by unit tests.
 */
object ExtraArgs {

    /**
     * yt-dlp flags the app sets itself. The "Extra yt-dlp options" box cannot override them.
     * Besides the output path, cookies, cache and downloader, this also covers everything that can run
     * code or read another file (--exec*, --postprocessor-args, --parse-metadata, config files).
     */
    val BLOCKED = setOf(
        "-o", "--output", "-P", "--paths", "--exec", "--exec-before-download", "--load-info-json",
        "--cache-dir", "--no-cache-dir", "-a", "--batch-file", "--config-locations", "--config-location",
        "--cookies", "--cookies-from-browser", "--downloader", "--downloader-args",
        "--external-downloader", "--external-downloader-args",
        "--postprocessor-args", "--ppa", "--use-postprocessor", "--parse-metadata",
        "--print", "--dump-json", "--dump-single-json"
    )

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
        val tokens = splitArgs(text)
        val blocked = tokens.filter { it.startsWith("-") }.map { it.substringBefore('=') }.filter { it in BLOCKED }.distinct()
        if (blocked.isNotEmpty()) return Problem.Blocked(blocked)
        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i++]
            if (!tok.startsWith("-")) return Problem.NeedsFlag(tok)
            if (tok.startsWith("--") && tok.contains('=')) continue
            if (i < tokens.size && !tokens[i].startsWith("-")) {
                i++ // the flag's single value
                if (i < tokens.size && !tokens[i].startsWith("-")) return Problem.TooManyValues(tok, tokens[i])
            }
        }
        return null
    }
}
