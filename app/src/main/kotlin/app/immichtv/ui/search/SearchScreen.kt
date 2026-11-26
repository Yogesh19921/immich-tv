package app.immichtv.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.di.AppSettings
import app.immichtv.di.AssetSourceRegistry
import app.immichtv.di.SessionServices
import app.immichtv.ui.components.TopLevelScaffold
import app.immichtv.ui.components.TopTab
import app.immichtv.ui.components.TvTextField
import app.immichtv.ui.library.NavTile
import app.immichtv.ui.photos.AssetGridContent
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

/** Search: a text field (Select opens the on-screen keyboard), recent searches, and a result grid. */
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    services: SessionServices,
    registry: AssetSourceRegistry,
    settings: AppSettings,
    columns: Int,
    onTab: (TopTab) -> Unit,
    onSettings: () -> Unit,
    onOpenViewer: (sourceKey: String, index: Int) -> Unit,
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val recents by settings.recentSearches.collectAsStateWithLifecycle()
    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (results == null) fieldFocus.requestFocus() }

    TopLevelScaffold(selected = null, onTab = onTab, onSearch = {}, onSettings = onSettings) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            TvTextField(
                label = stringResource(R.string.immich_search_your_photos),
                value = query,
                onValueChange = viewModel::setQuery,
                imeAction = ImeAction.Search,
                onImeAction = { viewModel.submit() },
                modifier = Modifier.weight(1f).focusRequester(fieldFocus),
            )
            Button(
                onClick = { viewModel.submit() },
                colors = ButtonDefaults.colors(
                    containerColor = ImmichColors.Primary,
                    contentColor = ImmichColors.OnPrimary,
                    focusedContainerColor = ImmichColors.TextPrimary,
                    focusedContentColor = ImmichColors.OnPrimary,
                ),
                modifier = Modifier.width(130.dp),
            ) { Text(stringResource(R.string.immich_search)) }
        }

        val source = results
        if (source != null) {
            AssetGridContent(
                source = source,
                media = services.media,
                registry = registry,
                columns = columns,
                onOpenViewer = onOpenViewer,
                onRetry = viewModel::retry,
                emptyText = stringResource(R.string.immich_search_no_result),
                modifier = Modifier.fillMaxSize(),
            )
        } else if (recents.isNotEmpty()) {
            Column(modifier = Modifier.padding(top = 8.dp)) {
                Text(
                    stringResource(R.string.immich_recent_searches),
                    color = ImmichColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 6.dp),
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    contentPadding = PaddingValues(horizontal = Dimens.ScreenPaddingHorizontal),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(recents, key = { it }) { recent ->
                        NavTile(label = recent, onClick = { viewModel.submit(recent) })
                    }
                }
            }
        }
    }
}
