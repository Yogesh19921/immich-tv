package app.immichtv.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.AlbumItem
import app.immichtv.ui.common.DetailScaffold
import app.immichtv.ui.common.Load
import app.immichtv.ui.components.PanelOverlay
import app.immichtv.ui.components.requestFocusWhenReady
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val TOAST_MS = 2_600L
private val CategoryColumnWidth = 232.dp

/** The focus requester of each row, created on first use so that code outside the lazy list can focus a row. */
private class RowFocusRequesters {
    private val requesters = HashMap<RowId, FocusRequester>()

    operator fun get(id: RowId): FocusRequester = requesters.getOrPut(id) { FocusRequester() }
}

private class Holder<T>(var value: T)

/**
 * The settings screen: categories on the left, the rows of the open category on the right, panels over both.
 *
 * Focus: the category list and the pane are two focus groups. Moving between categories shows each one's rows at
 * once; a press towards the pane (Right, Left in a right-to-left layout) or Select enters it on the row that was
 * focused last; the opposite press on a row that does not use it returns to the open category. Back is not handled
 * here: it closes a panel ([PanelOverlay]) or leaves the screen.
 */
@Composable
internal fun SettingsLayout(viewModel: SettingsViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val categoryFocus = remember { SettingsCategory.entries.associateWith { FocusRequester() } }
    val rowFocus = remember { RowFocusRequesters() }
    val listStates = SettingsCategory.entries.map { rememberLazyListState() }
    val panelOrigin = remember { Holder<RowId?>(null) }
    state.panel.origin?.let { panelOrigin.value = it }
    // The panel sliding out has to keep drawing what it showed: by then the live state has no panel any more, and a
    // panel that empties itself would take the focus with it.
    var panelState by remember { mutableStateOf(state) }
    if (state.panel != SettingsPanel.None) panelState = state

    var toast by remember { mutableStateOf<SettingsText?>(null) }
    LaunchedEffect(viewModel) {
        viewModel.messages.collectLatest {
            toast = it
            delay(TOAST_MS)
            toast = null
        }
    }

    // Focus starts where it was (after coming back from the preview), else on the open category.
    LaunchedEffect(Unit) {
        val paneTarget = if (viewModel.paneHadFocus) viewModel.entryRow() else null
        val inPane = paneTarget != null && rowFocus[paneTarget].requestFocusWhenReady()
        if (!inPane) categoryFocus.getValue(viewModel.state.value.category).requestFocusWhenReady()
    }

    val enterPane: () -> Unit = {
        viewModel.entryRow()?.let { target -> scope.launch { rowFocus[target].requestFocusWhenReady() } }
    }
    val onHorizontal: (SettingsRow, Int, Boolean) -> Boolean = { row, direction, isRepeat ->
        when (val outcome = row.onHorizontalKey(direction, isRepeat)) {
            is RowKeyOutcome.Adjust -> {
                viewModel.adjust(row.id, outcome.direction)
                true
            }
            RowKeyOutcome.LeaveToCategories -> {
                runCatching { categoryFocus.getValue(state.category).requestFocus() }
                true
            }
            RowKeyOutcome.Consume -> true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        DetailScaffold(title = stringResource(R.string.immich_settings)) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = Dimens.ScreenPaddingHorizontal, end = Dimens.ScreenPaddingHorizontal, bottom = Dimens.ScreenPaddingVertical),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                CategoryList(
                    selected = state.category,
                    requesters = categoryFocus,
                    rtl = rtl,
                    onFocused = viewModel::onCategoryFocused,
                    onEnterPane = enterPane,
                    modifier = Modifier.width(CategoryColumnWidth),
                )
                SettingsPane(
                    state = state,
                    listState = listStates[state.category.ordinal],
                    rowFocus = rowFocus,
                    viewModel = viewModel,
                    rtl = rtl,
                    onHorizontal = onHorizontal,
                    modifier = Modifier.weight(1f).fillMaxSize(),
                )
            }
        }

        PanelOverlay(
            visible = state.panel != SettingsPanel.None,
            onDismiss = viewModel::dismissPanel,
            returnFocusTo = panelOrigin.value?.let { rowFocus[it] },
        ) {
            FocusTrap { PanelContent(panelState, albums, viewModel) }
        }

        toast?.let { message ->
            Box(modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp)) {
                Text(
                    text = message.resolve(),
                    fontSize = 16.sp,
                    color = ImmichColors.TextPrimary,
                    modifier = Modifier
                        .background(ImmichColors.Surface.copy(alpha = 0.92f), RoundedCornerShape(24.dp))
                        .padding(horizontal = 22.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun PanelContent(state: SettingsUiState, albums: Load<List<AlbumItem>>, viewModel: SettingsViewModel) {
    when (val panel = state.panel) {
        SettingsPanel.None -> Unit
        is SettingsPanel.Choices -> {
            val row = state.rows.firstOrNull { it.id == panel.row } as? SettingsRow.Choice
            if (row != null) ChoicePanel(row) { index -> viewModel.choose(panel.row, index) }
        }
        SettingsPanel.Albums -> AlbumPanel(albums, state.albumId, onPick = viewModel::pickAlbum, onRetry = viewModel::reloadAlbums)
        SettingsPanel.ConfirmSignOut -> SignOutPanel(state.signingOut, onConfirm = viewModel::confirmSignOut, onCancel = viewModel::dismissPanel)
        SettingsPanel.Licenses -> LicensesPanel()
    }
}

// ---- Categories ------------------------------------------------------------------------------

@Composable
private fun CategoryList(
    selected: SettingsCategory,
    requesters: Map<SettingsCategory, FocusRequester>,
    rtl: Boolean,
    onFocused: (SettingsCategory) -> Unit,
    onEnterPane: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(top = 12.dp)
            // Up and Down stop at the ends instead of jumping into the pane, and nothing is on the outer side.
            .focusProperties {
                stopDpadExit(up = true, down = true, left = !rtl, right = rtl)
                // Whatever puts focus into the list, the system re-focusing the screen included, lands on the open
                // category: landing on another one would switch the pane.
                onEnter = { requesters.getValue(selected).requestFocus() }
            }
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SettingsCategory.entries.forEach { category ->
            CategoryItem(
                category = category,
                selected = category == selected,
                requester = requesters.getValue(category),
                rtl = rtl,
                onFocused = { onFocused(category) },
                onEnterPane = onEnterPane,
            )
        }
    }
}

@Composable
private fun CategoryItem(
    category: SettingsCategory,
    selected: Boolean,
    requester: FocusRequester,
    rtl: Boolean,
    onFocused: () -> Unit,
    onEnterPane: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val enterKey = if (rtl) Key.DirectionLeft else Key.DirectionRight
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(
                when {
                    focused -> Color.White.copy(alpha = 0.16f)
                    selected -> ImmichColors.SurfaceVariant
                    else -> Color.Transparent
                },
                shape,
            )
            .then(if (focused) Modifier.border(2.dp, ImmichColors.FocusOutline, shape) else Modifier)
            .focusRequester(requester)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == enterKey) {
                    onEnterPane()
                    true
                } else {
                    false
                }
            }
            .clickable(onClick = onEnterPane)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Image(
            imageVector = SettingsIcons.forCategory(category),
            contentDescription = null,
            colorFilter = ColorFilter.tint(if (selected || focused) ImmichColors.Primary else ImmichColors.TextSecondary),
            modifier = Modifier.size(22.dp),
        )
        Text(
            stringResource(category.label),
            fontSize = 17.sp,
            color = if (selected || focused) ImmichColors.TextPrimary else ImmichColors.TextSecondary,
            maxLines = 1,
        )
    }
}

// ---- Pane ------------------------------------------------------------------------------------

@Composable
private fun SettingsPane(
    state: SettingsUiState,
    listState: LazyListState,
    rowFocus: RowFocusRequesters,
    viewModel: SettingsViewModel,
    rtl: Boolean,
    onHorizontal: (SettingsRow, Int, Boolean) -> Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            // Up and Down stop at the first and last row and nothing is on the outer side; the rows handle the way
            // back to the categories themselves.
            .focusProperties { stopDpadExit(up = true, down = true, left = rtl, right = !rtl) }
            .focusGroup(),
    ) {
        key(state.category) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(state.rows, key = { it.id.name }, contentType = { it::class }) { row ->
                    SettingsRowView(
                        row = row,
                        callbacks = RowCallbacks(
                            requester = rowFocus[row.id],
                            rtl = rtl,
                            onFocused = { viewModel.onRowFocused(row.id) },
                            onActivate = { viewModel.activate(row.id) },
                            onHorizontal = { direction, isRepeat -> onHorizontal(row, direction, isRepeat) },
                        ),
                    )
                }
            }
        }
    }
}
