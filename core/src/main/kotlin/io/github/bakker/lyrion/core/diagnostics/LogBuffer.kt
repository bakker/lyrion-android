/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.diagnostics

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * In-memory ring buffer of the app's own log lines, attached to bug reports on request.
 * It never reads other apps' logs.
 */
class LogBuffer(private val capacity: Int = 500) {
    private val lines = ArrayDeque<String>(capacity)
    private val timeFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS")

    @Synchronized
    fun log(level: Char, tag: String, message: String, error: Throwable? = null) {
        val line = buildString {
            append(LocalDateTime.now().format(timeFormat)).append(' ')
            append(level).append('/').append(tag).append(": ").append(message)
            if (error != null) append('\n').append(error.stackTraceToString().take(4000))
        }
        if (lines.size == capacity) lines.removeFirst()
        lines.addLast(line)
    }

    fun d(tag: String, message: String) = log('D', tag, message)
    fun i(tag: String, message: String) = log('I', tag, message)
    fun w(tag: String, message: String, error: Throwable? = null) = log('W', tag, message, error)
    fun e(tag: String, message: String, error: Throwable? = null) = log('E', tag, message, error)

    @Synchronized
    fun snapshot(): List<String> = lines.toList()

    @Synchronized
    fun clear() = lines.clear()
}
