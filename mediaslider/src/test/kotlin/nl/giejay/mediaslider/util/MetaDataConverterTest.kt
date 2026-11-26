package nl.giejay.mediaslider.util

import nl.giejay.mediaslider.adapter.AlignOption
import nl.giejay.mediaslider.adapter.MetaDataClock
import nl.giejay.mediaslider.adapter.MetaDataMediaCount
import nl.giejay.mediaslider.adapter.MetaDataSliderItem
import nl.giejay.mediaslider.model.MetaDataType
import nl.giejay.mediaslider.transformations.GlideTransformations
import org.junit.Assert.assertEquals
import org.junit.Test

// IMMICH-TV: smoke tests for the vendored module (JSON round trip of the metadata layout, enum lookup).
class MetaDataConverterTest {
    @Test
    fun metaDataLayoutSurvivesJsonRoundTrip() {
        val items = listOf(
            MetaDataSliderItem(MetaDataType.DATE, AlignOption.LEFT, fontSize = 24, padding = 4),
            MetaDataMediaCount(AlignOption.RIGHT),
            MetaDataClock(AlignOption.RIGHT, fontSize = 40)
        )

        val restored = MetaDataConverter.metaDataListFromJson(MetaDataConverter.metaDataListToJson(items))

        assertEquals(items, restored)
    }

    @Test
    fun unknownTransformationNameFallsBackToDefault() {
        assertEquals(
            GlideTransformations.CENTER_INSIDE,
            GlideTransformations.valueOfSafe("NOPE", GlideTransformations.CENTER_INSIDE)
        )
        assertEquals(
            GlideTransformations.CENTER_CROP,
            GlideTransformations.valueOfSafe("CENTER_CROP", GlideTransformations.CENTER_INSIDE)
        )
    }
}
