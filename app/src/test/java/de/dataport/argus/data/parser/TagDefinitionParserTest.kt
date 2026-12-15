package de.dataport.argus.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TagDefinitionParserTest {
    private val parser = TagDefinitionParser()

    @Test
    fun `parses categories and defaults multi select`() {
        val categories = parser.parseCategories(
            mapOf(
                "tag_categories" to listOf(
                    mapOf(
                        "id" to "bereich",
                        "label" to "Bereich",
                        "tags" to listOf(mapOf("id" to "lager", "label" to "Lager"))
                    )
                )
            )
        )

        assertEquals("Bereich", categories.single().label)
        assertEquals(true, categories.single().multiSelect)
        assertEquals("Lager", categories.single().tags.single().label)
    }

    @Test
    fun `rejects duplicate and blank definitions`() {
        assertThrows(PackageImportException::class.java) {
            parser.parseCategories(
                mapOf(
                    "tag_categories" to listOf(
                        mapOf(
                            "id" to "thema",
                            "label" to "Thema",
                            "tags" to listOf(
                                mapOf("id" to "sicherheit", "label" to "Sicherheit"),
                                mapOf("id" to "sicherheit", "label" to "Anderer Name")
                            )
                        )
                    )
                )
            )
        }
        assertThrows(PackageImportException::class.java) {
            parser.parseCategories(
                mapOf(
                    "tag_categories" to listOf(
                        mapOf(
                            "id" to "",
                            "label" to "Thema",
                            "tags" to listOf(mapOf("id" to "sicherheit", "label" to "Sicherheit"))
                        )
                    )
                )
            )
        }
    }

    @Test
    fun `rejects invalid category list and properties`() {
        assertThrows(PackageImportException::class.java) {
            parser.parseCategories(mapOf("tag_categories" to "thema"))
        }
        assertThrows(PackageImportException::class.java) {
            parser.parseCategories(
                mapOf(
                    "tag_categories" to listOf(
                        mapOf(
                            "id" to "thema",
                            "label" to "Thema",
                            "tags" to emptyList<Map<String, String>>(),
                            "unknown" to true
                        )
                    )
                )
            )
        }
    }

    @Test
    fun `accepts missing categories`() {
        assertTrue(parser.parseCategories(emptyMap<String, Any?>()).isEmpty())
    }
}
