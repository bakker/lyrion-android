/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.diagnostics

import java.io.File

/**
 * Records an uncaught crash to a file so the app can offer to report it on the next start.
 * Nothing is uploaded: the user decides whether to turn it into a bug report.
 */
class CrashStore(private val directory: File) {
    private val file get() = File(directory, "last-crash.txt")

    /** Installs a handler that saves the crash, then hands over to the previous handler. */
    fun install(log: LogBuffer? = null) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { record(thread.name, error, log) }
            previous?.uncaughtException(thread, error)
        }
    }

    fun record(threadName: String, error: Throwable, log: LogBuffer? = null) {
        directory.mkdirs()
        val text = buildString {
            appendLine("Thread: $threadName")
            appendLine(error.stackTraceToString())
            val lines = log?.snapshot().orEmpty().takeLast(100)
            if (lines.isNotEmpty()) {
                appendLine("--- log ---")
                lines.forEach { appendLine(it) }
            }
        }
        file.writeText(text)
    }

    fun pending(): String? = file.takeIf { it.exists() }?.readText()

    fun clear() {
        file.delete()
    }
}
