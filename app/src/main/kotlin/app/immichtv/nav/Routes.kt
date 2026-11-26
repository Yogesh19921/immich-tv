package app.immichtv.nav

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object PhotosRoute

@Serializable
data object VideosRoute

@Serializable
data object AlbumsRoute

@Serializable
data object PeopleRoute

/** Steps through the people without a name, one face at a time. */
@Serializable
data object NamePeopleRoute

@Serializable
data object PlacesRoute

@Serializable
data object LibraryRoute

/** The PIN-protected locked folder. */
@Serializable
data object LockedFolderRoute

@Serializable
data object SharedLinksRoute

@Serializable
data object PartnersRoute

@Serializable
data object SearchRoute

@Serializable
data object SettingsRoute

@Serializable
data object TagsRoute

/** A photo grid for an album, person, place, favorites, ...; [kind] is a `Collections` id. */
@Serializable
data class CollectionRoute(val kind: String, val title: String)

/** One level of the folder tree; [path] is empty for the root. */
@Serializable
data class FolderRoute(val path: String)

@Serializable
data class ViewerRoute(val sourceKey: String, val index: Int)

@Serializable
data class PlayerRoute(
    val assetId: String,
    /** The video is vertical (a phone held upright): the player then draws it in a TextureView, see `PlayerScreen`. */
    val vertical: Boolean = false,
)

/** A slideshow over a list the app already shows, identified by its registry key; starts at [startIndex]. */
@Serializable
data class SlideshowListRoute(val sourceKey: String, val startIndex: Int)

/** The interactive map of geotagged photos, optionally starting at one place (the photo being viewed). */
@Serializable
data class MapRoute(val latitude: Double? = null, val longitude: Double? = null)
