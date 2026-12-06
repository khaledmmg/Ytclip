/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.khaledmmg.ytclip.databinding.ActivityPlayerBinding

/**
 * Plays a downloaded file inside the app: play / pause, a seek bar, playback speed, fullscreen and share.
 * Opened by tapping a file in the library (Downloads tab). Playback stops when the screen leaves the app.
 */
class PlayerActivity : AppCompatActivity() {
    private lateinit var ui: ActivityPlayerBinding
    private val tick = Handler(Looper.getMainLooper())
    private val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    private var speedIdx = 2
    private var mp: MediaPlayer? = null
    private var ready = false
    private var fullscreen = false
    private var resumeAt = 0
    private var seeking = false
    private var vw = 0
    private var vh = 0

    private val update = object : Runnable {
        override fun run() {
            val p = mp
            if (ready && !seeking && p != null) {
                val pos = runCatching { p.currentPosition }.getOrDefault(0)
                ui.seek.progress = pos
                ui.pos.text = fmt(pos / 1000)
            }
            tick.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(ui.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val uri = intent.data
        if (uri == null) {
            finish()
            return
        }
        ui.title.text = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        ui.speedBtn.text = speedLabel()
        ui.video.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = open(uri, holder)
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) = close()
        })
        ui.root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (l != ol || t != ot || r != or || b != ob) fitVideo()
        }
        ui.video.setOnClickListener {
            ui.controls.visibility = if (ui.controls.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        ui.playBtn.setOnClickListener {
            val p = mp
            if (p == null || !ready) return@setOnClickListener
            if (runCatching { p.isPlaying }.getOrDefault(false)) pause() else play()
        }
        ui.seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) {
                if (fromUser) ui.pos.text = fmt(p / 1000)
            }

            override fun onStartTrackingTouch(bar: SeekBar) {
                seeking = true
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                seeking = false
                if (ready) runCatching { mp?.seekTo(bar.progress) }
            }
        })
        ui.speedBtn.setOnClickListener {
            speedIdx = (speedIdx + 1) % speeds.size
            if (runCatching { mp?.isPlaying == true }.getOrDefault(false)) applySpeed() // a paused player keeps the speed for its next start
            ui.speedBtn.text = speedLabel()
        }
        ui.fullBtn.setOnClickListener { setFullscreen(!fullscreen) }
        ui.shareBtn.setOnClickListener { share() }
        ui.backBtn.setOnClickListener { finish() }
    }

    /** Opens the file on the (new) surface. */
    private fun open(uri: Uri, holder: SurfaceHolder) {
        val p = MediaPlayer()
        mp = p
        ready = false
        runCatching {
            p.setDataSource(this, uri)
            p.setDisplay(holder)
            p.setOnPreparedListener { onPrepared() }
            p.setOnCompletionListener { showPlaying(false) }
            p.setOnErrorListener { _, _, _ ->
                Toast.makeText(this, getString(R.string.player_error), Toast.LENGTH_LONG).show()
                finish()
                true
            }
            p.prepareAsync()
        }.onFailure {
            Toast.makeText(this, getString(R.string.player_error), Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun onPrepared() {
        val p = mp ?: return
        ready = true
        vw = p.videoWidth
        vh = p.videoHeight
        ui.seek.max = p.duration.coerceAtLeast(1)
        ui.len.text = fmt(p.duration / 1000)
        ui.audioNote.visibility = if (vh == 0) View.VISIBLE else View.GONE
        fitVideo()
        if (resumeAt > 0) {
            runCatching { p.seekTo(resumeAt) }
            resumeAt = 0
        }
        play()
        tick.post(update)
    }

    /** Releases the player; its place is remembered so playback continues from there. */
    private fun close() {
        val p = mp ?: return
        mp = null
        if (ready) resumeAt = runCatching { p.currentPosition }.getOrDefault(resumeAt)
        ready = false
        runCatching { if (p.isPlaying) p.stop() }
        runCatching { p.release() }
    }

    private fun play() {
        val p = mp ?: return
        runCatching { p.start() }
        applySpeed()
        showPlaying(true)
    }

    private fun pause() {
        val p = mp ?: return
        runCatching { if (p.isPlaying) p.pause() }
        showPlaying(false)
    }

    private fun applySpeed() {
        val p = mp ?: return
        runCatching { p.playbackParams = p.playbackParams.setSpeed(speeds[speedIdx]) }
    }

    /** Letterboxes the picture inside the window instead of stretching it. */
    private fun fitVideo() {
        val rw = ui.root.width
        val rh = ui.root.height
        if (vw <= 0 || vh <= 0 || rw <= 0 || rh <= 0) return
        val scale = minOf(rw.toFloat() / vw, rh.toFloat() / vh)
        ui.video.layoutParams = FrameLayout.LayoutParams((vw * scale).toInt(), (vh * scale).toInt(), Gravity.CENTER)
    }

    private fun showPlaying(playing: Boolean) {
        ui.playBtn.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun speedLabel(): String {
        val s = speeds[speedIdx].toString()
        return (if (s.endsWith(".0")) s.dropLast(2) else s) + "×"
    }

    private fun setFullscreen(on: Boolean) {
        fullscreen = on
        val c = WindowInsetsControllerCompat(window, window.decorView)
        WindowCompat.setDecorFitsSystemWindows(window, !on)
        if (on) {
            c.hide(WindowInsetsCompat.Type.systemBars())
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun share() {
        val uri = intent.data ?: return
        runCatching {
            startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType(intent.getStringExtra(EXTRA_MIME) ?: "video/*")
                        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null
                )
            )
        }
    }

    override fun onPause() {
        super.onPause()
        val p = mp
        if (ready && p != null && runCatching { p.isPlaying }.getOrDefault(false)) {
            resumeAt = runCatching { p.currentPosition }.getOrDefault(resumeAt)
            pause()
        }
    }

    override fun onResume() {
        super.onResume()
        if (ready && resumeAt > 0) {
            runCatching { mp?.seekTo(resumeAt) }
            resumeAt = 0
            play()
        }
    }

    override fun onDestroy() {
        tick.removeCallbacks(update)
        close()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_MIME = "mime"
    }
}
