/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.content.ContentUris
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.util.Size

/**
 * What the Downloads tab needs from the device, which the core cannot read itself: the files of the
 * library (the media store), a small picture of a file and what a file says about itself. What the
 * tab shows and what a tap does is decided by the core (`core/screen/downloads.rs`), which draws it
 * through `Renderer.kt`.
 */

/** A file of the library, as the media store has it. */
internal data class Item(
    val uri: Uri, val name: String, val size: Long, val mime: String, val added: Long, val ms: Long,
    val path: String = ""
)

/** What the media file itself says about it (read with MediaMetadataRetriever). */
internal data class FileMeta(val w: Int, val h: Int, val bitrate: Long, val tag: String)

/** The files of the library folder, newest first: every video and every sound the media store knows. */
internal fun MainActivity.queryFiles(): List<Item> {
    val out = mutableListOf<Item>()
    val cols = arrayOf(
        MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE,
        MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.DURATION,
        MediaStore.MediaColumns.RELATIVE_PATH
    )
    for (coll in listOf(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)) {
        contentResolver.query(
            coll, cols, "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf("%${DL.folderName()}/%"), null
        )?.use { c ->
            while (c.moveToNext()) {
                out += Item(
                    ContentUris.withAppendedId(coll, c.getLong(0)), c.getString(1) ?: "file", c.getLong(2),
                    c.getString(3) ?: "video/mp4", c.getLong(4), c.getLong(5), c.getString(6) ?: ""
                )
            }
        }
    }
    return out.sortedByDescending { it.added }
}

/**
 * A small picture of a saved file: what Android's media store knows, or, when it knows nothing yet, a frame
 * (video) or the embedded cover art (audio) read from the file itself.
 */
internal fun MainActivity.fileThumb(uri: Uri, mime: String): Bitmap? {
    runCatching { contentResolver.loadThumbnail(uri, Size(192, 108), null) }.getOrNull()?.let { return it }
    return runCatching {
        contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            MediaMetadataRetriever().use { mmr ->
                mmr.setDataSource(pfd.fileDescriptor)
                val full = if (mime.startsWith("video/")) mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                else mmr.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                full?.let { bmp ->
                    val w = 384
                    val h = (bmp.height.toLong() * w / bmp.width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(bmp, w, h, true).also { if (it !== bmp) bmp.recycle() }
                }
            }
        }
    }.getOrNull()
}

/** The size of the picture, the bitrate and the tags inside the file; nothing of it when it cannot be read. */
internal fun MainActivity.fileMeta(uri: Uri): FileMeta {
    val mmr = MediaMetadataRetriever()
    return try {
        mmr.setDataSource(this, uri)
        val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val bitrate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
        val tag = listOfNotNull(
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() },
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
        ).joinToString(" — ")
        FileMeta(w, h, bitrate, tag)
    } catch (e: Exception) {
        FileMeta(0, 0, 0L, "")
    } finally {
        runCatching { mmr.release() }
    }
}

/** Opens a file with another app. */
internal fun MainActivity.openUri(u: Uri, mime: String) {
    runCatching {
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
