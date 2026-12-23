/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.app.Activity
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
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
 *
 * What happens is written to the log (`YtClip`, lines that start with `player:`), so that a file
 * that does not play can be told from a player that is not asked to play it.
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
    private var fixed = 0 to 0      // the size the surface was given for the picture
    private var lastAt = -1         // where the last look found the picture
    private var still = 0           // how many looks in a row found it where the one before did
    private var looks = 0           // how many looks there were
    private var lastHover = 0L      // the last mouse/hover event sent to the core

    private val update = object : Runnable {
        override fun run() {
            val p = mp
            if (p == null || !ready) return
            val runs = runCatching { p.isPlaying }.getOrDefault(false)
            val at = runCatching { p.currentPosition }.getOrDefault(-1)
            if (runs) {
                if (at == lastAt) still++ else { still = 0; lastAt = at }
                if (still == 4) log("stuck at $at ms")
                if (looks++ % 4 == 0) log("at $at ms, playing, ${runCatching { p.duration }.getOrDefault(-1)} ms long")
                send("state", state())
            } else if (lastAt != -2) {
                lastAt = -2
                log("not playing, at $at ms")
            }
            tick.postDelayed(this, 500)
        }
    }

    init {
        // Hover delivery uses the clickable path on Android; the renderer also gives this view its tap.
        isClickable = true
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                hasSurface = true
                log("surface created")
                if (src.isNotEmpty()) open()
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                hasSurface = false
                log("surface lost")
                release("surface lost")
            }
        })
        addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (l != ol || t != ot || r != or || b != ob) fit() }
    }

    private fun log(what: String) = Log.i("YtClip", "player: $what")

    /**
     * A mouse or a trackpad moving over the picture is not a tap: it must bring the controls back,
     * never toggle them off. The core owns that state, so the event goes through the same path as a
     * tap. Mouse movement can arrive many times a second; only an enter or one move in 400 ms is
     * sent, which keeps the controls up while the pointer moves without redrawing on every pixel.
     */
    private fun hover(event: MotionEvent) {
        val action = event.actionMasked
        if (action != MotionEvent.ACTION_HOVER_ENTER && action != MotionEvent.ACTION_HOVER_MOVE) return
        val now = SystemClock.uptimeMillis()
        if (action != MotionEvent.ACTION_HOVER_ENTER && now - lastHover < 400) return
        lastHover = now
        send("hover", JSONObject())
    }

    /** Hover events can be aimed at the SurfaceView rather than at this layout. */
    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        hover(event)
        return super.dispatchHoverEvent(event)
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
            release("another file")
            if (hasSurface && src.isNotEmpty()) open()
        } else if (ready) {
            // a new `rev` is a jump; the player says where it is when it has jumped
            if (newRev != rev) runCatching { mp?.seekTo(newPos.toInt()) }
            if (newPlaying != playing) {
                if (newPlaying) start() else pause()
                post { send("state", state()) } // after the tree is drawn, so that it is not taken for a tap
            }
            // The speed is given to the player only while it plays: a player that is paused starts
            // again when its speed is set (MediaPlayer starts it), and it gets the speed when it
            // is started the next time.
            if (newSpeed != speed && newPlaying) applySpeed(newSpeed)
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
        if (!isAttachedToWindow) {
            log("said nothing (${ev}): not in the window")
            return
        }
        runCatching { report(id, ev, v) }.onFailure { log("could not say $ev: ${it.javaClass.simpleName}: ${it.message}") }
    }

    /** Opens the file on the (new) surface. */
    private fun open() {
        val p = MediaPlayer()
        mp = p
        ready = false
        lastAt = -1
        still = 0
        log("open $src")
        runCatching {
            p.setDataSource(context, Uri.parse(src))
            p.setDisplay(surface.holder)
            p.setOnVideoSizeChangedListener { _, width, height ->
                if (p === mp && width > 0 && height > 0) { vw = width; vh = height; fit() }
            }
            p.setOnPreparedListener { if (p === mp) prepared(p) }
            p.setOnSeekCompleteListener { if (p === mp) send("state", state()) }
            p.setOnCompletionListener { if (p === mp) post { log("ended at ${runCatching { p.currentPosition }.getOrDefault(-1)} ms"); send("state", state(ended = true)) } }
            p.setOnErrorListener { _, what, extra ->
                if (p === mp) post { log("error $what/$extra"); send("state", JSONObject().put("error", "player")) }
                true
            }
            p.prepareAsync()
        }.onFailure {
            log("open failed: ${it.message}")
            post { send("state", JSONObject().put("error", "player")) }
        }
    }

    private fun prepared(p: MediaPlayer) {
        ready = true
        vw = p.videoWidth
        vh = p.videoHeight
        fit()
        if (pos > 0) runCatching { p.seekTo(pos.toInt()) }
        if (playing) start() else pause() // starting it gives it its speed
        log("prepared ${vw}x${vh}, ${p.duration} ms, playing=${runCatching { p.isPlaying }.getOrDefault(false)}")
        send("state", state())
        tick.removeCallbacks(update)
        tick.post(update)
    }

    /** Releases the player; its place is kept, so a new surface goes on from there. */
    private fun release(why: String) {
        tick.removeCallbacks(update)
        val p = mp ?: return
        mp = null
        if (ready) pos = runCatching { p.currentPosition.toLong() }.getOrDefault(pos)
        log("released ($why) at $pos ms")
        ready = false
        runCatching { if (p.isPlaying) p.stop() }
        runCatching { p.release() }
    }

    private fun start() {
        runCatching { mp?.start() }
            .onFailure { log("start failed: ${it.message}") }
        applySpeed(speed)
    }

    private fun pause() {
        runCatching { if (mp?.isPlaying == true) mp?.pause() }
    }

    private fun applySpeed(value: Float) {
        runCatching { mp?.let { it.playbackParams = it.playbackParams.setSpeed(value) } }
    }

    /**
     * Letterboxes the picture inside the view instead of stretching it. The surface itself is made
     * as large as the picture, once, and stays that size however the view is laid out later (the
     * screen turns, the window goes fullscreen): a surface that changes its size under a player
     * that is already writing into it can leave the picture stuck on its first frame.
     */
    private fun fit() {
        if (vw <= 0 || vh <= 0 || width <= 0 || height <= 0) return
        if (fixed != vw to vh) {
            fixed = vw to vh
            surface.holder.setFixedSize(vw, vh)
        }
        val scale = minOf(width.toFloat() / vw, height.toFloat() / vh)
        val w = (vw * scale).toInt()
        val h = (vh * scale).toInt()
        val lp = surface.layoutParams
        if (lp.width != w || lp.height != h) surface.layoutParams = LayoutParams(w, h, Gravity.CENTER)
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
        release("left the window")
        (context as? Activity)?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDetachedFromWindow()
    }
}
