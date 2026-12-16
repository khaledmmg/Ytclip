/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import android.webkit.MimeTypeMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DecimalFormatSymbols
import java.util.TimeZone

/**
 * The Rust core of the app: every rule that is not a screen lives there (the queue, the downloads,
 * the presets, the history, the backup …).
 *
 * A command is a name and a JSON object. The answer is a value and a list of effects to carry out
 * here: write a setting, append a line to the log, delete a file, show a notification. There is no
 * Kotlin fallback: when the core cannot answer, [Failure] carries what to show the user.
 */
internal object Core {
    /** The core could not answer; [reason] is the message for the user. */
    class Failure(val reason: String) : Exception(reason)

    /** The settings file every part of the app reads and writes. */
    const val PREFS = "ytclip"

    /** True when the native library answered. */
    val available: Boolean get() = transport != null

    /** Called with the message when a command that only reads fails; the open screen shows it. */
    @Volatile
    var onFailure: ((String) -> Unit)? = null

    @Volatile
    private var transport: ((String, String) -> String)? = load()

    @Volatile
    private var app: Context? = null

    /** The extensions a finished download may hold; Android's file types for them go to the core. */
    private val EXTENSIONS = listOf(
        "mp4", "mkv", "webm", "mov", "m4a", "mp3", "opus", "ogg", "aac", "flac", "wav",
        "srt", "vtt", "ass", "lrc", "jpg", "jpeg", "png", "webp"
    )

    private fun load(): ((String, String) -> String)? = try {
        // `core` is private in the generated bridge; nothing else is needed from it.
        val method = Class.forName("rustanything.YtclipEngineNative")
            .getDeclaredMethod("core", String::class.java, String::class.java)
        method.isAccessible = true
        val call: (String, String) -> String = { name, args -> method.invoke(null, name, args) as String }
        call("folder.name", "{}") // the library has to answer before it is used
        call
    } catch (e: Throwable) {
        runCatching { Log.e("YtClip", "the Rust core is not available", e) }
        null
    }

    /** Root of the per-download work folders (external storage, so big temporary files do not fill the phone). */
    fun tasksRoot(app: Context): File = File(app.getExternalFilesDir(null) ?: app.filesDir, "tasks")

    /** Makes sure the core knows the app's folders and texts before its first command. */
    fun ensure(ctx: Context) { if (app == null) attach(ctx) }

    /**
     * Sends the folders, the settings, the texts, the file types and the digits of the device's locale
     * to the core. Called whenever the app is created again, so the texts follow a change of language.
     */
    fun attach(ctx: Context) {
        val app = ctx.applicationContext
        this.app = app
        val texts = JSONObject()
        for ((name, id) in Res.strings) texts.put(name, app.getString(id)) // every text: the screens name theirs
        val types = MimeTypeMap.getSingleton()
        val mimes = JSONObject()
        for (ext in EXTENSIONS) types.getMimeTypeFromExtension(ext)?.let { mimes.put(ext, it) }
        val symbols = DecimalFormatSymbols.getInstance()
        val args = JSONObject()
            .put("filesDir", app.filesDir.absolutePath)
            .put("cacheDir", app.cacheDir.absolutePath)
            .put("tasksRoot", tasksRoot(app).absolutePath)
            .put("strings", texts)
            .put("mimes", mimes)
            .put("zero", symbols.zeroDigit.toString())
            .put("point", symbols.decimalSeparator.toString())
        runCatching { call("init", args) }
            .onFailure { runCatching { Log.e("YtClip", "the Rust core did not start", it) } }
    }

    /**
     * The command [name] with [args]; the answer `{"v": …, "fx": […]}` once its effects were carried out.
     * The time is always sent along. With [settings] (the default) the settings are sent too, as they are
     * now, so the core never works with an old value; a command that reads no setting may leave them out.
     * [commit] writes the settings of the effects to the disk before returning.
     */
    fun call(name: String, args: JSONObject = JSONObject(), settings: Boolean = true, commit: Boolean = false): JSONObject {
        val send = transport ?: throw Failure(missing())
        val now = System.currentTimeMillis()
        args.put("now", now).put("off", TimeZone.getDefault().getOffset(now) / 60_000)
        if (settings) {
            app?.let { a ->
                val (values, kinds) = settingsOf(a.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
                args.put("prefs", values).put("pt", kinds)
            }
        }
        val text = try {
            send(name, args.toString())
        } catch (e: Throwable) {
            throw Failure(failed(e.message))
        }
        val answer = try {
            JSONObject(text)
        } catch (e: Throwable) {
            throw Failure(failed(e.message))
        }
        val ok = answer.optJSONObject("ok")
            ?: throw Failure(answer.optString("error", "").ifEmpty { answer.optString("panic", "") }.ifEmpty { failed(null) })
        val fx = ok.optJSONArray("fx")
        if (fx != null) for (i in 0 until fx.length()) {
            val e = fx.optJSONObject(i) ?: continue
            perform(e, commit)
        }
        return ok
    }

    /** The value of a command that answers with an object, or null when it answers with null. */
    fun obj(name: String, args: JSONObject = JSONObject(), settings: Boolean = true): JSONObject? {
        val v = call(name, args, settings).opt("v")
        return if (v is JSONObject) v else null
    }

    /** The value of a command that answers with a list, or null when it does not. */
    fun list(name: String, args: JSONObject = JSONObject(), settings: Boolean = true): JSONArray? {
        val v = call(name, args, settings).opt("v")
        return v as? JSONArray
    }

    /** The value of a command that answers with a list of objects. */
    fun rows(name: String, args: JSONObject = JSONObject(), settings: Boolean = true): List<JSONObject> {
        val v = list(name, args, settings) ?: return emptyList()
        return (0 until v.length()).mapNotNull { v.optJSONObject(it) }
    }

    /** The value of a command that answers with a list of texts. */
    fun texts(name: String, args: JSONObject = JSONObject(), settings: Boolean = true): List<String> {
        val v = list(name, args, settings) ?: return emptyList()
        return (0 until v.length()).mapNotNull { v.opt(it) as? String }
    }

    /** The value of a command that answers with a list of whole numbers. */
    fun ints(name: String, args: JSONObject = JSONObject(), settings: Boolean = true): List<Int> {
        val v = list(name, args, settings) ?: return emptyList()
        return (0 until v.length()).map { v.optInt(it) }
    }

    /** The value of a command that answers with a text. */
    fun text(name: String, args: JSONObject = JSONObject(), settings: Boolean = true): String {
        val v = call(name, args, settings).opt("v")
        return if (v is String) v else ""
    }

    /** The value of a command that answers with true or false. */
    fun flag(name: String, args: JSONObject = JSONObject(), settings: Boolean = true): Boolean =
        call(name, args, settings).optBoolean("v", false)

    /** The value of a command that answers with a whole number. */
    fun num(name: String, args: JSONObject = JSONObject(), settings: Boolean = true, commit: Boolean = false): Int =
        call(name, args, settings, commit).optInt("v", 0)

    /** The value of a command that answers with a large whole number (a number of bytes). */
    fun long(name: String, args: JSONObject = JSONObject(), settings: Boolean = true): Long =
        call(name, args, settings).optLong("v", 0)

    /** [block], or [default] when the core fails: a read that cannot be answered is not worth a crash. */
    inline fun <T> orElse(default: T, block: () -> T): T = try {
        block()
    } catch (e: Failure) {
        runCatching { Log.e("YtClip", "core: ${e.reason}") }
        onFailure?.invoke(e.reason)
        default
    }

    private fun missing(): String = app?.getString(R.string.err_core_missing) ?: "The Rust core is not available"

    private fun failed(detail: String?): String =
        app?.getString(R.string.err_core_failed, detail.orEmpty()) ?: "The Rust core did not answer: ${detail.orEmpty()}"

    /**
     * The settings as the core reads them: every value, and the kind of the ones JSON cannot tell apart
     * (a long, a float, an int).
     */
    private fun settingsOf(prefs: SharedPreferences): Pair<JSONObject, JSONObject> {
        val values = JSONObject()
        val kinds = JSONObject()
        for ((key, value) in prefs.all) {
            when (value) {
                is Boolean -> { values.put(key, value); kinds.put(key, "b") }
                is Int -> { values.put(key, value); kinds.put(key, "i") }
                is Long -> { values.put(key, value); kinds.put(key, "l") }
                is Float -> { values.put(key, value.toDouble()); kinds.put(key, "f") }
                is String -> { values.put(key, value); kinds.put(key, "s") }
                is Set<*> -> { values.put(key, JSONArray(value.filterIsInstance<String>())); kinds.put(key, "ss") }
            }
        }
        return values to kinds
    }

    /** Carries out one effect of the core. */
    private fun perform(e: JSONObject, commit: Boolean) {
        val app = app ?: return
        when (e.optString("do")) {
            "pref" -> {
                val key = e.getString("k")
                val v = e.opt("v")
                val ed = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                when (e.optString("t")) {
                    "b" -> ed.putBoolean(key, v as Boolean)
                    "i" -> ed.putInt(key, (v as Number).toInt())
                    "l" -> ed.putLong(key, (v as Number).toLong())
                    "f" -> ed.putFloat(key, (v as Number).toFloat())
                    "ss" -> {
                        val list = v as JSONArray
                        ed.putStringSet(key, (0 until list.length()).map { list.getString(it) }.toSet())
                    }
                    else -> ed.putString(key, if (v == null || v === JSONObject.NULL) null else v.toString())
                }
                if (commit) ed.commit() else ed.apply()
            }
            "prefRemove" -> {
                val ed = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(e.getString("k"))
                if (commit) ed.commit() else ed.apply()
            }
            "log" -> runCatching {
                val f = File(app.filesDir, "download.log")
                f.appendText(e.getString("text"))
                if (f.length() > e.getLong("maxBytes")) {
                    f.writeText(f.readLines().takeLast(e.getInt("keepLines")).joinToString("\n") + "\n")
                }
            }
            "deleteFile" -> runCatching { File(e.getString("path")).delete() }
            "notify" -> DL.notifyDone(
                e.getString("text"),
                e.optString("uri", "").takeIf { it.isNotEmpty() }?.let { Uri.parse(it) },
                e.optString("mime", "").takeIf { it.isNotEmpty() }
            )
            "saved" -> DL.saved()
        }
    }
}
