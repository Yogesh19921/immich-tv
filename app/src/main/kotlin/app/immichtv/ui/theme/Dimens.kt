package app.immichtv.ui.theme

import androidx.compose.ui.unit.dp

/** Layout constants for the 960 x 540 dp canvas of a 1080p TV. */
object Dimens {
    /** Overscan-safe margins (5% horizontally, 5% vertically). */
    val ScreenPaddingHorizontal = 48.dp
    val ScreenPaddingVertical = 27.dp

    val GridSpacing = 3.dp
    val TileCorner = 0.dp
    val CardCorner = 6.dp
    val FocusBorder = 3.dp
    const val FocusScale = 1.06f

    const val PhotoGridColumns = 8
    const val PhotoTileAspect = 4f / 3f
}
