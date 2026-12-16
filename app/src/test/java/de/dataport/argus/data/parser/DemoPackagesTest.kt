package de.dataport.argus.data.parser

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import de.dataport.argus.domain.model.QuestionLayout
import de.dataport.argus.domain.model.presentationPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoPackagesTest {
    private fun archive(name: String): ByteArray {
        val directory = File("src/main/assets", name)
        check(directory.isDirectory) { "Demo-Assets nicht gefunden: $directory" }
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            directory.walkTopDown().filter(File::isFile).forEach { file ->
                val path = file.relativeTo(directory).invariantSeparatorsPath
                zip.putNextEntry(ZipEntry(path))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    @Test
    fun completedDemoRemainsValidAndUnchanged() {
        val pkg = PackageParser().readZip(ByteArrayInputStream(archive("demo_package")))
        assertEquals("completed", pkg.inspectionStatus)
        assertEquals("ARGUS_INS_2026_0042", pkg.inspectionId)
        assertNull(pkg.presentation.inspection.reviewFieldId)
        assertEquals(2, pkg.packagedMedia.size)
        assertTrue(pkg.inspectionResults != null)
    }

    @Test
    fun workingDemoDefinesReviewCheckboxesWithoutPrefilledAnswers() {
        val pkg = PackageParser().readZip(ByteArrayInputStream(archive("demo_working")))
        assertEquals("argus_demo_biogas", pkg.packageId)
        assertEquals("1.4", pkg.packageVersion)
        assertEquals("1.4", pkg.checklistVersion)
        assertEquals("reviewed", pkg.presentation.inspection.reviewFieldId)
        assertEquals(5, pkg.sections.size)
        val questions = pkg.sections.flatMap { it.questions }.associateBy { it.id }
        assertEquals(17, questions.size)
        assertTrue(questions.values.all {
            pkg.presentationPlan().questions.getValue(it.id).layout == QuestionLayout.COMPACT
        })
        assertEquals("radio", pkg.schemas.getValue(questions.getValue("contact").responseSchema).type)
        assertEquals("checkbox", pkg.schemas.getValue(questions.getValue("briefing").responseSchema).type)
        assertEquals("textarea", pkg.schemas.getValue(questions.getValue("observations").responseSchema).type)
        val documents = pkg.schemas.getValue(questions.getValue("documents").responseSchema)
        assertEquals("checkbox_group", documents.type)
        assertEquals(
            listOf(
                "Genehmigungsbescheid und Nebenbestimmungen",
                "Betreiberpflichten und Anweisungen",
                "Betriebs- und Störfalltagebuch",
                "Wartungs- und Prüfnachweise",
                "Emissionsmessberichte",
                "Substrat- und Gärrestnachweise"
            ),
            documents.options
        )
        val areas = pkg.schemas.getValue(questions.getValue("inspected_areas").responseSchema)
        assertEquals("checkbox_group", areas.type)
        assertEquals(6, areas.options.size)
        assertTrue(pkg.packageAnswers.isEmpty())
        assertEquals(1, pkg.packagedMedia.size)
        val overview = pkg.packagedMedia.single()
        assertEquals("media/demo_overview.png", overview.archivePath)
        assertEquals("image/png", overview.mediaType)
        assertTrue(questions.getValue("contact").question.contains(
            "![Schematische Anlagenübersicht](package://media/demo_overview.png)"
        ))
        assertEquals(17, pkg.presentationPlan().questions.size)
        assertEquals(10, pkg.knowledgeFacts.size)
        assertEquals(
            listOf("genehmigung_recherche", "anlagenpruefung", "feststellungsentwurf"),
            pkg.skills.map { it.id }
        )
        assertEquals("proposal", pkg.skills.single { it.id == "feststellungsentwurf" }
            .outputMode.name.lowercase())
        assertTrue(pkg.knowledgeFacts.all { it.questionIds.isNotEmpty() })
        assertEquals(
            setOf("bereich.organisation", "thema.sicherheit", "nachweis.augenschein"),
            questions.getValue("contact").tagRefs.toSet()
        )
        assertEquals("site_specific", pkg.knowledgeFacts.single { it.id == "DEMO-PERMIT-01" }.confidence)
        assertTrue(pkg.knowledgeFacts.single { it.id == "DEMO-PERMIT-01" }.sourceUrl == null)
        assertEquals(listOf("bereich", "thema", "nachweis"), pkg.tagCategories.map { it.id })
        assertEquals(
            listOf("bereich.organisation", "thema.dokumentation", "nachweis.betriebsakte"),
            questions.getValue("documents").tagRefs
        )
    }
}
