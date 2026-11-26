package app.immichtv.core.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AssetSourceMutationTest {

    private fun items(vararg ids: String) = ids.map { AssetItem(it, isVideo = false) }

    @Test
    fun staticSourcePatchAndRemove() = runTest {
        val source = StaticAssetSource("s", items("a", "b", "c"))

        source.patch(setOf("b")) { it.copy(isFavorite = true) }
        assertEquals(listOf(false, true, false), (0..2).map { source.snapshot.value.itemAt(it)?.isFavorite })

        source.remove(setOf("a", "c"))
        assertEquals(1, source.snapshot.value.total)
        assertEquals("b", source.snapshot.value.itemAt(0)?.id)
    }

    @Test
    fun pagedSourceKeepsPagingStateWhenMutated() = runTest {
        val source = PagedAssetSource("p", this) { page ->
            AssetPage(items("p$page-0", "p$page-1"), hasNext = page < 2)
        }
        source.refresh()
        assertTrue(source.snapshot.value.hasMore)

        source.remove(setOf("p1-0"))
        source.patch(setOf("p1-1")) { it.copy(isFavorite = true) }

        val snapshot = source.snapshot.value
        assertEquals(1, snapshot.total)
        assertEquals(true, snapshot.itemAt(0)?.isFavorite)
        assertTrue("paging state must survive a mutation", snapshot.hasMore)

        source.ensure(0, 0)
        advanceUntilIdle()
        assertEquals(listOf("p1-1", "p2-0", "p2-1"), (0 until source.snapshot.value.total).map { source.snapshot.value.itemAt(it)?.id })
    }
}
