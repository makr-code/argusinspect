package de.dataport.argus.ui

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InspectionNavigationTest {
    @Test
    fun labelsKnownSectionStatuses() {
        assertEquals("Offen", sectionStatusLabel(null))
        assertEquals("Offen", sectionStatusLabel("offen"))
        assertEquals("Bearbeitet", sectionStatusLabel("bearbeitet"))
        assertEquals("In Bearbeitung", sectionStatusLabel("in_bearbeitung"))
        assertEquals("Unvollständig", sectionStatusLabel("unvollstaendig"))
    }

    @Test
    fun unknownStatusIsNotPresentedAsOpen() {
        assertEquals("Status: unbekannt", sectionStatusLabel("unbekannt"))
    }

    @Test
    fun visibleSectionFollowsViewportAnchorWhileScrolling() {
        val ids = listOf("a", "b", "c")
        val bounds = mapOf(
            "a" to Rect(0f, -300f, 100f, 40f),
            "b" to Rect(0f, 40f, 100f, 240f),
            "c" to Rect(0f, 240f, 100f, 400f)
        )
        assertEquals("b", visibleSectionId(ids, bounds, Rect(0f, 0f, 100f, 300f)))
        assertEquals("c", visibleSectionId(ids, bounds, Rect(0f, 200f, 100f, 500f)))
    }

    @Test
    fun visibilityHandlesShortSectionsAndContentOutsideSections() {
        val bounds = mapOf("a" to Rect(0f, 20f, 100f, 50f), "b" to Rect(0f, 60f, 100f, 90f))
        assertEquals("a", visibleSectionId(listOf("a", "b"), bounds, Rect(0f, 0f, 100f, 300f)))
        assertNull(visibleSectionId(listOf("a", "b"), bounds, Rect(0f, 100f, 100f, 300f)))
        assertNull(visibleSectionId(listOf("a", "b"), bounds, null))
        assertNull(visibleSectionId(listOf("a", "b"), bounds, Rect(0f, 0f, 100f, 0f)))
        assertNull(visibleSectionId(emptyList(), bounds, Rect(0f, 0f, 100f, 300f)))
    }
}
