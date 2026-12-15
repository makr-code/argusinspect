package de.dataport.argus.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionMarkdownTest {
    private val png = PackageMedia(
        fileName = "photo.png",
        mediaType = "image/png",
        localPath = "",
        archivePath = "media/photo.png",
        checksum = ""
    )

    @Test
    fun parsesTheSupportedSubset() {
        val document = parseQuestionMarkdown(
            """
            Ein **fetter** und *kursiver* Absatz.
            Zweite Zeile.

            - erster Punkt
            - zweiter Punkt

            ![Nachweis](package://media/photo.png)
            """.trimIndent(),
            listOf(png)
        )

        assertTrue(document.issues.isEmpty())
        assertEquals(3, document.blocks.size)
        val paragraph = document.blocks[0] as QuestionMarkdownBlock.Paragraph
        assertTrue(paragraph.parts.any { it == QuestionMarkdownPart.Bold("fetter") })
        assertTrue(paragraph.parts.any { it == QuestionMarkdownPart.Italic("kursiver") })
        assertTrue(paragraph.parts.contains(QuestionMarkdownPart.Text("\n")))
        val list = document.blocks[1] as QuestionMarkdownBlock.UnorderedList
        assertEquals(2, list.items.size)
        val image = ((document.blocks[2] as QuestionMarkdownBlock.Paragraph).parts.single()
            as QuestionMarkdownPart.Image)
        assertEquals("Nachweis", image.alt)
        assertEquals("media/photo.png", image.archivePath)
    }

    @Test
    fun unsafeAndMissingImagesBecomeReadableWarnings() {
        val document = parseQuestionMarkdown(
            """
            ![Extern](https://example.invalid/a.png)
            ![Fehlt](package://media/missing.png)
            """.trimIndent(),
            listOf(png)
        )

        assertTrue(document.issues.any { it.contains("Externe URLs") })
        assertTrue(document.issues.any { it.contains("keine Mediendatei") })
        val parts = (document.blocks.single() as QuestionMarkdownBlock.Paragraph).parts
        assertEquals(2, parts.filterIsInstance<QuestionMarkdownPart.Warning>().size)
        assertTrue(parts.filterIsInstance<QuestionMarkdownPart.Warning>()
            .all { it.value.startsWith("Bild") })
    }

    @Test
    fun rejectsHtmlExternalUrlsAndUnsupportedInlineFormats() {
        assertTrue(questionMarkdownIssues("<b>unsicher</b>", listOf(png)).isNotEmpty())
        assertTrue(questionMarkdownIssues("https://example.invalid", listOf(png)).isNotEmpty())
        val pdf = png.copy(
            fileName = "document.pdf",
            mediaType = "application/pdf",
            archivePath = "media/document.pdf"
        )
        val issues = questionMarkdownIssues(
            "![Dokument](package://media/document.pdf)",
            listOf(pdf)
        )
        assertTrue(issues.any { it.contains("nicht unterstütztes Format") })
        val warning = parseQuestionMarkdown(
            "![Dokument](package://media/document.pdf)",
            listOf(pdf)
        ).blocks.single().let { it as QuestionMarkdownBlock.Paragraph }.parts.single()
        assertTrue(warning is QuestionMarkdownPart.Warning)
    }
}
