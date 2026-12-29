package io.github.bakker.lyrion.core

import io.github.bakker.lyrion.core.library.LibraryCache
import io.github.bakker.lyrion.core.rpc.LibraryItem
import io.github.bakker.lyrion.core.rpc.LibraryKind
import io.github.bakker.lyrion.core.rpc.TrackLinks
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryCacheTest {
    private val dir = Files.createTempDirectory("library").toFile()
    private val items = listOf(
        LibraryItem(LibraryKind.Album, "12", "Kind of Blue", "Miles Davis", artworkId = "ab12"),
        LibraryItem(LibraryKind.Track, "7", "So What", duration = 562.5, trackNumber = 1, disc = 2, rating = 80, links = TrackLinks("5", "Miles Davis", "12", null)),
        LibraryItem(LibraryKind.Work, "3", "Goldberg \"Variations\"", composerId = "44"),
        LibraryItem(LibraryKind.Album, "13", "Bach: Cantatas", service = "spotify", discCount = 3, groupCount = 4, contiguousGroups = false, ofWork = true),
    )

    @Test
    fun roundTrips() {
        val cache = LibraryCache(dir)
        assertNull(cache.get("albums"))
        assertTrue(cache.put("albums", items))
        assertEquals(items, LibraryCache(dir).get("albums"))
    }

    @Test
    fun reportsWhetherAListChanged() {
        val cache = LibraryCache(dir)
        assertTrue(cache.put("a", items))
        assertFalse(cache.put("a", items))
        assertTrue(cache.put("a", items.take(1)))
    }

    @Test
    fun aRescanClearsEverything() {
        val cache = LibraryCache(dir)
        assertFalse(cache.checkScan(100))
        cache.put("a", items)
        assertFalse(cache.checkScan(100))
        assertEquals(items, cache.get("a"))
        assertTrue(cache.checkScan(200))
        assertNull(cache.get("a"))
    }

    @Test
    fun aDamagedFileIsIgnored() {
        val cache = LibraryCache(dir)
        cache.put("a", items)
        dir.listFiles()!!.filter { it.name.endsWith(".json") }.forEach { it.writeText("{nonsense") }
        assertNull(cache.get("a"))
    }
}
