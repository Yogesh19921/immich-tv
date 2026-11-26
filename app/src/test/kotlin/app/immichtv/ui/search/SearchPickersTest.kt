package app.immichtv.ui.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchPickersTest {

    @Test
    fun aChipNamesTwoSelectionsAndCountsTheRest() {
        assertEquals("", namesSummary(emptyList()))
        assertEquals("Mia", namesSummary(listOf("Mia")))
        assertEquals("Mia, Noah", namesSummary(listOf("Mia", "Noah")))
        assertEquals("Mia, Noah +3", namesSummary(listOf("Mia", "Noah", "Ava", "Liam", "Zoe")))
    }

    @Test
    fun aDrillDownPathGoesDownALevelPerPickAndBackUpOne() {
        val root = PickerPath()
        val country = root.then("Germany")
        val state = country.then("Bavaria")

        assertEquals(listOf(0, 1, 2), listOf(root, country, state).map { it.level })
        assertEquals(country, state.back())
        assertEquals(root, country.back())
        assertEquals("backing out of the first level stays there", root, root.back())
    }
}
