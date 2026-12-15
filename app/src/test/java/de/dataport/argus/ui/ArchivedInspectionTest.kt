package de.dataport.argus.ui

import de.dataport.argus.data.parser.PackageParser
import de.dataport.argus.domain.model.PackageAnswer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchivedInspectionTest {
    private fun demo() = ByteArrayOutputStream().let { output ->
        val root = File("src/main/assets/demo_package")
        check(root.isDirectory)
        ZipOutputStream(output).use { zip ->
            root.walkTopDown().filter(File::isFile).forEach { file ->
                zip.putNextEntry(ZipEntry(file.relativeTo(root).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        PackageParser().readZip(ByteArrayInputStream(output.toByteArray()))
    }

    @Test
    fun archivedDemoUsesRecordedResultsWithoutLosingAdditionalFields() {
        val pkg = demo()
        val responses = archiveResponses(pkg)
        assertEquals(pkg.inspectionResults!!.responses.size, responses.size)
        assertTrue(responses.any { it.questionId == "c01_betriebstagebuch" &&
            it.fieldId == "answer" && archiveValue(it.valueJson) == "Abweichung" })
        assertTrue(responses.any { it.questionId == "c01_betriebstagebuch" && it.fieldId == "finding" })
        assertTrue(responses.any { it.fieldId == "related_history" })
    }

    @Test
    fun packageWithoutResultsShowsSqlAnswersInstead() {
        val pkg = demo().copy(
            inspectionResults = null,
            packageAnswers = listOf(PackageAnswer("question", "reviewed", "false"))
        )
        assertEquals(listOf(ArchiveResponse("question", "reviewed", "false")), archiveResponses(pkg))
    }

    @Test
    fun valuesAndUnknownFieldsAreNotSilentlyLost() {
        assertEquals("Erfüllt", archiveValue("\"Erfüllt\""))
        assertEquals("A, B", archiveValue("[\"A\",\"B\"]"))
        assertEquals("[]", archiveValue("[]"))
        assertEquals("{\"key\":true}", archiveValue("{\"key\":true}"))
        assertEquals("Nicht angegeben", archiveValue("null"))
        assertEquals("Ungültiger JSON-Wert: {", archiveValue("{"))
        assertEquals("custom_field", archiveFieldLabel("custom_field"))
        assertEquals("Nicht dokumentiert", sectionStatusLabel(null, "Nicht dokumentiert"))
    }
}
