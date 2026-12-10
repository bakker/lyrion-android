/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.offline

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.LyrionApp
import io.github.bakker.lyrion.app.R
import io.github.bakker.lyrion.app.ui.MainActivity
import io.github.bakker.lyrion.core.offline.DownloadFormat
import io.github.bakker.lyrion.core.offline.DownloadQuality
import io.github.bakker.lyrion.core.offline.DownloadRefusedException
import io.github.bakker.lyrion.core.offline.TrackDownloader
import io.github.bakker.lyrion.core.rpc.LmsClient
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Downloads everything taken offline that is not on the phone yet, one track at a time, and
 * refreshes downloaded playlists first. WorkManager runs it only on the network the settings
 * allow (Wi-Fi unless mobile data is switched on), stops it when that network goes, and runs it
 * again when it is back; a track that broke off continues where it stopped when it can.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app = context.applicationContext as LyrionApp
    private var lastNotified = 0L

    override suspend fun doWork(): Result {
        val store = app.offline
        val server = app.settings.server ?: return Result.success()
        store.waiting.value = null
        promote("Preparing downloads…", null)
        val config = try {
            app.remote.endpoint(server)
        } catch (e: IOException) {
            AppLog.w(TAG, "Downloads: server not reachable: ${e.message}")
            store.waiting.value = "Waiting for the server"
            return Result.retry()
        }
        val lms = LmsClient(config)
        try {
            store.refreshPlaylists(lms)
            store.fillGains(lms)
            store.sendPlays(lms)
            val limit = downloadLimit(app)
            val downloader = TrackDownloader()
            val skipped = mutableSetOf<String>()
            var count = 0
            while (true) {
                val pending = store.catalog.value.pending.filter { it.id !in skipped }
                val track = pending.firstOrNull() ?: break
                val format = DownloadFormat.choose(track.id, track.type, track.bitrateKbps, limit)
                val name = "${track.id}.${format.extension}"
                store.progress.value = DownloadProgress(track.title, pending.size, 0, null)
                promote(track.title, pending.size)
                try {
                    val bytes = downloader.download(config, format, store.partialFile(track.id), store.musicFile(name)) { done, total ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastProgress > 500) {
                            lastProgress = now
                            store.progress.value = DownloadProgress(track.title, pending.size, done, total)
                        }
                    }
                    store.downloaded(track.id, name, bytes, limit)
                    // Removed while it downloaded: don't keep the file.
                    if (store.catalog.value.tracks[track.id]?.file != name) store.musicFile(name).delete()
                    count++
                    track.coverId?.let { cover(downloader, config, it) }
                } catch (e: DownloadRefusedException) {
                    if (e.code !in 400..499) throw e
                    AppLog.w(TAG, "The server can't send a track (HTTP ${e.code}); skipping it for now")
                    skipped += track.id
                }
            }
            // Covers of playlists and albums (their own artwork, which may not be a track's).
            store.catalog.value.collections.mapNotNull { it.artworkId }.distinct().forEach { cover(downloader, config, it) }
            if (count > 0) AppLog.i(TAG, "Downloaded $count track(s)")
            return Result.success()
        } catch (e: CancellationException) {
            // Stopped: the allowed network went away. WorkManager runs it again when it is back.
            store.waiting.value = if (app.settings.downloadOverMobile) "Waiting for a connection" else "Waiting for Wi-Fi"
            throw e
        } catch (e: IOException) {
            AppLog.w(TAG, "Downloads interrupted: ${e.message}")
            store.waiting.value = "Interrupted; will try again"
            return Result.retry()
        } finally {
            store.progress.value = null
        }
    }

    private var lastProgress = 0L

    private suspend fun cover(downloader: TrackDownloader, config: io.github.bakker.lyrion.core.model.ServerConfig, coverId: String) {
        val file = app.offline.coverFile(coverId)
        if (file.exists()) return
        try {
            downloader.downloadCover(config, coverId, file)
        } catch (e: IOException) {
            AppLog.w(TAG, "Cover download failed: ${e.message}")
        }
    }

    /**
     * Runs as a foreground job while downloading, so it is not cut off after a few minutes. Android
     * refuses that when the app is in the background; the downloads then go on as a normal job.
     */
    private suspend fun promote(title: String, remaining: Int?) {
        val now = SystemClock.elapsedRealtime()
        if (remaining != null && now - lastNotified < 2_000) return
        lastNotified = now
        try {
            setForeground(foregroundInfo(title, remaining))
        } catch (e: IllegalStateException) {
            if (remaining == null) AppLog.i(TAG, "Downloading without a foreground notification: ${e.message}")
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo("Preparing downloads…", null)

    private fun foregroundInfo(title: String, remaining: Int?): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Downloads", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shown while music is downloaded for offline listening"
                },
            )
        }
        val openApp = PendingIntent.getActivity(
            applicationContext,
            2,
            Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle(if (remaining != null) "Downloading for offline: $remaining to go" else "Downloading for offline")
            .setContentText(title)
            .setSmallIcon(R.drawable.ic_stat_lyramp)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(0, 0, true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        /**
         * The bitrate limit downloads use (kbps, 0 for none): the Download quality setting.
         * Downloads mostly run on Wi-Fi, so "as Wi-Fi" follows its streaming quality, not the
         * Bitrate Limiting in LMS, which changes with the network.
         */
        fun downloadLimit(app: LyrionApp): Int = when (val q = app.settings.downloadQuality) {
            DownloadQuality.FOLLOW_PLAYER -> app.mediaQuality.downloadLimitFollowingWifi()
            else -> q
        }

        private const val TAG = "Offline"
        private const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID = 3484
    }
}
