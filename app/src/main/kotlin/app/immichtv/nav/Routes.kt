package app.immichtv.nav

import kotlinx.serialization.Serializable

@Serializable
data object PhotosRoute

@Serializable
data class ViewerRoute(val sourceKey: String, val index: Int)

@Serializable
data class PlayerRoute(val assetId: String)
