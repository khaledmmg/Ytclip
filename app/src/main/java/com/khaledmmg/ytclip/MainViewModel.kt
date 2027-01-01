/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.graphics.Bitmap
import android.util.LruCache
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.Deferred
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Holds state for the open download sheet, cached previews/lengths, browser navigation,
 * and downloaded thumbnails so they survive configuration changes (e.g., locale or theme
 * recreation) without living directly on [MainActivity].
 */
internal class DownloadSheetState {
    var link = ""
    var gen = 0
    var duration = 0
    var selStart = 0
    var selEnd = 0 // 0 = until the end of the video
    var infoFile: File? = null
    var customSub = ""
    var fmtH = mapOf<String, Int>()                // stream key ("f137") -> its height
    var filling = false
    var qOpts = listOf<QOpt>()
    var selKey = ""
    var wantKey = ""                               // the quality the user (or a preset) asked for
    var infoJob: Deferred<File>? = null            // shared read of the video's details
    var metaReady = false                          // quick list from YouTube's player API is on screen
    var infoFailed = false                         // every read failed: sheet shows reason and stops counting
    var listRank = 0                               // how much the list on screen can be trusted
    var listKnown = 0                              // how many rows have an exact size
    var listSized = false                          // every standard row has an exact size
    var thumbUrl = ""                              // best thumbnail address for the open sheet
    var sheetGen = 0
    val qualityRows = ArrayList<QRow>()

    fun resetForLink(newLink: String) {
        link = newLink
        duration = 0
        infoFile = null
        infoJob = null
        thumbUrl = ""
        listRank = 0
        listKnown = 0
        listSized = false
        selStart = 0
        selEnd = 0
        selKey = ""
        metaReady = false
        infoFailed = false
    }
}

/**
 * Process-safe state container for [MainActivity] backed by AndroidX [ViewModel].
 */
internal class MainViewModel : ViewModel() {
    val sheet = DownloadSheetState()
    val previews = ConcurrentHashMap<String, Triple<String, Bitmap?, String>>()
    val lens = ConcurrentHashMap<String, Int>()
    val urlThumbs = LruCache<String, Bitmap>(40)
    val warmed: MutableSet<String> = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    var browseUrl = ""
    var pendingUrl: String? = null
}
