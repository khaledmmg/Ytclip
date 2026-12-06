/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.webkit.CookieManager
import com.yausername.youtubedl_android.YoutubeDLRequest

/**
 * The yt-dlp options that every request shares: the user's extra flags, the file name pattern,
 * the cookies file and the common request setup.
 */

/** Adds the user's extra yt-dlp flags. A flag may take the next token as its value, or use --flag=value. */
internal fun DL.applyExtraOptions(r: YoutubeDLRequest) {
    val tokens = splitArgs(prefs.getString("extra", "").orEmpty())
    var i = 0
    while (i < tokens.size) {
        val tok = tokens[i++]
        if (!tok.startsWith("-")) continue
        val eq = tok.indexOf('=')
        val longForm = tok.startsWith("--") && eq > 0
        val name = if (longForm) tok.substring(0, eq) else tok
        if (name in ExtraArgs.BLOCKED) continue
        when {
            longForm -> r.addOption(name, tok.substring(eq + 1))
            i < tokens.size && !tokens[i].startsWith("-") -> { r.addOption(name, tokens[i]); i++ }
            else -> r.addOption(name)
        }
    }
}

/** File name pattern chosen in Settings. The quality tag (e.g. " (1080P)") is added by the caller. */
internal fun DL.nameTemplate(): String = when (prefs.getInt("fname", 0)) {
    1 -> "%(title).80s"
    2 -> "%(uploader).40s - %(title).80s"
    3 -> "%(upload_date).8s - %(title).80s"
    4 -> "%(title).80s [%(id)s]"
    else -> "%(title).80s"
}

/** Path of a cookies file for yt-dlp, or null when no account should be used. */
internal fun DL.cookiesArg(): String? {
    if (incognito) return null // the browser is in incognito mode: stay anonymous for downloads too
    if (!prefs.getBoolean("use_account", true)) return null
    if (imported()) return cookieFile.absolutePath
    if (!signedIn()) return null
    return runCatching {
        val sb = StringBuilder("# Netscape HTTP Cookie File\n")
        val cm = CookieManager.getInstance()
        for ((u, dom) in listOf(
            "https://www.youtube.com" to ".youtube.com", "https://accounts.google.com" to ".google.com",
            "https://www.google.com" to ".google.com"
        )) {
            cm.getCookie(u)?.split(";")?.forEach { c ->
                val i = c.indexOf('=')
                if (i > 0) sb.append("$dom\tTRUE\t/\tTRUE\t2147483647\t${c.substring(0, i).trim()}\t${c.substring(i + 1).trim()}\n")
            }
        }
        cookieFile.writeText(sb.toString())
        cookieFile.absolutePath
    }.getOrNull()
}

internal fun DL.common(r: YoutubeDLRequest, fast: Boolean, skipSubs: Boolean = false, client: String? = null) {
    r.addOption("--cache-dir", ytCache)
    r.addOption("--socket-timeout", "20")
    r.addOption("--retries", "3")
    r.addOption("--extractor-retries", "2")
    // YouTube throttles downloads to ~30 KB/s unless the throttling parameter ("n") is solved by JavaScript.
    // The solver is a remote component that yt-dlp does not fetch by default; allow it (cached after the first run).
    // Not while certificate checks are off: that code could then come from anyone on the network.
    if (!prefs.getBoolean("nocert", false)) r.addOption("--remote-components", "ejs:github")
    prefs.getString("proxy", "")?.trim()?.takeIf { it.isNotEmpty() }?.let { r.addOption("--proxy", it) }
    // The Android VR client needs no JavaScript solving and no login: far quicker than the default list.
    // skip=translated_subs keeps the details small (hundreds of translated caption entries are not needed here)
    val pcName = listOf(null, "android_vr", "tv", "web_safari", "web", "mweb").getOrNull(prefs.getInt("pclient", 0))
    val pc = client?.takeIf { it.isNotEmpty() } ?: pcName ?: if (fast) "android_vr" else null
    val ea = listOfNotNull(
        pc?.let { "player_client=$it" },
        prefs.getString("dsid", "")?.trim()?.takeIf { it.isNotEmpty() }?.let { "data_sync_id=$it" },
        if (skipSubs) "skip=translated_subs" else null,
        prefs.getString("yea", "")?.trim()?.takeIf { it.isNotEmpty() }
    )
    if (ea.isNotEmpty()) r.addOption("--extractor-args", "youtube:" + ea.joinToString(";"))
    if (prefs.getBoolean("ipv4", false)) r.addOption("--force-ipv4")
    if (prefs.getBoolean("nocert", false)) r.addOption("--no-check-certificates")
    prefs.getString("ua", "")?.trim()?.takeIf { it.isNotEmpty() }?.let { r.addOption("--user-agent", it) }
    prefs.getString("hdr", "")?.lines()?.map { it.trim() }?.filter { it.contains(':') }
        ?.forEach { r.addOption("--add-header", it) }
    DL.cookiesArg()?.let { r.addOption("--cookies", it) }
}
