package app.immichtv.core.data.search

import app.immichtv.core.api.generated.AssetVisibility
import app.immichtv.core.api.generated.ImmichApi
import app.immichtv.core.api.generated.SearchSuggestionType
import app.immichtv.core.data.AssetPage
import app.immichtv.core.data.ImmichRepository
import app.immichtv.core.data.PagedAssetSource
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.core.data.toAssetItem
import app.immichtv.core.net.apiCall
import kotlinx.coroutines.CoroutineScope
import java.time.ZoneId
import java.util.Locale

/** A list of values the server knows from the library's metadata (`GET /search/suggestions`), for the pickers of a filter. */
sealed interface Suggestion {
    data object Countries : Suggestion

    /** The states of [country] that have photos. */
    data class States(val country: String) : Suggestion

    /** The cities that have photos, narrowed to a [country] and/or a [state] when given. */
    data class Cities(val country: String?, val state: String?) : Suggestion

    data object CameraMakes : Suggestion

    /** The models of one camera [make]. */
    data class CameraModels(val make: String) : Suggestion
}

/**
 * Searches the library (`POST /search/smart`, `POST /search/metadata`) and lists the values the filters can pick
 * (`GET /search/suggestions`). Failures surface as [app.immichtv.core.net.ApiError].
 */
class SearchRepository(private val api: ImmichApi) {

    /**
     * The results of [query] as a list that fetches [pageSize] results at a time. Nothing is requested before the
     * source is refreshed; [scope] runs the follow-up pages. Dates are interpreted in [zone].
     *
     * With [ArchiveScope.INCLUDE] no visibility is requested, and the server then answers with everything but the locked
     * folder (the hidden motion parts of live photos included, and the locked folder too while its PIN is unlocked); those
     * are dropped here, so the list holds the timeline and the archive only.
     */
    fun search(
        key: String,
        query: SearchQuery,
        capabilities: ServerCapabilities,
        scope: CoroutineScope,
        pageSize: Int = ImmichRepository.PAGE_SIZE,
        zone: ZoneId = ZoneId.systemDefault(),
        language: String? = Locale.getDefault().language.ifEmpty { null },
    ): PagedAssetSource {
        val dropHiddenAndLocked = query.filters.archive == ArchiveScope.INCLUDE
        return PagedAssetSource(key, scope) { page ->
            val assets = when (val request = query.toRequest(page, pageSize, capabilities, zone, language)) {
                is SearchRequest.Smart -> apiCall { api.searchSmart(request.dto) }.assets
                is SearchRequest.Metadata -> apiCall { api.searchAssets(request.dto) }.assets
            }
            val shown = if (dropHiddenAndLocked) {
                assets.items.filter { it.visibility != AssetVisibility.HIDDEN && it.visibility != AssetVisibility.LOCKED }
            } else {
                assets.items
            }
            AssetPage(shown.map { it.toAssetItem() }, hasNext = assets.nextPage != null && assets.items.isNotEmpty())
        }
    }

    /** The values of [suggestion], in the order the server sorts them, without blanks. */
    suspend fun suggestions(suggestion: Suggestion): List<String> {
        val values = when (suggestion) {
            Suggestion.Countries -> apiCall { api.getSearchSuggestions(SearchSuggestionType.COUNTRY) }
            is Suggestion.States -> apiCall { api.getSearchSuggestions(SearchSuggestionType.STATE, country = suggestion.country) }
            is Suggestion.Cities -> apiCall {
                api.getSearchSuggestions(SearchSuggestionType.CITY, country = suggestion.country, state = suggestion.state)
            }
            Suggestion.CameraMakes -> apiCall { api.getSearchSuggestions(SearchSuggestionType.CAMERA_MAKE) }
            is Suggestion.CameraModels -> apiCall { api.getSearchSuggestions(SearchSuggestionType.CAMERA_MODEL, make = suggestion.make) }
        }
        return values.filter { it.isNotBlank() }.distinct()
    }
}
