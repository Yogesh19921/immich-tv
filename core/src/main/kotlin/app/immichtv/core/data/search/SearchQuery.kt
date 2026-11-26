package app.immichtv.core.data.search

import app.immichtv.core.api.generated.AssetOrder
import app.immichtv.core.api.generated.AssetTypeEnum
import app.immichtv.core.api.generated.AssetVisibility
import app.immichtv.core.api.generated.MetadataSearchDto
import app.immichtv.core.api.generated.SmartSearchDto
import app.immichtv.core.data.ServerCapabilities
import java.time.ZoneId

/** The API call that fetches one page of a [SearchQuery]'s results. */
sealed interface SearchRequest {
    /** `POST /search/smart`. */
    data class Smart(val dto: SmartSearchDto) : SearchRequest

    /** `POST /search/metadata`. */
    data class Metadata(val dto: MetadataSearchDto) : SearchRequest
}

/**
 * One search as the user composed it: [text] matched the way [mode] says, narrowed by [filters]. It is a plain value, so
 * two queries are equal when they would ask the server the same thing.
 */
data class SearchQuery(
    val text: String = "",
    val mode: SearchMode = SearchMode.SMART,
    val filters: SearchFilters = SearchFilters(),
) {
    val trimmedText: String get() = text.trim()

    /** True when there is nothing to look for: no text and no filter. */
    val isEmpty: Boolean get() = trimmedText.isEmpty() && filters.isEmpty

    /**
     * The request for result [page] (1-based) of [size] items.
     *
     * - Text in [SearchMode.SMART] mode goes to the smart search endpoint, everything else to the metadata search: the
     *   text becomes `originalFileName`, `description` or `ocr`, and without text only the filters remain. A mode the
     *   server cannot run ([capabilities]) falls back to a file name search.
     * - Filters at their default are not sent at all (no empty id lists, no `false` flags). Archived assets are kept out
     *   with `visibility=timeline` unless the filters say otherwise ([ArchiveScope.ONLY]: `archive`). [ArchiveScope.INCLUDE]
     *   sends no visibility, which the server answers with everything but the locked folder: see
     *   [SearchRepository.search] for how the extras are dropped again.
     * - A date filter becomes `takenAfter` / `takenBefore` instants in [zone], written in UTC with an explicit `Z`,
     *   because the server rejects timestamps without an offset.
     * - [language] (e.g. `en`) tells multilingual smart search models which language the text is in.
     */
    fun toRequest(
        page: Int,
        size: Int,
        capabilities: ServerCapabilities,
        zone: ZoneId = ZoneId.systemDefault(),
        language: String? = null,
    ): SearchRequest {
        val text = trimmedText
        val effectiveMode = mode.resolve(capabilities)
        val f = filters
        val visibility = when (f.archive) {
            ArchiveScope.EXCLUDE -> AssetVisibility.TIMELINE
            ArchiveScope.INCLUDE -> null
            ArchiveScope.ONLY -> AssetVisibility.ARCHIVE
        }
        val type = when (f.mediaType) {
            SearchMediaType.ALL -> null
            SearchMediaType.PHOTOS -> AssetTypeEnum.IMAGE
            SearchMediaType.VIDEOS -> AssetTypeEnum.VIDEO
        }
        val personIds = f.people.map { it.id }.ifEmpty { null }
        val tagIds = f.tags.map { it.id }.ifEmpty { null }
        val takenAfter = f.date?.start(zone)?.toString()
        val takenBefore = f.date?.end(zone)?.toString()
        val favorite = if (f.favoritesOnly) true else null
        val notInAlbum = if (f.notInAnyAlbum) true else null

        if (text.isNotEmpty() && effectiveMode == SearchMode.SMART) {
            return SearchRequest.Smart(
                SmartSearchDto(
                    query = text,
                    language = language,
                    country = f.location.country,
                    state = f.location.state,
                    city = f.location.city,
                    make = f.camera.make,
                    model = f.camera.model,
                    takenAfter = takenAfter,
                    takenBefore = takenBefore,
                    visibility = visibility,
                    type = type,
                    rating = f.rating,
                    isFavorite = favorite,
                    isNotInAlbum = notInAlbum,
                    personIds = personIds,
                    tagIds = tagIds,
                    page = page,
                    size = size,
                    withExif = true,
                ),
            )
        }
        return SearchRequest.Metadata(
            MetadataSearchDto(
                originalFileName = text.takeIf { it.isNotEmpty() && effectiveMode == SearchMode.FILE_NAME },
                description = text.takeIf { it.isNotEmpty() && effectiveMode == SearchMode.DESCRIPTION },
                ocr = text.takeIf { it.isNotEmpty() && effectiveMode == SearchMode.OCR },
                country = f.location.country,
                state = f.location.state,
                city = f.location.city,
                make = f.camera.make,
                model = f.camera.model,
                takenAfter = takenAfter,
                takenBefore = takenBefore,
                visibility = visibility,
                type = type,
                rating = f.rating,
                isFavorite = favorite,
                isNotInAlbum = notInAlbum,
                personIds = personIds,
                tagIds = tagIds,
                order = AssetOrder.DESC,
                page = page,
                size = size,
                withExif = true,
            ),
        )
    }
}
