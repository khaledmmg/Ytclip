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
import android.net.Uri
import org.json.JSONObject

/**
 * Saves and restores the download settings as one JSON file. The core writes and reads the file's
 * text; the file itself is opened here.
 * The Google account cookies are never written to the file, and runtime bookkeeping is skipped.
 */
object SettingsBackup {
    /** Writes every setting to [uri]. Returns how many settings were saved. */
    fun write(ctx: Context, uri: Uri): Int {
        Core.ensure(ctx)
        val r = Core.obj("backup.write") ?: error(ctx.getString(R.string.err_open_file))
        val out = ctx.contentResolver.openOutputStream(uri, "wt") ?: error(ctx.getString(R.string.err_open_file))
        out.use { it.write(r.getString("text").toByteArray(Charsets.UTF_8)) }
        return r.getInt("n")
    }

    /** Restores settings from [uri]. Returns how many settings were restored. */
    fun read(ctx: Context, uri: Uri): Int {
        Core.ensure(ctx)
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: error(ctx.getString(R.string.err_open_file_read))
        // written synchronously, so the screen is rebuilt with the restored values
        return Core.num("backup.read", JSONObject().put("text", text), commit = true)
    }
}
