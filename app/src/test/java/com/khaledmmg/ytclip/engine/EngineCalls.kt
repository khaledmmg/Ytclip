/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip.engine

import com.khaledmmg.ytclip.engine.ref.allUrls as refAllUrls
import com.khaledmmg.ytclip.engine.ref.aria2cLine as refAria2cLine
import com.khaledmmg.ytclip.engine.ref.blockedFlags as refBlockedFlags
import com.khaledmmg.ytclip.engine.ref.cleanFileName as refCleanFileName
import com.khaledmmg.ytclip.engine.ref.csvCell as refCsvCell
import com.khaledmmg.ytclip.engine.ref.etaSecs as refEtaSecs
import com.khaledmmg.ytclip.engine.ref.extraArgsProblem as refExtraArgsProblem
import com.khaledmmg.ytclip.engine.ref.extraOptions as refExtraOptions
import com.khaledmmg.ytclip.engine.ref.extractUrl as refExtractUrl
import com.khaledmmg.ytclip.engine.ref.ffmpegTime as refFfmpegTime
import com.khaledmmg.ytclip.engine.ref.fmt as refFmt
import com.khaledmmg.ytclip.engine.ref.fmtSize as refFmtSize
import com.khaledmmg.ytclip.engine.ref.fmtSpeed as refFmtSpeed
import com.khaledmmg.ytclip.engine.ref.metaConvert as refMetaConvert
import com.khaledmmg.ytclip.engine.ref.metaRich as refMetaRich
import com.khaledmmg.ytclip.engine.ref.metaVideoId as refMetaVideoId
import com.khaledmmg.ytclip.engine.ref.nameTemplate as refNameTemplate
import com.khaledmmg.ytclip.engine.ref.parseSpeed as refParseSpeed
import com.khaledmmg.ytclip.engine.ref.qAudioFormat as refQAudioFormat
import com.khaledmmg.ytclip.engine.ref.qAudioSize as refQAudioSize
import com.khaledmmg.ytclip.engine.ref.qBitrate as refQBitrate
import com.khaledmmg.ytclip.engine.ref.qCodecName as refQCodecName
import com.khaledmmg.ytclip.engine.ref.qHeights as refQHeights
import com.khaledmmg.ytclip.engine.ref.qOrderAudios as refQOrderAudios
import com.khaledmmg.ytclip.engine.ref.qOrderVideos as refQOrderVideos
import com.khaledmmg.ytclip.engine.ref.qPick as refQPick
import com.khaledmmg.ytclip.engine.ref.qResolution as refQResolution
import com.khaledmmg.ytclip.engine.ref.qStream as refQStream
import com.khaledmmg.ytclip.engine.ref.siteOf as refSiteOf
import com.khaledmmg.ytclip.engine.ref.splitArgs as refSplitArgs
import com.khaledmmg.ytclip.engine.ref.videoKey as refVideoKey
import com.khaledmmg.ytclip.engine.ref.ytDlpSpeed as refYtDlpSpeed

/**
 * Calls an engine function by its name with untyped arguments: on the Kotlin reference, or through
 * the engine of the app. The cases of [EngineCases] are typed by the functions they were made for,
 * so the casts below cannot fail.
 */
object EngineCalls {

    @Suppress("UNCHECKED_CAST")
    fun ref(fn: String, a: List<Any?>): Any? = when (fn) {
        "fmt" -> refFmt(a[0] as Int)
        "fmtSize" -> refFmtSize(a[0] as Long)
        "fmtSpeed" -> refFmtSpeed(a[0] as Long)
        "parseSpeed" -> refParseSpeed(a[0] as String)
        "extractUrl" -> refExtractUrl(a[0] as String)
        "allUrls" -> refAllUrls(a[0] as String)
        "siteOf" -> refSiteOf(a[0] as String)
        "splitArgs" -> refSplitArgs(a[0] as String)
        "videoKey" -> refVideoKey(a[0] as String)
        "cleanFileName" -> refCleanFileName(a[0] as String)
        "csvCell" -> refCsvCell(a[0] as String)
        "ffmpegTime" -> refFfmpegTime(a[0] as String)
        "ytDlpSpeed" -> refYtDlpSpeed(a[0] as String)
        "aria2cLine" -> refAria2cLine(a[0] as String)
        "etaSecs" -> refEtaSecs(a[0] as String?)
        "blockedFlags" -> refBlockedFlags()
        "extraArgsProblem" -> refExtraArgsProblem(a[0] as String)
        "extraOptions" -> refExtraOptions(a[0] as String)
        "nameTemplate" -> refNameTemplate(a[0] as Int)
        "qStream" -> refQStream(
            a[0] as String, a[1] as String, a[2] as String, a[3] as Long, a[4] as Long, a[5] as Double, a[6] as Int, a[7] as String
        )
        "qHeights" -> refQHeights(a[0] as List<Int>)
        "qPick" -> refQPick(a[0] as List<Int>, a[1] as List<Int>, a[2] as List<String>, a[3] as List<Long>, a[4] as Int)
        "qAudioSize" -> refQAudioSize(a[0] as List<String>, a[1] as List<Long>)
        "qOrderVideos" -> refQOrderVideos(a[0] as List<Int>, a[1] as List<Int>, a[2] as List<Int>)
        "qOrderAudios" -> refQOrderAudios(a[0] as List<Int>, a[1] as List<Long>)
        "qCodecName" -> refQCodecName(a[0] as String)
        "qBitrate" -> refQBitrate(a[0] as Int)
        "qResolution" -> refQResolution(a[0] as Int, a[1] as Int)
        "qAudioFormat" -> refQAudioFormat(a[0] as String, a[1] as String)
        "metaVideoId" -> refMetaVideoId(a[0] as String)
        "metaRich" -> refMetaRich(a[0] as List<String>, a[1] as List<Int>, a[2] as List<Int>)
        "metaConvert" -> refMetaConvert(a[0] as String, a[1] as String, a[2] as Int, a[3] as Int, a[4] as Int, a[5] as String)
        else -> throw IllegalArgumentException("unknown function $fn")
    }

    @Suppress("UNCHECKED_CAST")
    fun engine(fn: String, a: List<Any?>): Any? = when (fn) {
        "fmt" -> Engine.fmt(a[0] as Int)
        "fmtSize" -> Engine.fmtSize(a[0] as Long)
        "fmtSpeed" -> Engine.fmtSpeed(a[0] as Long)
        "parseSpeed" -> Engine.parseSpeed(a[0] as String)
        "extractUrl" -> Engine.extractUrl(a[0] as String)
        "allUrls" -> Engine.allUrls(a[0] as String)
        "siteOf" -> Engine.siteOf(a[0] as String)
        "splitArgs" -> Engine.splitArgs(a[0] as String)
        "videoKey" -> Engine.videoKey(a[0] as String)
        "cleanFileName" -> Engine.cleanFileName(a[0] as String)
        "csvCell" -> Engine.csvCell(a[0] as String)
        "ffmpegTime" -> Engine.ffmpegTime(a[0] as String)
        "ytDlpSpeed" -> Engine.ytDlpSpeed(a[0] as String)
        "aria2cLine" -> Engine.aria2cLine(a[0] as String)
        "etaSecs" -> Engine.etaSecs(a[0] as String?)
        "blockedFlags" -> Engine.blockedFlags()
        "extraArgsProblem" -> Engine.extraArgsProblem(a[0] as String)
        "extraOptions" -> Engine.extraOptions(a[0] as String)
        "nameTemplate" -> Engine.nameTemplate(a[0] as Int)
        "qStream" -> Engine.qStream(
            a[0] as String, a[1] as String, a[2] as String, a[3] as Long, a[4] as Long, a[5] as Double, a[6] as Int, a[7] as String
        )
        "qHeights" -> Engine.qHeights(a[0] as List<Int>)
        "qPick" -> Engine.qPick(a[0] as List<Int>, a[1] as List<Int>, a[2] as List<String>, a[3] as List<Long>, a[4] as Int)
        "qAudioSize" -> Engine.qAudioSize(a[0] as List<String>, a[1] as List<Long>)
        "qOrderVideos" -> Engine.qOrderVideos(a[0] as List<Int>, a[1] as List<Int>, a[2] as List<Int>)
        "qOrderAudios" -> Engine.qOrderAudios(a[0] as List<Int>, a[1] as List<Long>)
        "qCodecName" -> Engine.qCodecName(a[0] as String)
        "qBitrate" -> Engine.qBitrate(a[0] as Int)
        "qResolution" -> Engine.qResolution(a[0] as Int, a[1] as Int)
        "qAudioFormat" -> Engine.qAudioFormat(a[0] as String, a[1] as String)
        "metaVideoId" -> Engine.metaVideoId(a[0] as String)
        "metaRich" -> Engine.metaRich(a[0] as List<String>, a[1] as List<Int>, a[2] as List<Int>)
        "metaConvert" -> Engine.metaConvert(a[0] as String, a[1] as String, a[2] as Int, a[3] as Int, a[4] as Int, a[5] as String)
        else -> throw IllegalArgumentException("unknown function $fn")
    }
}
