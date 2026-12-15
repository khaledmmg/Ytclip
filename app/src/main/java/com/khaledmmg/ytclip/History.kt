/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.content.Context
import org.json.JSONObject
import java.io.File

/** Remembers finished downloads, newest first, in SharedPreferences under the "history" key; the core keeps the list. */
object History {
    class Item(val title: String, val link: String, val file: String, val audio: Boolean, val time: Long)

    fun all(ctx: Context): List<Item> {
        Core.ensure(ctx)
        return Core.orElse(emptyList()) {
            Core.rows("history.all").map { Item(it.optString("t"), it.optString("l"), it.optString("f"), it.optBoolean("a"), it.optLong("m")) }
        }
    }

    fun clear(ctx: Context) {
        Core.ensure(ctx)
        runCatching { Core.call("history.clear") }
    }
}

/** Short text log of finished and failed downloads, kept in the app's private files folder. */
object DownloadLog {
    fun read(ctx: Context): String {
        Core.ensure(ctx)
        val text = runCatching { File(ctx.filesDir, "download.log").takeIf { it.exists() }?.readText().orEmpty() }.getOrDefault("")
        return Core.orElse("") { Core.text("log.read", JSONObject().put("text", text), settings = false) }
    }

    fun clear(ctx: Context) {
        Core.ensure(ctx)
        runCatching { Core.call("log.clear", settings = false) }
    }
}
