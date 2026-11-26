package app.immichtv.ui.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import app.immichtv.ui.components.AppIcons

/** Material icon paths (Apache-2.0) that [AppIcons] does not have; same 24 x 24 viewport. */
internal object SettingsIcons {
    private fun icon(name: String, pathData: String): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(pathData = PathParser().parsePathString(pathData).toNodes(), fill = SolidColor(Color.Black))
            .build()

    val Person: ImageVector by lazy {
        icon(
            "Person",
            "M12,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4zM12,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z",
        )
    }

    val Tv: ImageVector by lazy {
        icon(
            "Tv",
            "M21,3H3c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h5v2h8v-2h5c1.1,0 1.99,-0.9 1.99,-2L23,5c0,-1.1 -0.9,-2 -2,-2zM21,17H3V5h18v12z",
        )
    }

    val Storage: ImageVector by lazy {
        icon(
            "Storage",
            "M2,20h20v-4L2,16v4zM4,17h2v2L4,19v-2zM2,4v4h20L22,4L2,4zM6,7L4,7L4,5h2v2zM2,14h20v-4L2,10v4zM4,11h2v2L4,13v-2z",
        )
    }

    val Logout: ImageVector by lazy {
        icon(
            "Logout",
            "M17,7l-1.41,1.41L18.17,11H8v2h10.17l-2.58,2.58L17,17l5,-5zM4,5h8V3H4c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h8v-2H4V5z",
        )
    }

    /** An icon that draws nothing, to keep the labels of a list aligned when only some rows show an icon. */
    val Blank: ImageVector by lazy {
        ImageVector.Builder(name = "Blank", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).build()
    }

    fun forCategory(category: SettingsCategory): ImageVector = when (category) {
        SettingsCategory.ACCOUNT -> Person
        SettingsCategory.PHOTOS -> AppIcons.PhotoLibrary
        SettingsCategory.SLIDESHOW -> AppIcons.Slideshow
        SettingsCategory.SCREENSAVER -> Tv
        SettingsCategory.STORAGE -> Storage
        SettingsCategory.ABOUT -> AppIcons.Info
    }
}
