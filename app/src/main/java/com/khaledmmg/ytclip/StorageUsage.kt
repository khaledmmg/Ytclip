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
import java.io.File

/**
 * Snapshot of disk space used by YtClip's library and internal working directories.
 */
data class StorageBreakdown(
    val videosBytes: Long = 0L,
    val audioBytes: Long = 0L,
    val subtitlesBytes: Long = 0L,
    val tempBytes: Long = 0L,
    val cacheBytes: Long = 0L
) {
    val libraryBytes: Long get() = videosBytes + audioBytes + subtitlesBytes
    val cleanableBytes: Long get() = tempBytes + cacheBytes
    val totalBytes: Long get() = libraryBytes + cleanableBytes
}

/**
 * Computes storage usage by category and provides safe one-tap cleanup for
 * temporary download files and yt-dlp's cache.
 */
object StorageUsage {
    /** Categorizes downloaded library entries by MIME type. */
    fun fromLibrary(items: List<Pair<String, Long>>): StorageBreakdown {
        var videos = 0L
        var audio = 0L
        var subs = 0L
        for ((mime, size) in items) {
            if (size <= 0L) continue
            val m = mime.lowercase()
            when {
                m.startsWith("video/") -> videos += size
                m.startsWith("audio/") -> audio += size
                else -> subs += size
            }
        }
        return StorageBreakdown(videosBytes = videos, audioBytes = audio, subtitlesBytes = subs)
    }

    /** Computes full breakdown including app temp/cache folders. */
    fun compute(context: Context, libraryItems: List<Pair<String, Long>>): StorageBreakdown {
        val lib = fromLibrary(libraryItems)
        val tempDir = File(context.cacheDir, "ytclip-tmp")
        val cacheDir = File(context.filesDir, "yt-dlp-cache")
        val tempBytes = dirSize(tempDir)
        val cacheBytes = dirSize(cacheDir) + dirSize(context.cacheDir) - tempBytes
        return lib.copy(tempBytes = tempBytes.coerceAtLeast(0L), cacheBytes = cacheBytes.coerceAtLeast(0L))
    }

    /** Removes temporary download files and returns bytes freed. */
    fun clearTemp(context: Context): Long {
        val tempDir = File(context.cacheDir, "ytclip-tmp")
        val before = dirSize(tempDir)
        runCatching { tempDir.deleteRecursively() }
        return (before - dirSize(tempDir)).coerceAtLeast(0L)
    }

    /** Removes cached yt-dlp/preview files and returns bytes freed. */
    fun clearCache(context: Context): Long {
        val cacheDir = File(context.filesDir, "yt-dlp-cache")
        val before = dirSize(cacheDir)
        runCatching { cacheDir.deleteRecursively() }
        return (before - dirSize(cacheDir)).coerceAtLeast(0L)
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.walkTopDown().filter { it.isFile }.sumOf { runCatching { it.length() }.getOrDefault(0L) }
    }
}
