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
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import io.github.bakker.lyrion.app.LyrionApp
import io.github.bakker.lyrion.core.rpc.Library
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Serves album covers to Android Auto, which only loads artwork from content:// URIs: browse
 * items, and the now-playing cover on its media card.
 *
 * Only LMS cover ids are accepted (content://<authority>/cover/<id>, or .../cover/<id>/<size>
 * with size [SMALL] or [LARGE]); the image is fetched from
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
        if (segments.firstOrNull() != "cover" || id == null || !COVER_ID.matches(id)) throw FileNotFoundException(uri.toString())
        val size = segments.getOrNull(2)?.toIntOrNull() ?: SMALL
        if (size != SMALL && size != LARGE) throw FileNotFoundException(uri.toString())
        val context = context ?: throw FileNotFoundException(uri.toString())
        val app = context.applicationContext as LyrionApp
        // Downloaded music has its covers on the phone: works with no server at all.
        app.offline.coverFile(id).takeIf { it.exists() }?.let {
            return ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        val saved = app.settings.server ?: throw FileNotFoundException("No server")
        // Binder thread: may block. Through the built-in Tailscale when the app goes that way.
        val config = try {
            app.remote.endpointBlocking(saved)
        } catch (e: IOException) {
            throw FileNotFoundException(e.message)
        }

        val dir = File(context.cacheDir, "car-artwork").apply { mkdirs() }
        val name = if (size == SMALL) id else "$id-$size"
        val file = File(dir, "$name.jpg")
        if (!file.exists() || System.currentTimeMillis() - file.lastModified() > MAX_AGE_MS) {
            val request = Request.Builder().url(Library.coverUrl(config, id, size)).apply {
                val user = config.username
                if (!user.isNullOrEmpty()) header("Authorization", Credentials.basic(user, config.password.orEmpty()))
            }.build()
            try {
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw FileNotFoundException("HTTP ${response.code}")
                    val tmp = File(dir, "$name.tmp")
                    tmp.outputStream().use { out -> response.body.byteStream().copyTo(out) }
                    tmp.renameTo(file)
                }
            } catch (e: IOException) {
                if (!file.exists()) throw FileNotFoundException(e.message)
            }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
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

        fun uri(authority: String, coverId: String, size: Int = SMALL): Uri =
            Uri.Builder().scheme("content").authority(authority).appendPath("cover").appendPath(coverId).apply {
                if (size != SMALL) appendPath(size.toString())
            }.build()
    }
}
