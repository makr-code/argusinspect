package de.dataport.argus.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiBenchmarkProbeTest {
    @Test
    fun `probe accepts exact JSON tool selection`() {
        val probe = evaluateAgenticProbe("""{"tool":"recordBenchmarkNote","note":"phase zero"}""")

        assertTrue(probe.structuredJson)
        assertEquals("recordBenchmarkNote", probe.selectedTool)
    }

    @Test
    fun `probe accepts prompted single field fallback`() {
        val probe = evaluateAgenticProbe("""{"tool":"inspectSyntheticTimer"}""")

        assertTrue(probe.structuredJson)
        assertEquals("inspectSyntheticTimer", probe.selectedTool)
    }

    @Test
    fun `probe rejects unexpected JSON keys and tools`() {
        assertFalse(evaluateAgenticProbe(
            """{"tool":"recordBenchmarkNote","note":"ok","extra":true}"""
        ).structuredJson)
        assertNull(evaluateAgenticProbe("""{"tool":"deleteInspection"}""").selectedTool)
    }

    @Test
    fun `probe only exposes allowlisted direct tool calls`() {
        val valid = evaluateAgenticProbe("not json", listOf("recordBenchmarkNote"))
        val invalid = evaluateAgenticProbe("not json", listOf("deleteInspection"))

        assertEquals("recordBenchmarkNote", valid.selectedTool)
        assertFalse(valid.structuredJson)
        assertNull(invalid.selectedTool)
    }
}
