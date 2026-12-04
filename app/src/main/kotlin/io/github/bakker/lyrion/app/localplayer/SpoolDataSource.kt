/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.localplayer

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import io.github.bakker.lyrion.core.stream.StreamDownload

/**
 * Lets ExoPlayer read a stream from storage while [download] is still fetching it. Reads wait for
 * data that hasn't arrived yet, so ExoPlayer sees one ordinary, slow-starting stream.
 */
@UnstableApi
class SpoolDataSource(
    private val download: StreamDownload,
    private val uri: Uri,
) : BaseDataSource(false) {
    private var position = 0L
    private var remaining = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        position = dataSpec.position
        remaining = dataSpec.length
        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val want = if (remaining == C.LENGTH_UNSET.toLong()) length else minOf(length.toLong(), remaining).toInt()
        val n = download.spool.read(position, buffer, offset, want)
        if (n < 0) return C.RESULT_END_OF_INPUT
        position += n
        if (remaining != C.LENGTH_UNSET.toLong()) remaining -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri = uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        download.responseHeaders?.toMultimap() ?: emptyMap()

    override fun close() {
        if (opened) {
            opened = false
            transferEnded()
        }
    }
}
