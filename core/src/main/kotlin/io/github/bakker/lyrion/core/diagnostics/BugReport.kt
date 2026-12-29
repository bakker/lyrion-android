/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.diagnostics

import java.net.URLEncoder

/** Facts about the environment, collected by the app and shown to the user before sending. */
data class EnvironmentInfo(
    val appVersion: String,
    val buildType: String,
    val androidVersion: String,
    val device: String,
    val serverVersion: String? = null,
    val playerModels: List<String> = emptyList(),
    val connection: String? = null,
    /** Where the build came from, e.g. "CI run #57, commit ab12cd3…", or null for a local build. */
    val build: String? = null,
)

/**
 * A bug report the user reviews and edits before it is sent.
 * Nothing is sent automatically: the app turns it into a prefilled GitHub issue or an e-mail/share.
 */
data class BugReport(
    val title: String,
    val description: String,
    val environment: EnvironmentInfo,
    val log: List<String> = emptyList(),
    val crash: String? = null,
    /** How many screenshots the user added. The pictures themselves travel outside the text. */
    val screenshots: Int = 0,
) {
    /**
     * [screenshotsAttached] is true when the pictures go along with the text (share, e-mail). A
     * GitHub link can't carry them, so there the user gets a note on where to add them; it is an
     * HTML comment, which doesn't show in the issue.
     */
    fun toMarkdown(
        redactor: Redactor = Redactor(),
        maxLogLines: Int = 200,
        screenshotsAttached: Boolean = true,
    ): String = buildString {
        appendLine("### What happened")
        appendLine(description.ifBlank { "_No description given._" })
        if (screenshots > 0) {
            val count = if (screenshots == 1) "1 screenshot" else "$screenshots screenshots"
            appendLine()
            appendLine("### Screenshots")
            appendLine(if (screenshotsAttached) "_$count attached._" else "<!-- Add your $count here, with the attach button below. -->")
        }
        appendLine()
        appendLine("### Environment")
        with(environment) {
            appendLine("- App: $appVersion ($buildType)")
            if (build != null) appendLine("- Build: $build")
            appendLine("- Android: $androidVersion")
            appendLine("- Device: $device")
            appendLine("- LMS: ${serverVersion ?: "not connected"}")
            if (playerModels.isNotEmpty()) appendLine("- Players: ${playerModels.joinToString()}")
            if (connection != null) appendLine("- Connection: $connection")
        }
        if (crash != null) {
            appendLine()
            appendLine("### Crash")
            appendLine("```")
            appendLine(redactor.redact(crash).trimEnd())
            appendLine("```")
        }
        if (log.isNotEmpty()) {
            appendLine()
            appendLine("<details><summary>App log (last ${minOf(log.size, maxLogLines)} lines)</summary>")
            appendLine()
            appendLine("```")
            log.takeLast(maxLogLines).forEach { appendLine(redactor.redact(it)) }
            appendLine("```")
            appendLine("</details>")
        }
    }

    /**
     * A URL that opens GitHub's "new issue" form prefilled with this report.
     * GitHub rejects very long URLs, so the body is trimmed (oldest log lines first) to [maxUrlLength].
     * Returns the URL and whether anything had to be cut.
     */
    fun gitHubIssueUrl(
        repo: String,
        redactor: Redactor = Redactor(),
        labels: List<String> = listOf("bug"),
        maxUrlLength: Int = 7500,
    ): Pair<String, Boolean> {
        fun build(body: String): String {
            val q = listOf(
                "title" to redactor.redact(title),
                "body" to body,
                "labels" to labels.joinToString(","),
            ).joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, Charsets.UTF_8).replace("+", "%20") }
            return "https://github.com/$repo/issues/new?$q"
        }

        var logLines = log.size
        var url = build(copy(log = log.takeLast(logLines)).toMarkdown(redactor, logLines, screenshotsAttached = false))
        while (url.length > maxUrlLength && logLines > 0) {
            logLines = if (logLines > 20) logLines * 2 / 3 else logLines - 5
            logLines = logLines.coerceAtLeast(0)
            url = build(copy(log = log.takeLast(logLines)).toMarkdown(redactor, logLines, screenshotsAttached = false))
        }
        if (url.length > maxUrlLength) {
            // Still too long (huge crash or description): cut the crash text too.
            val shortCrash = crash?.take(1500)?.plus("\n… (truncated)")
            url = build(copy(log = emptyList(), crash = shortCrash).toMarkdown(redactor, 0, screenshotsAttached = false))
        }
        return url to (logLines < log.size || url.length > maxUrlLength)
    }
}
