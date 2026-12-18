package io.github.bakker.lyrion.app.playback

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkCompleteTest {
    private fun file(vararg bytes: Int) =
        File.createTempFile("cover", ".jpg").apply { deleteOnExit(); writeBytes(ByteArray(bytes.size) { bytes[it].toByte() }) }

    private val jpegStart = intArrayOf(0xFF, 0xD8, 0xFF, 0xE0) + IntArray(200) { 0x11 }

    @Test fun wholeJpeg() = assertTrue(ArtworkProvider.isCompleteImage(file(*jpegStart, 0xFF, 0xD9)))

    @Test fun wholeJpegWithPadding() = assertTrue(ArtworkProvider.isCompleteImage(file(*jpegStart, 0xFF, 0xD9, 0, 0)))

    @Test fun jpegCutOff() = assertFalse(ArtworkProvider.isCompleteImage(file(*jpegStart)))

    @Test fun pngCutOff() {
        val png = intArrayOf(0x89, 'P'.code, 'N'.code, 'G'.code) + IntArray(100) { 7 }
        assertFalse(ArtworkProvider.isCompleteImage(file(*png)))
        assertTrue(ArtworkProvider.isCompleteImage(file(*png, *"IEND".map { it.code }.toIntArray(), 0xAE, 0x42, 0x60, 0x82)))
    }

    @Test fun empty() = assertFalse(ArtworkProvider.isCompleteImage(file()))
}
