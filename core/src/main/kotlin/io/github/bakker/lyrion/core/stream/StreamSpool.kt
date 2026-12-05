/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.stream

import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * One audio stream, written to storage as fast as the network delivers it and read back by the
 * player at its own pace. The download no longer waits for the player, so a whole track is on the
 * phone long before it ends, and a network gap only matters once the player catches up.
 *
 * Data is kept in segment files. Segments the reader left more than [keepBehind] bytes behind are
 * deleted, so an endless stream (radio) does not fill the phone. The writer waits when it is
 * [maxAhead] bytes ahead of the reader.
 */
class StreamSpool(
    private val dir: File,
    private val segmentSize: Long = 8L * 1024 * 1024,
    private val keepBehind: Long = 32L * 1024 * 1024,
    private val maxAhead: Long = 1024L * 1024 * 1024,
) {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()

    private var written = 0L
    private var readPosition = 0L
    private var firstSegment = 0L
    private var finished = false
    private var failure: IOException? = null
    private var cancelled = false

    private var writeSegment = -1L
    private var writeFile: RandomAccessFile? = null

    init {
        dir.mkdirs()
    }

    /** Bytes received so far. */
    val bytesWritten: Long get() = lock.withLock { written }

    /** True once the whole stream is stored. */
    val isComplete: Boolean get() = lock.withLock { finished && failure == null }

    /** Stores [len] bytes; waits while the reader is far behind. */
    fun append(buffer: ByteArray, offset: Int = 0, len: Int = buffer.size) {
        var off = offset
        var left = len
        while (left > 0) {
            lock.withLock {
                while (!cancelled && written - readPosition >= maxAhead) await()
                if (cancelled) throw InterruptedIOException("Stream cancelled")
            }
            val segment = written / segmentSize
            val room = ((segment + 1) * segmentSize - written).toInt()
            val n = minOf(left, room)
            fileForWriting(segment).write(buffer, off, n)
            lock.withLock {
                written += n
                changed.signalAll()
            }
            off += n
            left -= n
        }
    }

    /** The stream ended, normally or with [error]. Readers get the rest, then the end or the error. */
    fun finish(error: IOException? = null) {
        lock.withLock {
            finished = true
            failure = error
            changed.signalAll()
        }
        closeWriteFile()
    }

    /**
     * Reads at [position], waiting until data arrives. Returns -1 at the end of a complete stream,
     * throws the download's error once the stored part has been read.
     */
    fun read(position: Long, buffer: ByteArray, offset: Int, len: Int): Int {
        if (len == 0) return 0
        val available: Long
        lock.withLock {
            if (position < firstSegment * segmentSize) throw IOException("Position $position was already discarded")
            if (position > readPosition) readPosition = position
            changed.signalAll()
            while (!cancelled && position >= written && !finished) await()
            if (cancelled) throw InterruptedIOException("Stream cancelled")
            if (position >= written) {
                failure?.let { throw IOException("Stream broke after $written bytes", it) }
                return -1
            }
            available = written - position
        }
        val segment = position / segmentSize
        val inSegment = position - segment * segmentSize
        val n = minOf(len.toLong(), available, segmentSize - inSegment).toInt()
        RandomAccessFile(segmentFile(segment), "r").use { file ->
            file.seek(inSegment)
            file.readFully(buffer, offset, n)
        }
        lock.withLock {
            val end = position + n
            if (end > readPosition) readPosition = end
            changed.signalAll()
        }
        trim()
        return n
    }

    /**
     * Reads stored bytes without moving the reader on, to compare a resumed download with what
     * arrived before. Returns false when that part is no longer stored.
     */
    fun peek(position: Long, buffer: ByteArray, len: Int): Boolean {
        lock.withLock {
            if (position < firstSegment * segmentSize || position + len > written) return false
        }
        var done = 0
        while (done < len) {
            val pos = position + done
            val segment = pos / segmentSize
            val inSegment = pos - segment * segmentSize
            val n = minOf((len - done).toLong(), segmentSize - inSegment).toInt()
            try {
                RandomAccessFile(segmentFile(segment), "r").use { file ->
                    file.seek(inSegment)
                    file.readFully(buffer, done, n)
                }
            } catch (_: IOException) {
                return false
            }
            done += n
        }
        return true
    }

    /** Stops the download and any waiting reader, and deletes the files. */
    fun cancel() {
        lock.withLock {
            cancelled = true
            changed.signalAll()
        }
        // The writer closes its own file when it notices; deleting open files is fine on Android.
        dir.deleteRecursively()
    }

    /** Waits for a change; the player's loader thread is interrupted when ExoPlayer cancels a load. */
    private fun await() {
        try {
            changed.await(1, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Interrupted while waiting for the stream")
        }
    }

    private fun trim() {
        val drop = lock.withLock {
            val keepFrom = (readPosition - keepBehind).coerceAtLeast(0) / segmentSize
            // Never delete the segment the writer is still filling.
            val upTo = minOf(keepFrom, written / segmentSize)
            if (upTo <= firstSegment) return
            (firstSegment until upTo).also { firstSegment = upTo }
        }
        drop.forEach { segmentFile(it).delete() }
    }

    private fun fileForWriting(segment: Long): RandomAccessFile {
        if (segment != writeSegment) {
            closeWriteFile()
            writeFile = RandomAccessFile(segmentFile(segment), "rw").also { it.seek(it.length()) }
            writeSegment = segment
        }
        return writeFile!!
    }

    private fun closeWriteFile() {
        runCatching { writeFile?.close() }
        writeFile = null
        writeSegment = -1
    }

    private fun segmentFile(segment: Long) = File(dir, "seg-$segment")
}
