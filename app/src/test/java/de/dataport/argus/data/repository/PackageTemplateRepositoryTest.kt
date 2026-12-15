package de.dataport.argus.data.repository

import de.dataport.argus.data.parser.PackageParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PackageTemplateRepositoryTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun `template is directly importable and has the documented empty contract`() = runBlocking {
        val parser = PackageParser()
        val repository = PackageTemplateRepository(temporaryFolder.root, parser)
        val output = ByteArrayOutputStream()

        repository.writeTemplate(output)
        val bytes = output.toByteArray()
        val firstImport = parser.readZip(ByteArrayInputStream(bytes))

        assertEquals("argus_template_replace_me", firstImport.packageId)
        assertEquals("1.0", firstImport.packageVersion)
        assertEquals("argus_template_replace_me", firstImport.checklistId)
        assertEquals("1.0", firstImport.checklistVersion)
        assertTrue(firstImport.packageAnswers.isEmpty())
        assertTrue(firstImport.knowledgeFacts.isEmpty())
        assertEquals(listOf("replace_me_section"), firstImport.sections.map { it.id })
        assertEquals(
            listOf("replace_me_question"),
            firstImport.sections.single().questions.map { it.id }
        )
        assertEquals(
            "replace_me_text",
            firstImport.sections.single().questions.single().responseSchema
        )
        assertEquals("text", firstImport.schemas.getValue("replace_me_text").type)
        assertEquals("thema.platzhalter", firstImport.sections.single().questions.single().tagRefs.single())
        assertEquals("thema", firstImport.tagCategories.single().id)
        assertEquals(emptyMap<String, String>(), firstImport.presentation.sectionOverrides)
        assertEquals(emptyMap<String, String>(), firstImport.presentation.questionOverrides)
        assertEquals(
            listOf("media/ANLEITUNG.txt"),
            firstImport.packagedMedia.map { it.archivePath }
        )

        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
                zip.closeEntry()
            }
        }
        val required = listOf(
            "checklist.yaml", "data.sql", "database.yaml", "forms.yaml", "manifest.yaml",
            "media.yaml", "media/ANLEITUNG.txt", "presentation.yaml"
        )
        assertEquals(8, entries.size)
        assertEquals(required, entries.keys.toList())
        assertEquals(required, entries.keys.toList().sorted())
        val instructions = entries.getValue("media/ANLEITUNG.txt").toString(Charsets.UTF_8)
        required.forEach { assertTrue("$it fehlt in ANLEITUNG.txt", it in instructions) }
        assertTrue("package_answers" in instructions)
        assertTrue("Markdown" in instructions)
        assertTrue("Quelle der Wahrheit" in instructions)
        assertTrue("neuverpack" in instructions.lowercase())
        assertTrue("checklist_id und checklist_version müssen" in instructions)
        assertTrue("binäre Bild-, Audio-, Video- und PDF-Medien" in instructions)
        assertTrue("multi_select" in instructions)

        parser.readZip(ByteArrayInputStream(bytes))
        val repeated = ByteArrayOutputStream()
        repository.writeTemplate(repeated)
        assertTrue("Vorlagen-ZIP ist nicht stabil", bytes.contentEquals(repeated.toByteArray()))
    }
}
