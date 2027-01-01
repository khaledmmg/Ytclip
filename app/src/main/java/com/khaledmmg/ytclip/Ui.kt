/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.Toast

/** Small UI helpers shared by the other files (animations, the bottom sheet, toasts, sizes). */

// =====================  animations  =====================

/**
 * Whether the interface moves. False when the user turned animations off in the settings, or when
 * the system "Remove animations" accessibility setting is on (the OS then reports a zero duration
 * scale). Every animation in the app checks this first, so a phone that prefers less motion stays still.
 */
internal fun MainActivity.anim(): Boolean {
    if (!prefs.getBoolean("anim", true)) return false
    return try {
        Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    } catch (_: Settings.SettingNotFoundException) {
        true
    }
}

internal fun MainActivity.fadeIn(v: View) {
    v.visibility = View.VISIBLE
    if (!anim()) return
    v.alpha = 0f
    v.translationY = dp(12).toFloat()
    v.animate().alpha(1f).translationY(0f).setDuration(200).start()
}

internal fun MainActivity.showSheet() {
    sheetGen++ // a hide animation that is still running must not close the sheet we are opening now
    ui.sheet.layoutParams = ui.sheet.layoutParams.apply { height = (resources.displayMetrics.heightPixels * 0.84).toInt() }
    ui.scrim.visibility = View.VISIBLE
    ui.sheet.visibility = View.VISIBLE
    ui.scrim.alpha = 1f
    if (!anim()) return
    ui.scrim.alpha = 0f
    ui.scrim.animate().alpha(1f).setDuration(200).start()
    ui.sheet.translationY = resources.displayMetrics.heightPixels * 0.84f
    ui.sheet.animate().translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
}

internal fun MainActivity.hideSheet() {
    if (ui.sheet.visibility != View.VISIBLE) return
    val g = ++sheetGen
    if (!anim()) { ui.scrim.visibility = View.GONE; ui.sheet.visibility = View.GONE; return }
    ui.scrim.animate().alpha(0f).setDuration(180).start()
    ui.sheet.animate().translationY(resources.displayMetrics.heightPixels * 0.84f).setDuration(220).withEndAction {
        if (g == sheetGen) { // the sheet was reopened meanwhile: leave it alone
            ui.sheet.visibility = View.GONE; ui.scrim.visibility = View.GONE; ui.sheet.translationY = 0f
        }
    }.start()
}

/** Asks the core for the screens as they are now: what the device reports may have changed. */
internal fun MainActivity.refreshSettings() { if (treeReady()) tree.refresh() }

internal fun MainActivity.shareText(text: String) {
    runCatching {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }
}

/** Copies a link to the clipboard. */
internal fun MainActivity.copyText(text: String) {
    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
        .setPrimaryClip(ClipData.newPlainText(getString(R.string.clip_label_link), text))
    say(getString(R.string.link_copied))
}

// =====================  helpers  =====================

internal fun MainActivity.say(m: String, toast: Boolean = true) = runOnUiThread {
    ui.hintView.text = m
    if (toast) Toast.makeText(this, m, Toast.LENGTH_LONG).show()
}

internal fun MainActivity.dp(x: Int) = (x * resources.displayMetrics.density).toInt()
