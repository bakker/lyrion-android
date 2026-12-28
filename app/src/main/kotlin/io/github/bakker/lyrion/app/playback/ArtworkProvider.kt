/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import io.github.bakker.lyrion.app.LyrionApp
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.Library
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Serves album covers to Android Auto, which only loads artwork from content:// URIs: browse
 * items, and the now-playing cover on its media card.
 *
 * Only LMS cover ids are accepted (content://<authority>/cover/<id>, or .../cover/<id>/<size>
 * with size [SMALL] or [LARGE]), and other images on the server (artists, radio stations) that
 * the app itself handed out with [imageUri]; the image is fetched from
 * the configured server with its login and cached, so other apps can't use this as a proxy.
 */
class ArtworkProvider : ContentProvider() {
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val segments = uri.pathSegments
        val id = segments.getOrNull(1)
        if (id == null || !COVER_ID.matches(id)) throw FileNotFoundException(uri.toString())
        if (segments.first() == "image") return openImage(id, uri)
        if (segments.first() != "cover") throw FileNotFoundException(uri.toString())
        val size = segments.getOrNull(2)?.toIntOrNull() ?: SMALL
        if (size != SMALL && size != LARGE) throw FileNotFoundException(uri.toString())
        val context = context ?: throw FileNotFoundException(uri.toString())
        val app = context.applicationContext as LyrionApp
        // Downloaded music has its covers on the phone: works with no server at all.
        app.offline.coverFile(id).takeIf { it.exists() }?.let {
            return ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        val name = if (size == SMALL) id else "$id-$size"
        return fetched(app, name) { Library.coverUrl(it, id, size) }
    }

    /** An image handed out with [imageUri]; one from before the app restarted only if it is still here. */
    private fun openImage(key: String, uri: Uri): ParcelFileDescriptor {
        val app = (context ?: throw FileNotFoundException(uri.toString())).applicationContext as LyrionApp
        val path = images[key]
        if (path == null) {
            val file = File(cacheDir(app), "i-$key.jpg")
            if (!file.exists()) throw FileNotFoundException(uri.toString())
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        return fetched(app, "i-$key") { it.baseUrl + path }
    }

    /** The image at [url] from the cache, fetched from the server first when needed. */
    private fun fetched(app: LyrionApp, name: String, url: (ServerConfig) -> String): ParcelFileDescriptor {
        val saved = app.settings.server ?: throw FileNotFoundException("No server")
        // Binder thread: may block. Through the built-in Tailscale when the app goes that way.
        val config = try {
            app.remote.endpointBlocking(saved)
        } catch (e: IOException) {
            throw FileNotFoundException(e.message)
        }

        val dir = cacheDir(app)
        val file = File(dir, "$name.jpg")
        // Android Auto, the media session's bitmap loader and the notification often ask for the
        // same cover at the same moment (every track change). One download per file at a time,
        // or two writers end up in one file and the car shows a cover that breaks off halfway.
        synchronized(locks.computeIfAbsent(name) { Any() }) {
            if (!file.exists() || System.currentTimeMillis() - file.lastModified() > MAX_AGE_MS) {
                val request = Request.Builder().url(url(config)).apply {
                    val user = config.username
                    if (!user.isNullOrEmpty()) header("Authorization", Credentials.basic(user, config.password.orEmpty()))
                }.build()
                try {
                    download(request, dir, file)
                } catch (e: IOException) {
                    if (!file.exists()) throw FileNotFoundException(e.message)
                }
            }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** Fetches into a temp file of its own and keeps it only when the whole image arrived. */
    private fun download(request: Request, dir: File, file: File) {
        val tmp = File.createTempFile(file.nameWithoutExtension, ".tmp", dir)
        try {
            val sizeKnown = http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw FileNotFoundException("HTTP ${response.code}")
                val expected = response.body.contentLength()
                val copied = tmp.outputStream().use { out -> response.body.byteStream().copyTo(out) }
                if (expected >= 0 && copied != expected) throw IOException("Cover cut off: $copied of $expected bytes")
                expected >= 0
            }
            // Without a length from the server, look for the image's end marker instead.
            if (!sizeKnown && !isCompleteImage(tmp)) throw IOException("Cover cut off: ${tmp.length()} bytes")
            if (!tmp.renameTo(file)) throw IOException("Cannot store cover")
        } finally {
            tmp.delete()
        }
    }

    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0

    companion object {
        /** Browse grids and lists. */
        const val SMALL = 300
        /** The now-playing cover, shown much larger. */
        const val LARGE = 600
        private const val MAX_AGE_MS = 7L * 24 * 3600 * 1000
        /** LMS cover ids are hex or numeric, sometimes with a dash. */
        private val COVER_ID = Regex("[A-Za-z0-9-]{1,64}")
        private val locks = ConcurrentHashMap<String, Any>()

        /** The server paths behind the image URIs handed out, by the key in the URI. */
        private val images = ConcurrentHashMap<String, String>()

        /** Renamed from "car-artwork", whose files may hold covers that were cut off. */
        private const val CACHE_DIR = "car-artwork-2"
        private const val OLD_CACHE_DIR = "car-artwork"

        private fun cacheDir(context: Context): File {
            val dir = File(context.cacheDir, CACHE_DIR)
            if (!dir.exists()) File(context.cacheDir, OLD_CACHE_DIR).deleteRecursively()
            return dir.apply { mkdirs() }
        }

        /**
         * True when [file] ends like a whole JPEG (end-of-image marker) or PNG (IEND chunk).
         * Other formats can't be checked this way and are taken as they are.
         */
        internal fun isCompleteImage(file: File): Boolean {
            val length = file.length()
            if (length < 8) return false
            RandomAccessFile(file, "r").use { f ->
                val head = ByteArray(4).also { f.readFully(it) }
                val tailSize = minOf(length, 64L).toInt()
                val tail = ByteArray(tailSize).also { f.seek(length - tailSize); f.readFully(it) }
                return when {
                    head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() ->
                        (0 until tailSize - 1).any { tail[it] == 0xFF.toByte() && tail[it + 1] == 0xD9.toByte() }
                    head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte() && head[2] == 'N'.code.toByte() ->
                        String(tail, Charsets.ISO_8859_1).contains("IEND")
                    else -> true
                }
            }
        }

        /** A URI for any [image] LMS names: a path on the server, or a full URL, which goes through LMS's image proxy. */
        fun imageUri(authority: String, image: String): Uri {
            val path = serverPath(image)
            val key = MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).take(16).joinToString("") { "%02x".format(it) }
            images[key] = path
            return Uri.Builder().scheme("content").authority(authority).appendPath("image").appendPath(key).build()
        }

        internal fun serverPath(image: String): String {
            val size = "_${SMALL}x${SMALL}_f"
            if (image.startsWith("http://") || image.startsWith("https://")) {
                return "imageproxy/" + URLEncoder.encode(image, "UTF-8") + "/image$size"
            }
            val path = image.trimStart('/')
            return when {
                // LMS puts the size it should make in the file name.
                path.startsWith("imageproxy/") -> path.replace(Regex("/image(\\.\\w+)?$"), "/image$size$1")
                Regex("music/[^/]+/cover(\\.\\w+)?").matches(path) -> path.substringBeforeLast("/cover") + "/cover$size"
                else -> path
            }
        }

        fun uri(authority: String, coverId: String, size: Int = SMALL): Uri =
            Uri.Builder().scheme("content").authority(authority).appendPath("cover").appendPath(coverId).apply {
                if (size != SMALL) appendPath(size.toString())
            }.build()
    }
}
