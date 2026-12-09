/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app

import android.content.Context
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import io.github.bakker.lyrion.core.model.ServerConfig
import okio.Path.Companion.toOkioPath

/**
 * Covers are kept on disk (up to 250 MB) under a key that does not depend on the route to the
 * server. At home the app talks to the server directly, away it may go through the built-in
 * Tailscale forwarder on 127.0.0.1: both are the same cover, so they share one cached copy, and
 * covers show from the cache when the server is slow or out of reach.
 */
object CoverCache {
    private const val MAX_BYTES = 250L * 1024 * 1024

    fun imageLoader(context: Context, server: () -> ServerConfig?): ImageLoader =
        ImageLoader.Builder(context)
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("covers").toOkioPath())
                    .maxSizeBytes(MAX_BYTES)
                    .build()
            }
            .components { add(KeyInterceptor(server)) }
            .build()

    /** The disk key for [url]: the saved server plus the path, or null to keep Coil's own key. */
    fun key(url: String, server: ServerConfig?): String? {
        if (server == null || !url.startsWith("http")) return null
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val path = uri.rawPath ?: return null
        if (!path.contains("/music/") && !path.contains("imageproxy")) return null
        val query = uri.rawQuery?.let { "?$it" } ?: ""
        return "lms://${server.host}:${server.port}$path$query"
    }

    private class KeyInterceptor(private val server: () -> ServerConfig?) : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val request = chain.request
            if (request.diskCacheKey != null) return chain.proceed()
            val url = request.data as? String ?: return chain.proceed()
            val key = key(url, server()) ?: return chain.proceed()
            return chain.withRequest(request.newBuilder().diskCacheKey(key).build()).proceed()
        }
    }
}
