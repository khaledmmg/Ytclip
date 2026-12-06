/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.content.Context

/**
 * Remembers which videos were downloaded, so the download sheet can warn before a video is fetched again.
 * The keys (see [videoKey]) are kept newest first in the normal settings, under "done_ids".
 */
object Done {
    private const val KEY = "done_ids"
    private const val MAX = 3000

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ytclip", Context.MODE_PRIVATE)

    @Synchronized
    private fun load(ctx: Context): List<String> =
        (prefs(ctx).getString(KEY, "") ?: "").split("\n").filter { it.isNotBlank() }

    @Synchronized
    fun add(ctx: Context, link: String) {
        val k = videoKey(link)
        if (k.isEmpty()) return
        val list = (listOf(k) + load(ctx).filter { it != k }).take(MAX)
        prefs(ctx).edit().putString(KEY, list.joinToString("\n")).apply()
    }

    /** True when [link] (same video, any link form) was downloaded before. */
    @Synchronized
    fun has(ctx: Context, link: String): Boolean {
        val k = videoKey(link)
        return k.isNotEmpty() && k in load(ctx)
    }

    @Synchronized
    fun count(ctx: Context): Int = load(ctx).size

    @Synchronized
    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
    }
}
