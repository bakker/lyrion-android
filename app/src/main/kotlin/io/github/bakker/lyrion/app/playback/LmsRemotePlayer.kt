/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.playback

import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.model.PlayerStatus
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.PlayerControl
import io.github.bakker.lyrion.core.rpc.QueueItem
import io.github.bakker.lyrion.core.rpc.pause
import io.github.bakker.lyrion.core.rpc.play
import io.github.bakker.lyrion.core.rpc.playQueueIndex
import io.github.bakker.lyrion.core.rpc.resume
import io.github.bakker.lyrion.core.rpc.seek
import io.github.bakker.lyrion.core.rpc.setMuted
import io.github.bakker.lyrion.core.rpc.setVolume
import java.io.IOException
import io.github.bakker.lyrion.core.ui.adjustVolume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * A Media3 player that mirrors one LMS player. It plays no audio itself: it shows the LMS player's
 * state in the media notification, on the lock screen and to Bluetooth/headset buttons, and turns
 * their presses into LMS commands. The phone's volume keys change the LMS player's volume.
 *
 * The playlist mirrors the LMS queue from the entry before the current one onwards (up to the
 * end of the fetched window for very long queues, see [QueueWindow]), so Android Auto and other
 * media controllers show what the app's queue shows, and choosing an entry there plays it on LMS. Until the queue has been fetched, or
 * while it is being fetched again after a change, the playlist is the current track plus
 * placeholders for the previous and next entries, because Media3 only offers previous/next when
 * there is an item to move to.
 */
@OptIn(UnstableApi::class)
class LmsRemotePlayer(
    private val scope: CoroutineScope,
    /** Fetches the status again after a command, so the notification catches up right away. */
    private val refreshNow: suspend () -> Unit,
    /** Plays what was asked for by voice ("play Dummy by Portishead"). */
    private val playSearch: suspend (query: String) -> Unit,
    /** Plays a browse item chosen in Android Auto or another media browser, by its media id. */
    private val playMediaId: suspend (String) -> Unit,
    /** The artwork provider's authority, for now-playing covers that Android Auto can load. */
    private val artworkAuthority: String,
    /** How much a volume key changes the volume (Interface settings, "Volume step"). */
    private val volumeStep: () -> Int,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    private var client: LmsClient? = null
    private var playerId: String? = null
    private var status: PlayerStatus? = null
    private var currentIndex = 0
    /** When an item was last chosen in Android Auto; see [handleSetPlayWhenReady]. */
    private var chosenAt: Long? = null
    /** The fetched queue entries, in play order (contiguous LMS queue indexes). */
    private var queue: List<QueueItem> = emptyList()
    /** The LMS queue index of each entry of the playlist last returned by [getState]. */
    private var lmsIndexes: List<Int> = emptyList()

    /**
     * True when the controlled player is this phone's own local player. Its LMS volume is the
     * phone's media volume, so the session then shows as local playback without a separate
     * ("cast") volume.
     */
    var isPhonePlayer = false
        set(value) {
            if (field == value) return
            field = value
            invalidateState()
        }

    /** Called on the main thread with the latest poll result. */
    fun update(client: LmsClient?, playerId: String?, status: PlayerStatus?) {
        this.client = client
        this.playerId = playerId
        this.status = status
        invalidateState()
    }

    /** Called on the main thread with freshly fetched queue entries (empty when unknown). */
    fun updateQueue(entries: List<QueueItem>) {
        queue = entries
        invalidateState()
    }

    /**
     * Album covers go out as content:// URIs from [ArtworkProvider]: Android Auto's media card
     * (next to the map) loads artwork only from those, not from an http URL on the LMS server.
     * Other artwork (internet radio, for example) stays a server URL.
     */
    private fun artworkUri(lms: LmsClient, s: PlayerStatus): Uri? {
        s.currentTrack?.coverId?.let { return ArtworkProvider.uri(artworkAuthority, it, ArtworkProvider.LARGE) }
        return PlayerControl.artworkUrl(lms.config, s)?.let(Uri::parse)
    }

    val isLmsPlaying: Boolean get() = status?.mode == PlayMode.Play

    override fun getState(): State {
        val lms = client
        val s = status
        val track = s?.currentTrack
        if (lms == null || s == null || track == null) {
            currentIndex = 0
            lmsIndexes = emptyList()
            return State.Builder()
                // Android Auto can still start something from the library with no track loaded. The
                // assistant wants play and play from search offered at all times, also before the
                // server has answered: https://developer.android.com/media/implement/assistant
                .setAvailableCommands(BROWSE_COMMANDS.buildUpon().add(Player.COMMAND_PLAY_PAUSE).build())
                .setPlaybackState(Player.STATE_IDLE)
                .build()
        }

        val durationSec = s.duration ?: track.duration
        val seekable = durationSec != null && durationSec > 0
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setDisplayTitle(track.title)
            // With a display title set, Android Auto takes its second line from the display
            // subtitle, not the artist: without this its media card shows the title only.
            .setSubtitle(track.artist)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setArtworkUri(artworkUri(lms, s))
            .build()
        val queueIndex = s.queueIndex ?: 0
        val current = MediaItemData.Builder("q$queueIndex")
            .setMediaItem(MediaItem.Builder().setMediaId(track.id ?: "q$queueIndex").setMediaMetadata(metadata).build())
            .setMediaMetadata(metadata)
            .setDurationUs(if (seekable) (durationSec!! * 1_000_000).toLong() else C.TIME_UNSET)
            .setIsSeekable(seekable)
            .build()
        val hasPrevious = s.queueIndex != null && queueIndex > 0
        val hasNext = s.queueIndex != null && queueIndex < s.queueLength - 1
        // The fetched queue, when it still matches what LMS says is playing; otherwise (stale
        // after an edit, until the new one is in) placeholders around the current track.
        val entries = queue.takeIf { q ->
            s.queueIndex != null && q.firstOrNull { it.index == queueIndex }?.track?.id == track.id
        }
            // Android Auto's queue list opens at the top and doesn't scroll to the playing track,
            // so start the list just before it: the previous track, then the current one, then
            // what's coming. It moves along as playback goes on.
            ?.filter { it.index >= queueIndex - PLAYED_SHOWN }
        val playlist: List<MediaItemData>
        if (entries != null) {
            playlist = entries.map { if (it.index == queueIndex) current else queueEntry(lms, it) }
            lmsIndexes = entries.map { it.index }
            currentIndex = lmsIndexes.indexOf(queueIndex)
        } else {
            playlist = buildList {
                if (hasPrevious) add(placeholder(queueIndex - 1))
                add(current)
                if (hasNext) add(placeholder(queueIndex + 1))
            }
            lmsIndexes = buildList {
                if (hasPrevious) add(queueIndex - 1)
                add(queueIndex)
                if (hasNext) add(queueIndex + 1)
            }
            currentIndex = if (hasPrevious) 1 else 0
        }

        val volumeControl = !s.volumeFixed && !isPhonePlayer
        val commands = Player.Commands.Builder()
            .addAll(
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_STOP,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_NEXT,
                // Choosing an entry in Android Auto's queue.
                Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
            )
            .addAll(BROWSE_COMMANDS)
            .addIf(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, hasPrevious)
            .addIf(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, hasNext)
            .addIf(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, seekable)
            .addIf(Player.COMMAND_GET_DEVICE_VOLUME, volumeControl)
            .addIf(Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS, volumeControl)
            .addIf(Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS, volumeControl)
            .build()

        val playing = s.mode == PlayMode.Play
        val positionMs = (s.position * 1000).toLong()
        return State.Builder()
            .setAvailableCommands(commands)
            .setPlaylist(playlist)
            .setPlaylistMetadata(queueMetadata(s))
            .setCurrentMediaItemIndex(currentIndex)
            .setPlayWhenReady(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
            .setPlaybackState(if (s.mode == PlayMode.Stop || !s.isPoweredOn) Player.STATE_IDLE else Player.STATE_READY)
            .setContentPositionMs(
                if (playing) PositionSupplier.getExtrapolating(positionMs, 1f) else PositionSupplier.getConstant(positionMs),
            )
            .apply {
                if (!isPhonePlayer) {
                    setDeviceInfo(
                        DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMinVolume(0).setMaxVolume(100).build(),
                    )
                    setDeviceVolume(s.volume.coerceIn(0, 100))
                    setIsDeviceMuted(s.isMuted)
                }
            }
            .build()
    }

    override fun handleSetMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        val item = mediaItems.getOrNull(if (startIndex == C.INDEX_UNSET) 0 else startIndex)
            ?: return Futures.immediateVoidFuture()
        val query = item.requestMetadata.searchQuery
        // "Play music": nothing in particular, so the play that follows resumes the queue.
        if (query != null && query.isBlank()) return Futures.immediateVoidFuture()
        chosenAt = SystemClock.elapsedRealtime()
        val done = SettableFuture.create<Unit>()
        scope.launch {
            try {
                if (query != null) playSearch(query) else playMediaId(item.mediaId)
                refreshNow()
            } catch (e: IOException) {
                AppLog.w(TAG, "Could not play ${query ?: item.mediaId}: ${e.message}")
            } finally {
                done.set(Unit)
            }
        }
        return done
    }

    // Nothing to prepare: the LMS player does the playing.
    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    /** A queue entry other than the current one, with its cover for Android Auto's queue list. */
    private fun queueEntry(lms: LmsClient, entry: QueueItem): MediaItemData {
        val t = entry.track
        val artwork = t.coverId?.let { ArtworkProvider.uri(artworkAuthority, it) }
            ?: PlayerControl.trackArtworkUrl(lms.config, t, ArtworkProvider.SMALL)?.let(Uri::parse)
        val metadata = MediaMetadata.Builder()
            .setTitle(t.title)
            .setDisplayTitle(t.title)
            .setSubtitle(t.artist)
            .setArtist(t.artist)
            .setAlbumTitle(t.album)
            .setArtworkUri(artwork)
            .build()
        return MediaItemData.Builder("q${entry.index}")
            .setMediaItem(MediaItem.Builder().setMediaId(t.id ?: "q${entry.index}").setMediaMetadata(metadata).build())
            .setDurationUs(t.duration?.let { (it * 1_000_000).toLong() } ?: C.TIME_UNSET)
            .build()
    }

    /** The heading of Android Auto's queue, with the place in it, as lms-material's app shows it. */
    private fun queueMetadata(s: PlayerStatus): MediaMetadata {
        val at = s.queueIndex
        val title = if (at != null && s.queueLength > 0) "Queue · ${at + 1} of ${s.queueLength}" else "Queue"
        return MediaMetadata.Builder().setTitle(title).build()
    }

    private fun placeholder(index: Int) =
        MediaItemData.Builder("q$index")
            .setMediaItem(MediaItem.Builder().setMediaId("q$index").build())
            .build()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        val chosen = chosenAt
        chosenAt = null
        if (playWhenReady && chosen != null && SystemClock.elapsedRealtime() - chosen < CHOSEN_PLAY_MS) {
            // Android Auto sends play right after every choice. What was chosen already plays if it
            // should; "Add to queue", another player or library must not start anything.
            return Futures.immediateVoidFuture()
        }
        return send { id ->
            when {
                !playWhenReady -> pause(id)
                status?.mode == PlayMode.Pause -> resume(id)
                // Stopped, switched off, or not known yet (Android Auto just connected).
                else -> play(id)
            }
        }
    }

    // "Stop" from a headset or the system: pause, so the queue position is kept.
    override fun handleStop(): ListenableFuture<*> = send { pause(it) }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val target = lmsIndexes.getOrNull(mediaItemIndex)
        val playing = lmsIndexes.getOrNull(currentIndex)
        return when {
            mediaItemIndex == C.INDEX_UNSET || mediaItemIndex == currentIndex || target == null || playing == null ->
                send { seek(it, positionMs.coerceAtLeast(0) / 1000.0) }
            // Next, previous, or an entry chosen in the queue: all are a jump to that queue index.
            else -> send { playQueueIndex(it, target) }
        }
    }

    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int): ListenableFuture<*> =
        send { setVolume(it, deviceVolume) }

    override fun handleIncreaseDeviceVolume(flags: Int): ListenableFuture<*> =
        send { setVolume(it, adjustVolume(status?.volume ?: 0, up = true, volumeStep())) }

    override fun handleDecreaseDeviceVolume(flags: Int): ListenableFuture<*> =
        send { setVolume(it, adjustVolume(status?.volume ?: 0, up = false, volumeStep())) }

    override fun handleSetDeviceMuted(muted: Boolean, flags: Int): ListenableFuture<*> =
        send { setMuted(it, muted) }

    /** Runs [block] against the LMS player; the returned future completes once the new state is in. */
    private fun send(block: suspend LmsClient.(String) -> Unit): ListenableFuture<*> {
        val lms = client
        val id = playerId
        if (lms == null || id == null) return Futures.immediateVoidFuture()
        val done = SettableFuture.create<Unit>()
        scope.launch {
            try {
                lms.block(id)
                refreshNow()
            } catch (e: IOException) {
                AppLog.w(TAG, "Command from notification failed: ${e.message}")
            } finally {
                done.set(Unit)
            }
        }
        return done
    }

    private companion object {
        const val TAG = "RemotePlayer"
        const val CHOSEN_PLAY_MS = 1_000L
        /** Already played queue entries kept at the top of the published queue. */
        const val PLAYED_SHOWN = 1
        val BROWSE_COMMANDS: Player.Commands = Player.Commands.Builder()
            .addAll(Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS, Player.COMMAND_PREPARE)
            .build()
    }
}
