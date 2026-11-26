package app.immichtv.ui.map

import android.content.Context
import android.graphics.Color
import android.graphics.PointF
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import app.immichtv.BuildConfig
import app.immichtv.core.data.map.AreaSummary
import app.immichtv.core.data.map.CameraLimits
import app.immichtv.core.data.map.GeoBounds
import app.immichtv.core.data.map.GeoPoint
import app.immichtv.core.data.map.MapMarkerIndex
import app.immichtv.core.data.map.PanGlide
import app.immichtv.core.data.map.PlaceLabel
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdate
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point
import kotlin.math.max

/** The knobs of the map in one place, so tuning on the device is a one-line change. */
internal object MapTuning {
    const val MIN_ZOOM = 1.0
    const val MAX_ZOOM = 16.0

    /** Fitting every photo never starts closer than this, however few or close together they are. */
    const val MAX_FIT_ZOOM = 13.0
    const val DEFAULT_ZOOM = 10.0
    const val ZOOM_STEP = 1.0
    const val ZOOM_ANIMATION_MS = 260
    const val CLUSTER_ANIMATION_MS = 450

    /** One arrow press pans by this share of the view. */
    const val PAN_FRACTION = 0.25f

    /** The camera is moved at most this often while gliding: the map renders at [MAX_FPS] anyway. */
    const val PAN_FRAME_MS = 30L

    /** The photos-in-view count is refreshed this long after the camera stops moving. */
    const val SETTLE_MS = 160L

    /** What is within this distance of the crosshair counts as being under it. */
    const val SELECT_TOLERANCE_DP = 22f

    /** "The photos at this spot": a box of this radius around a single marker. */
    const val POINT_AREA_RADIUS_METERS = 30.0

    const val CLUSTER_RADIUS = 50
    const val CLUSTER_MAX_ZOOM = 14
    const val FIT_PADDING_DP = 48

    // Memory and GPU budget for a Fire TV Stick (1.5 GB RAM, PowerVR GE8300); see MapController.
    const val MAX_FPS = 30
    const val MIN_PIXEL_RATIO = 2f
    const val PREFETCH_ZOOM_DELTA = 1
    const val AMBIENT_CACHE_BYTES = 20L * 1024 * 1024
}

internal sealed interface MapStatus {
    data object Loading : MapStatus
    data object Ready : MapStatus

    /** The base map could not be loaded; [offline] when the device has no network at all. */
    data class Failed(val offline: Boolean) : MapStatus
}

internal enum class PanDirection(val x: Int, val y: Int) {
    Left(-1, 0),
    Right(1, 0),
    Up(0, -1),
    Down(0, 1),
}

internal sealed interface SelectOutcome {
    /** The view zoomed in (on the crosshair, or into the cluster under it). */
    data object Zoomed : SelectOutcome

    /** A single photo location is under the crosshair. */
    data class Place(val position: GeoPoint, val label: PlaceLabel?) : SelectOutcome
}

internal class MapEvents(
    val onStatus: (MapStatus) -> Unit,
    val onSettled: (summary: AreaSummary, camera: MapCamera) -> Unit,
)

/**
 * Owns the MapLibre [MapView] of the map screen and everything done to it: configuration, the clustered photo
 * layers, D-pad camera control and the memory safeguards.
 *
 * The device is a Fire TV Stick 4K (1.5 GB RAM, a 192 MB Java heap, 384 MB with `largeHeap`, a PowerVR GE8300 and
 * a D-pad). What that means here:
 *
 *  - Nothing is loaded that a D-pad cannot use: no location component, compass, logo or attribution widget (the
 *    required "© OpenStreetMap" credit is plain text on the screen), no gestures, no pitch or rotation, no
 *    offline regions.
 *  - Rendering is capped at [MapTuning.MAX_FPS] frames per second, into a SurfaceView (a TextureView would cost an
 *    extra composition pass per frame), without label collisions between different sources, and tiles are
 *    prefetched only one zoom level out (MapLibre's default is four).
 *  - The pixel ratio is the display's, at least [MapTuning.MIN_PIXEL_RATIO]. MapLibre draws a view of
 *    `physical size / pixelRatio` logical pixels, so a LOWER ratio means a LARGER logical canvas: more tiles,
 *    more labels, more work. Raising it never costs more than the default, and labels stay legible from the couch.
 *  - The style is slimmed after it loads: 3D buildings (a fill-extrusion layer, the most expensive one in the
 *    Immich style) and street-level labels are removed.
 *  - The photo locations are a GeoJSON source of bare points; the Java copy of that JSON is garbage as soon as
 *    the source has taken it (the points live in native memory from then on). Clustering also keeps the number
 *    of drawn features small however many photos there are.
 *  - MapLibre's on-disk tile cache is limited to [MapTuning.AMBIENT_CACHE_BYTES] (its default is 50 MB), and it
 *    is told when the system is short on memory ([MapView.onLowMemory], see [MapScreen]).
 *  - [release] destroys the map, the GL context and the native map object as soon as the screen leaves
 *    composition, not when the activity ends.
 *
 * Everything runs on the main thread. Calls made before the map is ready are ignored.
 */
internal class MapController(
    context: Context,
    private val markers: MapMarkerIndex,
    private val styleUrl: String,
    private val startCamera: MapCamera?,
    private val events: MapEvents,
) {
    private val appContext = context.applicationContext
    private val density = context.resources.displayMetrics.density
    private val limits: CameraLimits? = markers.bounds()?.let { CameraLimits.around(it) }
    private val glide = PanGlide()

    val view: MapView
    private val viewLifecycle: MapViewLifecycle

    private var map: MapLibreMap? = null
    private var markerSource: GeoJsonSource? = null
    private var styleLoaded = false
    private var released = false
    private var gliding = false
    private var lastGlideNanos = 0L
    private var zoomBusyUntil = 0L
    private var zoomTarget = 0.0

    private val glideFrame = Runnable { onGlideFrame() }
    private val settle = Runnable { publishSettled() }

    private val cameraIdle = MapLibreMap.OnCameraIdleListener { scheduleSettle() }
    private val loadFailure = object : MapView.OnDidFailLoadingMapListener {
        override fun onDidFailLoadingMap(errorMessage: String?) {
            // A tile or glyph that fails later is not the end of the map; only a style that never arrived is.
            if (styleLoaded || released) return
            Log.w(TAG, "The map style did not load: $errorMessage")
            events.onStatus(MapStatus.Failed(offline = !isOnline()))
        }
    }

    init {
        MapLibre.getInstance(appContext)
        limitAmbientCacheOnce(appContext)
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(false)
            .pixelRatio(max(density, MapTuning.MIN_PIXEL_RATIO))
            .compassEnabled(false)
            .logoEnabled(false)
            .attributionEnabled(false)
            .minZoomPreference(MapTuning.MIN_ZOOM)
            .maxZoomPreference(MapTuning.MAX_ZOOM)
            .minPitchPreference(0.0)
            .maxPitchPreference(0.0)
            .crossSourceCollisions(false)
            .setPrefetchZoomDelta(MapTuning.PREFETCH_ZOOM_DELTA)
            .foregroundLoadColor(BACKGROUND)
        view = MapView(context, options).apply {
            // Keys are handled by Compose; MapLibre's own key handling must never see them.
            isFocusable = false
            isFocusableInTouchMode = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setMaximumFps(MapTuning.MAX_FPS)
        }
        viewLifecycle = MapViewLifecycle(view)
    }

    /** Forwards the host lifecycle to the map: create, start, resume, pause, stop, destroy. */
    val lifecycleObserver: LifecycleEventObserver get() = viewLifecycle

    /** Starts loading the map. The lifecycle observer must be attached first, so the map has been created. */
    fun start() {
        view.getMapAsync { onMapReady(it) }
    }

    /** Tries the style again after [MapStatus.Failed]. */
    fun retry() {
        if (map == null || released) return
        styleLoaded = false
        events.onStatus(MapStatus.Loading)
        loadStyle()
    }

    fun pan(direction: PanDirection) {
        if (map == null || view.width == 0) return
        glide.push(direction.x * view.width * MapTuning.PAN_FRACTION, direction.y * view.height * MapTuning.PAN_FRACTION)
        if (!gliding) {
            gliding = true
            lastGlideNanos = System.nanoTime()
            view.postOnAnimation(glideFrame)
        }
    }

    /** Drops a pan that has not finished gliding. */
    fun cancelPan() = glide.cancel()

    fun zoomIn() = zoomBy(MapTuning.ZOOM_STEP)

    fun zoomOut() = zoomBy(-MapTuning.ZOOM_STEP)

    /**
     * Select on the crosshair: zooms into the cluster under it, reports a single photo location under it, or
     * zooms in one level where there is nothing.
     */
    fun select(): SelectOutcome {
        val map = map ?: return SelectOutcome.Zoomed
        val feature = featureUnderCrosshair(map) ?: return SelectOutcome.Zoomed.also { zoomIn() }
        val position = (feature.geometry() as? Point)?.let { GeoPoint(it.latitude(), it.longitude()) }
            ?: return SelectOutcome.Zoomed.also { zoomIn() }
        if (!feature.hasProperty(CLUSTER_COUNT)) {
            return SelectOutcome.Place(position, markers.nearest(position.latitude, position.longitude).let { if (it < 0) null else markers.place(it) })
        }
        glide.cancel()
        val expansion = markerSource?.getClusterExpansionZoom(feature) ?: 0
        val zoom = max(expansion.toDouble(), map.cameraPosition.zoom + MapTuning.ZOOM_STEP).coerceIn(MapTuning.MIN_ZOOM, MapTuning.MAX_ZOOM)
        easeTo(CameraUpdateFactory.newLatLngZoom(LatLng(position.latitude, position.longitude), zoom), MapTuning.CLUSTER_ANIMATION_MS, zoom)
        return SelectOutcome.Zoomed
    }

    /** What the map shows right now, in the form the server's `bbox` filter takes. */
    fun visibleBounds(): GeoBounds? {
        val map = map ?: return null
        if (view.width == 0 || view.height == 0) return null
        val bounds = map.projection.visibleRegion.latLngBounds
        return GeoBounds.normalized(
            west = bounds.longitudeWest,
            south = bounds.latitudeSouth,
            east = bounds.longitudeEast,
            north = bounds.latitudeNorth,
        )
    }

    fun onLowMemory() {
        if (!released && !view.isDestroyed) view.onLowMemory()
    }

    /** Tears the map down for good; the controller is unusable afterwards. */
    fun release() {
        if (released) return
        released = true
        view.removeCallbacks(glideFrame)
        view.removeCallbacks(settle)
        glide.cancel()
        map?.removeOnCameraIdleListener(cameraIdle)
        if (BuildConfig.DEBUG_SCREENS) map?.setOnFpsChangedListener(null)
        view.removeOnDidFailLoadingMapListener(loadFailure)
        map = null
        markerSource = null
        viewLifecycle.destroy()
    }

    // ---- Map setup --------------------------------------------------------------------------------

    private fun onMapReady(map: MapLibreMap) {
        if (released) return
        this.map = map
        map.uiSettings.apply {
            setAllGesturesEnabled(false)
            setCompassEnabled(false)
            setLogoEnabled(false)
            setAttributionEnabled(false)
        }
        map.addOnCameraIdleListener(cameraIdle)
        view.addOnDidFailLoadingMapListener(loadFailure)
        if (BuildConfig.DEBUG_SCREENS) logFramesPerSecond(map)
        // The camera can only be fitted to the photos once the view has a size.
        view.doOnLayout { applyStartCamera() }
        loadStyle()
    }

    private fun loadStyle() {
        map?.setStyle(Style.Builder().fromUri(styleUrl)) { style -> onStyleLoaded(style) }
    }

    /** Debug and perf builds log the map's frame rate once a second (`adb logcat -s MapController`). */
    private fun logFramesPerSecond(map: MapLibreMap) {
        var lastLoggedMs = 0L
        // Called on the render thread, hence no camera or view access in here.
        map.setOnFpsChangedListener { fps ->
            val now = SystemClock.uptimeMillis()
            if (now - lastLoggedMs >= FPS_LOG_INTERVAL_MS) {
                lastLoggedMs = now
                Log.d(TAG, "map fps %.1f".format(fps))
            }
        }
    }

    private fun onStyleLoaded(style: Style) {
        if (released) return
        try {
            slimDown(style)
            addPhotoLayers(style)
        } catch (e: RuntimeException) {
            // A map without its photo markers is still a map; do not take the app down for it.
            Log.e(TAG, "Could not add the photo layers", e)
        }
        styleLoaded = true
        events.onStatus(MapStatus.Ready)
        scheduleSettle()
    }

    /** Removes what costs the most to draw and a photo map needs the least: 3D buildings and street-level labels. */
    private fun slimDown(style: Style) {
        for (layer in style.layers) {
            if (layer is FillExtrusionLayer || layer.id in UNNEEDED_LAYERS) style.removeLayer(layer)
        }
    }

    private fun addPhotoLayers(style: Style) {
        val options = GeoJsonOptions()
            .withCluster(true)
            .withClusterRadius(MapTuning.CLUSTER_RADIUS)
            .withClusterMaxZoom(MapTuning.CLUSTER_MAX_ZOOM)
            .withMaxZoom(MapTuning.MAX_ZOOM.toInt())
        val source = GeoJsonSource(SOURCE_ID, markers.toGeoJson(), options)
        markerSource = source
        style.addSource(source)

        val count = Expression.get(CLUSTER_COUNT)
        val colors = Expression.step(
            count,
            Expression.color(TIERS.first().color),
            *TIERS.drop(1).map { Expression.stop(it.fromCount, Expression.color(it.color)) }.toTypedArray(),
        )
        val radii = Expression.step(
            count,
            TIERS.first().radius,
            *TIERS.drop(1).map { Expression.stop(it.fromCount, it.radius) }.toTypedArray(),
        )
        style.addLayer(
            CircleLayer(CLUSTER_LAYER, SOURCE_ID)
                .withFilter(Expression.has(CLUSTER_COUNT))
                .withProperties(
                    PropertyFactory.circleColor(colors),
                    PropertyFactory.circleRadius(radii),
                    PropertyFactory.circleStrokeColor(Color.WHITE),
                    PropertyFactory.circleStrokeWidth(1.5f),
                    PropertyFactory.circleOpacity(0.92f),
                ),
        )
        style.addLayer(
            SymbolLayer(COUNT_LAYER, SOURCE_ID)
                .withFilter(Expression.has(CLUSTER_COUNT))
                .withProperties(
                    PropertyFactory.textField(Expression.get(CLUSTER_COUNT_LABEL)),
                    PropertyFactory.textFont(labelFont(style)),
                    PropertyFactory.textSize(13f),
                    PropertyFactory.textColor(COUNT_TEXT),
                    PropertyFactory.textAllowOverlap(true),
                    PropertyFactory.textIgnorePlacement(true),
                ),
        )
        style.addLayer(
            CircleLayer(POINT_LAYER, SOURCE_ID)
                .withFilter(Expression.not(Expression.has(CLUSTER_COUNT)))
                .withProperties(
                    PropertyFactory.circleColor(TIERS[1].color),
                    PropertyFactory.circleRadius(5.5f),
                    PropertyFactory.circleStrokeColor(Color.WHITE),
                    PropertyFactory.circleStrokeWidth(1.5f),
                ),
        )
    }

    /**
     * The count labels use a font the style's glyph server certainly has: one of the style's own, preferably a
     * medium weight (Immich's style also has italic ones, for water).
     */
    private fun labelFont(style: Style): Array<String> {
        val fonts = style.layers.mapNotNull { layer ->
            (layer as? SymbolLayer)?.textFont?.takeIf { it.isValue }?.value?.takeIf { it.isNotEmpty() }
        }
        return fonts.firstOrNull { font -> font.any { it.contains("Medium") } }
            ?: fonts.firstOrNull { font -> font.none { it.contains("Italic") } }
            ?: DEFAULT_FONT
    }

    private fun applyStartCamera() {
        val map = map ?: return
        if (released) return
        try {
            val start = startCamera
            if (start != null) {
                val zoom = start.zoom.takeIf { it.isFinite() } ?: MapTuning.DEFAULT_ZOOM
                map.moveCamera(
                    CameraUpdateFactory.newLatLngZoom(
                        LatLng(start.center.latitude.coerceIn(-90.0, 90.0), start.center.longitude),
                        zoom.coerceIn(MapTuning.MIN_ZOOM, MapTuning.MAX_ZOOM),
                    ),
                )
                return
            }
            val box = markers.bounds() ?: return
            val bounds = LatLngBounds.from(box.north, box.east, box.south, box.west)
            val padding = (MapTuning.FIT_PADDING_DP * density).toInt()
            val fitted = map.getCameraForLatLngBounds(bounds, intArrayOf(padding, padding, padding, padding))
            val zoom = fitted?.zoom?.takeIf { it.isFinite() } ?: MapTuning.DEFAULT_ZOOM
            map.moveCamera(
                CameraUpdateFactory.newLatLngZoom(
                    fitted?.target ?: bounds.center,
                    zoom.coerceIn(MapTuning.MIN_ZOOM, MapTuning.MAX_FIT_ZOOM),
                ),
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not set the starting view", e)
        }
    }

    // ---- Camera -----------------------------------------------------------------------------------

    private fun onGlideFrame() {
        val map = map
        if (map == null || released) {
            gliding = false
            return
        }
        val now = System.nanoTime()
        val elapsedMs = (now - lastGlideNanos) / NANOS_PER_MS
        // The map draws at most MAX_FPS frames, so moving the camera more often only costs.
        if (elapsedMs < MapTuning.PAN_FRAME_MS || SystemClock.uptimeMillis() < zoomBusyUntil) {
            view.postOnAnimation(glideFrame)
            return
        }
        lastGlideNanos = now
        glide.advance(elapsedMs)
        moveCameraBy(glide.stepX, glide.stepY)
        if (glide.isGliding) {
            view.postOnAnimation(glideFrame)
        } else {
            gliding = false
            scheduleSettle()
        }
    }

    /** Moves the camera so that what is [dx], [dy] screen pixels from the centre becomes the centre. */
    private fun moveCameraBy(dx: Float, dy: Float) {
        val map = map ?: return
        if ((dx == 0f && dy == 0f) || view.width == 0 || view.height == 0) return
        try {
            val target = map.projection.fromScreenLocation(PointF(view.width / 2f + dx, view.height / 2f + dy))
            if (!target.latitude.isFinite() || !target.longitude.isFinite()) return
            val point = GeoPoint(target.latitude, target.longitude).let { limits?.clamp(it) ?: it }
            map.moveCamera(CameraUpdateFactory.newLatLng(LatLng(point.latitude.coerceIn(-90.0, 90.0), point.longitude)))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not pan the map", e)
        }
    }

    private fun zoomBy(step: Double) {
        val map = map ?: return
        glide.cancel()
        // Repeated presses build on where the zoom is heading, not on wherever the animation has got to.
        val base = if (SystemClock.uptimeMillis() < zoomBusyUntil) zoomTarget else map.cameraPosition.zoom
        val zoom = (base + step).coerceIn(MapTuning.MIN_ZOOM, MapTuning.MAX_ZOOM)
        easeTo(CameraUpdateFactory.zoomTo(zoom), MapTuning.ZOOM_ANIMATION_MS, zoom)
    }

    private fun easeTo(update: CameraUpdate, durationMs: Int, zoom: Double) {
        val map = map ?: return
        zoomTarget = zoom
        zoomBusyUntil = SystemClock.uptimeMillis() + durationMs + ANIMATION_SLACK_MS
        map.easeCamera(update, durationMs)
    }

    private fun featureUnderCrosshair(map: MapLibreMap): Feature? {
        if (view.width == 0 || view.height == 0) return null
        val cx = view.width / 2f
        val cy = view.height / 2f
        val reach = MapTuning.SELECT_TOLERANCE_DP * density
        val hits = map.queryRenderedFeatures(RectF(cx - reach, cy - reach, cx + reach, cy + reach), CLUSTER_LAYER, POINT_LAYER)
        return hits.minByOrNull { feature ->
            val point = feature.geometry() as? Point ?: return@minByOrNull Float.MAX_VALUE
            val screen = map.projection.toScreenLocation(LatLng(point.latitude(), point.longitude()))
            (screen.x - cx) * (screen.x - cx) + (screen.y - cy) * (screen.y - cy)
        }
    }

    private fun scheduleSettle() {
        view.removeCallbacks(settle)
        view.postDelayed(settle, MapTuning.SETTLE_MS)
    }

    private fun publishSettled() {
        val map = map ?: return
        if (released) return
        val bounds = visibleBounds() ?: return
        val camera = map.cameraPosition
        val target = camera.target ?: return
        events.onSettled(markers.summarize(bounds), MapCamera(GeoPoint(target.latitude, target.longitude), camera.zoom))
    }

    private fun isOnline(): Boolean = runCatching {
        val connectivity = appContext.getSystemService(ConnectivityManager::class.java) ?: return true
        val network = connectivity.activeNetwork ?: return false
        connectivity.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(true)

    private class Tier(val fromCount: Int, val color: Int, val radius: Float)

    private companion object {
        const val TAG = "MapController"
        const val NANOS_PER_MS = 1_000_000f
        const val ANIMATION_SLACK_MS = 40L
        const val FPS_LOG_INTERVAL_MS = 1_000L

        const val SOURCE_ID = "immich-photos"
        const val CLUSTER_LAYER = "immich-photo-clusters"
        const val COUNT_LAYER = "immich-photo-cluster-counts"
        const val POINT_LAYER = "immich-photo-points"
        const val CLUSTER_COUNT = "point_count"
        const val CLUSTER_COUNT_LABEL = "point_count_abbreviated"

        /** The Immich dark style's own background, shown until the first tiles arrive. */
        val BACKGROUND = Color.parseColor("#0E121B")
        val COUNT_TEXT = Color.parseColor("#0B1C3D")

        /** Bigger clusters are bigger and warmer: under 10 photos, 10 to 99, 100 to 999, and 1000 or more. */
        val TIERS = listOf(
            Tier(0, Color.parseColor("#7FA7E8"), 14f),
            Tier(10, Color.parseColor("#ACCBFA"), 18f),
            Tier(100, Color.parseColor("#F2C37A"), 22f),
            Tier(1_000, Color.parseColor("#F29F7A"), 26f),
        )

        /** Ids in the Immich (Protomaps) dark style that are noise on a photo map; absent ones are skipped. */
        val UNNEEDED_LAYERS = setOf("address_label", "pois", "roads_shields", "roads_oneway", "water_waterway_label")

        val DEFAULT_FONT = arrayOf("Noto Sans Medium")

        @Volatile
        var ambientCacheLimited = false

        /** The cache is process-wide, so it only needs limiting once, whatever number of maps come and go. */
        fun limitAmbientCacheOnce(context: Context) {
            if (ambientCacheLimited) return
            ambientCacheLimited = true
            OfflineManager.getInstance(context).setMaximumAmbientCacheSize(
                MapTuning.AMBIENT_CACHE_BYTES,
                object : OfflineManager.FileSourceCallback {
                    override fun onSuccess() = Unit

                    override fun onError(message: String) {
                        Log.w(TAG, "Could not limit the map cache: $message")
                    }
                },
            )
        }
    }
}

/**
 * Drives [MapView]'s lifecycle from the host's. Each step happens at most once and in order, whatever order the
 * events come in: with Navigation Compose the screen can leave composition while its entry's lifecycle is still
 * resumed, and [destroy] then has to do the pause, stop and destroy itself.
 */
private class MapViewLifecycle(private val view: MapView) : LifecycleEventObserver {
    private enum class Stage { New, Created, Started, Resumed, Destroyed }

    private var stage = Stage.New

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_CREATE -> raiseTo(Stage.Created)
            Lifecycle.Event.ON_START -> raiseTo(Stage.Started)
            Lifecycle.Event.ON_RESUME -> raiseTo(Stage.Resumed)
            Lifecycle.Event.ON_PAUSE -> lowerTo(Stage.Started)
            Lifecycle.Event.ON_STOP -> lowerTo(Stage.Created)
            Lifecycle.Event.ON_DESTROY -> destroy()
            else -> Unit
        }
    }

    fun destroy() = lowerTo(Stage.Destroyed)

    private fun raiseTo(target: Stage) {
        if (stage == Stage.Destroyed) return
        if (stage < Stage.Created && target >= Stage.Created) {
            view.onCreate(null)
            stage = Stage.Created
        }
        if (stage < Stage.Started && target >= Stage.Started) {
            view.onStart()
            stage = Stage.Started
        }
        if (stage < Stage.Resumed && target >= Stage.Resumed) {
            view.onResume()
            stage = Stage.Resumed
        }
    }

    private fun lowerTo(target: Stage) {
        if (stage == Stage.Destroyed) return
        if (stage > Stage.Started && target <= Stage.Started) {
            view.onPause()
            stage = Stage.Started
        }
        if (stage > Stage.Created && target <= Stage.Created) {
            view.onStop()
            stage = Stage.Created
        }
        if (target == Stage.Destroyed) {
            if (stage != Stage.New) view.onDestroy()
            stage = Stage.Destroyed
        }
    }
}
