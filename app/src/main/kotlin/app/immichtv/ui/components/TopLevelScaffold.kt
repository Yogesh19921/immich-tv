package app.immichtv.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import app.immichtv.R
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

/** The top-level destinations shown in the tab bar, in order. */
enum class TopTab(val id: String, @StringRes val label: Int) {
    Home("home", R.string.tab_home),
    Photos("photos", R.string.immich_photos),
    Videos("videos", R.string.immich_videos),
    Albums("albums", R.string.immich_albums),
    People("people", R.string.immich_people),
    Places("places", R.string.immich_places),
    Library("library", R.string.immich_library),
}

/**
 * Common frame of every top-level screen: the dark gradient background and the tab bar at the top
 * (current tab highlighted). [trailingText] sits at the right of the bar, e.g. "32,784 items".
 */
@Composable
fun TopLevelScaffold(
    selected: TopTab?,
    onTab: (TopTab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    trailingText: String? = null,
    onSlideshow: (() -> Unit)? = null,
    background: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val specs = TopTab.entries.map { TabSpec(it.id, stringResource(it.label)) }
    val byId = remember { TopTab.entries.associateBy { it.id } }
    val selectedFocus = remember { FocusRequester() }
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(ImmichColors.BackgroundTop, ImmichColors.Background))),
    ) {
        background()
        Column(modifier = Modifier.fillMaxSize().padding(top = Dimens.ScreenPaddingVertical)) {
            TopTabBar(
                tabs = specs,
                selectedId = selected?.id.orEmpty(),
                onSelect = { spec -> byId[spec.id]?.let(onTab) },
                onSearch = onSearch,
                onSettings = onSettings,
                selectedFocus = if (selected != null) selectedFocus else null,
                trailingText = trailingText,
                onSlideshow = onSlideshow,
            )
            content()
        }
    }
}
