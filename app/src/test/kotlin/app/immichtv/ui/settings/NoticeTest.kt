package app.immichtv.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NoticeTest {

    @Test
    fun paragraphsAreSeparatedByBlankLinesAndHeadingsJoinTheParagraphBelow() {
        val entries = NoticeParser.parse(
            """
            # First

            One line.
            Same paragraph.

            Second paragraph.

            # Second
            Text right under the heading.
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                NoticeEntry("First", "One line.\nSame paragraph."),
                NoticeEntry(null, "Second paragraph."),
                NoticeEntry("Second", "Text right under the heading."),
            ),
            entries,
        )
    }

    @Test
    fun aHeadingWithoutAParagraphAndExtraBlankLinesAreDropped() {
        val entries = NoticeParser.parse("\n\n# Lonely\n\n\n\n# Next\n\nBody\n\n# Last\n")

        assertEquals(listOf(NoticeEntry("Next", "Body")), entries)
    }

    @Test
    fun windowsLineEndingsAreUnderstood() {
        assertEquals(listOf(NoticeEntry("H", "a\nb")), NoticeParser.parse("# H\r\n\r\na\r\nb\r\n"))
    }

    @Test
    fun theShippedNoticeNamesTheLicensesAndHasNoLinks() {
        val text = File("src/main/res/raw/notice.txt").readText()
        val entries = NoticeParser.parse(text)

        assertTrue(entries.size >= 8)
        assertEquals("Immich TV (unofficial)", entries.first().heading)
        for (license in listOf("AGPL-3.0", "GPL-3.0", "Apache-2.0", "BSD-2-Clause", "MIT", "ODbL")) {
            assertTrue("$license is named", text.contains(license))
        }
        assertFalse("there is no browser on the TV", text.contains("://") || text.contains("www.", ignoreCase = true))
        assertTrue(entries.all { it.text.isNotBlank() })
    }
}
