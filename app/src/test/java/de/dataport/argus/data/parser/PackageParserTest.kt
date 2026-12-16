package de.dataport.argus.data.parser

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import de.dataport.argus.domain.model.PackageMedia
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class PackageParserTest {
    private val parser = PackageParser()
    private val files = mapOf(
        "manifest.yaml" to """
            format_version: "2"
            structure:
              checklist_definition: checklist_definition.yaml
              form_schema: form_schema.yaml
              package_data: package_data.sql
            presentation:
              ui_definition: ui_definition.yaml
            storage:
              database_contract: database_contract.yaml
              media_contract: media_contract.yaml
              media_directory: media
        """.trimIndent(),
        "checklist_definition.yaml" to """
            checklist_id: checklist
            checklist_version: "1"
            sections:
              - id: a
                title: A
                questions:
                  - id: q1
                    question: Frage?
                    response_schema: text
        """.trimIndent(),
        "form_schema.yaml" to "schemas:\n  text:\n    type: text",
        "ui_definition.yaml" to """
            schema_version: "1.0"
            inspection:
              section_layout: accordion
              section_default_expanded: false
            sections:
              defaults:
                container: card
              overrides: {}
            questions:
              defaults:
                container: card
                authority_data: collapsible
                legal_references: collapsible
                follow_up: inline_when_deviation
              overrides: {}
        """.trimIndent(),
        "database_contract.yaml" to "version: '1'",
        "media_contract.yaml" to "version: '1'",
        "package_data.sql" to """
            CREATE TABLE package_metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL);
            CREATE TABLE package_answers (
                question_id TEXT NOT NULL, field_id TEXT NOT NULL, value_json TEXT NOT NULL,
                PRIMARY KEY (question_id, field_id)
            );
            INSERT INTO package_metadata (key, value) VALUES ('package_id', 'test');
            INSERT INTO package_metadata (key, value) VALUES ('package_version', '1');
            INSERT INTO package_metadata (key, value) VALUES ('title', 'Test');
            INSERT INTO package_metadata (key, value) VALUES ('facility_id', 'facility');
            INSERT INTO package_metadata (key, value) VALUES ('facility_name', 'Anlage');
            INSERT INTO package_metadata (key, value) VALUES ('location', 'Ort');
            INSERT INTO package_metadata (key, value) VALUES ('permit_number', 'G1');
            INSERT INTO package_metadata (key, value) VALUES ('checklist_id', 'checklist');
            INSERT INTO package_metadata (key, value) VALUES ('checklist_version', '1');
            INSERT INTO package_answers (question_id, field_id, value_json) VALUES ('q1', 'answer', '"Erfüllt"');
        """.trimIndent()
    )

    @Test
    fun parsesPackage() {
        val result = parser.parse(files)
        assertEquals("test", result.packageId)
        assertEquals("q1", result.sections.single().questions.single().id)
        assertEquals("\"Erfüllt\"", result.packageAnswers.single().valueJson)
        assertTrue(result.tagCategories.isEmpty())
        assertTrue(result.sections.single().questions.single().tagRefs.isEmpty())
        assertTrue(result.knowledgeFacts.isEmpty())
        assertTrue(result.skills.isEmpty())
    }

    @Test
    fun parsesValidKnowledgeBaseAndRejectsInvalidReferences() {
        val knowledge = """
            schema_version: "1.0"
            facts:
              - id: FACT_1
                title: Testquelle
                summary: Zusammenfassung
                category: Test
                source_title: Amtliche Quelle
                publisher: Behörde
                source_url: https://example.invalid/source
                norm_reference: § 1 TestG
                source_type: law
                retrieved_at: "2026-12-15"
                applicability: Nur Test
                authority_level: 4
                confidence: verified_primary
                evidence_hints:
                  - Nachweis
                question_ids:
                  - q1
        """.trimIndent()
        val withKnowledge = files + mapOf(
            "manifest.yaml" to files.getValue("manifest.yaml").replace(
                "package_data: package_data.sql",
                "package_data: package_data.sql\n  knowledge: knowledge.yaml"
            ),
            "knowledge.yaml" to knowledge
        )
        val parsed = parser.parse(withKnowledge)
        assertEquals("FACT_1", parsed.knowledgeFacts.single().id)
        assertEquals(listOf("q1"), parsed.knowledgeFacts.single().questionIds)

        assertThrows(PackageImportException::class.java) {
            parser.parse(withKnowledge + ("knowledge.yaml" to knowledge.replace("q1", "missing")))
        }
        assertThrows(PackageImportException::class.java) {
            parser.parse(withKnowledge + ("knowledge.yaml" to
                knowledge + "\n" + knowledge.substringAfter("facts:\n")))
        }
    }

    @Test
    fun validatesKnowledgeUrlsDatesAndStrictSiteSpecificFacts() {
        val siteSpecific = """
            schema_version: "1.0"
            facts:
              - id: SITE
                title: Fiktiver Bescheid
                summary: Platzhalter
                category: Genehmigung
                source_title: Fiktiver Genehmigungsbescheid
                publisher: Demo
                source_type: site_specific
                retrieved_at: "2026-02-30"
                applicability: nur Demo
                authority_level: 3
                confidence: site_specific
                evidence_hints:
                  - Bescheid ersetzen
                question_ids:
                  - q1
        """.trimIndent()
        val input = files + mapOf(
            "manifest.yaml" to files.getValue("manifest.yaml").replace(
                "package_data: package_data.sql",
                "package_data: package_data.sql\n  knowledge: knowledge.yaml"
            ),
            "knowledge.yaml" to siteSpecific
        )
        assertThrows(PackageImportException::class.java) { parser.parse(input) }
        val valid = input + ("knowledge.yaml" to siteSpecific.replace("2026-02-30", "2026-12-15"))
        assertTrue(parser.parse(valid).knowledgeFacts.single().sourceUrl == null)
        assertThrows(PackageImportException::class.java) {
            parser.parse(valid + ("knowledge.yaml" to valid.getValue("knowledge.yaml")
                .replace("source_type: site_specific", "source_type: site_specific\n    source_url: https://example.invalid")))
        }
    }

    @Test
    fun validatesQuestionTagReferences() {
        val taggedFiles = files + ("checklist_definition.yaml" to
            files.getValue("checklist_definition.yaml").replace(
                "sections:",
                """
                tag_categories:
                  - id: thema
                    label: Thema
                    multi_select: false
                    tags:
                      - id: sicherheit
                        label: Sicherheit
                      - id: dokumente
                        label: Dokumente
                sections:
                """.trimIndent()
            ).replace(
                "response_schema: text",
                "response_schema: text\n        tags:\n          - thema.sicherheit"
            ))
        val parsed = parser.parse(taggedFiles)
        assertEquals(
            listOf("thema.sicherheit"),
            parsed.sections.single().questions.single().tagRefs
        )
        val unknown = taggedFiles + ("checklist_definition.yaml" to
            taggedFiles.getValue("checklist_definition.yaml").replace("thema.sicherheit", "thema.unbekannt"))
        assertThrows(PackageImportException::class.java) { parser.parse(unknown) }
        val multiple = taggedFiles + ("checklist_definition.yaml" to
            taggedFiles.getValue("checklist_definition.yaml").replace(
                "- thema.sicherheit",
                "- thema.sicherheit\n          - thema.dokumente"
            ))
        assertThrows(PackageImportException::class.java) { parser.parse(multiple) }
    }

    @Test
    fun validatesMarkdownPackageImagesAgainstPackagedMedia() {
        val definition = files.getValue("checklist_definition.yaml").replace(
            "question: Frage?",
            "question: 'Siehe ![Nachweis](package://media/photo.png)'"
        )
        val input = files + ("checklist_definition.yaml" to definition)
        assertThrows(PackageImportException::class.java) {
            parser.parse(input)
        }
        val media = PackageMedia(
            fileName = "photo.png",
            mediaType = "image/png",
            localPath = "",
            archivePath = "media/photo.png",
            checksum = ""
        )
        assertEquals(
            "Siehe ![Nachweis](package://media/photo.png)",
            parser.parse(input, listOf(media)).sections.single().questions.single().question
        )
        assertThrows(PackageImportException::class.java) {
            parser.parse(input, listOf(media.copy(
                fileName = "photo.pdf",
                mediaType = "application/pdf",
                archivePath = "media/photo.png"
            )))
        }
    }

    @Test
    fun rejectsUnsafeQuestionMarkup() {
        val definition = files.getValue("checklist_definition.yaml")
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("checklist_definition.yaml" to definition.replace(
                "question: Frage?",
                "question: '<b>Frage?</b>'"
            )))
        }
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("checklist_definition.yaml" to definition.replace(
                "question: Frage?",
                "question: 'https://example.invalid'"
            )))
        }
    }

    @Test
    fun reviewFieldUsesDeclaredBooleanValues() {
        val presentation = files.getValue("ui_definition.yaml")
            .replace("section_layout: accordion", "review_field_id: reviewed\n  section_layout: accordion")
        val input = files + ("ui_definition.yaml" to presentation)
        val sql = files.getValue("package_data.sql")
        val response = "\nINSERT INTO package_answers (question_id, field_id, value_json) VALUES ('q1', 'reviewed', 'true');"
        val parsed = parser.parse(input + ("package_data.sql" to (sql + response)))
        assertEquals("reviewed", parsed.presentation.inspection.reviewFieldId)
        assertEquals("true", parsed.packageAnswers.single { it.fieldId == "reviewed" }.valueJson)
        assertThrows(PackageImportException::class.java) {
            parser.parse(input + ("package_data.sql" to (sql + response.replace("'true'", "'\"true\"'"))))
        }
    }

    @Test
    fun rejectsLegacyManifestWithoutDeclarativePaths() {
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("manifest.yaml" to "format_version: '1'"))
        }
    }

    @Test
    fun rejectsPresentationOverridesForUnknownIds() {
        val invalid = files.getValue("ui_definition.yaml")
            .replace(
                "overrides: {}",
                "overrides:\n    missing_question:\n      priority: high"
            )
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("ui_definition.yaml" to invalid))
        }
    }

    @Test
    fun validatesManifestInspectionIdentityAgainstPackageData() {
        val identity = """
            inspection_package:
              inspection_id: test
              facility_id: facility
              title: Test
              status: completed
              checklist_reference:
                checklist_id: checklist
                checklist_version: "1"
        """.trimIndent()
        val manifest = files.getValue("manifest.yaml").replace(
            "format_version: \"2\"",
            "format_version: \"2\"\n$identity"
        )

        assertEquals("test", parser.parse(files + ("manifest.yaml" to manifest)).packageId)
        assertThrows(PackageImportException::class.java) {
            parser.parse(
                files + ("manifest.yaml" to manifest.replace("facility_id: facility", "facility_id: other"))
            )
        }
    }

    @Test
    fun importsManifestDeclaredSectionContextWithoutCreatingAnswers() {
        val manifest = files.getValue("manifest.yaml").replace(
            "format_version: \"2\"",
            """
            format_version: "2"
            inspection_package:
              inspection_id: test
              facility_id: facility
              title: Test
              status: completed
              checklist_reference:
                checklist_id: checklist
                checklist_version: "1"
              history:
                predecessor_inspection_id: OLD
              source_packages:
                - inspection_id: OLD
                  purpose: Historie
                  import_mode: reference_only
            """.trimIndent()
        ).replace(
            "package_data: package_data.sql",
            """
            package_data: package_data.sql
              section_contexts:
                - section_id: a
                  history: context/history.yaml
                  pre_assignment: context/pre_assignment.yaml
            """.trimIndent()
        )
        val history = """
            schema_version: "1.0"
            history:
              section_id: a
              generated_at: "2026-12-14T12:58:13+01:00"
              source_inspections:
                - inspection_id: OLD
                  inspection_date: "2025-06-18"
                  inspection_type: Routinekontrolle
              prior_findings:
                - source_inspection_id: OLD
                  related_item_id: q1
                  source_result_reference: OLD/results.yaml#q1
                  finding_summary: Historische Feststellung
              prior_measures:
                - measure_id: MEAS_1
                  source_inspection_id: OLD
                  related_item_id: q1
                  title: Nachweis nachreichen
                  status_at_export: open
        """.trimIndent()
        val assignment = """
            schema_version: "1.0"
            pre_assignment:
              section_id: a
              inspection_id: test
              created_at: "2026-12-14T12:58:13+01:00"
              instructions:
                - priority: high
                  related_item_id: q1
                  title: Erneut prüfen
                  instruction: Den Sachverhalt neu feststellen.
                  historical_reference:
                    source_inspection_id: OLD
                    source_measure_id: MEAS_1
        """.trimIndent()

        val parsed = parser.parse(
            files + mapOf(
                "manifest.yaml" to manifest,
                "context/history.yaml" to history,
                "context/pre_assignment.yaml" to assignment
            )
        )

        assertEquals("Historische Feststellung", parsed.sectionContexts["a"]
            ?.history?.priorFindings?.single()?.findingSummary)
        assertEquals(listOf("\"Erfüllt\""), parsed.packageAnswers.map { it.valueJson })
        val sqlWithRelatedHistory = files.getValue("package_data.sql") +
            """

            INSERT INTO package_answers (question_id, field_id, value_json) VALUES (
                'q1', 'related_history',
                '{"prior_inspection_id":"OLD","prior_measure_id":"MEAS_1","follow_up_status":"offen"}'
            );
            """.trimIndent()
        parser.parse(
            files + mapOf(
                "manifest.yaml" to manifest,
                "package_data.sql" to sqlWithRelatedHistory,
                "context/history.yaml" to history,
                "context/pre_assignment.yaml" to assignment
            )
        )
        assertThrows(PackageImportException::class.java) {
            parser.parse(
                files + mapOf(
                    "manifest.yaml" to manifest,
                    "package_data.sql" to sqlWithRelatedHistory.replace(
                        "\"prior_inspection_id\":\"OLD\"",
                        "\"prior_inspection_id\":\"OTHER\""
                    ),
                    "context/history.yaml" to history,
                    "context/pre_assignment.yaml" to assignment
                )
            )
        }
        val manifestWithUpdates = manifest.replace(
            "package_data: package_data.sql",
            "package_data: package_data.sql\n  measure_updates: measure_updates.yaml"
        )
        val measureUpdates = """
            schema_version: "1.0"
            measure_updates:
              - measure_update_id: UPDATE_1
                measure_id: MEAS_1
                inspection_id: test
                update_type: VERIFIED_CLOSED
                updated_at: "2026-12-14T10:20:00+01:00"
                related_item_id: q1
                evidence_reference: DMS-REF-1
        """.trimIndent()
        val sqlWithMeasureUpdate = sqlWithRelatedHistory.replace(
            "\"follow_up_status\":\"offen\"",
            "\"measure_update_id\":\"UPDATE_1\",\"follow_up_status\":\"erledigt\""
        )
        parser.parse(
            files + mapOf(
                "manifest.yaml" to manifestWithUpdates,
                "package_data.sql" to sqlWithMeasureUpdate,
                "context/history.yaml" to history,
                "context/pre_assignment.yaml" to assignment,
                "measure_updates.yaml" to measureUpdates
            )
        )
        assertThrows(PackageImportException::class.java) {
            parser.parse(
                files + mapOf(
                    "manifest.yaml" to manifestWithUpdates,
                    "package_data.sql" to sqlWithRelatedHistory.replace(
                        "\"follow_up_status\":\"offen\"",
                        "\"measure_update_id\":\"UPDATE_1\",\"follow_up_status\":\"weiter offen\""
                    ),
                    "context/history.yaml" to history,
                    "context/pre_assignment.yaml" to assignment,
                    "measure_updates.yaml" to measureUpdates
                )
            )
        }
        assertThrows(PackageImportException::class.java) {
            parser.parse(
                files + mapOf(
                    "manifest.yaml" to manifest,
                    "context/history.yaml" to history,
                    "context/pre_assignment.yaml" to assignment.replace(
                        "inspection_id: test",
                        "inspection_id: OTHER"
                    )
                )
            )
        }
        val manifestWithSecondSource = manifest.replace(
            "import_mode: reference_only",
            "import_mode: reference_only\n" +
                "                - inspection_id: OTHER\n" +
                "                  purpose: Historie\n" +
                "                  import_mode: reference_only"
        )
        assertThrows(PackageImportException::class.java) {
            parser.parse(
                files + mapOf(
                    "manifest.yaml" to manifestWithSecondSource,
                    "context/history.yaml" to history,
                    "context/pre_assignment.yaml" to assignment.replace(
                        "source_inspection_id: OLD",
                        "source_inspection_id: OTHER"
                    )
                )
            )
        }
    }

    @Test
    fun v2ManifestDefinesTextAndMediaPaths() {
        val manifest = """
            format_version: "2"
            structure:
              checklist_definition: definitions/checklist.yaml
              form_schema: definitions/fields.yaml
              package_data: state/package.sql
            presentation:
              ui_definition: presentation/layout.yaml
            storage:
              database_contract: contracts/database.yaml
              media_contract: contracts/media.yaml
              media_directory: evidence/photos
        """.trimIndent()
        val nestedFiles = mapOf(
            "manifest.yaml" to manifest,
            "definitions/checklist.yaml" to files.getValue("checklist_definition.yaml"),
            "definitions/fields.yaml" to files.getValue("form_schema.yaml"),
            "state/package.sql" to files.getValue("package_data.sql"),
            "presentation/layout.yaml" to files.getValue("ui_definition.yaml"),
            "contracts/database.yaml" to files.getValue("database_contract.yaml"),
            "contracts/media.yaml" to files.getValue("media_contract.yaml")
        )
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            nestedFiles.forEach { (path, content) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry("evidence/photos/photo.jpg"))
            zip.write(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0))
            zip.closeEntry()
        }

        val parsed = parser.readZip(ByteArrayInputStream(output.toByteArray()))

        assertEquals("test", parsed.packageId)
        assertEquals("evidence/photos/photo.jpg", parsed.packagedMedia.single().archivePath)
        assertEquals("1.0", parsed.presentation.schemaVersion)
    }

    @Test
    fun v2RejectsMediaOutsideManifestStoragePath() {
        val manifest = """
            format_version: "2"
            structure:
              checklist_definition: checklist.yaml
              form_schema: fields.yaml
              package_data: package.sql
            presentation:
              ui_definition: ui.yaml
            storage:
              database_contract: database.yaml
              media_contract: media.yaml
              media_directory: evidence
        """.trimIndent()
        val invalidFiles = mapOf(
            "manifest.yaml" to manifest,
            "checklist.yaml" to files.getValue("checklist_definition.yaml"),
            "fields.yaml" to files.getValue("form_schema.yaml"),
            "package.sql" to files.getValue("package_data.sql"),
            "ui.yaml" to files.getValue("ui_definition.yaml"),
            "database.yaml" to files.getValue("database_contract.yaml"),
            "media.yaml" to files.getValue("media_contract.yaml")
        )

        assertThrows(PackageImportException::class.java) {
            parser.readZip(ByteArrayInputStream(archive(
                invalidFiles,
                mapOf("photo.jpg" to byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0))
            )))
        }
    }

    @Test
    fun rejectsMissingFile() {
        assertThrows(PackageImportException::class.java) {
            parser.parse(files - "media_contract.yaml")
        }
    }

    @Test
    fun requiresManifestDeclaredIntegrityFile() {
        val manifest = files.getValue("manifest.yaml").replace(
            "media_directory: media",
            "media_directory: media\n  integrity_manifest: integrity.yaml"
        )
        val packageFiles = files + ("manifest.yaml" to manifest)

        val missing = assertThrows(PackageImportException::class.java) {
            parser.parse(packageFiles)
        }
        assertTrue(missing.message.orEmpty().contains("integrity.yaml"))
        val missingInZip = assertThrows(PackageImportException::class.java) {
            parser.readZip(ByteArrayInputStream(archive(packageFiles)))
        }
        assertTrue(missingInZip.message.orEmpty().contains("integrity.yaml"))
        assertEquals("test", parser.parse(packageFiles + ("integrity.yaml" to "{}")).packageId)
    }

    @Test
    fun rejectsDuplicateIds() {
        val duplicate = files.getValue("checklist_definition.yaml").replace("id: q1", "id: a")
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("checklist_definition.yaml" to duplicate))
        }
    }

    @Test
    fun rejectsDuplicateYamlMappingKeys() {
        val definition = files.getValue("checklist_definition.yaml")
            .replace("question: Frage?", "question: Frage?\n        question: Andere Frage?")
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("checklist_definition.yaml" to definition))
        }
        val schema = "schemas:\n  text:\n    type: text\n  text:\n    type: integer"
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("form_schema.yaml" to schema))
        }
    }

    @Test
    fun rejectsDuplicateSqlAnswerKeys() {
        val sql = files.getValue("package_data.sql") +
            "\nINSERT INTO package_answers (question_id, field_id, value_json) VALUES ('q1', 'answer', '\"Andere\"');"
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("package_data.sql" to sql))
        }
    }

    @Test
    fun rejectsUnknownSchema() {
        val invalid = files.getValue("checklist_definition.yaml").replace("response_schema: text", "response_schema: missing")
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("checklist_definition.yaml" to invalid))
        }
    }

    @Test
    fun rejectsMalformedOrNonMappingContractDocuments() {
        listOf("ui_definition.yaml", "database_contract.yaml", "media_contract.yaml").forEach { name ->
            assertThrows(PackageImportException::class.java) {
                parser.parse(files + (name to "broken: ["))
            }
            assertThrows(PackageImportException::class.java) {
                parser.parse(files + (name to "- not a mapping"))
            }
        }
    }

    @Test
    fun rejectsMissingOrDuplicateOptionsForChoiceFields() {
        listOf(
            "schemas:\n  text:\n    type: radio",
            "schemas:\n  text:\n    type: dropdown\n    options: [A, A]",
            "schemas:\n  text:\n    type: checkbox_group\n    options: invalid"
        ).forEach { schema ->
            assertThrows(PackageImportException::class.java) {
                parser.parse(files + ("form_schema.yaml" to schema))
            }
        }
    }

    @Test
    fun rejectsUnknownFollowUpAndMalformedRequiredFlag() {
        val definition = files.getValue("checklist_definition.yaml")
        val invalidFollowUp = definition.replace(
            "response_schema: text", "response_schema: text\n        follow_up_schema: missing"
        )
        val invalidRequired = definition.replace(
            "response_schema: text", "response_schema: text\n        required: 'yes'"
        )
        val invalidFollowUpType = definition.replace(
            "response_schema: text", "response_schema: text\n        follow_up_schema: 123"
        )
        listOf(invalidFollowUp, invalidFollowUpType, invalidRequired).forEach {
            assertThrows(PackageImportException::class.java) {
                parser.parse(files + ("checklist_definition.yaml" to it))
            }
        }
    }

    @Test
    fun rejectsExecutableSqlStatements() {
        val unsafe = files.getValue("package_data.sql") + "\nDROP TABLE package_metadata;"
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("package_data.sql" to unsafe))
        }
    }

    @Test
    fun rejectsMissingSqlMetadata() {
        val incomplete = files.getValue("package_data.sql").replace(
            "INSERT INTO package_metadata (key, value) VALUES ('permit_number', 'G1');\n", ""
        )
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("package_data.sql" to incomplete))
        }
    }

    @Test
    fun rejectsChecklistIdentityMismatchBetweenYamlAndSql() {
        val mismatched = files.getValue("package_data.sql").replace(
            "VALUES ('checklist_id', 'checklist')",
            "VALUES ('checklist_id', 'other-checklist')"
        )
        assertThrows(PackageImportException::class.java) {
            parser.parse(files + ("package_data.sql" to mismatched))
        }
    }

    @Test
    fun rejectsZipTraversal() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("../manifest.yaml"))
            zip.write("invalid".toByteArray())
            zip.closeEntry()
        }
        assertThrows(PackageImportException::class.java) {
            parser.readZip(ByteArrayInputStream(bytes.toByteArray()))
        }
    }

    @Test
    fun rejectsExecutableMediaInZip() {
        val bytes = archive(files + ("media/helper.exe" to "MZ-not-a-picture"))
        assertThrows(PackageImportException::class.java) {
            parser.readZip(ByteArrayInputStream(bytes))
        }
    }

    @Test
    fun acceptsAllowlistedImageAndRejectsRenamedExecutable() {
        val valid = archive(files, mapOf("photo.jpg" to byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0)))
        val target = Files.createTempDirectory("argus-media-test").toFile()
        try {
            val result = parser.readZip(ByteArrayInputStream(valid), target)
            assertEquals("image/jpeg", result.packagedMedia.single().mediaType)
            assertEquals(1, target.listFiles()?.size)
        } finally {
            target.deleteRecursively()
        }

        val disguised = archive(files, mapOf("helper.jpg" to "MZ-not-a-picture".toByteArray()))
        assertThrows(PackageImportException::class.java) {
            parser.readZip(ByteArrayInputStream(disguised))
        }
    }

    @Test
    fun acceptsExplicitAndNestedDirectories() {
        fun zipWithDirectory(directory: String): ByteArray {
            val output = ByteArrayOutputStream()
            ZipOutputStream(output).use { zip ->
                files.forEach { (name, value) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(value.toByteArray())
                    zip.closeEntry()
                }
                zip.putNextEntry(ZipEntry(directory))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("media/photo.jpg"))
                zip.write(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0))
                zip.closeEntry()
            }
            return output.toByteArray()
        }
        assertEquals(1, parser.readZip(ByteArrayInputStream(zipWithDirectory("media/"))).packagedMedia.size)
        assertEquals(1, parser.readZip(ByteArrayInputStream(zipWithDirectory("media/nested/"))).packagedMedia.size)
    }

    @Test
    fun rejectsTextMediaWithInvalidUtf8OrLateNul() {
        val invalidUtf8 = archive(
            files,
            mapOf("note.txt" to (ByteArray(4096) { 'a'.code.toByte() } + byteArrayOf(0xc3.toByte(), 0x28)))
        )
        assertThrows(PackageImportException::class.java) {
            parser.readZip(ByteArrayInputStream(invalidUtf8))
        }

        val lateNul = archive(files, mapOf("note.csv" to (ByteArray(4096) { 'a'.code.toByte() } + byteArrayOf(0))))
        assertThrows(PackageImportException::class.java) {
            parser.readZip(ByteArrayInputStream(lateNul))
        }
    }

    @Test
    fun rejectsExecutableHeaderAndControlCharactersInTextMedia() {
        listOf(
            "MZ executable".toByteArray(),
            "text\u0001payload".toByteArray()
        ).forEach { content ->
            assertThrows(PackageImportException::class.java) {
                parser.readZip(ByteArrayInputStream(archive(files, mapOf("note.txt" to content))))
            }
        }
    }

    @Test
    fun parsesLongSqlValuesWithoutStackOverflow() {
        val longValue = "a".repeat(100_000)
        val sql = files.getValue("package_data.sql")
            .replace("('title', 'Test')", "('title', '$longValue')")
        assertEquals(longValue, parser.parse(files + ("package_data.sql" to sql)).title)
    }

    @Test
    fun preservesExistingMediaDirectoryContentsWhenImportFails() {
        val target = Files.createTempDirectory("argus-media-test").toFile()
        val existing = File(target, "keep.txt").apply { writeText("keep") }
        try {
            val invalidPackage = files + (
                "package_data.sql" to files.getValue("package_data.sql") + "\nDROP TABLE package_metadata;"
            )
            assertThrows(PackageImportException::class.java) {
                parser.readZip(
                    ByteArrayInputStream(archive(invalidPackage, mapOf("photo.jpg" to byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0)))),
                    target
                )
            }
            assertTrue(existing.exists())
            assertEquals("keep", existing.readText())
            assertEquals(listOf(existing), target.listFiles()?.toList())
        } finally {
            target.deleteRecursively()
        }
    }

    private fun archive(textFiles: Map<String, String>, media: Map<String, ByteArray> = emptyMap()): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            textFiles.forEach { (name, value) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray())
                zip.closeEntry()
            }
            media.forEach { (name, value) ->
                zip.putNextEntry(ZipEntry("media/$name"))
                zip.write(value)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
