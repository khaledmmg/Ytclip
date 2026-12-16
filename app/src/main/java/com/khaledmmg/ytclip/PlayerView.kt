/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.app.Activity
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.FrameLayout
import org.json.JSONObject

/**
 * A picture that plays a file: the element `player` of a tree.
 *
 * What the tree says goes onto the player: the file (`src`), whether it plays (`playing`), how fast
 * (`speed`) and, with a new `rev`, the place to jump to (`pos`). What the player finds out goes
 * back as a `state` event: where it is, how long the file is, that it ended or that it could not
 * be played. The screen stays on while the picture is shown.
 */
internal class PlayerView(
    context: Context,
    private val report: (id: String, ev: String, v: JSONObject) -> Unit
) : FrameLayout(context) {

    private val surface = SurfaceView(context)
    private val tick = Handler(Looper.getMainLooper())
    private var mp: MediaPlayer? = null
    private var ready = false
    private var hasSurface = false
    private var id = "player"
    private var src = ""
    private var playing = false
    private var speed = 1f
    private var pos = 0L
    private var rev = 0L
    private var vw = 0
    private var vh = 0

    private val update = object : Runnable {
        override fun run() {
            val p = mp
            if (p == null || !ready) return
            if (runCatching { p.isPlaying }.getOrDefault(false)) send("state", state())
            tick.postDelayed(this, 500)
        }
    }

    init {
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                hasSurface = true
                if (src.isNotEmpty()) open()
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                hasSurface = false
                release()
            }
        })
        addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (l != ol || t != ot || r != or || b != ob) fit() }
    }

    /** Makes the player what [node] says. */
    fun apply(node: JSONObject) {
        val newSrc = node.optString("src", "")
        val newRev = node.optLong("rev", 0)
        val newPos = node.optLong("pos", 0)
        val newSpeed = node.optDouble("speed", 1.0).toFloat()
        val newPlaying = node.optBoolean("playing", false)
        id = node.optString("id", "player")
        if (newSrc != src) {
            src = newSrc
            release()
            if (hasSurface && src.isNotEmpty()) open()
        } else if (ready) {
            // a new `rev` is a jump; the player says where it is when it has jumped
            if (newRev != rev) runCatching { mp?.seekTo(newPos.toInt()) }
            if (newPlaying != playing) {
                if (newPlaying) start() else pause()
                post { send("state", state()) } // after the tree is drawn, so that it is not taken for a tap
            }
            if (newSpeed != speed) applySpeed(newSpeed)
        }
        rev = newRev
        pos = newPos
        playing = newPlaying
        speed = newSpeed
    }

    /**
     * Tells the screen what the player found out. A player that has left the window says nothing:
     * what it found out late must not reach the file that is played now.
     */
    private fun send(ev: String, v: JSONObject) {
        if (isAttachedToWindow) report(id, ev, v)
    }

    /** Opens the file on the (new) surface. */
    private fun open() {
        val p = MediaPlayer()
        mp = p
        ready = false
        runCatching {
            p.setDataSource(context, Uri.parse(src))
            p.setDisplay(surface.holder)
            p.setOnPreparedListener { if (p === mp) prepared(p) }
            p.setOnSeekCompleteListener { if (p === mp) send("state", state()) }
            p.setOnCompletionListener { if (p === mp) post { send("state", state(ended = true)) } }
            p.setOnErrorListener { _, _, _ ->
                if (p === mp) post { send("state", JSONObject().put("error", "player")) }
                true
            }
            p.prepareAsync()
        }.onFailure { post { send("state", JSONObject().put("error", "player")) } }
    }

    private fun prepared(p: MediaPlayer) {
        ready = true
        vw = p.videoWidth
        vh = p.videoHeight
        fit()
        runCatching { p.seekTo(pos.toInt()) }
        if (playing) start() else pause()
        applySpeed(speed)
        send("state", state())
        tick.removeCallbacks(update)
        tick.post(update)
    }

    /** Releases the player; its place is kept, so a new surface goes on from there. */
    private fun release() {
        tick.removeCallbacks(update)
        val p = mp ?: return
        mp = null
        if (ready) pos = runCatching { p.currentPosition.toLong() }.getOrDefault(pos)
        ready = false
        runCatching { if (p.isPlaying) p.stop() }
        runCatching { p.release() }
    }

    private fun start() {
        runCatching { mp?.start() }
        applySpeed(speed)
    }

    private fun pause() {
        runCatching { if (mp?.isPlaying == true) mp?.pause() }
    }

    private fun applySpeed(value: Float) {
        runCatching { mp?.let { it.playbackParams = it.playbackParams.setSpeed(value) } }
    }

    /** Letterboxes the picture inside the view instead of stretching it. */
    private fun fit() {
        if (vw <= 0 || vh <= 0 || width <= 0 || height <= 0) return
        val scale = minOf(width.toFloat() / vw, height.toFloat() / vh)
        surface.layoutParams = LayoutParams((vw * scale).toInt(), (vh * scale).toInt(), Gravity.CENTER)
    }

    private fun state(ended: Boolean = false): JSONObject {
        val p = mp
        val live = p != null && ready
        return JSONObject()
            .put("ready", ready)
            .put("playing", live && runCatching { p?.isPlaying == true }.getOrDefault(false))
            .put("pos", if (live) runCatching { p?.currentPosition?.toLong() ?: pos }.getOrDefault(pos) else pos)
            .put("dur", if (live) runCatching { p?.duration?.toLong() ?: 0L }.getOrDefault(0L) else 0L)
            .put("w", vw)
            .put("h", vh)
            .put("ended", ended)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        (context as? Activity)?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onDetachedFromWindow() {
        release()
        (context as? Activity)?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDetachedFromWindow()
    }
}
