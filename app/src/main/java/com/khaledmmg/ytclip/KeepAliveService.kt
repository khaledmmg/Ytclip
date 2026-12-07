/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat

/** Keeps the app alive (and shows a progress notification) while downloads run. */
class KeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "cancel") {
            onCancel?.invoke()
            stopSelf()
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java)
            ?.createNotificationChannel(NotificationChannel(CH, getString(R.string.notif_channel_downloads), NotificationManager.IMPORTANCE_LOW))
        val fg = runCatching {
            startForeground(ID, build(this, getString(R.string.notif_starting), null), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        }.isSuccess
        // Started again by the system after the process was killed, or by the watchdog job: bring the engine up,
        // so the queue saved on disk continues by itself.
        if (!DL.appReady()) DL.attach(this)
        // Android refused the foreground service (for example the 6 h dataSync limit is used up): do not crash;
        // the downloads go on in this process and the watchdog job keeps it alive.
        if (fg) DL.onServiceStarted() else DL.onServiceFailed()
        if (DL.ready) DL.pump() else DL.boot(this) {}
        if (!fg) {
            stopSelf()
            return START_NOT_STICKY
        }
        // STICKY: if the process is killed while downloads run, the system starts this service again.
        return START_STICKY
    }

    /** The app was swiped away: the downloads continue in this service. The watchdog job brings them back if the process is killed. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (DL.appReady() && DL.active()) DL.armWatchdog(60_000L)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        onStopped?.invoke()
        super.onDestroy()
    }

    /**
     * Android 15: a dataSync service may run for 6 hours in 24 hours. The system calls this when the time is up;
     * the service must stop itself within a few seconds. The engine then parks the queue until the app is opened again.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        onTimeout?.invoke()
        stopSelf()
    }

    companion object {
        const val CH = "ytclip_downloads"
        const val ID = 1
        var onCancel: (() -> Unit)? = null
        var onTimeout: (() -> Unit)? = null
        var onStopped: (() -> Unit)? = null

        fun build(c: Context, text: String, pct: Int?, done: Boolean = false, uri: Uri? = null, mime: String? = null): Notification {
            val open = if (done && uri != null) {
                PendingIntent.getActivity(
                    c, uri.hashCode(),
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime ?: "video/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                PendingIntent.getActivity(
                    c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE
                )
            }
            val b = NotificationCompat.Builder(c, CH)
                .setContentTitle("YtClip").setContentText(text).setContentIntent(open)
                .setOnlyAlertOnce(true).setOngoing(!done)
            if (done) {
                b.setSmallIcon(R.drawable.ic_stat).setAutoCancel(true)
                if (uri != null) {
                    b.addAction(
                        0, c.getString(R.string.share),
                        PendingIntent.getActivity(
                            c, uri.hashCode() + 1,
                            Intent.createChooser(
                                Intent(Intent.ACTION_SEND).setType(mime ?: "video/*").putExtra(Intent.EXTRA_STREAM, uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            PendingIntent.FLAG_IMMUTABLE
                        )
                    )
                }
            } else {
                b.setSmallIcon(R.drawable.ic_stat).setProgress(100, pct ?: 0, pct == null)
                b.addAction(
                    0, c.getString(R.string.cancel),
                    PendingIntent.getService(
                        c, 1, Intent(c, KeepAliveService::class.java).setAction("cancel"),
                        PendingIntent.FLAG_IMMUTABLE
                    )
                )
            }
            return b.build()
        }
    }
}
