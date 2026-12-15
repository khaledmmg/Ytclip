/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import org.json.JSONObject
import java.io.File

/**
 * Copying a finished download into Movies/, Music/, Download/ or Pictures/ through MediaStore.
 * The core says which files there are, where each one goes and which one is the download itself;
 * the copy itself is Android's.
 */

internal fun DL.saveToLibrary(id: Int) {
    val plan = Core.obj("task.savePlan", JSONObject().put("id", id)) ?: return
    val files = plan.getJSONArray("files")
    val primary = plan.getInt("primary")
    var name = ""
    var uri: Uri? = null
    var mime = "video/mp4"
    for (i in 0 until files.length()) {
        val f = files.getJSONObject(i)
        val coll = when (f.getString("kind")) {
            "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            "sub" -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
            "image" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            else -> continue
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, f.getString("name"))
            put(MediaStore.MediaColumns.MIME_TYPE, f.getString("mime"))
            put(MediaStore.MediaColumns.RELATIVE_PATH, f.getString("rel"))
            // hidden from the gallery and other apps until the copy is complete
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val at = app.contentResolver.insert(coll, values) ?: error(app.getString(R.string.err_create_file))
        try {
            val out = app.contentResolver.openOutputStream(at) ?: error(app.getString(R.string.err_open_file))
            out.use { o -> File(f.getString("path")).inputStream().use { it.copyTo(o) } }
            app.contentResolver.update(at, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            // a half-written file must not stay behind
            runCatching { app.contentResolver.delete(at, null, null) }
            throw e
        }
        if (i == primary) { name = f.getString("name"); uri = at; mime = f.getString("mime") }
    }
    if (name.isEmpty()) error(app.getString(R.string.err_no_output))
    // the download is done: the core takes it out of the queue, deletes its folder and does the rest
    // (the notification, the history, the duplicate check, the log)
    Core.call("task.saved", JSONObject().put("id", id).put("name", name).put("uri", uri?.toString().orEmpty()).put("mime", mime))
}
