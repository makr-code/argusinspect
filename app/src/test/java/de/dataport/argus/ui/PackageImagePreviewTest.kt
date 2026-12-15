package de.dataport.argus.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageImagePreviewTest {
    @Test
    fun supportsOnlyFormatsWithInAppPreview() {
        assertTrue(supportsImagePreview("image/jpeg"))
        assertTrue(supportsImagePreview("image/png"))
        assertTrue(supportsImagePreview("image/webp"))
        assertFalse(supportsImagePreview("image/heic"))
        assertFalse(supportsImagePreview("application/pdf"))
    }

    @Test
    fun samplingBoundsBothDimensionsWithoutOverflow() {
        assertEquals(1, imageSampleSize(2048, 1024))
        assertEquals(2, imageSampleSize(2049, 10))
        assertEquals(4, imageSampleSize(12, 8192))
        assertEquals(1048576, imageSampleSize(Int.MAX_VALUE, 1))
        assertThrows(IllegalArgumentException::class.java) { imageSampleSize(0, 1) }
    }
}
