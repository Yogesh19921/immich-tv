package app.immichtv.ui.people

import app.immichtv.ui.library.Collections

private const val PERSON_SOURCE_PREFIX = "collection:${Collections.PERSON}"

/**
 * The person whose photos the viewer is showing, from its source key (`collection:person:<id>`), or null when the
 * photos come from anywhere else. [PersonPhotoPanel] uses it to make a photo the picture of the person being viewed
 * without asking.
 */
fun personIdOfSourceKey(sourceKey: String): String? =
    sourceKey.takeIf { it.startsWith(PERSON_SOURCE_PREFIX) }?.removePrefix(PERSON_SOURCE_PREFIX)?.takeIf { it.isNotEmpty() }
