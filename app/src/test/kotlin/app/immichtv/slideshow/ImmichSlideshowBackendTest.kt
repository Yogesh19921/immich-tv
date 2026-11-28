package app.immichtv.slideshow

import app.immichtv.core.data.AssetItem
import org.junit.Assert.assertEquals
import org.junit.Test

class ImmichSlideshowBackendTest {
    private fun item(id: String, owner: String?) = AssetItem(id, isVideo = false, ownerId = owner)

    @Test
    fun withoutPartnersOnlyTheUsersOwnAssetsRemain() {
        val results = listOf(item("mine", "me"), item("hers", "partner"), item("unknown", null), item("mine2", "me"))

        assertEquals(listOf("mine", "unknown", "mine2"), results.ownedBy("me").map { it.id })
    }
}
