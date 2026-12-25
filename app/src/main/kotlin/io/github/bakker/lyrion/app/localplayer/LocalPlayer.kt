/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * Ported from Squeeze Client (de.maniac103.squeezeclient.service.localplayer),
 * Copyright (c) 2025 Danny Baumann, GPL-3.0-or-later. Changes: no Koin (OkHttp client passed
 * in), LMS volume drives the phone's media volume and only replay gain is applied to the player, network wake mode,
 * music audio attributes, debug event logger removed.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.localplayer

import android.content.Context
import android.media.AudioTimestamp
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Timeline
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.BundledExtractorsAdapter
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.ProgressiveMediaExtractor
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import io.github.bakker.lyrion.core.stream.NetworkSimulator
import io.github.bakker.lyrion.core.stream.StreamClock
import io.github.bakker.lyrion.core.stream.StreamDownload
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.toDuration
import okhttp3.OkHttpClient
import okhttp3.Response

class LocalPlayer(
    private val context: Context,
    private val onPlaybackReady: (buffering: Boolean) -> Unit = {},
    private val onPlaybackAdvancedToNextTrack: () -> Unit = {},
    private val onPauseStateChanged: (paused: Boolean) -> Unit = {},
    private val onPlaybackEnded: (streamEnded: Boolean) -> Unit = {},
    private val onPlaybackError: () -> Unit = {},
    /** The phone paused playback by itself: another app took the audio, or headphones were unplugged. */
    private val onPausedByPhone: () -> Unit = {},
    /** ExoPlayer read a whole direct stream (one not kept in storage). */
    private val onDecoderLoadFinished: () -> Unit = {},
    /** A stream kept in storage is fully downloaded: the phone has the whole track. */
    private val onStreamDownloaded: () -> Unit = {},
    onDecodingFinished: () -> Unit = {},
    onAudioStreamFlushed: () -> Unit = {},
    private val onHeadersReceived: (response: Response) -> Unit = {},
    private val onMetadataReceived: (title: CharSequence, artworkUri: Uri?) -> Unit = { _, _ -> },
    private val httpClient: OkHttpClient = OkHttpClient(),
    /** Developer tool: makes the network slow or unreliable on purpose. */
    private val networkSimulator: NetworkSimulator? = null,
    /**
     * Where to pick up a stored stream that broke off: the same audio as a file that can be fetched
     * from a byte offset. [playing] says whether it is the playing track or the next one. Called on
     * a download thread; may block.
     */
    private val resumeFrom: (playing: Boolean) -> okhttp3.Request.Builder? = { null },
    /** How fast stored streams download, for Media quality's Automatic and Auto-adjust. */
    private val onDownloadSpeed: (bytes: Long, nanos: Long) -> Unit = { _, _ -> },
) : Player.Listener {
    /** Media id of the track playing now; read on download threads. */
    @Volatile
    private var playingMediaId: String? = null

    /** Where streams are kept while they play; emptied on start, since nothing in it can be resumed. */
    private val streamDir = File(context.cacheDir, "streams").apply { deleteRecursively() }

    /** Streams kept in storage, by media id. */
    private val downloads = mutableMapOf<String, StreamDownload>()
    private val downloadedBytes = AtomicLong()
    private lateinit var streamClient: OkHttpClient
    private val dataSourceFactory: HttpDataSource.Factory
    private val player: ExoPlayer
    private var lastPlaybackState = Player.STATE_IDLE
    private val flacMetadataCache = FlacMetadataCache()

    @UnstableApi
    private lateinit var transferListener: NetworkTransferListener

    var paused: Boolean
        get() = !player.playWhenReady
        set(value) {
            player.playWhenReady = !value
        }

    val playingTitle get() = player.mediaMetadata.title

    val totalTransferredBytes
        @OptIn(UnstableApi::class)
        get() = transferListener.totalBytesTransferred + downloadedBytes.get()

    val readyForPlaybackOrBuffering get() =
        player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING
    val readyForPlayback get() = player.playbackState == Player.STATE_READY
    val isPlaying get() = player.playbackState == Player.STATE_READY && player.playWhenReady

    /** Track changes made by playback itself, since the player was created; read on the main thread. */
    var advances = 0
        private set

    /** Where in the playing track playback is, in milliseconds. */
    val positionMs: Long get() = player.currentPosition.coerceAtLeast(0)

    /** Waiting for data: on a stream that broke off, it may never come. */
    val isBuffering get() = player.playbackState == Player.STATE_BUFFERING && player.playWhenReady

    /** Tracks queued after the playing one (LMS sends at most one ahead). */
    val queuedAhead get() = (player.mediaItemCount - player.currentMediaItemIndex - 1).coerceAtLeast(0)

    /**
     * Replay gain per queued stream, by media id. The LMS volume itself is not applied here: it
     * drives the phone's media volume (see PhoneVolume), so there is only one volume to manage.
     */
    private val replayGains = mutableMapOf<String, Float>()
    private var nextMediaId = 0L

    @UnstableApi
    private val audioProcessor = LocalPlayerAudioProcessor(
        resetCallback = onAudioStreamFlushed,
        endOfStreamCallback = onDecodingFinished
    )
    private val audioOutputProvider = LocalPlayerAudioOutputProvider(
        AudioTrackAudioOutputProvider.Builder(context).build()
    )
    private val playbackPositionTimestamp = AudioTimestamp()
    private val streamClock = StreamClock()

    init {
        dataSourceFactory = initDataSourceFactory()
        player = initPlayer(context)
    }

    @OptIn(UnstableApi::class)
    private fun initDataSourceFactory(): HttpDataSource.Factory {
        val client = httpClient.newBuilder()
            .apply { networkSimulator?.let { addInterceptor(it.interceptor) } }
            .addInterceptor { chain ->
                val response = chain.proceed(chain.request())
                onHeadersReceived(response)
                response
            }
            .build()
        streamClient = client

        transferListener = NetworkTransferListener()
        return OkHttpDataSource.Factory(client)
            .setTransferListener(transferListener)
    }

    @OptIn(UnstableApi::class)
    private fun initPlayer(context: Context): ExoPlayer {
        // Resume quickly after a rebuffer: when the next track hasn't fully buffered by the
        // time the current one ends, the default 2 s buffer-for-playback-after-rebuffer causes
        // an audible pause at the track boundary.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                500
            )
            .build()
        val player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setRenderersFactory(AudioSinkOverridingFactory(context))
            .setLoadControl(loadControl)
            // Keep Wi-Fi and the CPU awake while streaming with the screen off.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // Take audio focus like any music app, so other media apps stop when this player
            // starts. When another app takes it (or headphones are unplugged), ExoPlayer pauses
            // and onPausedByPhone tells LMS, so the server's state stays right.
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        // The server sends the next track's stream command while the current track is still
        // playing. Pre-buffer it so it's ready once playback reaches the playlist item,
        // which is required for gapless track transitions.
        player.preloadConfiguration =
            ExoPlayer.PreloadConfiguration(30.seconds.inWholeMicroseconds)
        player.addListener(this)
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onLoadCompleted(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData
            ) {
                // A stored stream reports its end when the download finishes, which is much
                // earlier; ExoPlayer reaching the end of the file later says nothing new.
                val mediaId = eventTime.timeline.takeIf { !it.isEmpty }
                    ?.getWindow(eventTime.windowIndex, Timeline.Window())
                    ?.mediaItem?.mediaId
                if (mediaId == null || mediaId !in spooledIds) onDecoderLoadFinished()
            }
        })
        return player
    }

    /** Media ids of streams kept in storage; read on ExoPlayer's playback thread. */
    private val spooledIds: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * Plays a stream. With [keepInStorage], the stream is downloaded in full to storage at once, as
     * fast as the network allows, and played from there: a network gap is only heard once playback
     * catches up with the download. Direct streams from the internet (radio) are played as before.
     */
    @OptIn(UnstableApi::class)
    fun play(
        uri: Uri,
        mimeType: String?,
        headers: Map<String, String>,
        replayGain: Float,
        autoStart: Boolean,
        keepInStorage: Boolean = false,
    ) {
        val mediaId = "s${nextMediaId++}"
        replayGains[mediaId] = replayGain
        val mediaItem = MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(uri)
            .setMimeType(mimeType)
            .build()
        if (player.playbackState == Player.STATE_IDLE) {
            forgetStreams(keep = emptySet())
            playingMediaId = mediaId
        }
        val dataSourceFactoryForHeaders = if (keepInStorage) {
            val download = StreamDownload(
                streamClient,
                uri.toString(),
                headers,
                File(streamDir, mediaId),
                onBytes = { downloadedBytes.addAndGet(it.toLong()) },
                onComplete = {
                    Log.d(TAG, "Stream $mediaId fully downloaded")
                    onStreamDownloaded()
                },
                onFailed = { e -> Log.w(TAG, "Stream $mediaId broke off: ${e.message}") },
                resumeFrom = {
                    Log.i(TAG, "Stream $mediaId broke off; resuming")
                    resumeFrom(playingMediaId == mediaId)
                },
                onSpeed = onDownloadSpeed,
            )
            downloads[mediaId] = download
            spooledIds += mediaId
            download.start()
            DataSource.Factory { SpoolDataSource(download, uri) }
        } else {
            DataSource.Factory {
                val dataSource = dataSourceFactory.createDataSource()
                headers.forEach { (k, v) -> dataSource.setRequestProperty(k, v) }
                dataSource
            }
        }

        val extractorFactory: ProgressiveMediaExtractor.Factory = { _ ->
            if (mimeType == null) {
                BundledExtractorsAdapter(DefaultExtractorsFactory())
            } else {
                LocalPlayerMediaExtractor(mimeType, flacMetadataCache)
            }
        }

        val mediaSourceFactory = ProgressiveMediaSource.Factory(
            dataSourceFactoryForHeaders,
            extractorFactory
        )
        val mediaSource = mediaSourceFactory.createMediaSource(mediaItem)

        if (player.playbackState == Player.STATE_IDLE) {
            replayGains.keys.retainAll(setOf(mediaId))
            player.setMediaSource(mediaSource)
            player.prepare()
            player.playWhenReady = autoStart
        } else {
            player.addMediaSource(mediaSource)
        }
    }

    /**
     * Plays a downloaded copy of the track LMS asked for instead of its stream. To LMS it looks
     * like a stream that arrived at once: the caller reports it as fully downloaded.
     */
    @OptIn(UnstableApi::class)
    fun playFile(uri: Uri, bytes: Long, replayGain: Float, autoStart: Boolean) {
        val mediaId = "f${nextMediaId++}"
        replayGains[mediaId] = replayGain
        val mediaItem = MediaItem.Builder().setMediaId(mediaId).setUri(uri).build()
        val idle = player.playbackState == Player.STATE_IDLE
        if (idle) {
            forgetStreams(keep = emptySet())
            playingMediaId = mediaId
        }
        downloadedBytes.addAndGet(bytes)
        // Its end of loading says nothing new: it was reported as downloaded already.
        spooledIds += mediaId
        val mediaSource = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context), DefaultExtractorsFactory())
            .createMediaSource(mediaItem)
        if (idle) {
            replayGains.keys.retainAll(setOf(mediaId))
            player.setMediaSource(mediaSource)
            player.prepare()
            player.playWhenReady = autoStart
        } else {
            player.addMediaSource(mediaSource)
        }
    }

    fun stop() {
        player.stop()
        forgetStreams(keep = emptySet())
    }

    fun release() {
        player.release()
        forgetStreams(keep = emptySet())
    }

    /** Stops and deletes the stored streams that are not in [keep]. */
    private fun forgetStreams(keep: Set<String>) {
        val gone = downloads.keys - keep
        gone.forEach { id ->
            downloads.remove(id)?.cancel()
            spooledIds -= id
        }
        // Downloaded copies (no download of their own) that left the queue.
        spooledIds.retainAll { it in keep || it in downloads }
    }

    @OptIn(UnstableApi::class)
    fun skipAhead(duration: Duration) {
        audioProcessor.skipAhead(duration)
    }

    @OptIn(UnstableApi::class)
    fun determinePlaybackPosition(nowNanos: Long): Duration {
        val track = audioOutputProvider
            .latestAudioTrack
            ?.takeIf { readyForPlaybackOrBuffering && audioProcessor.hasProcessedData }
        if (track?.getTimestamp(playbackPositionTimestamp) == true) {
            return streamClock.position(
                output = track,
                frames = playbackPositionTimestamp.framePosition,
                frameNanos = playbackPositionTimestamp.nanoTime,
                sampleRate = track.sampleRate,
                skippedFrames = audioProcessor.skippedFrames,
                playerPosition = player.currentPosition.coerceAtLeast(0).toDuration(DurationUnit.MILLISECONDS),
                nowNanos = nowNanos,
            )
        }
        // Fall back to ExoPlayer's own position estimate (e.g. when the AudioTrack
        // timestamp isn't available). The server needs a correct position to deliver the
        // next track in time for gapless playback.
        return player.currentPosition.coerceAtLeast(0).toDuration(DurationUnit.MILLISECONDS)
    }

    @OptIn(UnstableApi::class)
    fun estimateBufferFullnessAndSize(): Pair<Int, Int> {
        val bufferedDurationMs = (player.bufferedPosition - player.currentPosition)
            .toInt()
            .takeIf { it >= 0 }
            ?: 0
        // At a maximum, the player will rebuffer its max buffer duration when it reaches its
        // min buffer duration, so the maximum buffered duration is the sum of both
        val maxBufferDurationMs =
            DefaultLoadControl.DEFAULT_MAX_BUFFER_MS + DefaultLoadControl.DEFAULT_MIN_BUFFER_MS
        return bufferedDurationMs to maxBufferDurationMs
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        Log.d(TAG, "onMediaItemTransition(${mediaItem?.mediaId}, $reason)")
        super.onMediaItemTransition(mediaItem, reason)
        playingMediaId = mediaItem?.mediaId
        if (
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
        ) {
            applyReplayGain()
        }
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
            advances++
            // Before the track start is reported below: that report carries the position.
            streamClock.onNextStream()
        }
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && readyForPlayback && !paused) {
            onPlaybackAdvancedToNextTrack()
        }
    }

    /** Also false when playback is held up while [paused] is not set, as during a phone call. */
    override fun onIsPlayingChanged(isPlaying: Boolean) {
        super.onIsPlayingChanged(isPlaying)
        streamClock.onPlayingChanged(isPlaying, System.nanoTime())
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        super.onPlaybackStateChanged(playbackState)
        Log.d(
            TAG,
            "Playback state change $lastPlaybackState -> $playbackState",
            player.playerError?.takeIf { playbackState == Player.STATE_IDLE }
        )
        if (playbackState == Player.STATE_IDLE) streamClock.onStopped()
        when (playbackState) {
            Player.STATE_BUFFERING, Player.STATE_READY ->
                onPlaybackReady(playbackState == Player.STATE_BUFFERING)

            Player.STATE_ENDED -> onPlaybackEnded(true)

            Player.STATE_IDLE -> {
                if (player.playerError != null) {
                    onPlaybackError()
                } else if (lastPlaybackState != Player.STATE_ENDED) {
                    onPlaybackEnded(false)
                }
            }
        }
        applyReplayGain()
        lastPlaybackState = playbackState
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        super.onPlayWhenReadyChanged(playWhenReady, reason)
        if (!playWhenReady && (
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
                )
        ) {
            Log.d(TAG, "Paused by the phone (reason $reason)")
            onPausedByPhone()
        }
        if (readyForPlayback) {
            onPauseStateChanged(!playWhenReady)
        }
    }

    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
        super.onMediaMetadataChanged(mediaMetadata)
        mediaMetadata.title?.let { onMetadataReceived(it, mediaMetadata.artworkUri) }
    }

    /** Applies the playing stream's replay gain; streams that have finished are forgotten. */
    private fun applyReplayGain() {
        val id = player.currentMediaItem?.mediaId ?: return
        player.volume = (replayGains[id] ?: 1F).coerceIn(0F, 1F)
        val queued = (player.currentMediaItemIndex until player.mediaItemCount)
            .map { player.getMediaItemAt(it).mediaId }
            .toSet()
        replayGains.keys.retainAll(queued)
        forgetStreams(keep = queued)
    }

    @OptIn(UnstableApi::class)
    inner class AudioSinkOverridingFactory(context: Context) : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioOutputPlaybackParams: Boolean
        ) = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setAudioOutputProvider(audioOutputProvider)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .setAudioProcessorChain(SkippingProcessorChain(audioProcessor))
            .build()
    }

    @UnstableApi
    class SkippingProcessorChain(private val processor: LocalPlayerAudioProcessor) :
        AudioProcessorChain {
        private val processors = arrayOf(processor)

        override fun getAudioProcessors() = processors

        override fun applyPlaybackParameters(playbackParameters: PlaybackParameters) =
            playbackParameters

        override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean) = skipSilenceEnabled

        override fun getMediaDuration(playoutDuration: Long) = playoutDuration

        override fun getSkippedOutputFrameCount() = processor.skippedFrames
    }

    @UnstableApi
    class NetworkTransferListener : TransferListener {
        var totalBytesTransferred = 0L

        override fun onTransferInitializing(
            source: DataSource,
            dataSpec: DataSpec,
            isNetwork: Boolean
        ) {
        }

        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        }

        override fun onBytesTransferred(
            source: DataSource,
            dataSpec: DataSpec,
            isNetwork: Boolean,
            bytesTransferred: Int
        ) {
            if (isNetwork) {
                totalBytesTransferred += bytesTransferred
            }
        }

        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        }
    }

    companion object {
        private const val TAG = "LocalPlayer"
    }
}
