package app.immichtv.ui.search

import app.immichtv.core.data.AssetSource
import app.immichtv.core.data.ImmichRepository
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.PlaceItem
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.core.data.TagItem
import app.immichtv.core.data.search.SearchQuery
import app.immichtv.core.data.search.SearchRepository
import app.immichtv.core.data.search.Suggestion
import kotlinx.coroutines.CoroutineScope

/** What the search screen needs from the server. [RepositorySearchBackend] implements it; the view model tests fake it. */
interface SearchBackend {
    /** The results of [query] as a paged list; nothing is requested before the source is refreshed. */
    fun search(key: String, query: SearchQuery, capabilities: ServerCapabilities, scope: CoroutineScope): AssetSource

    /** The people of the library, in the order the server lists them (by number of photos). */
    suspend fun people(): List<PersonItem>

    suspend fun tags(): List<TagItem>

    /** The cities with a cover photo. */
    suspend fun places(): List<PlaceItem>

    /** The countries, states, cities or cameras the library knows. */
    suspend fun suggestions(suggestion: Suggestion): List<String>

    /** The year of the oldest photo of the timeline when it is known; the date picker reaches back that far. */
    fun oldestPhotoYear(): Int?
}

/** Where a search remembers the text of the searches the user ran. */
fun interface RecentSearches {
    fun add(text: String)
}

/** [SearchBackend] over the app's repositories. [oldestYear] reads the oldest year from the already loaded timeline. */
internal class RepositorySearchBackend(
    private val repository: ImmichRepository,
    private val search: SearchRepository,
    private val oldestYear: () -> Int?,
) : SearchBackend {
    override fun search(key: String, query: SearchQuery, capabilities: ServerCapabilities, scope: CoroutineScope): AssetSource =
        search.search(key, query, capabilities, scope)

    override suspend fun people(): List<PersonItem> = repository.people(size = PEOPLE_LIMIT).people

    override suspend fun tags(): List<TagItem> = repository.tags()

    override suspend fun places(): List<PlaceItem> = repository.places()

    override suspend fun suggestions(suggestion: Suggestion): List<String> = search.suggestions(suggestion)

    override fun oldestPhotoYear(): Int? = oldestYear()

    private companion object {
        const val PEOPLE_LIMIT = 500
    }
}
