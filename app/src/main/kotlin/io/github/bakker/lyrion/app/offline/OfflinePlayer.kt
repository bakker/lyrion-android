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
import io.github.bakker.lyrion.app.data.SettingsStore
import io.github.bakker.lyrion.app.playback.ArtworkProvider
import io.github.bakker.lyrion.core.offline.HandoverEntry
import io.github.bakker.lyrion.core.offline.OfflineTrack
import io.github.bakker.lyrion.core.offline.PlayLog
import io.github.bakker.lyrion.core.offline.ReplayGain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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
class OfflinePlayer(
    private val context: Context,
    private val store: OfflineStore,
    private val settings: SettingsStore,
    private val handover: HandoverController,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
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
                            if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED)) applyGain()
                            publish()
                            if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_TIMELINE_CHANGED)) {
                                save()
                            }
                        }

                        override fun onPositionDiscontinuity(
                            oldPosition: Player.PositionInfo,
                            newPosition: Player.PositionInfo,
                            reason: Int,
                        ) {
                            // A track that ends counts as played; one left early counts when enough was heard.
                            // A queue that is replaced is counted by leaveCurrent.
                            val item = oldPosition.mediaItem ?: return
                            when (reason) {
                                Player.DISCONTINUITY_REASON_AUTO_TRANSITION -> countPlay(item, Double.MAX_VALUE)
                                Player.DISCONTINUITY_REASON_SEEK, Player.DISCONTINUITY_REASON_SKIP ->
                                    if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex) countPlay(item, oldPosition.positionMs / 1000.0)
                            }
                        }

                        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                            // Shuffle from the notification or Auto (always shown off): toggle the reordering instead.
                            if (shuffleModeEnabled) {
                                player.shuffleModeEnabled = false
                                cycleShuffle()
                            }
                        }

                        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) atTrackEnd()
                        }

                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_ENDED) {
                                player.currentMediaItem?.let { countPlay(it, Double.MAX_VALUE) }
                                endHandover("the queue ended")
                            }
                        }

                        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                            AppLog.w(TAG, "Offline playback error: ${error.errorCodeName}")
                            // A broken file: go on with the next one.
                            if (player.hasNextMediaItem()) {
                                AppLog.i(TAG, "Skipping a track that can't be played")
                                player.seekToNextMediaItem()
                                player.prepare()
                                player.play()
                            }
                        }
                    },
                )
                restore(player)
                scope.launch {
                    // Back in touch with LMS while playing the phone player's queue: stop at the
                    // end of the track, so LMS can take over from the next one.
                    handover.active.collect { a -> player.pauseAtEndOfMediaItems = a?.serverBack == true }
                }
            }

    val isPlaying: Boolean get() = created?.isPlaying == true

    /** True when there is something to play or show. */
    val hasQueue: Boolean get() = (created?.mediaItemCount ?: prefs.getString(KEY_QUEUE, null)?.length ?: 0) > 0

    /**
     * Replaces the queue with [tracks] and plays from [start]. With shuffle on, the rest is
     * shuffled and shown in that order, as LMS does.
     */
    fun play(tracks: List<OfflineTrack>, start: Int = 0) {
        val items = tracks.mapNotNull(::mediaItem)
        if (items.isEmpty()) return
        endHandover("other music was chosen")
        leaveCurrent()
        val startId = tracks.getOrNull(start)?.id
        val startIndex = items.indexOfFirst { it.mediaId == mediaId(startId) }.coerceAtLeast(0)
        unshuffled = items.map { it.mediaId }
        if (shuffled) {
            val first = items[startIndex]
            exo.setMediaItems(listOf(first) + (items - first).shuffled(), 0, 0)
        } else {
            exo.setMediaItems(items, startIndex, 0)
        }
        exo.prepare()
        exo.play()
    }

    /**
     * Goes on with the phone player's queue when LMS can't be reached: [entries] are its
     * downloaded tracks from where it was, in LMS's play order. Starts at [positionMs] into the
     * first one when [fromCurrent] (the track that was playing), at its start otherwise.
     */
    fun takeOver(playerId: String, entries: List<HandoverEntry>, positionMs: Long, shuffle: Boolean, repeat: Int) {
        val catalog = store.catalog.value
        val items = entries.mapNotNull { e ->
            catalog.tracks[e.trackId]?.let { t -> mediaItem(t, lmsIndex = e.lmsIndex) }
        }
        if (items.isEmpty()) return
        val p = exo
        leaveCurrent()
        shuffled = shuffle
        unshuffled = null
        p.shuffleModeEnabled = false
        p.repeatMode = when (repeat) {
            1 -> Player.REPEAT_MODE_ONE
            2 -> Player.REPEAT_MODE_ALL
            else -> Player.REPEAT_MODE_OFF
        }
        p.setMediaItems(items, 0, positionMs)
        p.prepare()
        p.play()
        handover.active.value = HandoverController.Active(playerId)
        AppLog.i(TAG, "Went on with ${items.size} downloaded track(s) of the phone player's queue")
    }

    /** The queue no longer stands in for the phone player's. */
    private fun endHandover(why: String) {
        if (handover.active.value == null) return
        handover.active.value = null
        created?.pauseAtEndOfMediaItems = false
        AppLog.i(TAG, "No longer playing on behalf of the phone player: $why")
    }

    /** Paused at a track's end because LMS is back: let it take over from the next track. */
    private fun atTrackEnd() {
        val p = created ?: return
        val active = handover.active.value
        val resync = handover.resync
        val next = (p.currentMediaItemIndex + 1).takeIf { it < p.mediaItemCount }?.let { p.getMediaItemAt(it) }
        val lmsIndex = next?.let(::lmsIndex)
        val trackId = next?.mediaId?.let(::trackId)
        if (active == null || !active.serverBack || resync == null || lmsIndex == null || trackId == null) {
            goOn()
            return
        }
        scope.launch {
            val back = runCatching { resync(lmsIndex, trackId) }.getOrDefault(false)
            if (back && handover.active.value != null) {
                handover.active.value = null
                p.pauseAtEndOfMediaItems = false
                p.seekToDefaultPosition(p.currentMediaItemIndex + 1)
                p.stop()
                handover.returned.tryEmit(active.playerId)
                AppLog.i(TAG, "The phone player is back on LMS")
            } else {
                AppLog.i(TAG, "LMS did not take over; going on from the phone")
                goOn()
            }
        }
    }

    private fun goOn() {
        val p = created ?: return
        if (p.hasNextMediaItem()) {
            // Counted in onPositionDiscontinuity as a skip at its very end.
            p.seekToNextMediaItem()
            p.play()
        }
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

    /** Shuffle reorders the queue after the playing track, so the queue shows what plays next. */
    private var shuffled = false

    /** Media ids in the order before shuffling, to put back; null when not known. */
    private var unshuffled: List<String>? = null

    fun cycleShuffle() {
        val p = exo
        p.shuffleModeEnabled = false
        shuffled = !shuffled
        val n = p.mediaItemCount
        if (n > 1) {
            val cur = p.currentMediaItemIndex
            val items = (0 until n).map { p.getMediaItemAt(it) }
            val current = items[cur]
            val others = items.filterIndexed { i, _ -> i != cur }
            val order = unshuffled
            val after = if (shuffled) {
                unshuffled = items.map { it.mediaId }
                others.shuffled()
            } else if (order != null) {
                // Back to the order from before, continuing after the playing track.
                val pos = order.indexOf(current.mediaId).coerceAtLeast(0)
                val rank = { item: MediaItem ->
                    val i = order.indexOf(item.mediaId)
                    if (i < 0) Int.MAX_VALUE else (i - pos - 1).mod(order.size)
                }
                others.sortedBy(rank)
            } else {
                others
            }
            // Leave the playing track where it is in the player, so it plays on undisturbed.
            if (cur + 1 < n) p.removeMediaItems(cur + 1, n)
            if (cur > 0) p.removeMediaItems(0, cur)
            p.addMediaItems(after)
        }
        if (!shuffled) unshuffled = null
        publish()
        save()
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
            shuffle = shuffled,
            repeat = p.repeatMode,
            at = SystemClock.elapsedRealtime(),
        )
    }

    /** A downloaded track as a media item: the file to play, and what the notification and Auto show. */
    fun mediaItem(track: OfflineTrack, lmsIndex: Int? = null): MediaItem? {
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
            .setTag(lmsIndex)
            .build()
    }

    private fun lmsIndex(item: MediaItem): Int? = item.localConfiguration?.tag as? Int

    /** ReplayGain as LMS applies it for the phone player (its setting is kept from LMS). */
    private fun applyGain() {
        val p = created ?: return
        val i = p.currentMediaItemIndex
        if (i !in 0 until p.mediaItemCount) return
        val tracks = store.catalog.value.tracks
        fun at(index: Int) = p.takeIf { index in 0 until it.mediaItemCount }
            ?.getMediaItemAt(index)?.mediaId?.let(::trackId)?.let { tracks[it] }
        val track = at(i) ?: return
        val mode = ReplayGain.Mode.entries.getOrElse(settings.replayGainMode) { ReplayGain.Mode.Off }
        p.volume = ReplayGain.linear(ReplayGain.gainDb(mode, track, at(i - 1), at(i + 1)))
    }

    /** Counts the playing track before the queue is replaced, if enough of it was heard. */
    private fun leaveCurrent() {
        val p = created ?: return
        p.currentMediaItem?.let { countPlay(it, p.currentPosition / 1000.0) }
    }

    /** Keeps a play for LMS's play count once enough of the track was heard. */
    private fun countPlay(item: MediaItem, playedSeconds: Double) {
        val id = trackId(item.mediaId) ?: return
        val duration = store.catalog.value.tracks[id]?.duration
        if (!PlayLog.counts(playedSeconds, duration)) return
        scope.launch { store.addPlay(id) }
    }

    private fun save() {
        val p = created ?: return
        val ids = (0 until p.mediaItemCount).mapNotNull { trackId(p.getMediaItemAt(it).mediaId) }
        prefs.edit {
            putString(KEY_QUEUE, ids.joinToString(","))
            putInt(KEY_INDEX, p.currentMediaItemIndex)
            putLong(KEY_POSITION, p.currentPosition.coerceAtLeast(0))
            putBoolean(KEY_SHUFFLE, shuffled)
            putString(KEY_UNSHUFFLED, unshuffled?.joinToString(","))
            putInt(KEY_REPEAT, p.repeatMode)
        }
    }

    /** Puts back the queue from last time, paused where it was. */
    private fun restore(p: ExoPlayer) {
        val ids = prefs.getString(KEY_QUEUE, null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
        val catalog = store.catalog.value
        val savedIndex = prefs.getInt(KEY_INDEX, 0)
        val items = ids.mapNotNull { catalog.tracks[it] }.mapNotNull(::mediaItem)
        // Shuffle reorders the queue itself; the player's own shuffle stays off.
        p.shuffleModeEnabled = false
        shuffled = prefs.getBoolean(KEY_SHUFFLE, false)
        unshuffled = prefs.getString(KEY_UNSHUFFLED, null)?.split(',')?.filter { it.isNotEmpty() }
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
        private const val KEY_UNSHUFFLED = "unshuffled"
        private const val PREFIX = "offline:"

        fun mediaId(trackId: String?): String = PREFIX + trackId.orEmpty()
        fun trackId(mediaId: String): String? = mediaId.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)
    }
}
