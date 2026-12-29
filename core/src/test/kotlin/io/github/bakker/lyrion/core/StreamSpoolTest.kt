package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.stream.NetworkProfile
import io.github.bakker.lyrion.core.stream.NetworkSimulator
import io.github.bakker.lyrion.core.stream.StreamDownload
import io.github.bakker.lyrion.core.stream.StreamSpool
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.Request
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class StreamSpoolTest {
    private val dir: File = Files.createTempDirectory("spool").toFile()

    @After
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun bytes(n: Int) = ByteArray(n) { (it * 31 + 7).toByte() }

    private fun readAll(spool: StreamSpool): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(1000)
        var pos = 0L
        while (true) {
            val n = spool.read(pos, buf, 0, buf.size)
            if (n < 0) break
            out.write(buf, 0, n)
            pos += n
        }
        return out.toByteArray()
    }

    @Test
    fun readsBackAcrossSegments() {
        val spool = StreamSpool(File(dir, "a"), segmentSize = 4096)
        val data = bytes(20_000)
        spool.append(data, 0, 7_000)
        spool.append(data, 7_000, 13_000)
        spool.finish()
        assertTrue(spool.isComplete)
        assertArrayEquals(data, readAll(spool))
    }

    @Test
    fun readerWaitsForWriter() {
        val spool = StreamSpool(File(dir, "b"), segmentSize = 4096)
        val data = bytes(50_000)
        val writer = thread {
            var off = 0
            while (off < data.size) {
                val n = minOf(3_000, data.size - off)
                spool.append(data, off, n)
                off += n
                Thread.sleep(2)
            }
            spool.finish()
        }
        assertArrayEquals(data, readAll(spool))
        writer.join()
    }

    @Test
    fun errorComesAfterTheStoredPart() {
        val spool = StreamSpool(File(dir, "c"))
        spool.append(bytes(100))
        spool.finish(IOException("gone"))
        val buf = ByteArray(1000)
        assertEquals(100, spool.read(0, buf, 0, buf.size))
        try {
            spool.read(100, buf, 0, buf.size)
            fail("expected the download's error")
        } catch (e: IOException) {
            assertEquals("gone", e.cause?.message)
        }
    }

    @Test
    fun discardsWhatTheReaderLeftBehind() {
        val spool = StreamSpool(File(dir, "d"), segmentSize = 1000, keepBehind = 2000)
        spool.append(bytes(10_000))
        val buf = ByteArray(1000)
        var pos = 0L
        while (pos < 9_000) pos += spool.read(pos, buf, 0, buf.size)
        assertFalse(File(dir, "d/seg-0").exists())
        assertTrue(File(dir, "d/seg-8").exists())
        try {
            spool.read(0, buf, 0, buf.size)
            fail("expected discarded data to be refused")
        } catch (_: IOException) {
        }
    }

    @Test
    fun writerWaitsWhenFarAhead() {
        val spool = StreamSpool(File(dir, "e"), segmentSize = 1000, maxAhead = 3000)
        val done = CountDownLatch(1)
        thread {
            spool.append(bytes(5000))
            done.countDown()
        }
        assertFalse(done.await(300, TimeUnit.MILLISECONDS))
        val buf = ByteArray(1000)
        var pos = 0L
        while (pos < 2500) pos += spool.read(pos, buf, 0, buf.size)
        assertTrue(done.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun cancelWakesTheReaderAndDeletesFiles() {
        val spool = StreamSpool(File(dir, "f"))
        spool.append(bytes(10))
        val failed = CountDownLatch(1)
        thread {
            try {
                spool.read(10, ByteArray(10), 0, 10)
            } catch (_: IOException) {
                failed.countDown()
            }
        }
        Thread.sleep(100)
        spool.cancel()
        assertTrue(failed.await(5, TimeUnit.SECONDS))
        assertFalse(File(dir, "f").exists())
    }

    /** OkHttp waits for a connection in a way that throws InterruptedException, not IOException (#43). */
    @Test
    fun cancelWhileConnectingDoesNotCrash() {
        val connecting = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor {
            connecting.countDown()
            CountDownLatch(1).await()
            throw IOException("never reached")
        }.build()
        val crash = AtomicReference<Throwable>()
        val ended = CountDownLatch(1)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> crash.set(e) }
        try {
            val download = StreamDownload(
                client,
                "http://localhost/",
                emptyMap(),
                File(dir, "connecting"),
                onComplete = { ended.countDown() },
                onFailed = { ended.countDown() },
            ).start()
            assertTrue(connecting.await(5, TimeUnit.SECONDS))
            val worker = Thread.getAllStackTraces().keys.single { it.name == "stream-download" }
            download.cancel()
            worker.join(5_000)
            assertFalse(worker.isAlive)
            assertNull("the download thread crashed", crash.get())
            assertEquals("a cancelled download reports nothing", 1, ended.count)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
    }

    @Test
    fun downloadsAWholeStreamWithoutAReader() {
        MockWebServer().use { server ->
            val data = bytes(300_000)
            server.enqueue(MockResponse().setBody(Buffer().write(data)))
            val done = CountDownLatch(1)
            var counted = 0
            val download = StreamDownload(
                OkHttpClient(),
                server.url("/stream.mp3?player=x").toString(),
                mapOf("Icy-MetaData" to "0"),
                File(dir, "g"),
                onBytes = { counted += it },
                onComplete = { done.countDown() },
            ).start()
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertEquals(data.size, counted)
            assertEquals("0", server.takeRequest().getHeader("Icy-MetaData"))
            assertArrayEquals(data, readAll(download.spool))
        }
    }

    @Test
    fun aBrokenDownloadReportsFailure() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setBody(Buffer().write(bytes(100_000)))
                    .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY),
            )
            val failed = CountDownLatch(1)
            StreamDownload(
                OkHttpClient(),
                server.url("/stream.mp3").toString(),
                emptyMap(),
                File(dir, "h"),
                onFailed = { failed.countDown() },
            ).start()
            assertTrue(failed.await(10, TimeUnit.SECONDS))
        }
    }

    @Test
    fun simulatedDropBreaksOpenStreams() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(Buffer().write(bytes(200_000))))
            val simulator = NetworkSimulator().apply { profile = NetworkProfile.Poor }
            val client = OkHttpClient.Builder().addInterceptor(simulator.interceptor).build()
            val failed = CountDownLatch(1)
            var counted = 0
            StreamDownload(
                client,
                server.url("/stream.mp3").toString(),
                emptyMap(),
                File(dir, "i"),
                onBytes = { counted += it },
                onFailed = { failed.countDown() },
            ).start()
            Thread.sleep(1_500)
            // 160 kbps is 20 kB a second: far from done after the 0.8 s latency and a bit.
            assertTrue("throttled to $counted bytes", counted in 1..40_000)
            simulator.dropNow()
            assertTrue(failed.await(5, TimeUnit.SECONDS))
        }
    }

    /** Serves [data] at /file with Range support, and [data] cut off after [cutAt] bytes at /stream. */
    private fun rangeServer(data: ByteArray, cutAt: Int, file: ByteArray = data) = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/stream" -> MockResponse()
                    .setBody(Buffer().write(data, 0, cutAt))
                    .setHeader("Content-Length", data.size)
                    .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
                else -> {
                    val from = request.getHeader("Range")!!.removePrefix("bytes=").removeSuffix("-").toInt()
                    MockResponse().setResponseCode(206).setBody(Buffer().write(file, from, file.size - from))
                }
            }
        }
    }

    @Test
    fun aBrokenDownloadResumesFromTheFile() {
        val data = bytes(400_000)
        rangeServer(data, cutAt = 150_000).use { server ->
            val done = CountDownLatch(1)
            var counted = 0
            val download = StreamDownload(
                OkHttpClient(),
                server.url("/stream").toString(),
                emptyMap(),
                File(dir, "j"),
                onBytes = { counted += it },
                onComplete = { done.countDown() },
                resumeFrom = { Request.Builder().url(server.url("/file")) },
                retryPauses = listOf(10),
            ).start()
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertEquals(1, download.resumes)
            assertEquals(data.size, counted)
            assertArrayEquals(data, readAll(download.spool))
        }
    }

    @Test
    fun differentAudioIsNotResumed() {
        val data = bytes(400_000)
        val other = ByteArray(400_000) { 1 }
        rangeServer(data, cutAt = 150_000, file = other).use { server ->
            val failed = CountDownLatch(1)
            StreamDownload(
                OkHttpClient(),
                server.url("/stream").toString(),
                emptyMap(),
                File(dir, "k"),
                onFailed = { failed.countDown() },
                resumeFrom = { Request.Builder().url(server.url("/file")) },
                retryPauses = listOf(10),
            ).start()
            assertTrue(failed.await(10, TimeUnit.SECONDS))
        }
    }

    @Test
    fun resumesAfterAnOutage() {
        val data = bytes(300_000)
        rangeServer(data, cutAt = 100_000).use { server ->
            val simulator = NetworkSimulator()
            val client = OkHttpClient.Builder().addInterceptor(simulator.interceptor).build()
            val done = CountDownLatch(1)
            var dropped = false
            val download = StreamDownload(
                client,
                server.url("/stream").toString(),
                emptyMap(),
                File(dir, "l"),
                onComplete = { done.countDown() },
                resumeFrom = {
                    // The first retry runs into a 1 s outage; a later one gets through.
                    if (!dropped) simulator.dropNow(outageSeconds = 1)
                    dropped = true
                    Request.Builder().url(server.url("/file"))
                },
                retryPauses = listOf(300),
            ).start()
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertEquals(1, download.resumes)
            assertArrayEquals(data, readAll(download.spool))
        }
    }

    @Test
    fun parsesPlayingAndNextTrackIds() {
        val json = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"playlist_loop":[{"id":123,"title":"a"},{"id":-9,"remote":1,"title":"radio"}]}""",
        ) as kotlinx.serialization.json.JsonObject
        assertEquals(listOf("123", null), io.github.bakker.lyrion.core.rpc.PlayerControl.parseTrackIds(json))
    }
}
