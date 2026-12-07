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
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Battery optimisation. While Android is allowed to stop YtClip in the background, closing the app can end a
 * download. An exemption keeps the foreground service alive and lets it start again from the watchdog job.
 */
internal object Background {
    fun exempt(ctx: Context): Boolean =
        ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) == true

    /** Shows the system dialog that lets YtClip run in the background (falls back to the list of apps). */
    fun ask(ctx: Context) {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
        if (runCatching { ctx.startActivity(direct) }.isFailure) openSettings(ctx)
    }

    fun openSettings(ctx: Context) {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }
}

/** Asks once, after the first download, whether YtClip may run in the background. */
internal fun MainActivity.maybeAskBackground() {
    if (prefs.getBoolean("bgAsked", false) || Background.exempt(this)) return
    prefs.edit().putBoolean("bgAsked", true).apply()
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.background_ask_title))
        .setMessage(getString(R.string.background_ask_message))
        .setPositiveButton(getString(R.string.allow)) { _, _ -> Background.ask(this) }
        .setNegativeButton(getString(R.string.not_now), null).show()
}
