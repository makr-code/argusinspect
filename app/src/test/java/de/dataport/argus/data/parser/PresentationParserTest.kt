package de.dataport.argus.data.parser

import de.dataport.argus.domain.model.DisclosurePresentation
import de.dataport.argus.domain.model.MediaActionPresentation
import de.dataport.argus.domain.model.PresentationContainer
import de.dataport.argus.domain.model.QuestionLayout
import de.dataport.argus.domain.model.SectionLayout
import de.dataport.argus.domain.model.defaultPresentationDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class PresentationParserTest {
    private val parser = PresentationParser()

    @Test
    fun omittedObjectsUseDefaults() {
        assertEquals(defaultPresentationDefinition(), parser.parse("schema_version: \"1.0\""))
    }

    @Test
    fun parsesPresentationSemanticsAndOverrides() {
        val presentation = parser.parse(
            """
            schema_version: "1.0"
            inspection:
              section_layout: sequential
              section_default_expanded: true
            sections:
              defaults:
                container: plain
                summary_fields: [status, progress]
              overrides:
                A:
                  container: card
            questions:
              defaults:
                authority_data: expanded
                layout: compact
                follow_up: inline
                media_actions: [photo, document]
              overrides:
                q1:
                  legal_references: hidden
                  layout: expanded
            """.trimIndent()
        )

        assertEquals(SectionLayout.SEQUENTIAL, presentation.inspection.sectionLayout)
        assertEquals(PresentationContainer.PLAIN, presentation.sectionDefaults.container)
        assertEquals(PresentationContainer.CARD, presentation.sectionOverrides["A"]?.container)
        assertEquals(DisclosurePresentation.EXPANDED, presentation.questionDefaults.authorityData)
        assertEquals(QuestionLayout.COMPACT, presentation.questionDefaults.layout)
        assertEquals(QuestionLayout.EXPANDED, presentation.questionOverrides["q1"]?.layout)
        assertEquals(
            setOf(MediaActionPresentation.PHOTO, MediaActionPresentation.DOCUMENT),
            presentation.questionDefaults.mediaActions?.toSet()
        )
        assertEquals(DisclosurePresentation.HIDDEN, presentation.questionOverrides["q1"]?.legalReferences)
    }

    @Test
    fun rejectsUnsupportedVersionsUnknownPropertiesAndValues() {
        val valid = """
            schema_version: "1.0"
            inspection:
              section_layout: accordion
              section_default_expanded: false
            sections:
              defaults: {}
              overrides: {}
            questions:
              defaults: {}
              overrides: {}
        """.trimIndent()
        listOf(
            valid.replace("\"1.0\"", "\"2.0\""),
            valid.replace("section_layout:", "unknown_layout:"),
            valid.replace("accordion", "tabs"),
            valid.replace("defaults: {}", "defaults:\n    container: rounded")
        ).forEach { invalid ->
            assertThrows(PackageImportException::class.java) { parser.parse(invalid) }
        }
        assertThrows(PackageImportException::class.java) {
            parser.parse(valid.replace("overrides: {}", "overrides: []", ignoreCase = false))
        }
        assertThrows(PackageImportException::class.java) {
            parser.parse(valid.replace("defaults: {}", "defaults: null", ignoreCase = false))
        }
        assertThrows(PackageImportException::class.java) {
            parser.parse("schema_version: '1.0'\nquestions:\n  defaults:\n    layout: unknown")
        }
    }

    @Test
    fun emptyActionListsArePreserved() {
        val parsed = parser.parse(
            """
            schema_version: "1.0"
            inspection: {}
            sections:
              defaults: {}
            questions:
              defaults:
                media_actions: []
            """.trimIndent()
        )

        assertFalse(parsed.questionDefaults.mediaActions == null)
        assertEquals(emptyList<MediaActionPresentation>(), parsed.questionDefaults.mediaActions)
    }

    @Test
    fun reviewFieldMustBeExplicitAndSeparateFromExistingFields() {
        assertEquals(
            "reviewed",
            parser.parse("schema_version: '1.0'\ninspection:\n  review_field_id: reviewed")
                .inspection.reviewFieldId
        )
        listOf("", "answer", "free_text", "related_history", "invalid field").forEach { id ->
            assertThrows(PackageImportException::class.java) {
                parser.parse("schema_version: '1.0'\ninspection:\n  review_field_id: '$id'")
            }
        }
    }
}
