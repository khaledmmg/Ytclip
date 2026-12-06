/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Download statistics (Settings > History) and the export of the download history as CSV. */

/** Writes the download history to [uri] as CSV. Returns the number of entries written. */
internal fun MainActivity.exportHistory(uri: Uri): Int {
    val items = History.all(this)
    if (items.isEmpty()) error(getString(R.string.no_history_to_export))
    val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    val sb = StringBuilder("date,title,link,file,type\n")
    items.forEach { h ->
        sb.append(csvCell(stamp.format(Date(h.time)))).append(',')
            .append(csvCell(h.title)).append(',')
            .append(csvCell(h.link)).append(',')
            .append(csvCell(h.file)).append(',')
            .append(csvCell(if (h.audio) "audio" else "video")).append('\n')
    }
    val out = contentResolver.openOutputStream(uri, "wt") ?: error(getString(R.string.err_open_file))
    out.use { it.write(sb.toString().toByteArray(Charsets.UTF_8)) }
    return items.size
}

/** Counts from the history, the library and the queue. */
internal fun MainActivity.statsDialog() {
    lifecycleScope.launch {
        val lib = withContext(Dispatchers.IO) { queryFiles() }
        val hist = History.all(this@statsDialog)
        val now = System.currentTimeMillis()
        val day = 24 * 3600_000L
        val audio = hist.count { it.audio }
        val queue = DL.snapshot()
        val rows = listOf(
            getString(R.string.stat_finished) to hist.size.toString(),
            getString(R.string.stat_today) to hist.count { now - it.time < day }.toString(),
            getString(R.string.stat_week) to hist.count { now - it.time < 7 * day }.toString(),
            getString(R.string.stat_video_audio) to "${hist.size - audio} / $audio",
            getString(R.string.stat_library) to lib.size.toString(),
            getString(R.string.stat_library_size) to fmtSize(lib.sumOf { it.size }),
            getString(R.string.stat_queue) to queue.count { it.st == DL.St.RUNNING || it.st == DL.St.QUEUED }.toString(),
            getString(R.string.stat_failed) to queue.count { it.st == DL.St.FAILED }.toString()
        )
        val box = LinearLayout(this@statsDialog).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        rows.forEach { (label, value) ->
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
