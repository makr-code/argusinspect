package de.dataport.argus.ai

import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Message
import org.junit.Assert.assertEquals
import org.junit.Test

class LiteRtTextTest {
    @Test
    fun `final channel is used when content is empty`() {
        val message = Message.model(
            contents = Contents.of(),
            channels = linkedMapOf("analysis" to "private", "final" to "1 2 3 4 5")
        )

        assertEquals("1 2 3 4 5", message.argusText())
    }

    @Test
    fun `regular text content takes precedence`() {
        val message = Message.model(
            contents = Contents.of(Content.Text("answer")),
            channels = linkedMapOf("final" to "channel")
        )

        assertEquals("answer", message.argusText())
    }

    @Test
    fun `fragment whitespace is preserved`() {
        val message = Message.model(" ")

        assertEquals(" ", message.argusText())
    }
}
