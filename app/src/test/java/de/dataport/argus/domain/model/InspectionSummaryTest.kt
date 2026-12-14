package de.dataport.argus.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class InspectionSummaryTest {
    @Test
    fun decodesTextAndDoesNotCountEmptyOrNonTextValues() {
        assertEquals("", inspectionJsonText("\"\""))
        assertEquals("   ", inspectionJsonText("\"   \""))
        assertEquals("Nachprüfung", inspectionJsonText("\"Nachprüfung\""))
        assertEquals("Ort \"A\"", inspectionJsonText("\"Ort \\\"A\\\"\""))
        assertEquals("", inspectionJsonText("null"))
        assertEquals("", inspectionJsonText("{}"))
        assertEquals("", inspectionJsonText("invalid"))
    }
}
