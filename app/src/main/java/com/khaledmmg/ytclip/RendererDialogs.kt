/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.app.TimePickerDialog
import android.content.DialogInterface
import android.widget.EditText
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray
import org.json.JSONObject

/** Shows the dialog [e] describes; every button and every item tells the core. */
internal fun Renderer.dialog(e: JSONObject) {
    val id = e.optString("id", "")
    val kind = e.optString("kind", "")
    if (kind == "time") {
        val picked = TimePickerDialog.OnTimeSetListener { _, h, m -> answer(id, "ok", JSONObject().put("h", h).put("m", m)) }
        val timeDialog = TimePickerDialog(host, picked, e.optInt("hour", 0), e.optInt("minute", 0), true)
        timeDialog.window?.setWindowAnimations(R.style.DialogAnimation)
        timeDialog.show()
        return
    }
    val builder = MaterialAlertDialogBuilder(host).setTitle(e.optString("title", ""))
    var entry: EditText? = null
    when (kind) {
        "message" -> builder.setMessage(e.optString("message", ""))
        "text" -> {
            if (e.has("message")) builder.setMessage(e.optString("message", ""))
            val node = JSONObject().put("t", "input").put("val", e.optString("text", "")).put("hint", e.optString("hint", ""))
                .put("multi", e.optBoolean("multi", false)).put("pad", JSONArray("[24,16,24,16]"))
            val made = detached(node) as EditText
            entry = made
            builder.setView(made)
        }
        "single" -> builder.setSingleChoiceItems(texts(e.optJSONArray("items")), e.optInt("sel", -1)) { d, i ->
            d.dismiss()
            answer(id, "item", JSONObject().put("i", i))
        }
        "list" -> builder.setItems(texts(e.optJSONArray("items"))) { _, i -> answer(id, "item", JSONObject().put("i", i)) }
        "multi" -> builder.setMultiChoiceItems(texts(e.optJSONArray("items")), checks(e.optJSONArray("checked"))) { _, i, checked ->
            answer(id, "check", JSONObject().put("i", i).put("v", checked))
        }
        "view" -> builder.setView(detached(e.optJSONObject("view") ?: JSONObject()))
    }
    // A dialog that holds keeps its buttons until the core closes it (it may refuse what was typed).
    val hold = e.optBoolean("hold", false)
    val buttons = e.optJSONArray("buttons") ?: JSONArray()
    val press = { b: JSONObject ->
        answer(id, b.optString("id", ""), if (entry != null) JSONObject().put("text", entry?.text?.toString().orEmpty()) else JSONObject())
    }
    for (i in 0 until buttons.length()) {
        val b = buttons.optJSONObject(i) ?: continue
        val label = b.optString("text", "")
        val click = DialogInterface.OnClickListener { _, _ -> press(b) }
        when (b.optString("role", "")) {
            "pos" -> builder.setPositiveButton(label, if (hold) null else click)
            "neg" -> builder.setNegativeButton(label, if (hold) null else click)
            "neu" -> builder.setNeutralButton(label, if (hold) null else click)
        }
    }
    val dialog = builder.create()
    dialog.window?.setWindowAnimations(R.style.DialogAnimation)
    dialog.show()
    if (hold) {
        for (i in 0 until buttons.length()) {
            val b = buttons.optJSONObject(i) ?: continue
            val which = when (b.optString("role", "")) {
                "pos" -> DialogInterface.BUTTON_POSITIVE
                "neg" -> DialogInterface.BUTTON_NEGATIVE
                else -> DialogInterface.BUTTON_NEUTRAL
            }
            dialog.getButton(which)?.setOnClickListener { press(b) }
        }
    }
    dialogs[id] = dialog
    dialog.setOnDismissListener { if (dialogs[id] === dialog) dialogs.remove(id) }
}

internal fun texts(array: JSONArray?): Array<CharSequence> {
    if (array == null) return emptyArray()
    return Array(array.length()) { array.optString(it) }
}

internal fun checks(array: JSONArray?): BooleanArray {
    if (array == null) return BooleanArray(0)
    return BooleanArray(array.length()) { array.optBoolean(it, false) }
}
