/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.offline

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.playback.ArtworkProvider
import io.github.bakker.lyrion.core.offline.OfflineTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the offline player is doing, for the app's screens. */
data class OfflineSnapshot(
    val queue: List<OfflineTrack> = emptyList(),
    val index: Int? = null,
    val playing: Boolean = false,
    /** Seconds, at [at] (elapsedRealtime). */
    val position: Double = 0.0,
    val duration: Double? = null,
    val shuffle: Boolean = false,
    /** Player.REPEAT_MODE_OFF, _ALL or _ONE. */
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val at: Long = 0,
) {
    val current: OfflineTrack? get() = index?.let { queue.getOrNull(it) }
}

/**
 * Plays downloaded music on the phone with no server at all: an ExoPlayer on the files. The
 * playback service puts it in the media session while offline, which gives it the notification,
 * lock screen, headset buttons and Android Auto. Its queue survives the app being closed.
 * Main thread only.
 */
@OptIn(UnstableApi::class)
class OfflinePlayer(private val context: Context, private val store: OfflineStore) {
    private val prefs = context.getSharedPreferences("offline_player", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(OfflineSnapshot())
    val state: StateFlow<OfflineSnapshot> = _state.asStateFlow()

    private var created: ExoPlayer? = null

    val exo: ExoPlayer
        get() = created ?: ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .also { player ->
                created = player
                player.addListener(
                    object : Player.Listener {
                        override fun onEvents(player: Player, events: Player.Events) {
                            publish()
                            if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_TIMELINE_CHANGED)) {
                                save()
                            }
                        }

                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            AppLog.w(TAG, "Offline playback error: ${error.errorCodeName}")
                            // A broken file: go on with the next one.
                            if (player.hasNextMediaItem()) {
                                player.seekToNextMediaItem()
                                player.prepare()
                                player.play()
                            }
                        }
                    },
                )
                restore(player)
            }

    val isPlaying: Boolean get() = created?.isPlaying == true

    /** True when there is something to play or show. */
    val hasQueue: Boolean get() = (created?.mediaItemCount ?: prefs.getString(KEY_QUEUE, null)?.length ?: 0) > 0

    /** Replaces the queue with [tracks] and plays from [start]. */
    fun play(tracks: List<OfflineTrack>, start: Int = 0) {
        val items = tracks.mapNotNull(::mediaItem)
        if (items.isEmpty()) return
        val startId = tracks.getOrNull(start)?.id
        val startIndex = items.indexOfFirst { it.mediaId == mediaId(startId) }.coerceAtLeast(0)
        exo.setMediaItems(items, startIndex, 0)
        exo.prepare()
        exo.play()
    }

    fun add(tracks: List<OfflineTrack>) {
        exo.addMediaItems(tracks.mapNotNull(::mediaItem))
        if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
    }

    fun playNext(tracks: List<OfflineTrack>) {
        val at = if (exo.mediaItemCount == 0) 0 else exo.currentMediaItemIndex + 1
        exo.addMediaItems(at, tracks.mapNotNull(::mediaItem))
        if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
    }

    fun togglePlay() {
        val p = exo
        if (p.isPlaying) {
            p.pause()
        } else {
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            if (p.playbackState == Player.STATE_ENDED) p.seekToDefaultPosition(0)
            p.play()
        }
    }

    fun pause() {
        created?.pause()
        save()
    }

    fun next() = exo.seekToNextMediaItem()
    fun previous() = exo.seekToPrevious()
    fun seekTo(seconds: Double) = exo.seekTo((seconds * 1000).toLong())

    fun playIndex(index: Int) {
        if (index !in 0 until exo.mediaItemCount) return
        exo.seekToDefaultPosition(index)
        if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
        exo.play()
    }

    fun remove(index: Int) {
        if (index in 0 until exo.mediaItemCount) exo.removeMediaItem(index)
    }

    fun move(from: Int, to: Int) {
        val n = exo.mediaItemCount
        if (from in 0 until n && to in 0 until n) exo.moveMediaItem(from, to)
    }

    fun clear() {
        exo.clearMediaItems()
        exo.stop()
        save()
    }

    fun cycleShuffle() {
        exo.shuffleModeEnabled = !exo.shuffleModeEnabled
    }

    /** No repeat → repeat queue → repeat track → no repeat. */
    fun cycleRepeat() {
        exo.repeatMode = when (exo.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /** Tracks removed from the phone leave the queue too. */
    fun dropMissing() {
        val p = created ?: return
        for (i in p.mediaItemCount - 1 downTo 0) {
            val id = trackId(p.getMediaItemAt(i).mediaId) ?: continue
            if (!store.catalog.value.isDownloaded(id)) p.removeMediaItem(i)
        }
    }

    fun publish() {
        val p = created ?: return
        val tracks = (0 until p.mediaItemCount).mapNotNull { i ->
            val id = trackId(p.getMediaItemAt(i).mediaId)
            store.catalog.value.tracks[id] ?: id?.let { OfflineTrack(it, p.getMediaItemAt(i).mediaMetadata.title?.toString() ?: "") }
        }
        _state.value = OfflineSnapshot(
            queue = tracks,
            index = p.currentMediaItemIndex.takeIf { p.mediaItemCount > 0 },
            playing = p.isPlaying,
            position = p.currentPosition.coerceAtLeast(0) / 1000.0,
            duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { it / 1000.0 },
            shuffle = p.shuffleModeEnabled,
            repeat = p.repeatMode,
            at = SystemClock.elapsedRealtime(),
        )
    }

    /** A downloaded track as a media item: the file to play, and what the notification and Auto show. */
    fun mediaItem(track: OfflineTrack): MediaItem? {
        val uri = store.fileUri(track) ?: return null
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setDisplayTitle(track.title)
            .setSubtitle(track.artist)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setTrackNumber(track.trackNumber)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .apply {
                track.coverId?.let { setArtworkUri(ArtworkProvider.uri(context.packageName + ".artwork", it, ArtworkProvider.LARGE)) }
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(mediaId(track.id))
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun save() {
        val p = created ?: return
        val ids = (0 until p.mediaItemCount).mapNotNull { trackId(p.getMediaItemAt(it).mediaId) }
        prefs.edit {
            putString(KEY_QUEUE, ids.joinToString(","))
            putInt(KEY_INDEX, p.currentMediaItemIndex)
            putLong(KEY_POSITION, p.currentPosition.coerceAtLeast(0))
            putBoolean(KEY_SHUFFLE, p.shuffleModeEnabled)
            putInt(KEY_REPEAT, p.repeatMode)
        }
    }

    /** Puts back the queue from last time, paused where it was. */
    private fun restore(p: ExoPlayer) {
        val ids = prefs.getString(KEY_QUEUE, null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
        val catalog = store.catalog.value
        val savedIndex = prefs.getInt(KEY_INDEX, 0)
        val items = ids.mapNotNull { catalog.tracks[it] }.mapNotNull(::mediaItem)
        p.shuffleModeEnabled = prefs.getBoolean(KEY_SHUFFLE, false)
        p.repeatMode = prefs.getInt(KEY_REPEAT, Player.REPEAT_MODE_OFF)
        if (items.isEmpty()) return
        val savedId = mediaId(ids.getOrNull(savedIndex))
        val index = items.indexOfFirst { it.mediaId == savedId }
        p.setMediaItems(items, index.coerceAtLeast(0), if (index >= 0) prefs.getLong(KEY_POSITION, 0) else 0)
        p.prepare()
    }

    companion object {
        private const val TAG = "Offline"
        private const val KEY_QUEUE = "queue"
        private const val KEY_INDEX = "index"
        private const val KEY_POSITION = "position"
        private const val KEY_SHUFFLE = "shuffle"
        private const val KEY_REPEAT = "repeat"
        private const val PREFIX = "offline:"

        fun mediaId(trackId: String?): String = PREFIX + trackId.orEmpty()
        fun trackId(mediaId: String): String? = mediaId.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)
    }
}
