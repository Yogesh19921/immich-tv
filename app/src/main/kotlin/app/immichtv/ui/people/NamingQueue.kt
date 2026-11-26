package app.immichtv.ui.people

import app.immichtv.core.data.PersonItem

/**
 * The people the "Name people" flow still has to ask about, stepped through one at a time. The queue is a snapshot
 * taken when the flow opens; naming somebody does not change it, so going back shows the person again with the name
 * that was typed.
 *
 * @property people everybody to ask about, in the order they are asked
 * @property position the index of the person being asked about; [people].size once everybody was passed
 * @property names the names given so far, by person id
 */
data class NamingQueue(
    val people: List<PersonItem>,
    val position: Int = 0,
    val names: Map<String, String> = emptyMap(),
) {
    /** The person being asked about, or null once the queue is finished. */
    val current: PersonItem? get() = people.getOrNull(position)

    val isFinished: Boolean get() = position >= people.size

    val size: Int get() = people.size

    /** How many people were given a name. */
    val namedCount: Int get() = names.size

    val canGoBack: Boolean get() = position > 0

    /** The name to start the text field with: what was typed for [current] before, or empty. */
    fun nameOfCurrent(): String = current?.let { names[it.id] }.orEmpty()

    /** Moves on after [name] was saved for [current]; a blank name only moves on. */
    fun named(name: String): NamingQueue {
        val person = current ?: return this
        val clean = name.trim()
        return copy(position = position + 1, names = if (clean.isEmpty()) names else names + (person.id to clean))
    }

    /** Moves on without naming [current]. */
    fun skipped(): NamingQueue = if (isFinished) this else copy(position = position + 1)

    /** Goes back to the person before; at the start nothing changes. */
    fun back(): NamingQueue = if (canGoBack) copy(position = position - 1) else this

    companion object {
        /** A queue over the people who have no name yet and are not hidden. */
        fun of(people: List<PersonItem>): NamingQueue = NamingQueue(unnamedPeople(people))
    }
}
