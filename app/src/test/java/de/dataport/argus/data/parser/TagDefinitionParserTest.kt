package de.dataport.argus.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TagDefinitionParserTest {
    private val parser = TagDefinitionParser()

    @Test
    fun `parses categories and defaults multi select`() {
        val categories = parser.parse(
            """
            schema_version: "1.0"
            categories:
              - id: bereich
                label: Bereich
                tags:
                  - id: lager
                    label: Lager
            """.trimIndent()
        )

        assertEquals("Bereich", categories.single().label)
        assertEquals(true, categories.single().multiSelect)
        assertEquals("Lager", categories.single().tags.single().label)
    }

    @Test
    fun `rejects duplicate and blank definitions`() {
        assertThrows(PackageImportException::class.java) {
            parser.parse(
                """
                schema_version: "1.0"
                categories:
                  - id: thema
                    label: Thema
                    tags:
                      - id: sicherheit
                        label: Sicherheit
                      - id: sicherheit
                        label: Anderer Name
                """.trimIndent()
            )
        }
        assertThrows(PackageImportException::class.java) {
            parser.parse(
                """
                schema_version: "1.0"
                categories:
                  - id: ""
                    label: Thema
                    tags:
                      - id: sicherheit
                        label: Sicherheit
                """.trimIndent()
            )
        }
    }

    @Test
    fun `rejects unknown schema and properties`() {
        assertThrows(PackageImportException::class.java) {
            parser.parse("schema_version: '2.0'\ncategories: []")
        }
        assertThrows(PackageImportException::class.java) {
            parser.parse(
                """
                schema_version: "1.0"
                categories: []
                unknown: true
                """.trimIndent()
            )
        }
    }
}
