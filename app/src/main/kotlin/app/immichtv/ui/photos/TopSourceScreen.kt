package app.immichtv.ui.photos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.immichtv.R
import app.immichtv.core.data.AssetSource
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.di.SessionServices
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.TopLevelScaffold
import app.immichtv.ui.components.TopTab

/** A tab-bar screen whose body is a photo grid over one [AssetSource] (Photos, Videos). */
@Composable
fun TopSourceScreen(
    tab: TopTab,
    source: AssetSource,
    services: SessionServices,
    registry: AssetSourceRegistry,
    columns: Int,
    emptyText: String,
    onRetry: () -> Unit,
    onTab: (TopTab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onOpenViewer: (sourceKey: String, index: Int) -> Unit,
    onSlideshow: (() -> Unit)? = null,
) {
    val snapshot by source.snapshot.collectAsStateWithLifecycle()
    TopLevelScaffold(
        selected = tab,
        onTab = onTab,
        onSearch = onSearch,
        onSettings = onSettings,
        onSlideshow = onSlideshow,
        trailingText = if (snapshot.total > 0) countLabel(R.plurals.immich_items_count, snapshot.total, snapshot.hasMore) else null,
    ) {
        AssetGridContent(
            source = source,
            media = services.media,
            registry = registry,
            columns = columns,
            onOpenViewer = onOpenViewer,
            onRetry = onRetry,
            emptyText = emptyText,
            modifier = Modifier,
            services = services,
        )
    }
}
