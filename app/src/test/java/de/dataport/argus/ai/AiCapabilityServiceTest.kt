package de.dataport.argus.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiCapabilityServiceTest {
    @Test
    fun `supported ABI set is limited to 64 bit targets`() {
        assertEquals(setOf("arm64-v8a", "x86_64"), AiCapabilityService.SUPPORTED_ABIS)
        assertTrue("armeabi-v7a" !in AiCapabilityService.SUPPORTED_ABIS)
    }

    @Test
    fun `device tier follows conservative memory boundaries`() {
        val gib = 1024L * 1024L * 1024L
        assertEquals("low", AiCapabilityService.deviceTier(4 * gib - 1))
        assertEquals("standard", AiCapabilityService.deviceTier(4 * gib))
        assertEquals("standard", AiCapabilityService.deviceTier(8 * gib - 1))
        assertEquals("high", AiCapabilityService.deviceTier(8 * gib))
    }

    @Test
    fun `model size boundaries match import safety limit`() {
        assertTrue(!AiCapabilityService.isModelSizeSupported(0))
        assertTrue(AiCapabilityService.isModelSizeSupported(1))
        assertTrue(AiCapabilityService.isModelSizeSupported(MAX_AI_MODEL_BYTES))
        assertTrue(!AiCapabilityService.isModelSizeSupported(MAX_AI_MODEL_BYTES + 1))
    }
}
