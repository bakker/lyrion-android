/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.diagnostics

/**
 * Strips personal details from text before it leaves the device.
 * Default policy: IP addresses, host names the user configured, credentials in URLs,
 * MAC addresses and e-mail addresses are replaced with placeholders.
 */
class Redactor(private val secrets: Collection<String> = emptyList()) {
    private val patterns = listOf(
        Regex("""(?<=://)[^/\s:@]+:[^/\s@]+@""") to "<credentials>@",
        Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""") to "<ip>",
        Regex("""\b(?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}\b""") to "<mac>",
        Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""") to "<email>",
        Regex("""\b[a-z0-9-]+(?:\.[a-z0-9-]+)*\.ts\.net\b""", RegexOption.IGNORE_CASE) to "<tailnet-host>",
    )

    fun redact(text: String): String {
        var result = text
        secrets.filter { it.length >= 3 }.sortedByDescending { it.length }.forEach {
            result = result.replace(it, "<redacted>", ignoreCase = true)
        }
        for ((regex, replacement) in patterns) result = regex.replace(result, replacement)
        return result
    }
}
