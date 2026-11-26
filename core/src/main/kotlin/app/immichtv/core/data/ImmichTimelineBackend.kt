package app.immichtv.core.data

import app.immichtv.core.api.generated.AssetOrder
import app.immichtv.core.api.generated.AssetOrderBy
import app.immichtv.core.api.generated.AssetVisibility
import app.immichtv.core.api.generated.ImmichApi

/** [TimelineBackend] over `GET /timeline/buckets` and `GET /timeline/bucket`. */
class ImmichTimelineBackend(private val api: ImmichApi) : TimelineBackend {

    override suspend fun buckets(filter: TimelineFilter): List<TimelineBucket> =
        api.getTimeBuckets(
            albumId = filter.albumId,
            bbox = filter.bbox,
            isFavorite = filter.isFavorite,
            isTrashed = filter.isTrashed,
            order = filter.order(),
            orderBy = filter.orderBy(),
            personId = filter.personId,
            tagId = filter.tagId,
            userId = filter.userId,
            visibility = filter.visibility?.toDto(),
            withPartners = filter.withPartners,
            withStacked = filter.withStacked,
        ).map { TimelineBucket(key = it.timeBucket, count = it.count) }

    override suspend fun bucket(filter: TimelineFilter, bucketKey: String): List<AssetItem> =
        api.getTimeBucket(
            timeBucket = bucketKey,
            albumId = filter.albumId,
            bbox = filter.bbox,
            isFavorite = filter.isFavorite,
            isTrashed = filter.isTrashed,
            order = filter.order(),
            orderBy = filter.orderBy(),
            personId = filter.personId,
            tagId = filter.tagId,
            userId = filter.userId,
            visibility = filter.visibility?.toDto(),
            withPartners = filter.withPartners,
            withStacked = filter.withStacked,
        ).toAssetItems()

    private fun TimelineFilter.order() = if (newestFirst) AssetOrder.DESC else AssetOrder.ASC

    private fun TimelineFilter.orderBy() = if (orderByAdded) AssetOrderBy.CREATED_AT else null

    private fun TimelineFilter.Visibility.toDto(): AssetVisibility = when (this) {
        TimelineFilter.Visibility.TIMELINE -> AssetVisibility.TIMELINE
        TimelineFilter.Visibility.ARCHIVE -> AssetVisibility.ARCHIVE
        TimelineFilter.Visibility.HIDDEN -> AssetVisibility.HIDDEN
        TimelineFilter.Visibility.LOCKED -> AssetVisibility.LOCKED
    }
}
