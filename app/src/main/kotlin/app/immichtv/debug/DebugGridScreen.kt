package app.immichtv.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.immichtv.ui.components.PhotoGrid
import app.immichtv.ui.components.TileUi
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

private val SampleHashes = listOf(
    "JggiBoCHeIePeIiFd3h3iIeIAAAAAAA=",
    "XDkGFQS+aHlwmmTXauFjrK2gwgkq",
    "jhgOFQIIhXx1Z5aJd3h3dwdtY/IG",
    "TxgKBYA3iXd/dYiJd5h4ieB/Ifw3",
    "DfgRDQIIl4Z4GMeYd3iXmPeJfZ/o",
    "SOgFDQAKyIV4aJh3iHiIiBiAew9V",
)

/**
 * Debug-only screen (launch with `--es debug_screen grid`): a 6,000-tile grid that uses ThumbHash
 * previews only, so Compose layout/focus/scroll cost can be measured on the device without network.
 */
@Composable
fun DebugGridScreen(total: Int = 6000) {
    var focusedIndex by remember { mutableIntStateOf(0) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstFocus.requestFocus() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ImmichColors.Background)
            .padding(top = Dimens.ScreenPaddingVertical),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Dimens.ScreenPaddingHorizontal),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Debug grid", style = MaterialTheme.typography.titleLarge)
            Text("$total items | focused #$focusedIndex", style = MaterialTheme.typography.bodyLarge, color = ImmichColors.TextSecondary)
        }
        PhotoGrid(
            count = total,
            tileAt = { i ->
                TileUi(
                    id = i.toString(),
                    imageUrl = null,
                    thumbHash = SampleHashes[(i * 7 + i / 8) % SampleHashes.size],
                    isVideo = i % 17 == 0,
                    durationText = if (i % 17 == 0) "0:${10 + i % 50}" else null,
                    isFavorite = i % 29 == 0,
                )
            },
            firstItemFocus = firstFocus,
            onTileFocused = { focusedIndex = it },
        )
    }
}
