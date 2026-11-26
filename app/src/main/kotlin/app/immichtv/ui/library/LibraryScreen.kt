package app.immichtv.ui.library

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.ui.components.AppIcons
import app.immichtv.ui.components.FocusCard
import app.immichtv.ui.components.FocusGrid
import app.immichtv.ui.components.TopLevelScaffold
import app.immichtv.ui.components.TopTab
import app.immichtv.ui.theme.ImmichColors

/** Destinations of the Library tab. */
enum class LibraryEntry(val id: String, @StringRes val label: Int, val icon: ImageVector) {
    Favorites("favorites", R.string.immich_favorites, AppIcons.Favorite),
    RecentlyAdded("recent", R.string.immich_recently_added, AppIcons.Schedule),
    Archive("archive", R.string.immich_archive, AppIcons.Archive),
    Trash("trash", R.string.immich_trash, AppIcons.Delete),
    Folders("folders", R.string.immich_folders, AppIcons.Folder),
    Tags("tags", R.string.immich_tags, AppIcons.Label),
    LockedFolder("locked", R.string.immich_locked_folder, AppIcons.Lock),
    SharedLinks("shared_links", R.string.immich_shared_links, AppIcons.Link),
    Partners("partners", R.string.immich_partners, AppIcons.People),
    Map("map", R.string.immich_map, AppIcons.Map),
    Slideshow("slideshow", R.string.immich_slideshow, AppIcons.Slideshow),
    ;

    /** The entries that only exist to change things (restore or empty the bin, manage links and partners). */
    val managesThings: Boolean get() = this == Trash || this == SharedLinks || this == Partners

    companion object {
        fun fromId(id: String): LibraryEntry? = entries.firstOrNull { it.id == id }
    }
}

/** The Library tab: tiles for everything that is not the plain timeline. [manage] adds the entries that change things. */
@Composable
fun LibraryScreen(
    onTab: (TopTab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onOpen: (LibraryEntry) -> Unit,
    showMap: Boolean = true,
    manage: Boolean = true,
) {
    val entries = remember(showMap, manage) {
        LibraryEntry.entries.filter { (it != LibraryEntry.Map || showMap) && (manage || !it.managesThings) }
    }
    TopLevelScaffold(selected = TopTab.Library, onTab = onTab, onSearch = onSearch, onSettings = onSettings) {
        FocusGrid(items = entries, keyOf = { it.id }, columns = 4) { entry, focus ->
            NavTile(
                label = stringResource(entry.label),
                icon = entry.icon,
                modifier = focus,
                onClick = { onOpen(entry) },
            )
        }
    }
}

/** A large tile used for navigation lists (library entries, folders, tags): optional icon, label and detail. */
@Composable
fun NavTile(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    icon: ImageVector? = null,
) {
    FocusCard(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(84.dp)
            .background(ImmichColors.Surface, RoundedCornerShape(8.dp)),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (icon != null) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.size(42.dp).background(ImmichColors.SurfaceVariant, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        imageVector = icon,
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(ImmichColors.Primary),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    label,
                    fontSize = 18.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.Medium,
                    color = ImmichColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (detail != null) Text(detail, fontSize = 13.sp, color = ImmichColors.TextSecondary, maxLines = 1)
            }
        }
    }
}
