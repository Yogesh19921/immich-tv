package app.immichtv.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale

class StorageTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun sizesAreWrittenInTheLargestUnitThatKeepsThemReadable() {
        val us = Locale.US

        assertEquals("0 B", ByteFormat.format(0, us))
        assertEquals("512 B", ByteFormat.format(512, us))
        assertEquals("1023 B", ByteFormat.format(1023, us))
        assertEquals("1.0 KB", ByteFormat.format(1024, us))
        assertEquals("1.5 KB", ByteFormat.format(1536, us))
        assertEquals("98.7 MB", ByteFormat.format((98.7 * 1024 * 1024).toLong(), us))
        assertEquals("1.2 GB", ByteFormat.format((1.2 * 1024 * 1024 * 1024).toLong(), us))
    }

    @Test
    fun aSizeThatRoundsUpToTheNextUnitIsWrittenInIt() {
        assertEquals("1.0 MB", ByteFormat.format(1024L * 1024 - 1, Locale.US))
        assertEquals("1.0 GB", ByteFormat.format(1024L * 1024 * 1024 - 1, Locale.US))
    }

    @Test
    fun theDecimalSeparatorFollowsTheLocale() {
        assertEquals("1,5 KB", ByteFormat.format(1536, Locale.GERMANY))
    }

    @Test
    fun aNegativeSizeIsShownAsZero() {
        assertEquals("0 B", ByteFormat.format(-5, Locale.US))
    }

    @Test
    fun aCacheFolderIsMeasuredWithEverythingInsideIt() {
        val cache = folder.newFolder("cache")
        File(cache, "a.0").writeBytes(ByteArray(100))
        File(cache, "nested").mkdirs()
        File(cache, "nested/b.0").writeBytes(ByteArray(250))

        assertEquals(350, CacheFiles.sizeOf(cache))
    }

    @Test
    fun aMissingCacheFolderIsEmpty() {
        assertEquals(0, CacheFiles.sizeOf(File(folder.root, "never-created")))
    }

    @Test
    fun clearingAFolderKeepsTheFolderButNotItsContents() {
        val cache = folder.newFolder("cache")
        File(cache, "journal").writeText("x")
        File(cache, "nested").mkdirs()
        File(cache, "nested/b.0").writeBytes(ByteArray(10))

        CacheFiles.deleteContents(cache)

        assertTrue(cache.isDirectory)
        assertEquals(0, cache.listFiles()?.size)
        CacheFiles.deleteContents(File(folder.root, "never-created"))
        assertFalse(File(folder.root, "never-created").exists())
    }

    @Test
    fun theSlideshowCacheFolderIsTheOneGlideIsConfiguredWith() {
        val networking = File("src/main/kotlin/app/immichtv/slideshow/SlideshowNetworking.kt").readText()

        assertTrue(
            "SlideshowNetworking gives Glide's disk cache another folder: update AndroidImageCaches.SLIDESHOW_CACHE_DIR",
            networking.contains("DISK_CACHE_DIR = \"${AndroidImageCaches.SLIDESHOW_CACHE_DIR}\""),
        )
    }
}
