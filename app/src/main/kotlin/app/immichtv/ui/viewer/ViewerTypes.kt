package app.immichtv.ui.viewer

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.immichtv.ui.library.Collections

/** Where the viewer's assets come from; decides which actions make sense for the current photo. */
sealed interface ViewerContext {
    /** The timeline, search results, a person, a place, a tag, a folder, a memory ... */
    data object Library : ViewerContext
    data object Favorites : ViewerContext
    data object Trash : ViewerContext
    data object Archive : ViewerContext
    data object Locked : ViewerContext
    data class Album(val albumId: String) : ViewerContext

    companion object {
        const val LOCKED_KEY = "collection:locked"

        fun fromSourceKey(key: String): ViewerContext = when {
            key == "collection:${Collections.FAVORITES}" -> Favorites
            key == "collection:${Collections.TRASH}" -> Trash
            key == "collection:${Collections.ARCHIVE}" -> Archive
            key == LOCKED_KEY -> Locked
            key.startsWith("collection:${Collections.ALBUM}") -> Album(key.removePrefix("collection:${Collections.ALBUM}"))
            else -> Library
        }
    }
}

/** The side panel currently open over the viewer. */
sealed interface ViewerPanel {
    data object None : ViewerPanel
    data object Options : ViewerPanel
    data object Info : ViewerPanel
    data object AlbumPicker : ViewerPanel
    data object NewAlbum : ViewerPanel
    data object Tags : ViewerPanel
    data object NewTag : ViewerPanel
    data object Description : ViewerPanel
    data object Comments : ViewerPanel
    data object EditFaces : ViewerPanel
    data object PersonPhoto : ViewerPanel
    data class Confirm(val action: ConfirmAction) : ViewerPanel
}

/** Actions that ask "are you sure?" first. */
enum class ConfirmAction { TRASH, DELETE_PERMANENTLY, REMOVE_FROM_ALBUM, UNSTACK }

/** A message for a toast, resolved to text in the UI so the view model needs no Context. */
class UiText(@StringRes val id: Int, vararg val args: Any)

@Composable
fun UiText.resolve(): String = stringResource(id, *args)
