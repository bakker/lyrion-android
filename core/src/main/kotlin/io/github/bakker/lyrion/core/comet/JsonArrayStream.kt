/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.comet

/**
 * Splits a character stream that carries back-to-back JSON arrays ("[...][...]"), as LMS sends on
 * its streaming Comet connection, into one string per complete top-level array. Chunks may end
 * anywhere, including inside a string or an escape sequence.
 */
class JsonArrayStream {
    private val current = StringBuilder()
    private var depth = 0
    private var inString = false
    private var escaped = false

    /** Feeds [length] chars from [chars] and returns the arrays that became complete. */
    fun feed(chars: CharArray, length: Int = chars.size): List<String> {
        val done = mutableListOf<String>()
        for (i in 0 until length) {
            val c = chars[i]
            if (depth == 0) {
                // Between messages only an opening bracket matters; whitespace and chunk noise are skipped.
                if (c == '[') {
                    depth = 1
                    current.append(c)
                }
                continue
            }
            current.append(c)
            when {
                escaped -> escaped = false
                inString && c == '\\' -> escaped = true
                c == '"' -> inString = !inString
                inString -> Unit
                c == '[' || c == '{' -> depth++
                c == ']' || c == '}' -> {
                    depth--
                    if (depth == 0) {
                        done += current.toString()
                        current.clear()
                    }
                }
            }
        }
        return done
    }

    fun feed(text: String): List<String> = feed(text.toCharArray())
}
