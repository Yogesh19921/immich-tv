package app.immichtv.core.data.search

import app.immichtv.core.api.generated.AssetOrder
import app.immichtv.core.api.generated.AssetTypeEnum
import app.immichtv.core.api.generated.AssetVisibility
import app.immichtv.core.api.generated.MetadataSearchDto
import app.immichtv.core.api.generated.SmartSearchDto
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.core.data.TagItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZoneOffset

class SearchQueryTest {
    private val everything = ServerCapabilities(smartSearch = true, ocr = true)
    private val mia = PersonItem("person-1", "Mia")
    private val noah = PersonItem("person-2", "Noah")
    private val trip = TagItem("tag-1", "Trip", "Trip")

    private fun smart(
        query: SearchQuery,
        capabilities: ServerCapabilities = everything,
        zone: ZoneId = ZoneOffset.UTC,
        language: String? = null,
    ): SmartSearchDto = (query.toRequest(page = 1, size = 100, capabilities = capabilities, zone = zone, language = language) as SearchRequest.Smart).dto

    private fun metadata(
        query: SearchQuery,
        capabilities: ServerCapabilities = everything,
        zone: ZoneId = ZoneOffset.UTC,
        page: Int = 1,
        size: Int = 100,
    ): MetadataSearchDto = (query.toRequest(page = page, size = size, capabilities = capabilities, zone = zone) as SearchRequest.Metadata).dto

    // ---- Which endpoint, which field carries the text ----------------------------------------

    @Test
    fun smartTextWithoutFiltersSendsOnlyTheTextAndTheTimelineVisibility() {
        val dto = smart(SearchQuery(text = "  beach  "), language = "en")

        assertEquals(
            SmartSearchDto(query = "beach", language = "en", visibility = AssetVisibility.TIMELINE, page = 1, size = 100, withExif = true),
            dto,
        )
    }

    @Test
    fun eachTextModeFillsItsOwnMetadataField() {
        fun dto(mode: SearchMode) = metadata(SearchQuery(text = "Sunset", mode = mode), page = 2, size = 50)
        val base = MetadataSearchDto(
            order = AssetOrder.DESC,
            visibility = AssetVisibility.TIMELINE,
            page = 2,
            size = 50,
            withExif = true,
        )

        assertEquals(base.copy(originalFileName = "Sunset"), dto(SearchMode.FILE_NAME))
        assertEquals(base.copy(description = "Sunset"), dto(SearchMode.DESCRIPTION))
        assertEquals(base.copy(ocr = "Sunset"), dto(SearchMode.OCR))
    }

    @Test
    fun withoutTextTheFiltersAloneRunAMetadataSearchWhateverTheMode() {
        val query = SearchQuery(text = "   ", mode = SearchMode.SMART, filters = SearchFilters(people = listOf(mia)))

        val dto = metadata(query)

        assertEquals(listOf("person-1"), dto.personIds)
        assertEquals(null, dto.originalFileName)
        assertEquals(null, dto.description)
        assertEquals(null, dto.ocr)
    }

    @Test
    fun modesTheServerCannotRunFallBackToAFileNameSearch() {
        val noSmart = everything.copy(smartSearch = false)
        val noOcr = everything.copy(ocr = false)

        assertEquals("cat", metadata(SearchQuery("cat", SearchMode.SMART), noSmart).originalFileName)
        assertEquals("cat", metadata(SearchQuery("cat", SearchMode.OCR), noOcr).originalFileName)
        assertEquals("cat", metadata(SearchQuery("cat", SearchMode.DESCRIPTION), noSmart.copy(ocr = false)).description)
    }

    @Test
    fun modesAreOfferedAccordingToTheServerFeatures() {
        assertEquals(SearchMode.entries, SearchMode.available(everything))
        assertEquals(
            listOf(SearchMode.FILE_NAME, SearchMode.DESCRIPTION),
            SearchMode.available(ServerCapabilities(smartSearch = false, ocr = false)),
        )
        assertEquals(SearchMode.SMART, SearchMode.default(everything))
        assertEquals(SearchMode.FILE_NAME, SearchMode.default(ServerCapabilities()))
    }

    // ---- Filters ---------------------------------------------------------------------------

    @Test
    fun filtersAtTheirDefaultAreNeverSent() {
        val dto = metadata(SearchQuery(text = "x", mode = SearchMode.FILE_NAME, filters = SearchFilters(people = emptyList(), tags = emptyList())))

        assertEquals(
            MetadataSearchDto(
                originalFileName = "x",
                order = AssetOrder.DESC,
                visibility = AssetVisibility.TIMELINE,
                page = 1,
                size = 100,
                withExif = true,
            ),
            dto,
        )
    }

    @Test
    fun everyFilterReachesBothSearchEndpoints() {
        val filters = SearchFilters(
            people = listOf(mia, noah),
            location = SearchLocation(country = "France", state = "Île-de-France", city = "Paris"),
            camera = SearchCamera(make = "Apple", model = "iPhone 13"),
            mediaType = SearchMediaType.VIDEOS,
            tags = listOf(trip),
            rating = 4,
            favoritesOnly = true,
            notInAnyAlbum = true,
        )

        val viaSmart = smart(SearchQuery("dog", SearchMode.SMART, filters))
        val viaMetadata = metadata(SearchQuery("dog", SearchMode.FILE_NAME, filters))

        assertEquals(listOf("person-1", "person-2"), viaSmart.personIds)
        assertEquals(listOf("person-1", "person-2"), viaMetadata.personIds)
        assertEquals(listOf("tag-1"), viaSmart.tagIds)
        assertEquals(listOf("tag-1"), viaMetadata.tagIds)
        assertEquals(listOf("France", "Île-de-France", "Paris"), listOf(viaSmart.country, viaSmart.state, viaSmart.city))
        assertEquals(listOf("France", "Île-de-France", "Paris"), listOf(viaMetadata.country, viaMetadata.state, viaMetadata.city))
        assertEquals(listOf("Apple", "iPhone 13"), listOf(viaSmart.make, viaSmart.model))
        assertEquals(listOf("Apple", "iPhone 13"), listOf(viaMetadata.make, viaMetadata.model))
        assertEquals(AssetTypeEnum.VIDEO, viaSmart.type)
        assertEquals(AssetTypeEnum.VIDEO, viaMetadata.type)
        assertEquals(4, viaSmart.rating)
        assertEquals(4, viaMetadata.rating)
        assertEquals(true, viaSmart.isFavorite)
        assertEquals(true, viaMetadata.isFavorite)
        assertEquals(true, viaSmart.isNotInAlbum)
        assertEquals(true, viaMetadata.isNotInAlbum)
    }

    @Test
    fun photosOnlyAsksForImages() {
        val filters = SearchFilters(mediaType = SearchMediaType.PHOTOS)

        assertEquals(AssetTypeEnum.IMAGE, metadata(SearchQuery(filters = filters)).type)
    }

    @Test
    fun archiveScopeDecidesTheVisibility() {
        fun visibility(scope: ArchiveScope) = metadata(SearchQuery(filters = SearchFilters(archive = scope, favoritesOnly = true))).visibility

        assertEquals(AssetVisibility.TIMELINE, visibility(ArchiveScope.EXCLUDE))
        assertEquals("sent without a visibility; the repository drops hidden and locked assets from the answer", null, visibility(ArchiveScope.INCLUDE))
        assertEquals(AssetVisibility.ARCHIVE, visibility(ArchiveScope.ONLY))
    }

    // ---- Dates -----------------------------------------------------------------------------

    @Test
    fun aYearSpansFirstToLastMillisecondInTheUsersZoneWrittenInUtc() {
        val denver = ZoneOffset.ofHours(-7)

        val dto = metadata(SearchQuery(filters = SearchFilters(date = SearchDate(2024))), zone = denver)

        assertEquals("2024-01-01T07:00:00Z", dto.takenAfter)
        assertEquals("2025-01-01T06:59:59.999Z", dto.takenBefore)
    }

    @Test
    fun aMonthEndsBeforeTheNextOneAndHonoursLeapDays() {
        val feb = SearchDate(2024, 2)
        val dec = SearchDate(2024, 12)

        assertEquals("2024-02-01T00:00:00Z", feb.start(ZoneOffset.UTC).toString())
        assertEquals("2024-02-29T23:59:59.999Z", feb.end(ZoneOffset.UTC).toString())
        assertEquals("2024-12-01T00:00:00Z", dec.start(ZoneOffset.UTC).toString())
        assertEquals("2024-12-31T23:59:59.999Z", dec.end(ZoneOffset.UTC).toString())
    }

    @Test
    fun aMonthUsesTheUtcOffsetInForceOnItsFirstAndLastDay() {
        val berlin = ZoneId.of("Europe/Berlin")
        val march = SearchDate(2024, 3)

        assertEquals("2024-02-29T23:00:00Z", march.start(berlin).toString())
        // Summer time starts on 31 March, so the month ends at 00:00 CEST (+02:00).
        assertEquals("2024-03-31T21:59:59.999Z", march.end(berlin).toString())
    }

    // ---- Filter values ---------------------------------------------------------------------

    @Test
    fun aSearchHasNothingToLookForWithoutTextAndFilters() {
        assertTrue(SearchQuery().isEmpty)
        assertTrue(SearchQuery(text = "  ", filters = SearchFilters(mediaType = SearchMediaType.ALL)).isEmpty)
        assertFalse(SearchQuery(text = "a").isEmpty)
        assertFalse(SearchQuery(filters = SearchFilters(favoritesOnly = true)).isEmpty)
    }

    @Test
    fun clearingAFilterOnlyResetsThatFilter() {
        val filters = SearchFilters(
            people = listOf(mia),
            tags = listOf(trip),
            favoritesOnly = true,
            archive = ArchiveScope.ONLY,
            rating = 3,
        )

        assertEquals(listOf(FilterKind.PEOPLE, FilterKind.TAGS, FilterKind.RATING, FilterKind.DISPLAY), filters.activeKinds)
        val withoutDisplay = filters.cleared(FilterKind.DISPLAY)
        assertEquals(SearchFilters(people = listOf(mia), tags = listOf(trip), rating = 3), withoutDisplay)
        assertTrue(FilterKind.entries.fold(filters) { acc, kind -> acc.cleared(kind) }.isEmpty)
    }

    @Test
    fun togglingAPersonOrTagAddsAndRemovesItById() {
        val once = SearchFilters().togglePerson(mia).togglePerson(noah)
        assertEquals(listOf(mia, noah), once.people)

        val renamed = mia.copy(name = "Mia (renamed)")
        assertEquals(listOf(noah), once.togglePerson(renamed).people)
        assertEquals(emptyList<TagItem>(), SearchFilters().toggleTag(trip).toggleTag(trip).tags)
    }

    @Test
    fun summariesNameThePlaceAndTheCameraOnce() {
        assertEquals("Berlin, Germany", SearchLocation(country = "Germany", state = "Berlin", city = "Berlin").summary())
        assertEquals("Lazio, Italy", SearchLocation(country = "Italy", state = "Lazio").summary())
        assertEquals("Google Pixel 4a", SearchCamera("Google", "Pixel 4a").summary())
        assertEquals("Canon EOS R5", SearchCamera("Canon", "Canon EOS R5").summary())
        assertEquals("Apple", SearchCamera("Apple").summary())
    }

    @Test
    fun summariesDropTheStraySpacesTheServerKeepsInCameraNames() {
        assertEquals("SONY ILCE-7M3", SearchCamera("SONY           ", "ILCE-7M3 ").summary())
        assertEquals("Paris, France", SearchLocation(country = "France ", city = " Paris").summary())
    }
}
