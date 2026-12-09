/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * Ported from Squeeze Client's LocalPlaybackService (de.maniac103.squeezeclient.service.localplayer),
 * Copyright (c) 2025 Danny Baumann, GPL-3.0-or-later. Changes: plain coroutine scope instead of
 * a lifecycle service, protocol code in core (SlimProtoCodec/SlimProtoConnection), started only
 * from the app (no boot start or WorkManager), own notification text, Lyrion settings.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.localplayer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.util.UnstableApi
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.LyrionApp
import io.github.bakker.lyrion.app.R
import io.github.bakker.lyrion.app.ui.MainActivity
import io.github.bakker.lyrion.core.offline.LocalCopy
import io.github.bakker.lyrion.core.offline.streamingInfo
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.pause
import io.github.bakker.lyrion.core.rpc.setPlayerPref
import io.github.bakker.lyrion.core.offline.DownloadQuality
import io.github.bakker.lyrion.core.offline.playerBitrateLimit
import io.github.bakker.lyrion.core.rpc.playingAndNextTrackIds
import io.github.bakker.lyrion.core.rpc.setVolume
import io.github.bakker.lyrion.core.slimproto.CommandPacket
import io.github.bakker.lyrion.core.slimproto.PlayerReport
import io.github.bakker.lyrion.core.slimproto.SettingType
import io.github.bakker.lyrion.core.slimproto.SlimProtoCodec
import io.github.bakker.lyrion.core.slimproto.SlimProtoConnection
import io.github.bakker.lyrion.core.slimproto.StatusType
import java.io.IOException
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.toDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Credentials
import okhttp3.Request
import okhttp3.Response

/**
 * Makes the phone a Squeezebox-style player: connects to LMS over SlimProto, plays the streams
 * it is told to with ExoPlayer, and reports progress back. Runs as a foreground service while
 * "Use this phone as a player" is on.
 */
class LocalPlaybackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var app: LyrionApp
    private lateinit var player: LocalPlayer
    private lateinit var deviceId: UUID
    private var serverHost: String? = null
    private var connection: SlimProtoConnection? = null

    private var startupTimestampNanos = 0L
    private var slimprotoJob: Job? = null
    private var statusUpdateJob: Job? = null
    private val stateFlow = MutableStateFlow<State>(State.Disconnected)

    private var sentTrackStartStatus = false
    private var sentBufferReady = false
    /** STMd tells LMS to send the next track; once per stream, as early as possible. */
    private var sentDecoderReady = false

    private lateinit var phoneVolume: PhoneVolume
    private var lms: LmsClient? = null
    /** After (re)connecting, the phone's volume wins over the one LMS remembers. */
    private var takePhoneVolume = true
    private val volumeToLms = MutableStateFlow<Int?>(null)
    private var removeDropListener: () -> Unit = {}

    override fun onCreate() {
        super.onCreate()
        app = application as LyrionApp
        deviceId = app.settings.deviceId
        player = LocalPlayer(
            this,
            onPlaybackReady = { buffering -> onPlaybackReady(buffering) },
            onPlaybackAdvancedToNextTrack = { onPlaybackAdvancedToNextTrack() },
            onPlaybackEnded = { streamEnded -> onPlaybackEnded(streamEnded) },
            onPlaybackError = { onPlaybackError() },
            onPauseStateChanged = { paused -> onPauseStateChanged(paused) },
            onPausedByPhone = { onPausedByPhone() },
            onAudioStreamFlushed = { send { sendStatus(StatusType.AudioFlushed) } },
            onDecoderLoadFinished = { onStreamDownloaded() },
            onStreamDownloaded = { onStreamDownloaded() },
            networkSimulator = app.networkSimulator,
            resumeFrom = { playing -> resumeRequest(playing) },
            onDownloadSpeed = { bytes, nanos -> app.mediaQuality.addSpeedSample(bytes, nanos) },
            // STMd goes out when the download finishes (see onStreamDownloaded). Sending it again
            // at the decoder's end of stream would arrive after LMS already sent the next track
            // and make it start streaming the one after that.
            onDecodingFinished = {},
            onHeadersReceived = { resp -> onHeadersReceived(resp) },
            onMetadataReceived = { title, artworkUri -> onMetadataReceived(title, artworkUri) },
        )
        startupTimestampNanos = System.nanoTime()
        // A simulated drop breaks the control connection too, like a real one would.
        removeDropListener = app.networkSimulator.onDrop { connection?.close() }
        scope.launch {
            // Media quality: give LMS the Bitrate Limiting for the network in use. LMS applies it
            // when the next track starts streaming.
            app.mediaQuality.status.map { it.active }.distinctUntilChanged().collect { applyQuality() }
        }
        phoneVolume = PhoneVolume(this) { volume -> volumeToLms.value = volume }
        phoneVolume.start()
        scope.launch {
            // Holding a volume key fires many changes; only the latest one needs to reach LMS.
            volumeToLms.filterNotNull().debounce(150.milliseconds).collectLatest { volume ->
                val client = lms ?: return@collectLatest
                try {
                    client.setVolume(SlimProtoCodec.playerId(deviceId), volume)
                } catch (e: IOException) {
                    AppLog.w(TAG, "Could not send the phone's volume to LMS: ${e.message}")
                }
                volumeToLms.compareAndSet(volume, null)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @kotlin.OptIn(FlowPreview::class)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must go to the foreground right away when started with startForegroundService().
        updateForegroundNotification(stateFlow.value)
        val server = app.settings.server
        val host = server?.host
        if (host == null) {
            AppLog.w(TAG, "No server configured; local player not started")
            stopSelf()
            return START_NOT_STICKY
        }
        if (host != serverHost) {
            serverHost = host
            slimprotoJob?.cancel()
            slimprotoJob = null
        }
        if (slimprotoJob == null) {
            slimprotoJob = connectAndRun(host)
            scope.launch {
                stateFlow.debounce(500.milliseconds).collectLatest { updateForegroundNotification(it) }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        AppLog.i(TAG, "Local player stopping")
        val conn = connection
        connection = null
        scope.launch(NonCancellable + Dispatchers.IO) {
            runCatching { conn?.write(SlimProtoCodec.bye()) }
            conn?.close()
        }
        removeDropListener()
        phoneVolume.stop()
        player.release()
        scope.cancel()
        super.onDestroy()
    }

    // --- SlimProto connection ------------------------------------------------------------------

    /** Where SlimProto goes now: the server directly, or a forwarder into the built-in Tailscale. */
    private var slimprotoAddress: Pair<String, Int>? = null

    private fun connectAndRun(host: String) = scope.launch {
        stateFlow.value = State.Disconnected
        var reconnect = false
        // In Auto, a network change can move the server from direct to Tailscale or back:
        // reconnect at once (LMS picks the player up where it was).
        launch {
            app.remote.generation.drop(1).collect {
                val server = app.settings.server ?: return@collect
                val now = runCatching { app.remote.address(server, SlimProtoConnection.PORT) }.getOrNull()
                if (now != null && now != slimprotoAddress) {
                    AppLog.i(TAG, "Route to the server changed; reconnecting")
                    connection?.close()
                }
            }
        }
        while (isActive) {
            val server = app.settings.server ?: break
            val conn = try {
                val (connectHost, connectPort) = app.remote.address(server, SlimProtoConnection.PORT)
                slimprotoAddress = connectHost to connectPort
                lms = LmsClient(app.remote.endpoint(server))
                if (app.networkSimulator.isOut()) throw IOException("Simulated network outage")
                SlimProtoConnection.open(connectHost, connectPort)
            } catch (e: IOException) {
                AppLog.w(TAG, "Could not reach $host:${SlimProtoConnection.PORT}: ${e.message}")
                stateFlow.value = State.Disconnected
                delay(10.seconds)
                continue
            }
            connection = conn
            takePhoneVolume = true
            try {
                conn.write(SlimProtoCodec.hello(deviceId, reconnect, CAPABILITIES + "ModelName=${getString(R.string.app_name)}"))
                AppLog.i(TAG, "Connected to $host as ${SlimProtoCodec.playerId(deviceId)}")
                appliedLimit = null
                launch {
                    delay(1.seconds) // let LMS register a new player first
                    applyQuality()
                }
                if (stateFlow.value == State.Disconnected) stateFlow.value = State.Stopped
                while (isActive) {
                    val packet = conn.readPacket()
                    val command = try {
                        SlimProtoCodec.parse(packet, slimprotoAddress?.first ?: host)
                    } catch (e: IllegalArgumentException) {
                        AppLog.w(TAG, "Ignoring malformed packet: ${e.message}")
                        continue
                    }
                    handleCommand(command)
                }
            } catch (e: IOException) {
                AppLog.w(TAG, "SlimProto connection lost: ${e.message}")
            } finally {
                statusUpdateJob?.cancel()
                conn.close()
                if (connection === conn) connection = null
            }
            // Reconnect quickly; LMS keeps the player's state for a reconnecting client.
            reconnect = true
            delay(1.seconds)
        }
    }

    /** The Bitrate Limiting last given to LMS on this connection; null after (re)connecting. */
    @Volatile
    private var appliedLimit: Int? = null

    /**
     * Downloads used to follow this player's Bitrate Limiting in LMS, which Media quality now
     * changes with the network. Before it first does, the value set in LMS becomes the download
     * quality, so downloads stay as capped as they were (hi-res FLAC included).
     */
    private suspend fun keepDownloadQuality(client: LmsClient) {
        val settings = app.settings
        if (settings.downloadQualityMigrated) return
        if (settings.downloadQuality == DownloadQuality.FOLLOW_PLAYER) {
            val limit = client.playerBitrateLimit(SlimProtoCodec.playerId(deviceId))
            settings.downloadQuality = limit
            AppLog.i(TAG, "Download quality kept at the player's Bitrate Limiting: ${DownloadQuality.label(limit)}")
        }
        settings.downloadQualityMigrated = true
    }

    private suspend fun applyQuality() {
        val client = lms ?: return
        if (connection == null) return
        val kbps = app.mediaQuality.status.value.active.kbps
        if (kbps == appliedLimit) return
        try {
            keepDownloadQuality(client)
            client.setPlayerPref(SlimProtoCodec.playerId(deviceId), "maxBitrate", kbps)
            appliedLimit = kbps
            AppLog.i(TAG, "Bitrate Limiting in LMS set to ${if (kbps == 0) "no limit" else "$kbps kbps"}")
        } catch (e: IOException) {
            AppLog.w(TAG, "Could not set Bitrate Limiting in LMS: ${e.message}")
        }
    }

    private suspend fun write(frame: ByteArray) {
        val conn = connection ?: return
        try {
            conn.write(frame)
        } catch (e: IOException) {
            AppLog.w(TAG, "Send failed, closing connection: ${e.message}")
            conn.close()
        }
    }

    /** Runs a send on the service scope; used from player callbacks. */
    private fun send(block: suspend () -> Unit) {
        scope.launch { block() }
    }

    @OptIn(UnstableApi::class)
    private suspend fun sendStatus(type: StatusType) {
        val nowNanos = System.nanoTime()
        val uptime = (nowNanos - startupTimestampNanos).toDuration(DurationUnit.NANOSECONDS)
        val (bufferFullness, bufferSize) = player.estimateBufferFullnessAndSize()
        write(
            SlimProtoCodec.status(
                type,
                PlayerReport(
                    uptime = uptime,
                    playbackReady = player.readyForPlayback,
                    playbackPosition = player.determinePlaybackPosition(nowNanos),
                    totalBytesTransferred = player.totalTransferredBytes,
                    bufferFullness = bufferFullness,
                    bufferSize = bufferSize,
                ),
            ),
        )
        // While playing, report at least once a second so LMS's position stays exact.
        statusUpdateJob?.cancel()
        if (player.isPlaying) {
            statusUpdateJob = scope.launch {
                delay(1.seconds)
                sendStatus(StatusType.Timer(0))
            }
        }
    }

    private suspend fun handleCommand(command: CommandPacket) {
        when (command) {
            is CommandPacket.AudioEnable -> onAudioEnable(command.dacEnable || command.spdifEnable)

            is CommandPacket.AudioGain -> onAudioGain(command.volume)

            is CommandPacket.Continue -> if (player.readyForPlaybackOrBuffering) player.paused = false

            is CommandPacket.StreamStart -> {
                sendStatus(StatusType.Connecting)
                sentTrackStartStatus = false // a new strm-s needs a new STMs
                sentDecoderReady = false
                sentBufferReady = command.autoStart
                val moment = when {
                    command.directStreaming -> null
                    // Playing, with nothing queued after it yet: this is the next track, for gapless.
                    player.readyForPlaybackOrBuffering && player.queuedAhead == 0 -> LocalCopy.Moment.Next
                    player.readyForPlaybackOrBuffering -> LocalCopy.Moment.Unclear
                    stoppedByLms -> LocalCopy.Moment.AfterStop
                    else -> LocalCopy.Moment.Unclear
                }
                stoppedByLms = false
                val local = moment?.let { localCopy(it) }
                if (local != null) {
                    player.playFile(local.first, local.second, command.replayGain, command.autoStart)
                    // As if the stream had arrived in full at once: LMS can send the next track.
                    onStreamDownloaded()
                    return
                }
                // Through the built-in Tailscale, the stream from the server takes the same way.
                val uri = app.settings.server?.let { app.remote.streamUri(it, command.uri) } ?: command.uri
                player.play(
                    Uri.parse(uri),
                    command.mimeType,
                    command.headers,
                    command.replayGain,
                    // With direct streaming, wait for "cont" before starting.
                    command.autoStart && !command.directStreaming,
                    // Streams from LMS are kept in storage, so the whole track is on the phone
                    // long before it ends. Direct streams from the internet are often radio.
                    keepInStorage = !command.directStreaming,
                )
            }

            is CommandPacket.StreamPause -> {
                player.paused = true
                val interval = command.pauseInterval
                if (interval != null) {
                    delay(interval)
                    player.paused = false
                } else {
                    AppLog.i(TAG, "LMS paused playback")
                    sendStatus(StatusType.StreamingPaused)
                }
            }

            is CommandPacket.StreamUnpause -> {
                val uptime = (System.nanoTime() - startupTimestampNanos).toDuration(DurationUnit.NANOSECONDS)
                val wait = command.unpauseTimestamp - uptime
                if (wait.isPositive()) delay(wait)
                sentBufferReady = true
                player.paused = false
                sendStatus(StatusType.StreamingResumed)
            }

            is CommandPacket.StreamSkipAhead -> player.skipAhead(command.skipOverInterval)

            is CommandPacket.StreamStop -> {
                if (player.readyForPlaybackOrBuffering) AppLog.i(TAG, "LMS stopped playback")
                player.stop()
                stoppedByLms = true
            }

            is CommandPacket.StreamFlush -> {
                player.stop()
                stoppedByLms = true
            }

            is CommandPacket.StreamStatus -> sendStatus(StatusType.Timer(command.timestamp))

            is CommandPacket.TriggerGetSetting -> if (command.type == SettingType.PlayerName) {
                write(SlimProtoCodec.setting(command.type, playerName().toByteArray(Charsets.US_ASCII)))
            }

            is CommandPacket.SetSetting -> if (command.type == SettingType.PlayerName) {
                // LMS sends the name zero-terminated.
                val name = String(command.data, Charsets.UTF_8).trim('\u0000')
                AppLog.i(TAG, "Player renamed in LMS")
                app.settings.localPlayerName = name
                app.remote.playerRenamed()
            }

            is CommandPacket.Other -> Unit
        }
    }

    /** LMS stopped the player; the next stream it sends is then the current track (see [LocalCopy]). */
    private var stoppedByLms = false

    /**
     * The downloaded copy of the track LMS just sent a stream for, when there is one and the track
     * is certain; null to play the stream. Asks LMS which track it is (its stream URL doesn't say),
     * waiting briefly: on a weak connection the stream is played as before.
     */
    private suspend fun localCopy(moment: LocalCopy.Moment): Pair<Uri, Long>? {
        if (app.offline.catalog.value.downloadedCount == 0) return null
        val client = lms ?: return null
        val info = withTimeoutOrNull(2_500) {
            try {
                client.streamingInfo(SlimProtoCodec.playerId(deviceId))
            } catch (e: IOException) {
                AppLog.w(TAG, "Could not ask which track is streamed: ${e.message}")
                null
            }
        } ?: return null
        val (trackId, _) = LocalCopy.pick(info, moment) ?: return null
        val track = app.offline.catalog.value.tracks[trackId] ?: return null
        val file = app.offline.file(track) ?: return null
        AppLog.i(TAG, "Playing the downloaded copy instead of the stream")
        return Uri.fromFile(file) to file.length()
    }

    /**
     * LMS switches the audio outputs off when the player is switched off, and on again when it is
     * switched on. Like squeezelite, which stops its output on "aude 0", the phone goes quiet
     * whatever LMS thinks it is doing: LMS only pauses or stops a player it believes is playing,
     * so a phone that plays while LMS has it as paused or stopped would otherwise play on.
     * Switching on again starts nothing here; LMS resumes as the player's settings say.
     * LMS fades out before it pauses, so this usually arrives just before the pause itself.
     */
    private fun onAudioEnable(enabled: Boolean) {
        if (enabled) {
            AppLog.i(TAG, "Switched on in LMS")
            return
        }
        if (player.readyForPlaybackOrBuffering && !player.paused) {
            AppLog.i(TAG, "Switched off in LMS; pausing")
            player.paused = true
        } else {
            AppLog.i(TAG, "Switched off in LMS")
        }
    }

    /** LMS volume changes move the phone's media volume; see [PhoneVolume]. */
    private fun onAudioGain(volume: Int) {
        if (takePhoneVolume) {
            takePhoneVolume = false
            phoneVolume.markCurrentAsSeen()
            val phone = phoneVolume.lmsVolume
            if (phone != volume) volumeToLms.value = phone
            return
        }
        phoneVolume.applyLmsVolume(volume)
    }

    private fun playerName(): String = currentName(this)

    // --- Player callbacks --------------------------------------------------------------------

    private fun onHeadersReceived(response: Response) = send {
        write(
            SlimProtoCodec.responseHeaders(
                "${response.protocol.toString().uppercase()} ${response.code} ${response.message}",
                response.headers.map { it.first to it.second },
            ),
        )
    }

    private fun onMetadataReceived(title: CharSequence, artworkUri: Uri?) = send {
        write(SlimProtoCodec.metadata(title, artworkUri?.toString()))
        if (player.readyForPlaybackOrBuffering) stateFlow.value = State.Playing(title, player.paused)
    }

    /**
     * The whole stream is downloaded. Like squeezelite, which decodes into a large buffer, report
     * the decoder as done now: LMS only streams the next track after STMd, and ExoPlayer needs
     * it well before this one ends to play the two without a gap.
     */
    private fun onStreamDownloaded() = send {
        write(SlimProtoCodec.disconnect())
        sendDecoderReadyNow()
    }

    private suspend fun sendDecoderReadyNow() {
        if (sentDecoderReady) return
        sentDecoderReady = true
        sendStatus(StatusType.DecoderUnderrun)
    }

    private fun onPlaybackReady(buffering: Boolean) = send {
        stateFlow.value = State.Playing(player.playingTitle, player.paused)
        if (buffering && sentTrackStartStatus) {
            sendStatus(StatusType.OutputUnderrun)
            sentBufferReady = false
        } else if (!buffering) {
            if (!sentBufferReady) {
                sendStatus(StatusType.BufferReady)
                sentBufferReady = true
            }
            if (!player.paused) handlePlaybackStart()
        }
    }

    private fun onPlaybackAdvancedToNextTrack() = send {
        sendStatus(StatusType.TrackStarted)
        sentTrackStartStatus = true
    }

    /** Another app took the audio or headphones were unplugged: pause in LMS too. */
    private fun onPausedByPhone() = send {
        val client = lms ?: return@send
        try {
            client.pause(SlimProtoCodec.playerId(deviceId))
            AppLog.i(TAG, "Paused: another app is playing, or headphones were unplugged")
        } catch (e: IOException) {
            AppLog.w(TAG, "Could not pause in LMS: ${e.message}")
        }
    }

    private fun onPauseStateChanged(paused: Boolean) = send {
        stateFlow.value = State.Playing(player.playingTitle, paused)
        if (!paused) handlePlaybackStart()
    }

    private fun onPlaybackEnded(streamEnded: Boolean) = send {
        stateFlow.value = State.Stopped
        sentTrackStartStatus = false
        sentBufferReady = false
        if (streamEnded) {
            sendDecoderReadyNow()
            sendStatus(StatusType.AudioUnderrun)
        }
    }

    /**
     * A stream from LMS broke off. LMS's stream can't be picked up mid-way, but a library track can
     * be fetched again from where it broke through LMS's download URL. The download checks that the
     * bytes match, so a transcoded stream (whose bytes differ from the file) is never mixed up.
     */
    private fun resumeRequest(playing: Boolean): Request.Builder? = runBlocking {
        val client = lms ?: throw IOException("Not connected to the server")
        val ids = client.playingAndNextTrackIds(SlimProtoCodec.playerId(deviceId))
        val id = ids.getOrNull(if (playing) 0 else 1) ?: return@runBlocking null
        val config = client.config
        Request.Builder().url(config.baseUrl + "music/$id/download").apply {
            val user = config.username
            if (!user.isNullOrEmpty()) header("Authorization", Credentials.basic(user, config.password.orEmpty()))
        }
    }

    private fun onPlaybackError() = send {
        AppLog.w(TAG, "Playback error")
        sentTrackStartStatus = false
        sendStatus(StatusType.StreamingFailed)
    }

    private suspend fun handlePlaybackStart() {
        if (!sentTrackStartStatus) {
            sendStatus(StatusType.TrackStarted)
            sentTrackStartStatus = true
        }
    }

    // --- Notification ------------------------------------------------------------------------

    private fun updateForegroundNotification(state: State) {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Phone as player", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shown while this phone is available as a player in Lyrion"
                },
            )
        }
        val text = when (state) {
            State.Disconnected -> "Connecting to ${serverHost ?: "the server"}…"
            State.Stopped -> "Ready as \"${playerName()}\""
            is State.Playing -> if (state.paused) {
                "Paused"
            } else {
                state.title?.let { "Playing $it" } ?: "Playing"
            }
        }
        val openApp = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("This phone is a Lyrion player")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_lyramp)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setSilent(true)
            .build()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
        )
    }

    private sealed interface State {
        data object Disconnected : State
        data object Stopped : State
        data class Playing(val title: CharSequence?, val paused: Boolean) : State
    }

    companion object {
        private const val TAG = "LocalPlayer"
        private const val CHANNEL_ID = "local_player"
        private const val NOTIFICATION_ID = 3483
        // Formats in order of preference: LMS transcodes to the first one it can, and its Audio
        // settings page hides "No Limit" for bitrate limiting when the first format is mp3
        // (Slim::Web::Settings::Player::Audio), so FLAC goes first.
        private val CAPABILITIES = listOf(
            "flc", "aac", "ogg", "mp3",
            "Model=lyrionandroid",
            "AccuratePlayPoints=1",
            "CanHTTPS=1",
        )

        /**
         * "LyrAMP (Galaxy S23)": the app's name and the phone's name as the user knows it (Settings >
         * About phone), not the model code ("SM-S911B" on Samsung) where Android has a name.
         */
        fun defaultName(context: Context): String = "${context.getString(R.string.app_name)} (${deviceName(context)})"

        /** The player's name as LMS knows it, or [defaultName] before LMS has named it. */
        fun currentName(context: Context): String {
            val app = context.applicationContext as LyrionApp
            return app.settings.localPlayerName?.trim('\u0000')?.takeIf { it.isNotBlank() } ?: defaultName(context)
        }

        private fun deviceName(context: Context): String =
            runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }
                .getOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: Build.MODEL

        /** Starts the player if it is switched on and a server is set; call while the app is visible. */
        fun startIfEnabled(context: Context) {
            val app = context.applicationContext as LyrionApp
            if (!app.settings.localPlayerEnabled || app.settings.server == null) return
            context.startForegroundService(Intent(context, LocalPlaybackService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LocalPlaybackService::class.java))
        }
    }
}
