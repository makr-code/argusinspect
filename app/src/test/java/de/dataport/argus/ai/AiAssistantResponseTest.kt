package de.dataport.argus.ai

import de.dataport.argus.ai.retrieval.KnowledgeCitation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiAssistantResponseTest {
    private val citation = KnowledgeCitation(
        factId = "fact-1",
        title = "Titel",
        norm = "Norm 1",
        sourceTitle = "Quelle",
        url = "https://example.invalid",
        publisher = "Behörde",
        authority = 4,
        confidence = "high",
        applicability = "general",
        snippet = "Emissionsmessung gemäß Norm 1 ist nachweisbar."
    )

    @Test
    fun `factual response requires retrieved citation`() {
        val result = validateAssistantResponse(
            """{"claims":[{"text":"Emissionsmessung ist nachweisbar","citationIds":[]}],"abstained":false}""",
            ReadOnlyToolSnapshot(emptyList(), listOf(citation))
        )

        assertTrue(result.abstained)
        assertTrue(result.citations.isEmpty())
    }

    @Test
    fun `unknown citation is rejected`() {
        val result = validateAssistantResponse(
            """{"claims":[{"text":"Emissionsmessung ist nachweisbar","citationIds":["invented"]}],"abstained":false}""",
            ReadOnlyToolSnapshot(emptyList(), listOf(citation))
        )

        assertTrue(result.abstained)
        assertTrue(result.citations.isEmpty())
    }

    @Test
    fun `retrieved citation produces grounded answer`() {
        val calls = listOf(AiToolCall("searchKnowledge", "Norm", 1))
        val result = validateAssistantResponse(
            """{"claims":[{"text":"Emissionsmessung gemäß Norm 1 ist nachweisbar","citationIds":["fact-1"]}],"abstained":false}""",
            ReadOnlyToolSnapshot(calls, listOf(citation))
        )

        assertFalse(result.abstained)
        assertTrue(result.citations.single().factId == "fact-1")
        assertTrue(result.toolCalls == calls)
    }

    @Test
    fun `unrelated hallucinated claim is rejected even with retrieved citation`() {
        val result = validateAssistantResponse(
            """{"claims":[{"text":"Drohnen dürfen nachts ohne Freigabe fliegen","citationIds":["fact-1"]}],"abstained":false}""",
            ReadOnlyToolSnapshot(emptyList(), listOf(citation))
        )

        assertTrue(result.abstained)
        assertTrue(result.citations.isEmpty())
    }
}
