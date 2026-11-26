package app.immichtv.core.data.search

import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.core.data.TagItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** How the text of a search is matched. */
enum class SearchMode {
    /** Natural language ("CLIP") search; needs the server's smart search feature. */
    SMART,

    /** The text is part of the original file name. */
    FILE_NAME,

    /** The text is part of the asset's description. */
    DESCRIPTION,

    /** The text was recognised in the picture (OCR); needs the server's OCR feature. */
    OCR,
    ;

    /** The mode that is actually used on a server with [capabilities]: a feature the server lacks falls back to [FILE_NAME]. */
    fun resolve(capabilities: ServerCapabilities): SearchMode = when {
        this == SMART && !capabilities.smartSearch -> FILE_NAME
        this == OCR && !capabilities.ocr -> FILE_NAME
        else -> this
    }

    companion object {
        /** The modes a server with [capabilities] can run, in the order they are offered. */
        fun available(capabilities: ServerCapabilities): List<SearchMode> = entries.filter { it.resolve(capabilities) == it }

        /** The mode a fresh search starts with: smart search when the server has it. */
        fun default(capabilities: ServerCapabilities): SearchMode = SMART.resolve(capabilities)
    }
}

/** Which kinds of asset a search returns. */
enum class SearchMediaType { ALL, PHOTOS, VIDEOS }

/**
 * What a search does with archived assets. The apps hide them by default ([EXCLUDE]); [INCLUDE] searches the timeline
 * and the archive together, [ONLY] just the archive.
 *
 * The server's flat search API cannot ask for "timeline and archive": without a visibility it answers with everything
 * that is not in the locked folder. [INCLUDE] therefore sends no visibility and `SearchRepository` drops the hidden
 * (live photo motion parts) and locked assets from the answer.
 */
enum class ArchiveScope { EXCLUDE, INCLUDE, ONLY }

/** The filters a search can combine, one per chip of the search screen. */
enum class FilterKind { PEOPLE, LOCATION, CAMERA, DATE, MEDIA_TYPE, TAGS, RATING, DISPLAY }

/** A place as the server's country / state / city suggestions know it; any part may be unset. */
data class SearchLocation(val country: String? = null, val state: String? = null, val city: String? = null) {
    val isEmpty: Boolean get() = country == null && state == null && city == null

    /**
     * "Paris, Île-de-France, France": the most specific part first, without repeating a name (a city that is also its
     * state). The server's values can carry stray spaces; the summary is for display, so they are trimmed.
     */
    fun summary(): String = listOfNotNull(city, state, country).map { it.trim() }.distinct().joinToString(", ")
}

/** A camera as the server's camera suggestions know it: the make, and optionally one of its models. */
data class SearchCamera(val make: String? = null, val model: String? = null) {
    val isEmpty: Boolean get() = make == null && model == null

    /** "Google Pixel 4a"; models that already start with the make ("Canon EOS R5") are not prefixed again. Values are trimmed. */
    fun summary(): String {
        val make = make?.trim()
        val model = model?.trim()
        return when {
            model == null -> make.orEmpty()
            make == null || model.startsWith(make, ignoreCase = true) -> model
            else -> "$make $model"
        }
    }
}

/** A calendar year, or one month of it, in the time zone of the person searching. */
data class SearchDate(val year: Int, val month: Int? = null) {
    init {
        require(month == null || month in 1..12) { "month must be 1..12 but was $month" }
    }

    private val firstDay: LocalDate get() = LocalDate.of(year, month ?: 1, 1)

    /** The first instant of the period in [zone]. */
    fun start(zone: ZoneId): Instant = firstDay.atStartOfDay(zone).toInstant()

    /** The last millisecond of the period in [zone]; the server compares "taken before" inclusively. */
    fun end(zone: ZoneId): Instant {
        val next = if (month == null) firstDay.plusYears(1) else firstDay.plusMonths(1)
        return next.atStartOfDay(zone).toInstant().minusMillis(1)
    }
}

/**
 * Everything a search can be narrowed down by, as picked on the search screen. A filter that is left at its default
 * does not narrow anything ([isActive]); a search without text and without active filters has nothing to look for.
 */
data class SearchFilters(
    /** Photos that show all of these people. */
    val people: List<PersonItem> = emptyList(),
    val location: SearchLocation = SearchLocation(),
    val camera: SearchCamera = SearchCamera(),
    val date: SearchDate? = null,
    val mediaType: SearchMediaType = SearchMediaType.ALL,
    /** Assets that carry all of these tags. */
    val tags: List<TagItem> = emptyList(),
    /** Star rating, 1..5. */
    val rating: Int? = null,
    val favoritesOnly: Boolean = false,
    val notInAnyAlbum: Boolean = false,
    val archive: ArchiveScope = ArchiveScope.EXCLUDE,
) {
    fun isActive(kind: FilterKind): Boolean = when (kind) {
        FilterKind.PEOPLE -> people.isNotEmpty()
        FilterKind.LOCATION -> !location.isEmpty
        FilterKind.CAMERA -> !camera.isEmpty
        FilterKind.DATE -> date != null
        FilterKind.MEDIA_TYPE -> mediaType != SearchMediaType.ALL
        FilterKind.TAGS -> tags.isNotEmpty()
        FilterKind.RATING -> rating != null
        FilterKind.DISPLAY -> favoritesOnly || notInAnyAlbum || archive != ArchiveScope.EXCLUDE
    }

    /** True when no filter narrows the search. */
    val isEmpty: Boolean get() = FilterKind.entries.none(::isActive)

    /** The filters that narrow the search, in chip order. */
    val activeKinds: List<FilterKind> get() = FilterKind.entries.filter(::isActive)

    /** These filters with the [kind] filter back at its default. */
    fun cleared(kind: FilterKind): SearchFilters = when (kind) {
        FilterKind.PEOPLE -> copy(people = emptyList())
        FilterKind.LOCATION -> copy(location = SearchLocation())
        FilterKind.CAMERA -> copy(camera = SearchCamera())
        FilterKind.DATE -> copy(date = null)
        FilterKind.MEDIA_TYPE -> copy(mediaType = SearchMediaType.ALL)
        FilterKind.TAGS -> copy(tags = emptyList())
        FilterKind.RATING -> copy(rating = null)
        FilterKind.DISPLAY -> copy(favoritesOnly = false, notInAnyAlbum = false, archive = ArchiveScope.EXCLUDE)
    }

    /** Adds [person] to the selection, or removes the person when already selected. */
    fun togglePerson(person: PersonItem): SearchFilters =
        copy(people = if (people.any { it.id == person.id }) people.filterNot { it.id == person.id } else people + person)

    /** Adds [tag] to the selection, or removes the tag when already selected. */
    fun toggleTag(tag: TagItem): SearchFilters =
        copy(tags = if (tags.any { it.id == tag.id }) tags.filterNot { it.id == tag.id } else tags + tag)
}
