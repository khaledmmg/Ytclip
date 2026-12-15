/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.net.Uri
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone

/** Download statistics (Settings > History) and the export of the download history as CSV. */

/** The label of every row the statistics of the core have. */
private val STAT_LABELS = mapOf(
    "stat_finished" to R.string.stat_finished,
    "stat_today" to R.string.stat_today,
    "stat_week" to R.string.stat_week,
    "stat_video_audio" to R.string.stat_video_audio,
    "stat_library" to R.string.stat_library,
    "stat_library_size" to R.string.stat_library_size,
    "stat_queue" to R.string.stat_queue,
    "stat_failed" to R.string.stat_failed
)

/** Writes the download history to [uri] as CSV. Returns the number of entries written. */
internal fun MainActivity.exportHistory(uri: Uri): Int {
    val items = History.all(this)
    if (items.isEmpty()) error(getString(R.string.no_history_to_export))
    // the core writes the CSV and stamps every entry; for that it needs the offset of the device's
    // time zone at the time of each download
    val zone = TimeZone.getDefault()
    val offs = JSONArray(items.map { zone.getOffset(it.time) / 60_000 })
    val text = Core.text("history.csv", JSONObject().put("offs", offs))
    val out = contentResolver.openOutputStream(uri, "wt") ?: error(getString(R.string.err_open_file))
    out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    return items.size
}

/** Counts from the history, the library and the queue. */
internal fun MainActivity.statsDialog() {
    lifecycleScope.launch {
        val lib = withContext(Dispatchers.IO) { queryFiles() }
        val rows = Core.list("stats", JSONObject().put("libCount", lib.size).put("libSize", lib.sumOf { it.size })) ?: JSONArray()
        val box = LinearLayout(this@statsDialog).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        for (i in 0 until rows.length()) {
            val r = rows.optJSONArray(i) ?: continue
            val label = STAT_LABELS[r.optString(0)]?.let { getString(it) } ?: continue
            val value = r.optString(1).let { if (r.optBoolean(2)) it.inLocale() else it }
            val row = LinearLayout(this@statsDialog).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, dp(10))
            }
            row.addView(
                TextView(this@statsDialog).apply { text = label; textSize = 15f; alpha = 0.75f },
                LinearLayout.LayoutParams(0, W, 1f)
            )
            row.addView(TextView(this@statsDialog).apply { text = value; textSize = 15f; gravity = Gravity.END })
            box.addView(row)
        }
        MaterialAlertDialogBuilder(this@statsDialog).setTitle(getString(R.string.statistics)).setView(box)
            .setPositiveButton(getString(R.string.close), null).show()
    }
}
