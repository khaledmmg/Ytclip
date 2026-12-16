/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.webkit.CookieManager
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File

/**
 * The requests to yt-dlp. The core decides which options a request gets (the common ones, the
 * network settings, the player's client, the user's extra flags); what is left here builds the
 * request of the library from that list and writes the cookies file from the browser's cookies.
 */

/** The request of the library for the options and the addresses the core answered (`options`, `urls`). */
internal fun DL.request(plan: JSONObject): YoutubeDLRequest {
    val urls = plan.optJSONArray("urls")
    val list = ArrayList<String>()
    for (i in 0 until (urls?.length() ?: 0)) list.add(urls!!.getString(i))
    val r = YoutubeDLRequest(list)
    val options = plan.optJSONArray("options")
    for (i in 0 until (options?.length() ?: 0)) {
        val pair = options!!.optJSONArray(i) ?: continue
        val name = pair.optString(0)
        val value = pair.optString(1)
        if (value.isEmpty()) r.addOption(name) else r.addOption(name, value) // an option without a value is a flag
    }
    return r
}

/**
 * Path of a cookies file for yt-dlp, or null when no account should be used. The core says which
 * one it is: none, the file the user imported, or one to write from the browser's cookies.
 */
internal fun DL.cookiesArg(): String? {
    val plan = Core.obj("cookies.plan", JSONObject().put("signedIn", signedIn())) ?: return null
    val path = plan.optString("path", "")
    return when (plan.optString("mode")) {
        "file" -> path
        "write" -> runCatching {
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
            File(path).writeText(sb.toString())
            path
        }.getOrNull()
        else -> null
    }
}
