/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.offline

import android.content.Context
import android.net.Uri
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.data.SettingsStore
import io.github.bakker.lyrion.core.offline.OfflineCatalog
import io.github.bakker.lyrion.core.offline.OfflineCollection
import io.github.bakker.lyrion.core.offline.OfflineKind
import io.github.bakker.lyrion.core.offline.OfflinePlay
import io.github.bakker.lyrion.core.offline.OfflineTrack
import io.github.bakker.lyrion.core.offline.PlayLog
import io.github.bakker.lyrion.core.offline.RecordResult
import io.github.bakker.lyrion.core.offline.hasPlayRecorder
import io.github.bakker.lyrion.core.offline.recordPlay
import io.github.bakker.lyrion.core.offline.offlineTracks
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LmsClient
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the downloader is doing now, for the Downloads settings and the notification. */
data class DownloadProgress(
    val title: String,
    /** Tracks still to download, this one included. */
    val remaining: Int,
    val bytes: Long,
    val total: Long?,
)

/**
 * The music taken offline: the catalog (which playlists, albums and tracks, and their metadata)
 * and the files, in app storage that is never backed up. Downloads run in [DownloadWorker].
 */
class OfflineStore(private val context: Context, private val settings: SettingsStore) {
    private val dir = File(context.noBackupFilesDir, "offline")
    private val musicDir = File(dir, "music")
    private val coverDir = File(dir, "covers")
    private val catalogFile = File(dir, "catalog.json")
    private val mutex = Mutex()

    private val _catalog = MutableStateFlow(load())
    val catalog: StateFlow<OfflineCatalog> = _catalog.asStateFlow()

    /** Set while a track is downloading. */
    val progress = MutableStateFlow<DownloadProgress?>(null)

    /** Why downloads are waiting, such as "Waiting for Wi-Fi"; null while they run or are done. */
    val waiting = MutableStateFlow<String?>(null)

    fun file(track: OfflineTrack): File? = track.file?.let { File(musicDir, it) }?.takeIf { it.exists() }

    fun fileUri(track: OfflineTrack): Uri? = file(track)?.let(Uri::fromFile)

    fun partialFile(trackId: String): File = File(musicDir, "$trackId.part")

    fun musicFile(name: String): File = File(musicDir, name)

    fun coverFile(coverId: String): File = File(coverDir, "$coverId.jpg")

    /** The cover as a file:// URL when it was downloaded, for screens that show it offline. */
    fun coverUrl(coverId: String?): String? =
        coverId?.let(::coverFile)?.takeIf { it.exists() }?.let { Uri.fromFile(it).toString() }

    fun isOffline(kind: OfflineKind, id: String): Boolean = catalog.value.contains(kind, id)

    /**
     * Takes [item] offline: reads its tracks from the server, adds them to the catalog and starts
     * the downloads (on Wi-Fi only unless mobile data is allowed). Returns how many tracks it has.
     */
    suspend fun add(lms: LmsClient, kind: OfflineKind, item: LibraryItem): Int {
        val tracks = lms.offlineTracks(kind, item.id)
        if (tracks.isEmpty()) throw IOException("Nothing in ${item.title} can be downloaded")
        val collection = OfflineCollection(
            kind = kind,
            id = item.id,
            title = item.title,
            subtitle = item.subtitle,
            artworkId = item.artworkId ?: tracks.firstNotNullOfOrNull { it.coverId },
            trackIds = tracks.map { it.id },
            addedAt = System.currentTimeMillis(),
        )
        update { it.put(collection, tracks) }
        AppLog.i(TAG, "Taken offline: ${kind.name.lowercase()} with ${tracks.size} track(s)")
        schedule()
        return tracks.size
    }

    /** Removes one playlist, album or track from the phone (tracks still used elsewhere stay). */
    suspend fun remove(kind: OfflineKind, id: String) {
        update { it.remove(kind, id) }
        AppLog.i(TAG, "Removed from offline: ${kind.name.lowercase()}")
    }

    /** Removes everything taken offline. */
    suspend fun removeAll() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        mutex.withLock {
            _catalog.value = OfflineCatalog()
            withContext(Dispatchers.IO) {
                dir.deleteRecursively()
            }
        }
        progress.value = null
        waiting.value = null
        AppLog.i(TAG, "Removed all downloads")
    }

    /**
     * Brings downloaded playlists in step with the server: new tracks are downloaded, removed ones
     * deleted. Albums and single tracks don't change on the server, so they are left alone.
     */
    suspend fun refreshPlaylists(lms: LmsClient) {
        val playlists = catalog.value.collections.filter { it.kind == OfflineKind.Playlist }
        for (p in playlists) {
            val tracks = try {
                lms.offlineTracks(OfflineKind.Playlist, p.id)
            } catch (e: IOException) {
                AppLog.w(TAG, "Could not refresh a downloaded playlist: ${e.message}")
                continue
            }
            if (tracks.map { it.id } == p.trackIds) continue
            update { c ->
                // Removed while this ran: leave it removed.
                if (c.contains(OfflineKind.Playlist, p.id)) c.put(p.copy(trackIds = tracks.map { it.id }), tracks) else c
            }
            AppLog.i(TAG, "A downloaded playlist changed on the server; now ${tracks.size} track(s)")
        }
    }

    /**
     * Fetches the ReplayGain of tracks taken offline before it was kept: once per collection
     * that has any, as LMS gives it for a whole playlist or album in one request.
     */
    suspend fun fillGains(lms: LmsClient) {
        val c = catalog.value
        val missing = c.withoutGain.map { it.id }.toSet()
        if (missing.isEmpty()) return
        for (collection in c.collections.filter { col -> col.trackIds.any { it in missing } }) {
            val fresh = try {
                lms.offlineTracks(collection.kind, collection.id)
            } catch (e: IOException) {
                AppLog.w(TAG, "Could not fetch ReplayGain: ${e.message}")
                return
            }
            update { it.withGains(fresh) }
        }
        AppLog.i(TAG, "ReplayGain fetched for tracks downloaded earlier")
    }

    // --- Plays LMS did not see ------------------------------------------------------------------

    private val playsFile = File(context.noBackupFilesDir, "offline-plays.json")
    private val playsMutex = Mutex()

    /** Plays from the phone's own files waiting to be recorded in LMS. */
    val pendingPlays = MutableStateFlow(loadPlays())

    /** False once LMS was found without the LyrAMP helper plugin; null while unknown. */
    val hasPlayRecorder = MutableStateFlow<Boolean?>(null)

    private fun loadPlays(): List<OfflinePlay> =
        if (playsFile.exists()) PlayLog.fromJson(runCatching { playsFile.readText() }.getOrDefault("")) else emptyList()

    /** Keeps a play of [trackId] (now) for LMS's play count. */
    suspend fun addPlay(trackId: String) {
        playsMutex.withLock {
            val plays = pendingPlays.value + OfflinePlay(trackId, System.currentTimeMillis() / 1000)
            pendingPlays.value = plays
            withContext(Dispatchers.IO) { playsFile.writeText(PlayLog.toJson(plays)) }
        }
    }

    /**
     * Records the waiting plays in LMS through the LyrAMP helper plugin. Without the plugin they
     * are kept, so installing it later still brings them in.
     */
    suspend fun sendPlays(lms: LmsClient) {
        if (pendingPlays.value.isEmpty()) return
        playsMutex.withLock {
            val installed = try {
                lms.hasPlayRecorder()
            } catch (e: IOException) {
                return
            }
            hasPlayRecorder.value = installed
            if (!installed) {
                AppLog.i(TAG, "${pendingPlays.value.size} offline play(s) wait for the LyrAMP helper plugin in LMS")
                return
            }
            val left = pendingPlays.value.toMutableList()
            var sent = 0
            while (left.isNotEmpty()) {
                val result = try {
                    lms.recordPlay(left.first())
                } catch (e: IOException) {
                    AppLog.w(TAG, "Recording offline plays stopped: ${e.message}")
                    break
                }
                if (result == RecordResult.Later) break
                if (result == RecordResult.Recorded) sent++
                left.removeAt(0)
            }
            pendingPlays.value = left
            withContext(Dispatchers.IO) {
                if (left.isEmpty()) playsFile.delete() else playsFile.writeText(PlayLog.toJson(left))
            }
            if (sent > 0) AppLog.i(TAG, "Recorded $sent offline play(s) in LMS")
        }
    }

    /** Records a finished download. */
    suspend fun downloaded(trackId: String, file: String, bytes: Long, limitKbps: Int) {
        update { it.downloaded(trackId, file, bytes, limitKbps) }
    }

    /**
     * Starts (or keeps) the background downloads. [restart] replaces a waiting run, for when the
     * network rule changed.
     */
    fun schedule(restart: Boolean = false) {
        val network = if (settings.downloadOverMobile) NetworkType.CONNECTED else NetworkType.UNMETERED
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_NAME,
            if (restart) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
        if (catalog.value.pending.isNotEmpty() && progress.value == null) {
            waiting.value = if (settings.downloadOverMobile) "Waiting for a connection" else "Waiting for Wi-Fi"
        }
    }

    private suspend fun update(change: (OfflineCatalog) -> OfflineCatalog) {
        mutex.withLock {
            val before = _catalog.value
            val after = change(before)
            if (after == before) return
            _catalog.value = after
            withContext(Dispatchers.IO) {
                save(after)
                before.filesNotIn(after).forEach { File(musicDir, it).delete() }
                // Half-finished downloads of tracks that are gone.
                musicDir.listFiles { f -> f.name.endsWith(".part") }?.forEach { f ->
                    if (f.name.removeSuffix(".part") !in after.tracks) f.delete()
                }
                val covers = after.coverIds
                coverDir.listFiles()?.forEach { f -> if (f.name.removeSuffix(".jpg") !in covers) f.delete() }
            }
        }
    }

    private fun save(c: OfflineCatalog) {
        dir.mkdirs()
        val tmp = File(dir, "catalog.json.tmp")
        tmp.writeText(c.toJson())
        if (!tmp.renameTo(catalogFile)) {
            catalogFile.writeText(c.toJson())
            tmp.delete()
        }
    }

    private fun load(): OfflineCatalog {
        if (!catalogFile.exists()) return OfflineCatalog()
        val c = OfflineCatalog.fromJson(runCatching { catalogFile.readText() }.getOrDefault(""))
        // A file deleted behind the app's back (storage cleared) is downloaded again.
        val missing = c.tracks.values.filter { t -> t.file?.let { !File(musicDir, it).exists() } == true }
        return if (missing.isEmpty()) {
            c
        } else {
            c.copy(tracks = c.tracks + missing.associate { it.id to it.copy(file = null, bytes = 0) })
        }
    }

    companion object {
        private const val TAG = "Offline"
        const val WORK_NAME = "offline-downloads"
    }
}
