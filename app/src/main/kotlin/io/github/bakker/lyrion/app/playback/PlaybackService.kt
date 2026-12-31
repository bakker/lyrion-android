/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.IntentCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.common.MediaItem
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import io.github.bakker.lyrion.app.AppLog
import io.github.bakker.lyrion.app.LyrionApp
import io.github.bakker.lyrion.app.offline.OfflinePlayer
import io.github.bakker.lyrion.app.ui.MainActivity
import io.github.bakker.lyrion.core.car.CarTab
import io.github.bakker.lyrion.core.car.VoiceSearch
import io.github.bakker.lyrion.core.comet.CometClient
import io.github.bakker.lyrion.core.comet.liveOrPoll
import io.github.bakker.lyrion.core.model.PlayerStatus
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.QueueAction
import io.github.bakker.lyrion.core.rpc.copyQueue
import io.github.bakker.lyrion.core.rpc.pause
import io.github.bakker.lyrion.core.rpc.playFavorite
import io.github.bakker.lyrion.core.rpc.playFrom
import io.github.bakker.lyrion.core.rpc.playQueueIndex
import io.github.bakker.lyrion.core.rpc.playerStatus
import io.github.bakker.lyrion.core.rpc.queueItem
import io.github.bakker.lyrion.core.rpc.playerStatusUpdates
import io.github.bakker.lyrion.core.rpc.QueueWindow
import io.github.bakker.lyrion.core.rpc.queue
import io.github.bakker.lyrion.core.rpc.resume
import io.github.bakker.lyrion.core.slimproto.SlimProtoCodec
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps a media session for the chosen LMS player, kept current by LMS live (Comet) updates: notification and lock-screen controls,
 * headset and Bluetooth buttons, volume keys, and pausing during phone calls.
 *
 * It is also the media library that Android Auto browses (see [CarLibrary]): choosing an item there
 * plays it on the chosen LMS player, and the Players tab switches which player that is.
 *
 * The app binds to it while visible. When the LMS player is playing, Media3 keeps it running in
 * the foreground with the media notification; once playback stays paused in the background for
 * [IDLE_STOP_MS], it stops itself.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var app: LyrionApp
    private lateinit var player: LmsRemotePlayer
    private lateinit var session: MediaLibrarySession
    private lateinit var carLibrary: CarLibrary
    private lateinit var carButtons: CarButtons
    private val httpFactory = DefaultHttpDataSource.Factory()

    private var target: PlaybackTarget? = null
    private var client: LmsClient? = null
    private var comet: CometClient? = null
    private var status: PlayerStatus? = null
    private var failing = false
    private var idleSince: Long? = null

    /** What the mirrored queue was fetched for; a different key means fetch it again. */
    private data class QueueKey(val playerId: String, val timestamp: Double?, val length: Int)
    private var queueKey: QueueKey? = null
    /** First and last LMS queue index of the mirrored queue. */
    private var queueSpan: IntRange? = null
    private var queueJob: Job? = null

    private var callMonitor: CallMonitor? = null
    private var pausedForCall = false

    /** The apps that opened the media controls since the service started, each logged once. */
    private val seenControllers = mutableSetOf<String>()

    override fun onCreate() {
        super.onCreate()
        app = application as LyrionApp
        player = LmsRemotePlayer(scope, ::fetchStatus, ::playSearch, ::playMediaId, "$packageName.artwork") {
            app.settings.interfaceSettings.volumeStep
        }
        carLibrary = CarLibrary(packageName, app.settings) { target?.playerId }
        // Android Auto can start the service without the app having run; follow the last player.
        if (app.playback.target.value == null) {
            val server = app.settings.server
            val last = app.settings.lastPlayerId
            if (server != null && last != null) {
                scope.launch {
                    // Directly or through the built-in Tailscale, as the app would.
                    val endpoint = runCatching { app.remote.endpoint(server) }
                        .onFailure { AppLog.w(TAG, "Cannot reach the server: ${it.message}") }
                        .getOrNull() ?: return@launch
                    if (app.playback.target.value == null) app.playback.target.value = PlaybackTarget(endpoint, last)
                }
            }
        }
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(openApp)
            // Artwork comes from LMS, which may need the server's login, or from our own
            // ArtworkProvider (content://), which the plain http factory can't open.
            .setBitmapLoader(
                DataSourceBitmapLoader.Builder(this).setDataSourceFactory(DefaultDataSource.Factory(this, httpFactory)).build(),
            )
            .build()
        addSession(session)
        carButtons = CarButtons(scope, session, app.playback, { app.settings.carRating }) { fetchStatus() }
        callMonitor = CallMonitor(this, ::onInCallChanged)

        scope.launch {
            app.playback.target.collectLatest { t ->
                onTarget(t)
                if (t != null) followLive(t)
            }
        }
        scope.launch { housekeeping() }
        // Offline (downloaded music, no server): the session follows the phone's own player.
        scope.launch {
            app.playback.offline.collect { offline ->
                val wanted = if (offline) app.offlinePlayer.exo else player
                if (session.player !== wanted) {
                    if (!offline) app.offlinePlayer.pause()
                    session.player = wanted
                    carButtons.update()
                    AppLog.i(TAG, if (offline) "Media controls follow the offline player" else "Media controls follow the LMS player")
                }
            }
        }
        scope.launch { app.playback.carConnected.collect { carButtons.update() } }
        // Another library, or other settings: what Android Auto has on screen is read again.
        scope.launch { app.playback.libraryChanges.drop(1).collect { carLibrary.forget(); refreshCarLists() } }
        scope.launch { app.playback.carSettingsChanges.drop(1).collect { refreshCarLists() } }
        AppLog.i(TAG, "Playback service started")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession = session

    /**
     * Swiping the app away must never pause the music on an LMS player, which Media3 would do by
     * default when the session isn't playing. Just stop the service unless something is playing.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.isLmsPlaying && !app.offlinePlayer.isPlaying) stopSelf()
    }

    override fun onDestroy() {
        AppLog.i(TAG, "Playback service stopped")
        scope.cancel()
        callMonitor?.stop()
        session.release()
        super.onDestroy()
    }

    private fun onTarget(newTarget: PlaybackTarget?) {
        if (newTarget == target) return
        target = newTarget
        status = null
        forgetQueue()
        client = newTarget?.let { LmsClient(it.config) }
        comet = newTarget?.let { CometClient(it.config) }
        val user = newTarget?.config?.username
        httpFactory.setDefaultRequestProperties(
            if (user.isNullOrEmpty()) emptyMap()
            else mapOf("Authorization" to okhttp3.Credentials.basic(user, newTarget.config.password.orEmpty())),
        )
        player.isPhonePlayer = newTarget != null &&
            newTarget.playerId.equals(SlimProtoCodec.playerId(app.settings.deviceId), ignoreCase = true)
        player.update(client, newTarget?.playerId, null)
        carButtons.follow(client, newTarget?.playerId, null)
    }

    /** Live updates for the target player; polls every few seconds while they are unavailable. */
    private suspend fun followLive(t: PlaybackTarget) {
        val cometClient = comet ?: return
        liveOrPoll(
            live = { cometClient.playerStatusUpdates(t.playerId) },
            poll = { fetchStatus(); null },
            pollMillis = 3_000,
            onLiveDown = { e -> AppLog.w(TAG, "Live updates unavailable, polling: ${e?.message ?: "stream ended"}") },
            onLiveUp = { AppLog.i(TAG, "Live updates on") },
        ).collect { fresh ->
            if (target != t) return@collect
            status = fresh
            failing = false
            player.update(client, t.playerId, fresh)
            carButtons.follow(client, t.playerId, fresh)
            followQueue(t, fresh)
        }
    }

    /**
     * Keeps the queue that the media session (and so Android Auto) shows in step with LMS: fetched
     * again when its contents change (LMS's playlist timestamp), and for long queues when playback
     * nears the edge of the window shown.
     */
    private fun followQueue(t: PlaybackTarget, s: PlayerStatus) {
        val lms = client ?: return
        if (s.queueLength == 0) {
            if (queueKey != null || queueSpan != null) forgetQueue()
            return
        }
        val key = QueueKey(t.playerId, s.playlistTimestamp, s.queueLength)
        val current = s.queueIndex ?: 0
        val span = queueSpan
        val moved = span != null && QueueWindow.needsMove(span.first, span.last, current, s.queueLength)
        if (key == queueKey && !moved) return
        queueKey = key
        queueJob?.cancel()
        queueJob = scope.launch {
            val start = QueueWindow.start(current, s.queueLength)
            try {
                val page = lms.queue(t.playerId, start, QueueWindow.SIZE, withDuration = false)
                if (target != t) return@launch
                queueSpan = page.items.firstOrNull()?.let { first -> first.index..page.items.last().index }
                player.updateQueue(page.items)
            } catch (e: IOException) {
                AppLog.w(TAG, "Fetching the queue failed: ${e.message}")
                if (queueKey == key) queueKey = null // try again with the next status
            }
        }
    }

    private fun forgetQueue() {
        queueJob?.cancel()
        queueJob = null
        queueKey = null
        queueSpan = null
        player.updateQueue(emptyList())
    }

    private suspend fun housekeeping() {
        while (true) {
            updateCallMonitor()
            if (stopIfIdle()) return
            delay(5_000)
        }
    }

    private suspend fun fetchStatus() {
        val t = target
        val lms = client
        if (t == null || lms == null) {
            player.update(null, null, null)
            return
        }
        try {
            val fresh = lms.playerStatus(t.playerId)
            if (target != t) return // the player changed while this request ran
            status = fresh
            if (failing) AppLog.i(TAG, "Status updates work again")
            failing = false
        } catch (e: IOException) {
            if (!failing) AppLog.w(TAG, "Status update failed: ${e.message}")
            failing = true
        }
        player.update(lms, t.playerId, status)
        carButtons.follow(lms, t.playerId, status)
        status?.let { followQueue(t, it) }
    }

    /** Stops the service after a while with the app in the background and nothing playing. */
    private fun stopIfIdle(): Boolean {
        if (app.playback.appVisible.value || player.isLmsPlaying || app.offlinePlayer.isPlaying) {
            idleSince = null
            return false
        }
        val now = SystemClock.elapsedRealtime()
        val since = idleSince ?: now.also { idleSince = it }
        if (now - since < IDLE_STOP_MS) return false
        AppLog.i(TAG, "Nothing playing for a while; stopping")
        stopSelf()
        return true
    }

    // --- Android Auto library ---------------------------------------------------------------

    private var browseClient: LmsClient? = null

    /** A client for the configured server, for browsing even before a player is chosen. */
    private suspend fun browseClient(): LmsClient? {
        val saved: ServerConfig = app.settings.server ?: return null
        val config = try {
            app.remote.endpoint(saved)
        } catch (e: IOException) {
            AppLog.w(TAG, "Android Auto: cannot reach the server: ${e.message}")
            return null
        }
        // The virtual library chosen in Browse narrows Android Auto's lists too.
        val library = app.settings.library
        browseClient?.let { if (it.config == config) return it.also { c -> c.libraryId = library } }
        return LmsClient(config).also { it.libraryId = library; browseClient = it }
    }

    /** The last full list per folder, so Android Auto's pages come from one consistent list. */
    private val childrenCache = mutableMapOf<String, List<MediaItem>>()
    private val searchCache = mutableMapOf<String, List<MediaItem>>()

    /** Tells Android Auto to read the lists it has open again. */
    private fun refreshCarLists() {
        val open = childrenCache.keys.toList()
        childrenCache.clear()
        (listOf(CarLibrary.ROOT) + open).forEach { session.notifyChildrenChanged(it, Int.MAX_VALUE, null) }
    }

    /** "Play Dummy by Portishead" to the car's assistant. */
    private suspend fun playSearch(query: String) {
        val lms = browseClient() ?: throw IOException("No server")
        val item = carLibrary.voiceSearch(lms, query)
        if (item == null) {
            AppLog.i(TAG, "Voice search found nothing")
            return
        }
        AppLog.i(TAG, "Voice search: playing a ${item.kind}")
        play { id -> queueItem(id, item, QueueAction.Play) }
    }

    /** Runs [block] on the chosen LMS player, which the controls then follow. */
    private suspend fun play(block: suspend LmsClient.(playerId: String) -> Unit) {
        app.playback.offline.value = false
        val lms = client ?: throw IOException("No player chosen")
        val id = target?.playerId ?: throw IOException("No player chosen")
        // The list came from the library chosen in Browse, so play from that one too.
        lms.libraryId = app.settings.library
        lms.block(id)
    }

    private suspend fun playMediaId(mediaId: String) {
        when (val request = carLibrary.parse(mediaId)) {
            is CarLibrary.PlayRequest.Offline -> playOffline(request)
            is CarLibrary.PlayRequest.SwitchPlayer -> {
                app.playback.offline.value = false
                val config = app.settings.server?.let { app.remote.endpoint(it) } ?: return
                AppLog.i(TAG, "Android Auto: switching to player ${request.playerId}")
                app.settings.lastPlayerId = request.playerId
                val newTarget = PlaybackTarget(config, request.playerId)
                onTarget(newTarget)
                app.playback.target.value = newTarget
                // The tick in the list, and who can be copied from.
                listOf(CarLibrary.PLAYERS, CarLibrary.COPY_QUEUE).forEach { session.notifyChildrenChanged(it, Int.MAX_VALUE, null) }
            }
            is CarLibrary.PlayRequest.Library -> play { id -> queueItem(id, request.item, QueueAction.Play) }
            is CarLibrary.PlayRequest.From -> play { id -> playFrom(id, request.item, request.index, request.trackId) }
            is CarLibrary.PlayRequest.PlayFavorite -> play { id -> playFavorite(id, request.id) }
            is CarLibrary.PlayRequest.CopyQueue -> play { id -> copyQueue(request.fromPlayer, id) }
            is CarLibrary.PlayRequest.AddToQueue -> play { id ->
                val wasEmpty = playerStatus(id).queueLength == 0
                queueItem(id, request.item, QueueAction.Add)
                // As lms-material's app: adding to nothing starts it.
                if (wasEmpty) playQueueIndex(id, 0)
            }
            is CarLibrary.PlayRequest.SwitchLibrary -> {
                AppLog.i(TAG, "Android Auto: another library")
                app.settings.library = request.id
                app.playback.libraryChanges.value++
            }
            null -> AppLog.w(TAG, "Android Auto: unknown item $mediaId")
        }
    }

    /** Plays a downloaded playlist, album or track on the phone, from the chosen track on. */
    private fun playOffline(request: CarLibrary.PlayRequest.Offline) {
        val items = offlineItems(request) ?: return
        AppLog.i(TAG, "Android Auto: playing downloaded music offline")
        app.offlinePlayer.exo.setMediaItems(items.first, items.second, 0)
        app.offlinePlayer.exo.prepare()
        app.offlinePlayer.exo.play()
        app.playback.offline.value = true
    }

    /** The media items of a downloaded collection, and where to start; null when nothing is on the phone. */
    private fun offlineItems(request: CarLibrary.PlayRequest.Offline): Pair<List<MediaItem>, Int>? {
        val catalog = app.offline.catalog.value
        val c = catalog.collection(request.kind, request.id) ?: return null
        val tracks = catalog.playable(c)
        val items = tracks.mapNotNull { app.offlinePlayer.mediaItem(it) }
        if (items.isEmpty()) return null
        val start = request.trackId?.let { id -> items.indexOfFirst { it.mediaId == OfflinePlayer.mediaId(id) } }?.coerceAtLeast(0) ?: 0
        return items to start
    }

    /** Can the server be reached now? Asked with a short wait, so Auto's browser doesn't hang without it. */
    private suspend fun online(): Boolean = withTimeoutOrNull(4_000) { browseClient() } != null

    private fun <T : Any> library(block: suspend () -> LibraryResult<T>): ListenableFuture<LibraryResult<T>> {
        val future = SettableFuture.create<LibraryResult<T>>()
        scope.launch {
            future.set(
                try {
                    block()
                } catch (e: IOException) {
                    AppLog.w(TAG, "Android Auto browse failed: ${e.message}")
                    LibraryResult.ofError(SessionError.ERROR_IO)
                },
            )
        }
        return future
    }

    private fun pageOf(items: List<MediaItem>, page: Int, pageSize: Int): ImmutableList<MediaItem> {
        if (pageSize <= 0 || pageSize == Int.MAX_VALUE) return ImmutableList.copyOf(items)
        val from = (page.toLong() * pageSize).coerceAtMost(items.size.toLong()).toInt()
        val to = (from + pageSize).coerceAtMost(items.size)
        return ImmutableList.copyOf(items.subList(from, to))
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        /** Every app Android trusts to control playback may press the car's extra buttons. */
        override fun onConnectAsync(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.ConnectionResult> {
            // In a bug report this tells whether the assistant ever got as far as LyrAMP.
            if (controller.packageName != packageName && seenControllers.add(controller.packageName)) {
                AppLog.i(TAG, "Media controls opened by ${controller.packageName}")
            }
            val standard = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller).build()
            if (!controller.isTrusted) return Futures.immediateFuture(standard)
            val commands = standard.availableSessionCommands.buildUpon().apply { CarButtons.COMMANDS.forEach { add(it) } }.build()
            return Futures.immediateFuture(
                MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller).setAvailableSessionCommands(commands).build(),
            )
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> = Futures.immediateFuture(
            SessionResult(if (carButtons.press(customCommand)) SessionResult.RESULT_SUCCESS else SessionError.ERROR_NOT_SUPPORTED),
        )

        /**
         * Some cars press play by themselves a few seconds after connecting. With the setting on,
         * that is ignored; a tap on Android Auto's screen doesn't come in as a media button.
         */
        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent,
        ): Boolean {
            val key = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)?.keyCode
            val since = app.playback.carConnectedAt?.let { SystemClock.elapsedRealtime() - it }
            if (app.settings.carIgnoreConnectPlay && since != null && since < CONNECT_PLAY_MS &&
                key == KeyEvent.KEYCODE_MEDIA_PLAY && controllerInfo.packageName == ANDROID_AUTO
            ) {
                AppLog.i(TAG, "Ignoring the car's play on connecting")
                return true
            }
            return super.onMediaButtonEvent(session, controllerInfo, intent)
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            carLibrary.tabLimit = params?.extras?.getInt(ROOT_LIMIT, 0)?.takeIf { it > 0 } ?: CarTab.MAX_TABS
            return Futures.immediateFuture(LibraryResult.ofItem(carLibrary.root(), params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = library {
            val catalog = app.offline.catalog.value
            val hasDownloads = catalog.downloadedCount > 0
            if (parentId == CarLibrary.ROOT) {
                val online = !hasDownloads || online()
                return@library LibraryResult.ofItemList(carLibrary.rootChildren(online, hasDownloads), params)
            }
            if (parentId == CarLibrary.DOWNLOADS) {
                return@library LibraryResult.ofItemList(pageOf(carLibrary.downloads(catalog), page, pageSize), params)
            }
            if (parentId.startsWith(CarLibrary.DOWNLOADED + ":")) {
                return@library LibraryResult.ofItemList(pageOf(carLibrary.downloadedTracks(catalog, parentId), page, pageSize), params)
            }
            val lms = browseClient() ?: return@library LibraryResult.ofItemList(ImmutableList.of(), params)
            // "More" goes on with a list that was read before.
            val (listId, from) = carLibrary.more(parentId) ?: (parentId to 0)
            val cached = childrenCache[listId]
            val all = if ((page > 0 || from > 0) && cached != null) {
                cached
            } else {
                carLibrary.children(lms, listId, hasDownloads).also { childrenCache[listId] = it }
            }
            val items = carLibrary.cut(listId, all, from)
            LibraryResult.ofItemList(pageOf(items, page, pageSize), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val catalog = app.offline.catalog.value
            val item = (
                listOf(carLibrary.root()) + carLibrary.rootChildren(hasDownloads = true) + childrenCache.values.flatten() +
                    searchCache.values.flatten() + carLibrary.downloads(catalog)
                )
                .firstOrNull { it.mediaId == mediaId }
            return Futures.immediateFuture(
                if (item != null) LibraryResult.ofItem(item, null) else LibraryResult.ofError(SessionError.ERROR_BAD_VALUE),
            )
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = library {
            val lms = browseClient() ?: return@library LibraryResult.ofError(SessionError.ERROR_SESSION_DISCONNECTED)
            val results = carLibrary.search(lms, query)
            searchCache.clear()
            searchCache[query] = results
            session.notifySearchResultChanged(browser, query, results.size, params)
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = library {
            val items = searchCache[query] ?: browseClient()?.let { carLibrary.search(it, query) }.orEmpty()
            LibraryResult.ofItemList(pageOf(items, page, pageSize), params)
        }

        /**
         * Browse items have no stream URI: the LMS player plays them by media id on LMS. The offline
         * player needs its files, so its own items get them back here.
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            if (mediaSession.player !== app.offlinePlayer.exo) return Futures.immediateFuture(mediaItems)
            val catalog = app.offline.catalog.value
            val resolved = mediaItems.flatMap { item ->
                val trackId = OfflinePlayer.trackId(item.mediaId)
                val request = carLibrary.parse(item.mediaId) as? CarLibrary.PlayRequest.Offline
                when {
                    trackId != null -> listOfNotNull(catalog.tracks[trackId]?.let { app.offlinePlayer.mediaItem(it) })
                    request != null -> offlineItems(request)?.first.orEmpty()
                    else -> emptyList()
                }
            }
            return Futures.immediateFuture(resolved.toMutableList())
        }

        /**
         * While offline, a downloaded item plays on the phone. Anything from the server (a library
         * item, a player) hands the controls back to LMS and plays there.
         */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            mediaItems.firstNotNullOfOrNull { it.requestMetadata.searchQuery }?.let {
                AppLog.i(TAG, "Voice request from ${controller.packageName}: \"$it\"")
            }
            val exo = app.offlinePlayer.exo
            if (mediaSession.player !== exo) {
                return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            }
            val chosen = mediaItems.getOrNull(startIndex.coerceAtLeast(0)) ?: mediaItems.firstOrNull()
            val query = chosen?.requestMetadata?.searchQuery
            if (query != null) {
                // By voice without the server: something downloaded, or go on with what is there.
                val items = app.offline.catalog.value.let { catalog ->
                    val name = VoiceSearch.plain(query)
                    catalog.collections.firstOrNull { name.isNotEmpty() && VoiceSearch.plain(it.title) == name && catalog.playable(it).isNotEmpty() }
                }?.let { offlineItems(CarLibrary.PlayRequest.Offline(it.kind, it.id)) }
                return Futures.immediateFuture(
                    if (items != null) MediaSession.MediaItemsWithStartPosition(items.first, items.second, 0)
                    else MediaSession.MediaItemsWithStartPosition(
                        (0 until exo.mediaItemCount).map { exo.getMediaItemAt(it) }, exo.currentMediaItemIndex, exo.currentPosition,
                    ),
                )
            }
            val chosenId = chosen?.mediaId
            val request = chosenId?.let { carLibrary.parse(it) }
            if (request is CarLibrary.PlayRequest.Offline && mediaItems.size == 1) {
                val (items, start) = offlineItems(request)
                    ?: return Futures.immediateFailedFuture(UnsupportedOperationException("Not downloaded"))
                return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(items, start, 0))
            }
            if (request != null && request !is CarLibrary.PlayRequest.Offline) {
                scope.launch {
                    app.playback.offline.value = false
                    runCatching { playMediaId(chosenId!!) }.onFailure { AppLog.w(TAG, "Android Auto: ${it.message}") }
                }
                // Keep the offline queue as it is; the session moves to LMS right after this.
                val current = (0 until exo.mediaItemCount).map { exo.getMediaItemAt(it) }
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(current, exo.currentMediaItemIndex, exo.currentPosition),
                )
            }
            return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
        }
    }

    // --- Phone calls -------------------------------------------------------------------------

    private fun updateCallMonitor() {
        val monitor = callMonitor ?: return
        val wanted = app.settings.pauseOnCall && CallMonitor.hasPermission(this)
        if (wanted && !monitor.isRunning) monitor.start()
        if (!wanted && monitor.isRunning) monitor.stop()
    }

    private fun onInCallChanged(inCall: Boolean) {
        val lms = client ?: return
        val id = target?.playerId ?: return
        if (inCall && !pausedForCall && player.isLmsPlaying) {
            pausedForCall = true
            AppLog.i(TAG, "Call started; pausing")
            scope.launch { runCatching { lms.pause(id) }; fetchStatus() }
        } else if (!inCall && pausedForCall) {
            pausedForCall = false
            if (status?.isPoweredOn == false) {
                // Left the car during the call. Resuming would switch the player on again.
                AppLog.i(TAG, "Call ended; the player is switched off, not resuming")
            } else if (app.settings.resumeAfterCall) {
                AppLog.i(TAG, "Call ended; resuming")
                scope.launch { runCatching { lms.resume(id) }; fetchStatus() }
            }
        }
    }

    private companion object {
        const val TAG = "Playback"
        const val IDLE_STOP_MS = 10 * 60 * 1000L
        /** As long after connecting as lms-material's app ignores a car's own play. */
        const val CONNECT_PLAY_MS = 15_000L
        const val ANDROID_AUTO = "com.google.android.projection.gearhead"
        /** MediaConstants.BROWSER_ROOT_HINTS_KEY_ROOT_CHILDREN_LIMIT: how many tabs fit. */
        const val ROOT_LIMIT = "androidx.media.MediaBrowserCompat.Extras.KEY_ROOT_CHILDREN_LIMIT"
    }
}
