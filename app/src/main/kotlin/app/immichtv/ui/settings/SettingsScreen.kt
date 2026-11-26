package app.immichtv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.di.AppSettings
import app.immichtv.ui.common.DetailScaffold
import app.immichtv.ui.components.FocusCard
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

/**
 * The old flat settings list. Superseded by [SettingsHost]; it stays only so that `AppNav` keeps compiling until the
 * destination is switched over, then delete this file.
 */
@Deprecated("Use SettingsHost, the category-based settings screen.")
@Composable
fun SettingsScreen(
    userName: String,
    serverUrl: String,
    serverVersion: String,
    appVersion: String,
    gridColumns: Int,
    onGridColumns: (Int) -> Unit,
    fullQuality: Boolean,
    onFullQuality: (Boolean) -> Unit,
    showPartners: Boolean,
    onShowPartners: (Boolean) -> Unit,
    onSignOut: () -> Unit,
    extraRows: @Composable () -> Unit = {},
) {
    DetailScaffold(title = stringResource(R.string.immich_settings)) {
        LazyColumn(
            modifier = Modifier.padding(horizontal = Dimens.ScreenPaddingHorizontal),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                InfoRow(title = stringResource(R.string.settings_signed_in_as), value = userName)
            }
            item {
                InfoRow(title = stringResource(R.string.settings_server), value = serverUrl)
            }
            item {
                SettingRow(
                    title = stringResource(R.string.settings_grid_columns),
                    value = gridColumns.toString(),
                    hint = "<  >",
                    onLeft = { onGridColumns(gridColumns - 1) },
                    onRight = { onGridColumns(gridColumns + 1) },
                    onClick = { onGridColumns(if (gridColumns >= AppSettings.MAX_COLUMNS) AppSettings.MIN_COLUMNS else gridColumns + 1) },
                )
            }
            item {
                SettingRow(
                    title = stringResource(R.string.settings_full_quality),
                    value = stringResource(if (fullQuality) R.string.settings_on else R.string.settings_off),
                    onClick = { onFullQuality(!fullQuality) },
                )
            }
            item {
                SettingRow(
                    title = stringResource(R.string.settings_show_partners),
                    value = stringResource(if (showPartners) R.string.settings_on else R.string.settings_off),
                    onClick = { onShowPartners(!showPartners) },
                )
            }
            item { extraRows() }
            item {
                InfoRow(title = stringResource(R.string.settings_about), value = "Immich TV $appVersion  ·  Immich server $serverVersion")
            }
            item {
                SettingRow(
                    title = stringResource(R.string.immich_sign_out),
                    value = "",
                    onClick = onSignOut,
                )
            }
        }
    }
}

@Composable
private fun InfoRow(title: String, value: String) {
    Row(
        modifier = Modifier
            .width(620.dp)
            .height(48.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, fontSize = 17.sp, color = ImmichColors.TextSecondary)
        Text(value, fontSize = 17.sp, color = ImmichColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 24.dp))
    }
}

@Composable
fun SettingRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    onLeft: (() -> Unit)? = null,
    onRight: (() -> Unit)? = null,
) {
    FocusCard(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
            .width(620.dp)
            .height(52.dp)
            .background(ImmichColors.Surface, RoundedCornerShape(8.dp))
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> onLeft?.let { it(); true } ?: false
                    Key.DirectionRight -> onRight?.let { it(); true } ?: false
                    else -> false
                }
            },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.CenterStart).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, fontSize = 18.sp, color = ImmichColors.TextPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (hint != null) Text(hint, fontSize = 14.sp, color = ImmichColors.TextSecondary)
                Text(value, fontSize = 18.sp, color = ImmichColors.Primary)
            }
        }
    }
}
