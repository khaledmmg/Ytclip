/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import org.json.JSONObject
import java.util.Base64

/**
 * Encodes and decodes single download [Preset] objects as versioned JSON or
 * compact shareable `ytclip-preset:` codes. Delegates serialization and validation
 * to the Rust core (`presets.export` / `presets.import`) when available, with a
 * matching Kotlin fallback for host tests running without the native library.
 */
object PresetShare {
    const val FORMAT_VERSION = 1
    const val CODE_PREFIX = "ytclip-preset:"
    private const val MAX_NAME_LEN = 80
    private const val MAX_INPUT_LEN = 8 * 1024

    /** Serializes [preset] as a versioned JSON string. */
    fun toJson(preset: Preset): String {
        if (Core.available) {
            runCatching {
                val out = Core.call("presets.export", preset.args(), settings = false)
                out.optString("v", "").takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        return JSONObject()
            .put("v", FORMAT_VERSION)
            .put("preset", preset.args())
            .toString()
    }

    /** Serializes [preset] as a compact URL-safe share code. */
    fun toCode(preset: Preset): String {
        val bytes = toJson(preset).toByteArray(Charsets.UTF_8)
        return CODE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    /**
     * Parses a [Preset] from either raw JSON or a `ytclip-preset:` share code.
     * Returns null if the input is malformed, oversized, or missing a name/quality.
     */
    fun parse(raw: String): Preset? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_INPUT_LEN) return null
        val jsonText = if (trimmed.startsWith(CODE_PREFIX)) {
            val encoded = trimmed.removePrefix(CODE_PREFIX).trim()
            runCatching {
                String(Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8)
            }.getOrNull() ?: return null
        } else {
            trimmed
        }
        if (Core.available) {
            val coreResult = runCatching {
                val out = Core.call("presets.import", JSONObject().put("text", jsonText), settings = false)
                out.optJSONObject("v")?.let { Preset.of(it) }
            }
            if (coreResult.isSuccess) return coreResult.getOrNull()
        }
        return runCatching {
            val root = JSONObject(jsonText)
            val version = root.optInt("v", 1)
            if (version !in 1..FORMAT_VERSION) return null
            val obj = if (root.has("preset")) root.optJSONObject("preset") ?: return null else root
            val name = obj.optString("name", "").trim().take(MAX_NAME_LEN)
            val quality = obj.optString("q", "").trim()
            if (name.isEmpty() || quality.isEmpty()) return null
            Preset(
                name = name,
                quality = quality,
                precise = obj.optBoolean("precise", false),
                subs = obj.optBoolean("subs", false),
                subLang = obj.optString("lang", ".*-orig").ifEmpty { ".*-orig" },
                embedSubs = obj.optBoolean("embed", false),
                subsOnly = obj.optBoolean("only", false),
                sponsor = obj.optBoolean("sponsor", false)
            )
        }.getOrNull()
    }
}
