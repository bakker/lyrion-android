package io.github.bakker.lyrion.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class ReportScreenshotsTest {
    private val context = RuntimeEnvironment.getApplication()
    private val screenshots = ReportScreenshots(context)

    @Test
    fun pickedPictureBecomesAJpegThatCanBeShared() = runBlocking {
        val png = File(context.filesDir, "picked.png")
        png.outputStream().use { Bitmap.createBitmap(120, 260, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val copy = screenshots.import(png.toUri())!!
        val bitmap = BitmapFactory.decodeFile(copy.path)
        assertEquals(120 to 260, bitmap.width to bitmap.height)
        // Fails when res/xml/report_paths.xml doesn't cover the folder.
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.reports", copy)
        assertEquals("content", uri.scheme)
    }

    @Test
    fun unreadablePictureIsRefused() = runBlocking {
        assertNull(screenshots.import(File(context.filesDir, "gone.png").toUri()))
    }

    @Test
    fun onlyOldCopiesAreDeleted() {
        val dir = File(context.cacheDir, ReportScreenshots.DIR).apply { mkdirs() }
        val old = File(dir, "old.jpg").apply { writeText("x"); setLastModified(System.currentTimeMillis() - 48 * 3_600_000L) }
        val recent = File(dir, "recent.jpg").apply { writeText("x") }
        screenshots.deleteOld()
        assertFalse(old.exists())
        assertTrue(recent.exists())
    }

    @Test
    fun largePicturesAreScaledDown() {
        assertEquals(1, ReportScreenshots.sampleSize(1440, 3088))
        assertEquals(2, ReportScreenshots.sampleSize(1440, 12000))
    }
}
