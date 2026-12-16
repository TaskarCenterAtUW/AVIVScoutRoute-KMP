package de.westnordost.streetcomplete.aviv.photos

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExifCameraBearingTest {

    @Test fun `no or invalid direction`() {
        assertNull(exifDirectionToTrueNorth(Double.NaN, "T") { 0f })
        assertNull(exifDirectionToTrueNorth(Double.POSITIVE_INFINITY, "T") { 0f })
        assertNull(exifDirectionToTrueNorth(-1.0, "T") { 0f })
        assertNull(exifDirectionToTrueNorth(361.0, null) { 0f })
    }

    @Test fun `true north is taken as it is`() {
        var asked = false
        assertEquals(123.5f, exifDirectionToTrueNorth(123.5, "T") { asked = true; 10f })
        assertEquals(false, asked)
        // no reference: the EXIF default is true north
        assertEquals(42f, exifDirectionToTrueNorth(42.0, null) { 10f })
        assertEquals(0f, exifDirectionToTrueNorth(360.0, "T") { 10f })
    }

    @Test fun `magnetic north is corrected by the declination`() {
        assertEquals(110f, exifDirectionToTrueNorth(100.0, "M") { 10f })
        assertEquals(90f, exifDirectionToTrueNorth(100.0, "m") { -10f })
        assertEquals(5f, exifDirectionToTrueNorth(355.0, "M") { 10f })
        assertEquals(355f, exifDirectionToTrueNorth(5.0, "M") { -10f })
    }

    @Test fun `magnetic north without a declination is taken as it is`() {
        assertEquals(100f, exifDirectionToTrueNorth(100.0, "M") { null })
    }
}
