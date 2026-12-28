/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.playback

import android.net.Uri
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import io.github.bakker.lyrion.app.R
import io.github.bakker.lyrion.app.data.SettingsStore
import io.github.bakker.lyrion.core.car.CarTab
import io.github.bakker.lyrion.core.car.Letters
import io.github.bakker.lyrion.core.car.UnplayedAlbums
import io.github.bakker.lyrion.core.car.VoiceSearch
import io.github.bakker.lyrion.core.car.albumYears
import io.github.bakker.lyrion.core.car.albumsById
import io.github.bakker.lyrion.core.car.albumsOfYear
import io.github.bakker.lyrion.core.car.artistAlbumsByType
import io.github.bakker.lyrion.core.car.isWholeList
import io.github.bakker.lyrion.core.car.recentlyPlayedAlbums
import io.github.bakker.lyrion.core.car.rediscoverAlbums
import io.github.bakker.lyrion.core.car.unplayedAlbumIds
import io.github.bakker.lyrion.core.car.wholeCategory
import io.github.bakker.lyrion.core.model.PlayMode
import io.github.bakker.lyrion.core.offline.OfflineCatalog
import io.github.bakker.lyrion.core.offline.OfflineKind
import io.github.bakker.lyrion.core.rpc.BrowseCategory
import io.github.bakker.lyrion.core.rpc.Favorite
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.LmsClient
import io.github.bakker.lyrion.core.rpc.VirtualLibraries
import io.github.bakker.lyrion.core.rpc.albumTracks
import io.github.bakker.lyrion.core.rpc.favorites
import io.github.bakker.lyrion.core.rpc.managedPlayers
import io.github.bakker.lyrion.core.rpc.playlistTracks
import io.github.bakker.lyrion.core.rpc.playlists
import io.github.bakker.lyrion.core.rpc.search
import io.github.bakker.lyrion.core.rpc.virtualLibraries
import io.github.bakker.lyrion.core.rpc.workAlbums
import java.time.LocalDate

/**
 * The library as Android Auto (and other media browsers) see it, laid out like lms-material: tabs
 * in the order chosen in the settings ([CarTab]), and everything in My Music. The lists follow the
 * Android Auto support of lms-material's own app (0.11.0).
 *
 * Media ids encode what each item is, so playing one needs no lookup: "album:12", "artist:5",
 * "work:9:3", "track:77", "player:aa:bb:…", "at:12:3:77" (the album from its fourth track).
 */
class CarLibrary(
    private val packageName: String,
    private val settings: SettingsStore,
    /** The player that is controlled now, to mark it in the list. */
    private val currentPlayer: () -> String?,
) {
    private val authority = "$packageName.artwork"

    /** How many tabs the car asked for. */
    var tabLimit = CarTab.MAX_TABS

    fun root(): MediaItem = folder(ROOT, "Lyrion")

    /**
     * The tabs. Without the server only the downloads are there. What gets no tab is in My Music.
     */
    fun rootChildren(online: Boolean = true, hasDownloads: Boolean = false): List<MediaItem> {
        if (!online) return listOf(tab(CarTab.Downloads))
        return CarTab.visible(settings.carTabs, hasDownloads, tabLimit).map { tab(it) }
    }

    private fun tab(tab: CarTab, group: String? = null, subtitle: String? = null): MediaItem = when (tab) {
        CarTab.Random -> folder(RANDOM, tab.title, R.drawable.ic_car_dice_release, grid = true, group = group)
        CarTab.MyMusic -> folder(MY_MUSIC, tab.title, R.drawable.ic_car_my_music, group = group)
        CarTab.Favorites -> folder(FAVORITES, tab.title, R.drawable.ic_car_favorite, group = group)
        CarTab.Players -> folder(PLAYERS, tab.title, R.drawable.ic_car_speaker, group = group)
        CarTab.Downloads -> folder(DOWNLOADS, tab.title, R.drawable.ic_car_download, grid = true, group = group)
        CarTab.Playlists -> folder(PLAYLISTS, tab.title, R.drawable.ic_car_playlist, group = group)
        CarTab.Libraries -> folder(LIBRARIES, tab.title, R.drawable.ic_car_library, group = group, subtitle = subtitle)
        CarTab.CopyQueue -> folder(COPY_QUEUE, tab.title, R.drawable.ic_car_copy_queue, group = group)
    }

    // --- Downloads (offline) -------------------------------------------------------------------

    /** Everything taken offline, newest first: playlists and albums open, single tracks play. */
    fun downloads(catalog: OfflineCatalog): List<MediaItem> =
        catalog.collections.sortedByDescending { it.addedAt }
            .filter { catalog.playable(it).isNotEmpty() }
            .map { c ->
                val single = c.kind == OfflineKind.Track
                val metadata = MediaMetadata.Builder()
                    .setTitle(c.title)
                    .setSubtitle(c.subtitle ?: if (single) catalog.tracks[c.id]?.artist else "${catalog.playable(c).size} tracks")
                    .setArtist(c.subtitle)
                    .setIsBrowsable(!single)
                    .setIsPlayable(single)
                    .setMediaType(
                        when (c.kind) {
                            OfflineKind.Playlist -> MediaMetadata.MEDIA_TYPE_PLAYLIST
                            OfflineKind.Album -> MediaMetadata.MEDIA_TYPE_ALBUM
                            OfflineKind.Track -> MediaMetadata.MEDIA_TYPE_MUSIC
                        },
                    )
                c.artworkId?.let { metadata.setArtworkUri(ArtworkProvider.uri(authority, it)) }
                MediaItem.Builder().setMediaId("$DOWNLOADED:${c.kind.name}:${c.id}").setMediaMetadata(metadata.build()).build()
            }

    /** The downloaded tracks of one playlist or album; choosing one plays the whole list from there. */
    fun downloadedTracks(catalog: OfflineCatalog, parentId: String): List<MediaItem> {
        val request = parse(parentId) as? PlayRequest.Offline ?: return emptyList()
        val c = catalog.collection(request.kind, request.id) ?: return emptyList()
        return catalog.playable(c).map { t ->
            val metadata = MediaMetadata.Builder()
                .setTitle(t.title)
                .setSubtitle(t.artist)
                .setArtist(t.artist)
                .setAlbumTitle(t.album)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            t.coverId?.let { metadata.setArtworkUri(ArtworkProvider.uri(authority, it)) }
            MediaItem.Builder()
                .setMediaId("$DOWNLOADED_TRACK:${c.kind.name}:${c.id}:${t.id}")
                .setMediaMetadata(metadata.build())
                .build()
        }
    }

    // --- Lists from the server -------------------------------------------------------------------

    /** The A-Z lists as last read, so a letter opens without reading the whole list again. */
    private val wholeLists = mutableMapOf<BrowseCategory, List<LibraryItem>>()

    /** Today's order of the never played albums, and the day and library it is for. */
    private var unplayed: Pair<String, List<String>>? = null

    /** The library or server changed: nothing read before is right any more. */
    fun forget() {
        wholeLists.clear()
        unplayed = null
    }

    suspend fun children(lms: LmsClient, parentId: String, hasDownloads: Boolean): List<MediaItem> {
        val (kind, rest) = split(parentId)
        return when (kind) {
            ROOT -> rootChildren(hasDownloads = hasDownloads)
            RANDOM -> lms.wholeCategory(BrowseCategory.RandomReleases).map { item(it) }
            MY_MUSIC -> myMusic(lms, hasDownloads)
            PLAYLISTS -> lms.playlists().items.map { item(it) }
            FAVORITES -> lms.favorites().map(::favorite)
            FAVORITE_FOLDER -> lms.favorites(rest).map(::favorite)
            FAVORITE_ARTIST -> lms.search(rest.substringAfter(':')).artists.let { found ->
                val name = VoiceSearch.plain(rest.substringAfter(':'))
                val artist = found.firstOrNull { VoiceSearch.plain(it.title) == name } ?: return notFound(rest)
                artistAlbums(lms, artist.id)
            }
            FAVORITE_ALBUM -> lms.search(rest.substringAfter(':')).albums.let { found ->
                val name = VoiceSearch.plain(rest.substringAfter(':'))
                val album = found.firstOrNull { VoiceSearch.plain(it.title) == name } ?: return notFound(rest)
                albumTracks(lms, album.id)
            }
            PLAYERS -> players(lms)
            LIBRARIES -> lms.virtualLibraries().map { library ->
                val chosen = if (library.isAll) settings.library in VirtualLibraries.ALL_IDS else library.id == settings.library
                action("$LIBRARY:${library.id}", marked(library.name, chosen), R.drawable.ic_car_library)
            }
            COPY_QUEUE -> copySources(lms)
            RECENT_ALBUMS -> lms.recentlyPlayedAlbums().map { item(it) }
            REDISCOVER -> lms.rediscoverAlbums().map { item(it) }
            UNPLAYED -> unplayedAlbums(lms)
            YEARS -> lms.albumYears().map { folder("$YEAR:${it.id}", it.title, grid = true) }
            YEAR -> lms.albumsOfYear(rest).map { item(it) }
            CATEGORY -> category(rest)?.let { categoryItems(lms, it) }.orEmpty()
            LETTERS -> category(rest)?.let { c ->
                Letters.group(wholeList(lms, c)).map { (letter, items) ->
                    folder("$LETTER:${c.name}:$letter", letter, grid = true, subtitle = "${items.size}")
                }
            }.orEmpty()
            LETTER -> category(rest.substringBefore(':'))?.let { c ->
                Letters.group(wholeList(lms, c)).firstOrNull { it.first == rest.substringAfter(':') }?.second?.map { item(it) }
            }.orEmpty()
            ARTIST -> artistAlbums(lms, rest)
            WORK -> {
                val (workId, composerId) = rest.split(':', limit = 2).let { it[0] to it.getOrNull(1) }
                lms.workAlbums(LibraryItem(LibraryKind.Work, workId, "", composerId = composerId)).items.map { item(it) }
            }
            ALBUM -> albumTracks(lms, rest)
            PLAYLIST -> trackList(lms.playlistTracks(rest).items, "$PLAYLIST:$rest", PLAYLIST_TRACK, "$PLAYLIST_PLAY:$rest", "Play playlist", rest)
            else -> emptyList()
        }
    }

    private fun category(name: String) = BrowseCategory.entries.firstOrNull { it.name == name }

    private suspend fun myMusic(lms: LmsClient, hasDownloads: Boolean): List<MediaItem> = buildList {
        val tabs = CarTab.visible(settings.carTabs, hasDownloads, tabLimit)
        BrowseCategory.entries.forEach { c ->
            if (c.section != BrowseCategory.Section.Artists) return@forEach
            add(folder("$CATEGORY:${c.name}", c.title, icon(c), grid = true, group = c.section.title))
        }
        val releases = BrowseCategory.Section.Releases.title
        BrowseCategory.entries.forEach { c ->
            if (c.section != BrowseCategory.Section.Releases) return@forEach
            add(folder(if (c == BrowseCategory.RandomReleases) RANDOM else "$CATEGORY:${c.name}", c.title, icon(c), grid = true, group = releases))
        }
        add(folder(RECENT_ALBUMS, "Recently Played Releases", R.drawable.ic_car_history, grid = true, group = releases))
        if (settings.carRediscover && lms.rediscoverAlbums().isNotEmpty()) {
            add(folder(REDISCOVER, "Rediscover Releases", R.drawable.ic_car_rediscover, grid = true, group = releases))
        }
        if (settings.carUnplayed) {
            add(folder(UNPLAYED, "Unplayed Releases", R.drawable.ic_car_unplayed, grid = true, group = releases))
        }
        add(folder(YEARS, "Years", R.drawable.ic_car_years, group = releases))
        // Whatever has no tab of its own.
        CarTab.entries.filter { it !in tabs && it != CarTab.Random && (it != CarTab.Downloads || hasDownloads) }.forEach { t ->
            val chosen = settings.library.takeIf { t == CarTab.Libraries && it !in VirtualLibraries.ALL_IDS }
            add(tab(t, group = "Other", subtitle = chosen?.let { id -> lms.virtualLibraries().firstOrNull { it.id == id }?.name }))
        }
    }

    private suspend fun wholeList(lms: LmsClient, c: BrowseCategory) =
        wholeLists[c] ?: lms.wholeCategory(c).also { wholeLists[c] = it }

    /** A list of artists, albums or works; a long A-Z one by letter, with the start of each. */
    private suspend fun categoryItems(lms: LmsClient, c: BrowseCategory): List<MediaItem> {
        if (!c.isWholeList) return lms.wholeCategory(c).map { item(it) }
        val all = lms.wholeCategory(c).also { wholeLists[c] = it }
        if (all.size <= UNGROUPED) return all.map { item(it) }
        val what = if (c.showsAlbums) "releases" else if (c == BrowseCategory.Works) "works" else "artists"
        return buildList {
            add(folder("$LETTERS:${c.name}", "Jump to letter", R.drawable.ic_car_letters))
            for ((letter, items) in Letters.group(all)) {
                val cut = items.size > Letters.PREVIEW + 1
                if (cut) {
                    add(folder("$LETTER:${c.name}:$letter", "Show all ${items.size} $what", R.drawable.ic_car_show_all, grid = true, group = letter))
                }
                (if (cut) items.take(Letters.PREVIEW) else items).forEach { add(item(it, letter)) }
            }
        }
    }

    private suspend fun artistAlbums(lms: LmsClient, artistId: String): List<MediaItem> =
        lms.artistAlbumsByType(artistId).flatMap { (type, albums) -> albums.map { item(it, type) } }

    private suspend fun albumTracks(lms: LmsClient, albumId: String): List<MediaItem> =
        trackList(lms.albumTracks(albumId).items, "$ALBUM:$albumId", ALBUM_TRACK, "$ALBUM_PLAY:$albumId", "Play album", albumId)

    /** Tracks that play the list from there on, under rows that play it all or add it to the queue. */
    private fun trackList(tracks: List<LibraryItem>, id: String, trackKind: String, playId: String, play: String, listId: String): List<MediaItem> {
        if (tracks.isEmpty()) return emptyList()
        return listOf(
            action(playId, play, R.drawable.ic_car_play),
            action("$QUEUE_ADD:$id", "Add to queue", R.drawable.ic_car_queue_add),
        ) + tracks.mapIndexed { i, t ->
            val number = t.trackNumber?.takeIf { trackKind == ALBUM_TRACK && it > 0 }?.let { "$it. " }.orEmpty()
            item(t.copy(title = number + t.title)).buildUpon().setMediaId("$trackKind:$listId:$i:${t.id}").build()
        }
    }

    private suspend fun unplayedAlbums(lms: LmsClient): List<MediaItem> {
        val day = LocalDate.now().toString()
        val key = "$day ${settings.library}"
        val ids = unplayed?.takeIf { it.first == key }?.second
            ?: (lms.unplayedAlbumIds() ?: return emptyList()).let { UnplayedAlbums.orderFor(day, it) }.also { unplayed = key to it }
        return lms.albumsById(ids.take(UNPLAYED_SHOWN)).map { item(it) }
    }

    private suspend fun players(lms: LmsClient): List<MediaItem> = lms.serverStatus().players.map { player ->
        val current = player.id.equals(currentPlayer(), ignoreCase = true)
        action(
            "$PLAYER:${player.id}",
            marked(player.name, current),
            R.drawable.ic_car_speaker,
            subtitle = when {
                !player.isConnected -> "Not connected"
                player.isPlaying -> "Playing"
                else -> player.modelName
            },
        )
    }

    /** The other players with something in their queue, and what it is. */
    private suspend fun copySources(lms: LmsClient): List<MediaItem> {
        val sources = lms.managedPlayers(lms.serverStatus().players)
            .filter { !it.id.equals(currentPlayer(), ignoreCase = true) && (it.status?.queueLength ?: 0) > 0 }
            .sortedBy { it.player.name.lowercase() }
        // Opens to nothing, so choosing it does nothing.
        if (sources.isEmpty()) return listOf(folder("$COPY_QUEUE-none", "No other player has a queue"))
        return sources.map { p ->
            val track = p.status?.currentTrack
            action(
                "$COPY_FROM:${p.id}",
                p.player.name,
                R.drawable.ic_car_copy_queue,
                subtitle = listOfNotNull(if (p.status?.mode == PlayMode.Play) "Playing" else "Paused", track?.title, track?.artist).joinToString(" · "),
            )
        }
    }

    private fun favorite(f: Favorite): MediaItem {
        val art = f.image?.takeIf { !it.trimStart('/').startsWith("html/images/favorites") }?.let { ArtworkProvider.imageUri(authority, it) }
        return when {
            f.isFolder -> folder("$FAVORITE_FOLDER:${f.id}", f.name, R.drawable.ic_car_folder_favorite, art = art)
            // Artists and albums open like everywhere else; looked up only then.
            f.artistName != null -> folder("$FAVORITE_ARTIST:${f.id}:${f.artistName}", f.name, R.drawable.ic_car_artist, grid = true, art = art)
            f.albumName != null -> folder("$FAVORITE_ALBUM:${f.id}:${f.albumName}", f.name, R.drawable.ic_car_release, art = art)
            else -> action("$FAVORITE:${f.id}", f.name, R.drawable.ic_car_favorite, art = art)
        }
    }

    /** A favorite artist or album that isn't in the library can still be played as a favorite. */
    private fun notFound(favorite: String) =
        listOf(action("$FAVORITE:${favorite.substringBefore(':')}", "Play ${favorite.substringAfter(':')}", R.drawable.ic_car_play))

    suspend fun search(lms: LmsClient, query: String): List<MediaItem> {
        val r = lms.search(query)
        return r.artists.map { item(it, "Artists") } + r.albums.map { item(it, "Releases") } + r.tracks.map { item(it, "Tracks") }
    }

    /** What a spoken request means, or null when nothing was found. */
    suspend fun voiceSearch(lms: LmsClient, query: String): LibraryItem? {
        val playlists = lms.playlists().items
        return VoiceSearch.requests(query).firstNotNullOfOrNull { request -> VoiceSearch.pick(request, lms.search(request.term), playlists) }
    }

    /**
     * A page of a long list: Android Auto takes a list in one piece and fails on one of more than
     * about a thousand, so it goes on in a "More" folder.
     */
    fun cut(parentId: String, items: List<MediaItem>, from: Int): List<MediaItem> {
        val to = from + PAGE
        val page = items.drop(from).take(PAGE)
        if (to >= items.size) return page
        return page + folder("$MORE:$to:$parentId", "More ($to of ${items.size})", R.drawable.ic_car_show_all, grid = true)
    }

    /** For a "More" folder: the list it goes on with, and from where. */
    fun more(mediaId: String): Pair<String, Int>? {
        val (kind, rest) = split(mediaId)
        if (kind != MORE) return null
        return rest.substringAfter(':') to (rest.substringBefore(':').toIntOrNull() ?: return null)
    }

    // --- Playing ---------------------------------------------------------------------------------

    /** What playing a media id means: something to load on the player, or another action. */
    sealed interface PlayRequest {
        data class Library(val item: LibraryItem) : PlayRequest
        /** An album or playlist, from one of its tracks on. */
        data class From(val item: LibraryItem, val index: Int, val trackId: String?) : PlayRequest
        data class AddToQueue(val item: LibraryItem) : PlayRequest
        data class PlayFavorite(val id: String) : PlayRequest
        data class SwitchPlayer(val playerId: String) : PlayRequest
        data class SwitchLibrary(val id: String) : PlayRequest
        data class CopyQueue(val fromPlayer: String) : PlayRequest
        /** Downloaded music, played on the phone without the server: a collection, from [trackId] on. */
        data class Offline(val kind: OfflineKind, val id: String, val trackId: String? = null) : PlayRequest
    }

    fun parse(mediaId: String): PlayRequest? {
        val (kind, rest) = split(mediaId)
        if (rest.isEmpty()) return null
        return when (kind) {
            PLAYER -> PlayRequest.SwitchPlayer(rest)
            LIBRARY -> PlayRequest.SwitchLibrary(rest)
            COPY_FROM -> PlayRequest.CopyQueue(rest)
            FAVORITE -> PlayRequest.PlayFavorite(rest)
            FAVORITE_ARTIST, FAVORITE_ALBUM -> PlayRequest.PlayFavorite(rest.substringBefore(':'))
            QUEUE_ADD -> (parse(rest) as? PlayRequest.Library)?.let { PlayRequest.AddToQueue(it.item) }
            ALBUM_PLAY -> PlayRequest.From(LibraryItem(LibraryKind.Album, rest, ""), 0, null)
            PLAYLIST_PLAY -> PlayRequest.From(LibraryItem(LibraryKind.Playlist, rest, ""), 0, null)
            ALBUM_TRACK, PLAYLIST_TRACK -> {
                val parts = rest.split(':', limit = 3)
                val index = parts.getOrNull(1)?.toIntOrNull() ?: return null
                val list = if (kind == ALBUM_TRACK) LibraryKind.Album else LibraryKind.Playlist
                PlayRequest.From(LibraryItem(list, parts[0], ""), index, parts.getOrNull(2))
            }
            DOWNLOADED, DOWNLOADED_TRACK -> {
                val parts = rest.split(':', limit = 3)
                val k = OfflineKind.entries.firstOrNull { it.name == parts[0] } ?: return null
                val id = parts.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
                PlayRequest.Offline(k, id, if (kind == DOWNLOADED_TRACK) parts.getOrNull(2) else null)
            }
            PLAYLIST -> PlayRequest.Library(LibraryItem(LibraryKind.Playlist, rest, ""))
            ALBUM -> PlayRequest.Library(LibraryItem(LibraryKind.Album, rest, ""))
            ARTIST -> PlayRequest.Library(LibraryItem(LibraryKind.Artist, rest, ""))
            TRACK -> PlayRequest.Library(LibraryItem(LibraryKind.Track, rest, ""))
            WORK -> rest.split(':', limit = 2).let {
                PlayRequest.Library(LibraryItem(LibraryKind.Work, it[0], "", composerId = it.getOrNull(1)))
            }
            else -> null
        }
    }

    // --- Items -----------------------------------------------------------------------------------

    private fun split(mediaId: String) = mediaId.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }

    private fun marked(name: String, chosen: Boolean) = if (chosen) "✓ $name" else name

    private fun item(item: LibraryItem, group: String? = null): MediaItem {
        val id = when (item.kind) {
            LibraryKind.Album -> "$ALBUM:${item.id}"
            LibraryKind.Artist -> "$ARTIST:${item.id}"
            LibraryKind.Track -> "$TRACK:${item.id}"
            LibraryKind.Work -> "$WORK:${item.id}:${item.composerId.orEmpty()}"
            LibraryKind.Playlist -> "$PLAYLIST:${item.id}"
            LibraryKind.Year -> "$YEAR:${item.id}"
            // Not offered in the car.
            LibraryKind.Genre -> "genre:${item.id}"
        }
        val opens = when (item.kind) {
            LibraryKind.Track -> false
            LibraryKind.Album -> !settings.carAlbumPlays
            else -> true
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(item.title)
            .setSubtitle(item.subtitle)
            .setArtist(item.subtitle)
            // Never both: Android Auto plays an item that is both, so what is in it can't be reached.
            .setIsBrowsable(opens)
            .setIsPlayable(!opens)
            .setMediaType(
                when (item.kind) {
                    LibraryKind.Album -> MediaMetadata.MEDIA_TYPE_ALBUM
                    LibraryKind.Artist -> MediaMetadata.MEDIA_TYPE_ARTIST
                    LibraryKind.Track -> MediaMetadata.MEDIA_TYPE_MUSIC
                    LibraryKind.Work -> MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                    LibraryKind.Playlist -> MediaMetadata.MEDIA_TYPE_PLAYLIST
                    LibraryKind.Genre -> MediaMetadata.MEDIA_TYPE_GENRE
                    LibraryKind.Year -> MediaMetadata.MEDIA_TYPE_YEAR
                },
            )
        val artwork = item.artworkId
        when {
            artwork != null -> metadata.setArtworkUri(ArtworkProvider.uri(authority, artwork))
            // Artist pictures come from the Music and Artist Information plugin.
            item.kind == LibraryKind.Artist ->
                metadata.setArtworkUri(ArtworkProvider.imageUri(authority, "imageproxy/mai/artist/${item.id}/image.png"))
            item.kind == LibraryKind.Playlist -> metadata.setArtworkUri(drawable(R.drawable.ic_car_playlist))
        }
        val grid = item.kind == LibraryKind.Artist || item.kind == LibraryKind.Work
        if (grid || group != null) metadata.setExtras(extras(grid.takeIf { it }, group))
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata.build()).build()
    }

    private fun folder(
        id: String,
        title: String,
        @DrawableRes icon: Int? = null,
        grid: Boolean = false,
        group: String? = null,
        subtitle: String? = null,
        art: Uri? = null,
    ): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setArtworkUri(art ?: icon?.let(::drawable))
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                .setExtras(extras(grid, group))
                .build(),
        )
        .build()

    /** A row that does something when chosen. Android Auto opens folders ahead of time, so these are never folders. */
    private fun action(id: String, title: String, @DrawableRes icon: Int, subtitle: String? = null, art: Uri? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setArtworkUri(art ?: drawable(icon))
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build()

    private fun drawable(@DrawableRes id: Int): Uri = Uri.parse("android.resource://$packageName/$id")

    /** The icons My Music has in the app. */
    @DrawableRes
    private fun icon(c: BrowseCategory): Int = when (c) {
        BrowseCategory.AlbumArtists -> R.drawable.ic_car_album_artist
        BrowseCategory.AllArtists -> R.drawable.ic_car_artist
        BrowseCategory.PopularArtists -> R.drawable.ic_car_artist_popular
        BrowseCategory.NewArtists -> R.drawable.ic_car_artist_new
        BrowseCategory.RecentlyPlayed -> R.drawable.ic_car_artist_recent
        BrowseCategory.Releases -> R.drawable.ic_car_release
        BrowseCategory.RandomReleases -> R.drawable.ic_car_dice_release
        BrowseCategory.Compilations -> R.drawable.ic_car_compilations
        BrowseCategory.Works -> R.drawable.ic_car_work
        BrowseCategory.NewMusic -> R.drawable.ic_car_new_releases
        BrowseCategory.PopularAlbums -> R.drawable.ic_car_popular_album
    }

    /** Android Auto content style: a folder's children as a grid of covers or a list; and the heading an item goes under. */
    private fun extras(grid: Boolean?, group: String?) = Bundle().apply {
        if (grid != null) {
            val value = if (grid) STYLE_GRID else STYLE_LIST
            putInt(CONTENT_STYLE_BROWSABLE, value)
            putInt(CONTENT_STYLE_PLAYABLE, value)
        }
        if (group != null) putString(CONTENT_STYLE_GROUP, group)
    }

    companion object {
        const val ROOT = "root"
        const val RANDOM = "random"
        const val MY_MUSIC = "mymusic"
        const val PLAYERS = "players"
        const val CATEGORY = "cat"
        const val ARTIST = "artist"
        const val ALBUM = "album"
        const val WORK = "work"
        const val TRACK = "track"
        const val PLAYER = "player"
        const val PLAYLISTS = "playlists"
        const val PLAYLIST = "playlist"
        const val DOWNLOADS = "downloads"
        /** A downloaded collection ("dl:Album:12"); a track in one is "dlt:Album:12:77". */
        const val DOWNLOADED = "dl"
        const val DOWNLOADED_TRACK = "dlt"
        const val FAVORITES = "favorites"
        const val LIBRARIES = "libraries"
        const val COPY_QUEUE = "copyqueue"

        private const val FAVORITE = "fav"
        private const val FAVORITE_FOLDER = "favfolder"
        /** "favartist:<favorite id>:<name>": opens the artist, plays the favorite. */
        private const val FAVORITE_ARTIST = "favartist"
        private const val FAVORITE_ALBUM = "favalbum"
        private const val LIBRARY = "library"
        private const val COPY_FROM = "copyfrom"
        private const val RECENT_ALBUMS = "recentalbums"
        private const val REDISCOVER = "rediscover"
        private const val UNPLAYED = "unplayed"
        private const val YEARS = "years"
        private const val YEAR = "year"
        private const val LETTERS = "letters"
        private const val LETTER = "letter"
        private const val MORE = "more"
        /** "at:<album>:<index>:<track>" and "pt:<playlist>:<index>:<track>": the list from there on. */
        private const val ALBUM_TRACK = "at"
        private const val PLAYLIST_TRACK = "pt"
        /** The "Play" row in a list; not the list's own id, which Android Auto would take for the same item. */
        private const val ALBUM_PLAY = "ap"
        private const val PLAYLIST_PLAY = "pp"
        private const val QUEUE_ADD = "qa"

        private const val PAGE = 500
        /** Up to this many entries an A-Z list is short enough to show as it is. */
        private const val UNGROUPED = 100
        private const val UNPLAYED_SHOWN = 300

        private const val CONTENT_STYLE_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        private const val CONTENT_STYLE_PLAYABLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        private const val CONTENT_STYLE_GROUP = "android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT"
        private const val STYLE_LIST = 1
        private const val STYLE_GRID = 2
    }
}
