package app.immichtv.core.data.map

import app.immichtv.core.api.generated.ImmichApi
import app.immichtv.core.data.AssetItem
import app.immichtv.core.data.ImmichRepository
import app.immichtv.core.data.ImmichTimelineBackend
import app.immichtv.core.data.MapMarker
import app.immichtv.core.data.TimelineFilter
import app.immichtv.core.data.TimelineSource
import app.immichtv.core.net.ApiError
import app.immichtv.core.net.apiCall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where the map's vector tiles and drawing rules come from; both are MapLibre style JSON URLs. */
data class MapStyleUrls(val dark: String, val light: String)

/** Everything the map screen needs from the server: the base map style, the photo locations and the photos in an area. */
class MapRepository(
    private val api: ImmichApi,
    private val repository: ImmichRepository = ImmichRepository(api),
) {
    private val styleLock = Mutex()
    private var styles: MapStyleUrls? = null

    /**
     * The MapLibre style URL the server is configured with (Administration > Settings > Map), [dark] or light.
     * Read from `GET /server/config`, falling back to `GET /public/config` on servers that no longer have it,
     * and to Immich's own tile server when neither names a style. Fetched once per repository.
     */
    suspend fun styleUrl(dark: Boolean = true): String {
        val urls = styles ?: styleLock.withLock { styles ?: loadStyles().also { styles = it } }
        return if (dark) urls.dark else urls.light
    }

    /** One marker per geotagged photo of the user (the whole library; the server has no paging for this). */
    suspend fun markers(): List<MapMarker> = repository.mapMarkers()

    /**
     * The photos inside [bbox] (`west,south,east,north`, see [GeoBounds.toBboxParam]) as a month-by-month
     * timeline that loads lazily, for a grid like the main one.
     */
    fun areaTimeline(
        key: String,
        bbox: String,
        scope: CoroutineScope,
        filter: TimelineFilter = AREA_FILTER,
    ): TimelineSource = repository.timeline(key, filter.copy(bbox = bbox), scope)

    /**
     * Up to [limit] photos inside [bbox], newest first, by loading as few months as it takes. For a quick look
     * or a preview; use [areaTimeline] for a browsable list.
     */
    suspend fun assetsInBounds(
        bbox: String,
        limit: Int = DEFAULT_ASSET_LIMIT,
        filter: TimelineFilter = AREA_FILTER,
    ): List<AssetItem> {
        require(GeoBounds.parse(bbox) != null) { "Not a west,south,east,north bounding box: $bbox" }
        val areaFilter = filter.copy(bbox = bbox)
        val backend = ImmichTimelineBackend(api)
        val assets = ArrayList<AssetItem>()
        for (bucket in backend.buckets(areaFilter)) {
            if (assets.size >= limit) break
            if (bucket.count > 0) assets += backend.bucket(areaFilter, bucket.key)
        }
        return if (assets.size > limit) assets.subList(0, limit).toList() else assets
    }

    private suspend fun loadStyles(): MapStyleUrls {
        val configured = try {
            apiCall { api.getServerConfig() }.let { MapStyleUrls(it.mapDarkStyleUrl, it.mapLightStyleUrl) }
        } catch (e: ApiError) {
            if (e !is ApiError.NotFound && e !is ApiError.Unknown) throw e
            publicConfigStyles()
        }
        return MapStyleUrls(
            dark = configured.dark.ifBlank { DEFAULT_DARK_STYLE },
            light = configured.light.ifBlank { DEFAULT_LIGHT_STYLE },
        )
    }

    private suspend fun publicConfigStyles(): MapStyleUrls = try {
        apiCall { api.getPublicConfig() }.map?.let { MapStyleUrls(it.darkStyle, it.lightStyle) } ?: MapStyleUrls("", "")
    } catch (e: ApiError) {
        if (e !is ApiError.NotFound && e !is ApiError.Unknown) throw e
        MapStyleUrls("", "")
    }

    companion object {
        const val DEFAULT_DARK_STYLE = "https://tiles.immich.cloud/v1/style/dark.json"
        const val DEFAULT_LIGHT_STYLE = "https://tiles.immich.cloud/v1/style/light.json"
        const val DEFAULT_ASSET_LIMIT = 200

        /** The same photos the main timeline shows. */
        val AREA_FILTER = TimelineFilter(withStacked = true, withPartners = true)
    }
}
