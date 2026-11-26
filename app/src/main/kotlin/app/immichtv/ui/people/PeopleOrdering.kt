package app.immichtv.ui.people

import app.immichtv.core.data.PersonItem

/**
 * The order of the People tab: favorites first, then named people, then people without a name, and hidden people
 * (when they are shown at all) last. Within each group the incoming order is kept: the server lists the people with
 * the most photos first.
 */
fun orderPeople(people: List<PersonItem>): List<PersonItem> =
    people.sortedWith(compareBy<PersonItem>({ it.isHidden }, { !it.isFavorite }, { it.name.isBlank() }))

/** The people the tab lists: hidden ones only when [showHidden], in [orderPeople] order. */
fun visiblePeople(people: List<PersonItem>, showHidden: Boolean): List<PersonItem> =
    orderPeople(if (showHidden) people else people.filter { !it.isHidden })

/** The people the "Name people" flow asks about: no name yet, and not hidden on purpose. The incoming order is kept. */
fun unnamedPeople(people: List<PersonItem>): List<PersonItem> = people.filter { it.name.isBlank() && !it.isHidden }

/** Where focus should go when [id] leaves [shown]: the person after it, or the one before when it was the last. */
fun neighborOf(shown: List<PersonItem>, id: String): String? {
    val index = shown.indexOfFirst { it.id == id }
    if (index < 0) return null
    return (shown.getOrNull(index + 1) ?: shown.getOrNull(index - 1))?.id
}

/**
 * The people to choose from in a picker: [people] without the [exclude]d ones and without hidden ones, named people
 * first in alphabetical order, then the unnamed ones in their incoming order.
 */
fun pickerOrder(people: List<PersonItem>, exclude: Set<String> = emptySet()): List<PersonItem> {
    val (named, unnamed) = people.filter { !it.isHidden && it.id !in exclude }.partition { it.name.isNotBlank() }
    return named.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name.trim() }) + unnamed
}

/** The people whose name contains [query] (ignoring case); everybody when the query is blank. */
fun filterPeople(people: List<PersonItem>, query: String): List<PersonItem> {
    val needle = query.trim()
    if (needle.isEmpty()) return people
    return people.filter { it.name.contains(needle, ignoreCase = true) }
}
