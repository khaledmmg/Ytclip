/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.app.NotificationManager
import android.net.Uri

/** The progress notification and the "saved" notification of a finished download. */

internal fun DL.notifyProgress(t: DL.Task) {
    val now = System.currentTimeMillis()
    if (now - lastNotif < 1000) return
    lastNotif = now
    val n = snapshot().count { it.st == DL.St.RUNNING }
    val extra = listOfNotNull(t.speed.takeIf { it.isNotEmpty() }, if (t.eta >= 0) app.getString(R.string.eta_left, fmt(t.eta.toInt())) else null).joinToString(" · ")
    val text = (if (n > 1) app.getString(R.string.notif_downloading_n, n.toString()) else t.title) + (if (extra.isEmpty()) "" else " · $extra")
    runCatching {
        app.getSystemService(NotificationManager::class.java)?.notify(
            KeepAliveService.ID,
            KeepAliveService.build(app, text, if (t.pct >= 0) t.pct.toInt().coerceAtMost(100) else null)
        )
    }
}

internal fun DL.notifyDone(text: String, uri: Uri? = null, mime: String? = null) {
    if (!prefs.getBoolean("notify", true)) return // optional: Settings > Optional features
    runCatching {
        app.getSystemService(NotificationManager::class.java)
            ?.notify(doneId++, KeepAliveService.build(app, text, null, true, uri, mime))
    }
}
