package app.immichtv.ui.people

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NamingQueueTest {
    private val people = listOf(person("a"), person("b", "Mia"), person("c", hidden = true), person("d"), person("e"))

    private fun queue() = NamingQueue.of(people)

    @Test
    fun itAsksAboutTheUnnamedPeopleWhoAreNotHiddenInOrder() {
        val queue = queue()

        assertEquals(listOf("a", "d", "e"), queue.people.map { it.id })
        assertEquals("a", queue.current?.id)
        assertEquals(3, queue.size)
        assertFalse(queue.isFinished)
        assertFalse(queue.canGoBack)
    }

    @Test
    fun namingSomebodyMovesOnAndKeepsTheName() {
        val next = queue().named("  Noah ")

        assertEquals("d", next.current?.id)
        assertEquals(mapOf("a" to "Noah"), next.names)
        assertEquals(1, next.namedCount)
        assertTrue(next.canGoBack)
    }

    @Test
    fun aBlankNameOnlyMovesOn() {
        val next = queue().named("   ")

        assertEquals("d", next.current?.id)
        assertEquals(0, next.namedCount)
    }

    @Test
    fun skippingMovesOnWithoutAName() {
        val next = queue().skipped().skipped()

        assertEquals("e", next.current?.id)
        assertTrue(next.names.isEmpty())
    }

    @Test
    fun goingBackShowsThePersonAgainWithTheNameThatWasTyped() {
        val back = queue().named("Noah").skipped().back().back()

        assertEquals("a", back.current?.id)
        assertEquals("Noah", back.nameOfCurrent())
        assertFalse(back.canGoBack)
    }

    @Test
    fun namingAgainReplacesTheEarlierNameAndSkippingKeepsIt() {
        val renamed = queue().named("Noah").back().named("Noel")
        assertEquals(mapOf("a" to "Noel"), renamed.names)
        assertEquals(1, renamed.namedCount)

        val kept = queue().named("Noah").back().skipped()
        assertEquals(mapOf("a" to "Noah"), kept.names)
    }

    @Test
    fun itIsFinishedWhenEverybodyWasPassedAndThenNothingChanges() {
        val done = queue().named("A").skipped().named("E")

        assertTrue(done.isFinished)
        assertNull(done.current)
        assertEquals(2, done.namedCount)
        assertEquals(done, done.skipped())
        assertEquals(done, done.named("again"))
        assertEquals("", done.nameOfCurrent())
        assertEquals("E", done.back().nameOfCurrent())
    }

    @Test
    fun backAtTheStartStays() {
        assertEquals(queue(), queue().back())
    }

    @Test
    fun withNobodyToNameItIsFinishedFromTheStart() {
        val empty = NamingQueue.of(listOf(person("b", "Mia"), person("c", hidden = true)))

        assertTrue(empty.isFinished)
        assertEquals(0, empty.size)
    }
}
