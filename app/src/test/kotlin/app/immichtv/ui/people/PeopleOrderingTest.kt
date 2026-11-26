package app.immichtv.ui.people

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PeopleOrderingTest {

    private fun List<app.immichtv.core.data.PersonItem>.ids() = map { it.id }

    @Test
    fun favoritesComeFirstThenNamedPeopleThenUnnamedOnesEachInServerOrder() {
        val people = listOf(
            person("a", "Mia"),
            person("b"),
            person("c", "Noah", favorite = true),
            person("d", "Ava"),
            person("e", favorite = true),
        )

        assertEquals(listOf("c", "e", "a", "d", "b"), orderPeople(people).ids())
    }

    @Test
    fun aNameOfSpacesCountsAsNoName() {
        val people = listOf(person("a", "  "), person("b", "Mia"))

        assertEquals(listOf("b", "a"), orderPeople(people).ids())
    }

    @Test
    fun hiddenPeopleAreLeftOutUnlessShownAndThenComeLast() {
        val people = listOf(person("a", "Mia", hidden = true), person("b", "Noah"), person("c", favorite = true, hidden = true), person("d"))

        assertEquals(listOf("b", "d"), visiblePeople(people, showHidden = false).ids())
        assertEquals(listOf("b", "d", "c", "a"), visiblePeople(people, showHidden = true).ids())
    }

    @Test
    fun theNamingFlowAsksAboutUnnamedPeopleWhoAreNotHidden() {
        val people = listOf(person("a"), person("b", "Mia"), person("c", hidden = true), person("d"))

        assertEquals(listOf("a", "d"), unnamedPeople(people).ids())
    }

    @Test
    fun focusGoesToTheNextPersonOrThePreviousOneAtTheEnd() {
        val shown = listOf(person("a"), person("b"), person("c"))

        assertEquals("b", neighborOf(shown, "a"))
        assertEquals("c", neighborOf(shown, "b"))
        assertEquals("b", neighborOf(shown, "c"))
    }

    @Test
    fun anUnknownOrSolePersonHasNoNeighbor() {
        assertNull(neighborOf(listOf(person("a")), "a"))
        assertNull(neighborOf(listOf(person("a")), "zzz"))
        assertNull(neighborOf(emptyList(), "a"))
    }

    @Test
    fun pickersListNamedPeopleAlphabeticallyThenUnnamedOnesAndLeaveOutHiddenAndExcludedPeople() {
        val people = listOf(
            person("u1"),
            person("n1", "noah"),
            person("n2", "Ava"),
            person("h", "Zed", hidden = true),
            person("me", "Mia"),
            person("u2"),
        )

        assertEquals(listOf("n2", "n1", "u1", "u2"), pickerOrder(people, exclude = setOf("me")).ids())
    }

    @Test
    fun searchingFindsPartsOfNamesIgnoringCase() {
        val people = listOf(person("a", "Mia Muller"), person("b", "Noah"), person("c"))

        assertEquals(listOf("a"), filterPeople(people, "MIA").ids())
        assertEquals(listOf("a"), filterPeople(people, " muller ").ids())
        assertEquals(listOf("a", "b"), filterPeople(people, "a").ids())
    }

    @Test
    fun anEmptySearchKeepsEverybodyAndASearchNeverMatchesUnnamedPeople() {
        val people = listOf(person("a", "Mia"), person("b"))

        assertEquals(listOf("a", "b"), filterPeople(people, "  ").ids())
        assertEquals(emptyList<String>(), filterPeople(people, "zz").ids())
    }

    @Test
    fun theViewedPersonComesFromThePersonCollectionsSourceKey() {
        assertEquals("abc-123", personIdOfSourceKey("collection:person:abc-123"))
        assertNull(personIdOfSourceKey("collection:person:"))
        assertNull(personIdOfSourceKey("collection:album:abc-123"))
        assertNull(personIdOfSourceKey("timeline:all"))
    }
}
