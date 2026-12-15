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
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.TimeZone

/**
 * The Rust core of the app: every rule that is not a screen lives there (the queue, the downloads,
 * the presets, the history, the backup …).
 *
 * A command is a name and a JSON object. The answer is a value and a list of effects to carry out
 * here: write a setting, append a line to the log, delete a file. There is no Kotlin fallback: when
 * the core cannot answer, [Failure] carries what to show the user.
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

    /** The texts of the app in the user's language, by resource name: what the core shows or logs. */
    private val TEXTS: List<Pair<String, Int>> = listOf(
        "err_not_settings_file" to R.string.err_not_settings_file,
        "err_not_ytclip_settings" to R.string.err_not_ytclip_settings,
        "err_settings_from_newer" to R.string.err_settings_from_newer,
        "no_history_to_export" to R.string.no_history_to_export,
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

    /**
     * Sends the folders, the settings and the texts to the core. Called whenever the app is created
     * again, so the texts follow a change of language.
     */
    fun attach(ctx: Context) {
        val app = ctx.applicationContext
        this.app = app
        val texts = JSONObject()
        for ((name, id) in TEXTS) texts.put(name, app.getString(id))
        val args = JSONObject()
            .put("filesDir", app.filesDir.absolutePath)
            .put("cacheDir", app.cacheDir.absolutePath)
            .put("tasksRoot", tasksRoot(app).absolutePath)
            .put("strings", texts)
        runCatching { call("init", args) }
            .onFailure { runCatching { Log.e("YtClip", "the Rust core did not start", it) } }
    }

    /**
     * The command [name] with [args]; the answer `{"v": …, "fx": […]}` once its effects were carried out.
     * With [settings] (the default) the settings are sent along, as they are now, so the core never works
     * with an old value; [commit] writes the settings of the effects to the disk before returning.
     */
    fun call(name: String, args: JSONObject = JSONObject(), settings: Boolean = true, commit: Boolean = false): JSONObject {
        val transport = transport ?: throw Failure(missing())
        if (settings) {
            val now = System.currentTimeMillis()
            args.put("now", now).put("off", TimeZone.getDefault().getOffset(now) / 60_000)
            app?.let { a ->
                val prefs = a.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                args.put("prefs", values(prefs)).put("pt", kinds(prefs))
            }
        }
        val text = try {
            transport(name, args.toString())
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

    /** The value of a command that answers with a list of objects. */
    fun rows(name: String, args: JSONObject = JSONObject(), settings: Boolean = true): List<JSONObject> {
        val v = call(name, args, settings).opt("v")
        if (v !is JSONArray) return emptyList()
        return (0 until v.length()).mapNotNull { v.optJSONObject(it) }
    }

    /** The value of a command that answers with a text. */
    fun text(name: String, args: JSONObject = JSONObject(), settings: Boolean = true): String =
        call(name, args, settings).optString("v", "")

    /** The value of a command that answers with true or false. */
    fun flag(name: String, args: JSONObject = JSONObject(), settings: Boolean = true): Boolean =
        call(name, args, settings).optBoolean("v", false)

    /** The value of a command that answers with a whole number. */
    fun num(name: String, args: JSONObject = JSONObject(), settings: Boolean = true, commit: Boolean = false): Int =
        call(name, args, settings, commit).optInt("v", 0)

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

    /** The settings as the core reads them: every value, and the kind of the ones JSON cannot tell apart. */
    private fun values(prefs: SharedPreferences): JSONObject {
        val out = JSONObject()
        for ((key, value) in prefs.all) {
            when (value) {
                is Boolean -> out.put(key, value)
                is Int -> out.put(key, value)
                is Long -> out.put(key, value)
                is Float -> out.put(key, value.toDouble())
                is String -> out.put(key, value)
                is Set<*> -> out.put(key, JSONArray(value.filterIsInstance<String>()))
            }
        }
        return out
    }

    private fun kinds(prefs: SharedPreferences): JSONObject {
        val out = JSONObject()
        for ((key, value) in prefs.all) {
            val kind = when (value) {
                is Boolean -> "b"
                is Int -> "i"
                is Long -> "l"
                is Float -> "f"
                is String -> "s"
                is Set<*> -> "ss"
                else -> null
            }
            if (kind != null) out.put(key, kind)
        }
        return out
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
            "log" -> {
                val f = File(app.filesDir, "download.log")
                f.appendText(e.getString("text"))
                if (f.length() > e.getLong("maxBytes")) {
                    f.writeText(f.readLines().takeLast(e.getInt("keepLines")).joinToString("\n") + "\n")
                }
            }
            "deleteFile" -> File(e.getString("path")).delete()
        }
    }
}
