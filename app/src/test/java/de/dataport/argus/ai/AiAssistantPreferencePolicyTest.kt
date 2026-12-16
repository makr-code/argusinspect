package de.dataport.argus.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiAssistantPreferencePolicyTest {
    @Test
    fun `existing preference is preferred only when model still exists`() {
        val models = listOf(model("gemma"), model("qwen"))

        assertEquals("qwen", selectAssistantModel(null, "qwen", models))
        assertEquals("gemma", selectAssistantModel("gemma", "qwen", models))
        assertEquals("gemma", selectAssistantModel(null, "missing", models))
        assertNull(selectAssistantModel(null, "missing", emptyList()))
    }

    private fun model(id: String) = AiModelDescriptor(
        id = id,
        displayName = id,
        path = "/private/$id.litertlm",
        fileName = "$id.litertlm",
        byteSize = 1,
        source = "test"
    )
}
