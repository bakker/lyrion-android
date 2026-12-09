package io.github.bakker.lyrion.app.ui

import io.github.bakker.lyrion.core.offline.DownloadEstimate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SaveQueueTextTest {
    private fun info(e: DownloadEstimate?, overMobile: Boolean = false, free: Long? = null) =
        SaveQueueInfo(estimate = e, estimating = false, overMobile = overMobile, freeBytes = free)

    @Test fun summarisesSizeAndNetwork() {
        assertEquals(
            "503 tracks, about 9.1 GB. On Wi-Fi only.",
            SaveQueueText.summary(info(DownloadEstimate(503, 0, 9_800_000_000, 0))),
        )
    }

    @Test fun mentionsWhatIsAlreadyThereAndWhatIsLeftOut() {
        assertEquals(
            "10 tracks, about 50 MB to download (4 already on this phone). 2 radio or online entries are left out.",
            SaveQueueText.summary(info(DownloadEstimate(10, 4, 50L shl 20, 2), overMobile = true)),
        )
        assertEquals("3 tracks, all already on this phone.", SaveQueueText.summary(info(DownloadEstimate(3, 3, 0, 0))))
    }

    @Test fun whileWorkingItOut() {
        assertEquals("Working out the size…", SaveQueueText.summary(SaveQueueInfo()))
        assertEquals("The size could not be worked out.", SaveQueueText.summary(info(null)))
    }

    @Test fun warnsWhenItDoesNotFit() {
        assertEquals("Only 1.0 GB free on this phone.", SaveQueueText.spaceWarning(info(DownloadEstimate(1, 0, 2L shl 30, 0), free = 1L shl 30)))
        assertNull(SaveQueueText.spaceWarning(info(DownloadEstimate(1, 0, 1, 0), free = 1L shl 30)))
    }
}
