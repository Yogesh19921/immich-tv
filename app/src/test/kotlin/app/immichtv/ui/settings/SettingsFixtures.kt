package app.immichtv.ui.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import app.immichtv.core.data.AlbumItem
import app.immichtv.core.data.ServerCapabilities
import app.immichtv.di.AppSettings
import app.immichtv.slideshow.FakeSharedPreferences
import app.immichtv.slideshow.SlideshowSettingsRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException

/** A Context that only knows its SharedPreferences, enough for [AppSettings] in a JVM test. */
internal class FakeContext(private val prefs: SharedPreferences = FakeSharedPreferences()) : ContextWrapper(null) {
    override fun getApplicationContext(): Context = this

    override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
}

internal class FakeDevice(var status: ScreensaverStatus = defaultStatus) : ScreensaverDevice {
    var selectResult = true
    var systemSettingsResult = true
    var selectCalls = 0
    var systemSettingsCalls = 0

    override fun status(): ScreensaverStatus = status

    override fun trySelect(): Boolean {
        selectCalls++
        if (selectResult) status = status.copy(selected = true)
        return selectResult
    }

    override fun openSystemSettings(): Boolean {
        systemSettingsCalls++
        return systemSettingsResult
    }

    companion object {
        val defaultStatus = ScreensaverStatus(packageName = "app.immichtv", selected = false, canSelfConfigure = false, fireOs = false)
    }
}

internal class FakeCaches(var usage: CacheUsage = CacheUsage(10_000, 2_000, 5_000)) : ImageCaches {
    var clearCalls = 0
    var failClear = false

    /** When set, [clear] waits for it, so a test can look at the state while clearing is under way. */
    var clearGate: CompletableDeferred<Unit>? = null

    override suspend fun usage(): CacheUsage = usage

    override suspend fun clear() {
        clearCalls++
        clearGate?.await()
        if (failClear) throw IOException("disk full")
        usage = CacheUsage(0, 0, 0)
    }
}

internal fun album(id: String, name: String, count: Int = 3) = AlbumItem(
    id = id,
    name = name,
    description = "",
    assetCount = count,
    coverAssetId = null,
    shared = false,
    startDate = null,
    endDate = null,
)

internal val testAccount = AccountInfo(
    userName = "Jane Doe",
    userEmail = "jane@example.com",
    serverUrl = "http://192.168.1.5:2283",
    appVersion = "0.1.0",
)

/** Everything a [SettingsViewModel] needs, backed by in-memory preferences and fakes. */
internal class SettingsFixture(
    val capabilities: MutableStateFlow<ServerCapabilities> = MutableStateFlow(ServerCapabilities(version = "3.4.2", smartSearch = true, map = true)),
    val device: FakeDevice = FakeDevice(),
    val caches: FakeCaches = FakeCaches(),
    var albums: suspend () -> List<AlbumItem> = { listOf(album("b", "Beach"), album("a", "autumn"), album("c", "Camping")) },
) {
    val appSettings = AppSettings(FakeContext())
    val slideshow = SlideshowSettingsRepository(FakeSharedPreferences())
    var albumLoads = 0

    fun viewModel(): SettingsViewModel = SettingsViewModel(
        account = testAccount,
        capabilities = capabilities,
        appSettings = appSettings,
        slideshow = slideshow,
        device = device,
        caches = caches,
        loadAlbums = {
            albumLoads++
            albums()
        },
    )
}
