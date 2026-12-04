/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.os.Environment

/** Copying a finished download into Movies/ or Music/ through MediaStore. */

internal fun DL.save(t: DL.Task): DL.Saved {
    val o = t.o
    val files = t.dir.listFiles()?.filter {
        it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") && !it.name.endsWith(".temp")
    } ?: emptyList()
    if (files.isEmpty()) error(app.getString(if (o.subLang != null) R.string.err_no_subtitles else R.string.err_no_output))
    val folder = folderName()
    var primary = ""
    var pUri: Uri? = null
    var pMime = "video/mp4"
    var hasSubs = false
    for (f in files) {
        val ext = f.extension.lowercase()
        val mt = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        val coll: Uri
        val mime: String
        val path: String
        when (ext) {
            "mp4", "mkv", "webm", "mov" -> { coll = MediaStore.Video.Media.EXTERNAL_CONTENT_URI; mime = mt ?: "video/mp4"; path = "${Environment.DIRECTORY_MOVIES}/$folder" }
            "m4a", "mp3", "opus", "ogg", "aac", "flac", "wav" -> { coll = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI; mime = if (ext == "m4a") "audio/mp4" else mt ?: (if (ext == "opus") "audio/ogg" else "audio/mpeg"); path = "${Environment.DIRECTORY_MUSIC}/$folder" }
            "srt", "vtt", "ass", "lrc" -> { coll = MediaStore.Downloads.EXTERNAL_CONTENT_URI; mime = if (ext == "vtt") "text/vtt" else "application/x-subrip"; path = "${Environment.DIRECTORY_DOWNLOADS}/$folder"; hasSubs = true }
            "jpg", "jpeg", "png", "webp" -> { coll = MediaStore.Images.Media.EXTERNAL_CONTENT_URI; mime = mt ?: "image/jpeg"; path = "${Environment.DIRECTORY_PICTURES}/$folder" }
            else -> continue
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, path)
            // hidden from the gallery and other apps until the copy is complete
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = app.contentResolver.insert(coll, values) ?: error(app.getString(R.string.err_create_file))
        try {
            val out = app.contentResolver.openOutputStream(uri) ?: error(app.getString(R.string.err_open_file))
            out.use { o -> f.inputStream().use { it.copyTo(o) } }
            app.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            // a half-written file must not stay behind
            runCatching { app.contentResolver.delete(uri, null, null) }
            throw e
        }
        val isMedia = coll == MediaStore.Video.Media.EXTERNAL_CONTENT_URI || coll == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        if (primary.isEmpty() || isMedia) { primary = f.name; pUri = uri; pMime = mime }
    }
    if (primary.isEmpty()) error(app.getString(R.string.err_no_output))
    if (hasSubs || (o.subLang != null && o.embedSubs && !o.skipVideo)) {
        val ccSet = (prefs.getStringSet("cc", emptySet()) ?: emptySet()).toMutableSet()
        ccSet += primary.substringBeforeLast('.')
        prefs.edit().putStringSet("cc", ccSet).apply()
    }
    return DL.Saved(primary, pUri, pMime)
}
