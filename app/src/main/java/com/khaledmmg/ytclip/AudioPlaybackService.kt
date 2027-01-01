/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.IBinder

/**
 * Lightweight background audio playback service backed by Android's platform
 * [MediaSession] and [MediaPlayer], enabling audio-only playback of downloaded
 * M4A/MP3 files with lock-screen / notification transport controls.
 */
class AudioPlaybackService : Service() {

    companion object {
        const val ACTION_PLAY = "com.khaledmmg.ytclip.audio.PLAY"
        const val ACTION_TOGGLE = "com.khaledmmg.ytclip.audio.TOGGLE"
        const val ACTION_STOP = "com.khaledmmg.ytclip.audio.STOP"
        const val EXTRA_URI = "uri"
        const val EXTRA_TITLE = "title"
        private const val CHANNEL_ID = "ytclip_audio"
        private const val NOTIF_ID = 4202
    }

    private var session: MediaSession? = null
    private var player: MediaPlayer? = null
    private var currentTitle = ""

    override fun onCreate() {
        super.onCreate()
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Audio playback", NotificationManager.IMPORTANCE_LOW)
        )
        session = MediaSession(this, "YtClipAudio").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { resumePlayback() }
                override fun onPause() { pausePlayback() }
                override fun onStop() { stopSelf() }
                override fun onSeekTo(pos: Long) {
                    runCatching { player?.seekTo(pos.toInt()) }
                    updatePlaybackState()
                }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                val uri = intent.getStringExtra(EXTRA_URI)?.let { Uri.parse(it) } ?: return START_NOT_STICKY
                currentTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                startPlaying(uri, currentTitle)
            }
            ACTION_TOGGLE -> {
                val mp = player ?: return START_NOT_STICKY
                if (mp.isPlaying) pausePlayback() else resumePlayback()
            }
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        runCatching { player?.release() }
        player = null
        runCatching { session?.release() }
        session = null
        super.onDestroy()
    }

    private fun startPlaying(uri: Uri, title: String) {
        runCatching { player?.release() }
        player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            setDataSource(this@AudioPlaybackService, uri)
            setOnPreparedListener { mp ->
                mp.start()
                session?.setMetadata(
                    MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                        .putLong(MediaMetadata.METADATA_KEY_DURATION, mp.duration.toLong())
                        .build()
                )
                updatePlaybackState()
                startForeground(NOTIF_ID, buildNotification(playing = true))
            }
            setOnCompletionListener {
                updatePlaybackState()
                stopForeground(STOP_FOREGROUND_DETACH)
            }
            prepareAsync()
        }
    }

    private fun pausePlayback() {
        runCatching { player?.pause() }
        updatePlaybackState()
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.notify(NOTIF_ID, buildNotification(playing = false))
    }

    private fun resumePlayback() {
        runCatching { player?.start() }
        updatePlaybackState()
        startForeground(NOTIF_ID, buildNotification(playing = true))
    }

    private fun updatePlaybackState() {
        val mp = player
        val playing = runCatching { mp?.isPlaying == true }.getOrDefault(false)
        val pos = runCatching { mp?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
        val state = if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SEEK_TO
        session?.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(state, pos, if (playing) 1f else 0f)
                .build()
        )
    }

    private fun buildNotification(playing: Boolean): Notification {
        val toggleIntent = PendingIntent.getService(
            this, 1, Intent(this, AudioPlaybackService::class.java).setAction(ACTION_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 2, Intent(this, AudioPlaybackService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(currentTitle.ifEmpty { getString(R.string.app_name) })
            .setContentText(if (playing) "Playing" else "Paused")
            .setOngoing(playing)
            .setStyle(Notification.MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(0, 1))
            .addAction(
                Notification.Action.Builder(
                    if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                    if (playing) "Pause" else "Play",
                    toggleIntent
                ).build()
            )
            .addAction(Notification.Action.Builder(R.drawable.ic_close, "Stop", stopIntent).build())
            .build()
    }
}
