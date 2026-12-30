package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.diagnostics.BugReport
import io.github.bakker.lyrion.core.diagnostics.CrashStore
import io.github.bakker.lyrion.core.diagnostics.EnvironmentInfo
import io.github.bakker.lyrion.core.diagnostics.LogBuffer
import io.github.bakker.lyrion.core.diagnostics.Redactor
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BugReportTest {
    private val env = EnvironmentInfo("0.1.0", "beta", "Android 16 (API 36)", "Pixel 9", "9.0.3", listOf("squeezelite"), "Wi-Fi")

    @Test
    fun redactorRemovesPersonalDetails() {
        val r = Redactor(secrets = listOf("m910q"))
        val out = r.redact("GET http://bart:secret@192.168.1.20:9000/ from aa:bb:cc:dd:ee:ff host M910Q.tail1234.ts.net me@example.com")
        assertFalse(out.contains("192.168"))
        assertFalse(out.contains("secret"))
        assertFalse(out.contains("aa:bb"))
        assertFalse(out.contains("example.com"))
        assertFalse(out.lowercase().contains("m910q"))
        assertTrue(out.contains("<ip>"))
    }

    @Test
    fun markdownContainsEnvironmentAndRedactedLog() {
        val report = BugReport("Crash on connect", "It crashed", env, log = listOf("I/Net: connecting to 10.1.2.3"))
        val md = report.toMarkdown()
        assertTrue(md.contains("- LMS: 9.0.3"))
        assertTrue(md.contains("connecting to <ip>"))
    }

    @Test
    fun markdownShowsBuildIdentityUnredacted() {
        val build = "CI run #57, commit [ab12cd3](https://github.com/bakker/Lyrion-android/commit/ab12cd3456789)"
        val md = BugReport("t", "d", env.copy(build = build)).toMarkdown()
        assertTrue(md.contains("- Build: $build"))
    }

    @Test
    fun issueUrlIsPrefilledAndTrimmedToLimit() {
        val log = (1..2000).map { "I/Tag: line $it with some padding text to make it long" }
        val (url, trimmed) = BugReport("Title", "desc", env, log).gitHubIssueUrl("bakker/Lyrion-android")
        assertTrue(url.startsWith("https://github.com/bakker/Lyrion-android/issues/new?title=Title&body="))
        assertTrue(url.length <= 7500)
        assertTrue(trimmed)
        assertTrue(url.contains("line%202000")) // newest lines are kept
    }

    @Test
    fun screenshotsAreMentionedOnlyWhenAdded() {
        assertFalse(BugReport("t", "d", env).toMarkdown().contains("Screenshots"))
        val report = BugReport("t", "d", env, screenshots = 2)
        assertTrue(report.toMarkdown().contains("_2 screenshots attached._"))
        // A link can't carry pictures: the issue must not claim that they are attached.
        val url = report.gitHubIssueUrl("bakker/Lyrion-android").first
        assertFalse(url.contains("attached"))
        assertTrue(url.contains("Add%20your%202%20screenshots%20here"))
    }

    @Test
    fun crashStoreRoundTrip() {
        val dir = Files.createTempDirectory("crash").toFile()
        val store = CrashStore(dir)
        assertNull(store.pending())
        val log = LogBuffer(3).apply { (1..5).forEach { i("T", "msg $it") } }
        assertEquals(3, log.snapshot().size)
        store.record("main", IllegalStateException("boom"), log)
        val text = store.pending()!!
        assertTrue(text.contains("IllegalStateException: boom"))
        assertTrue(text.contains("msg 5"))
        store.clear()
        assertNull(store.pending())
    }
}
