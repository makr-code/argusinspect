package de.dataport.argus.data.repository

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import de.dataport.argus.data.parser.PackageParser
import java.io.File
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class PackageTemplateRepository private constructor(
    private val context: Context?,
    private val cacheDirectory: () -> File,
    private val parser: PackageParser
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        parser: PackageParser
    ) : this(context, { context.cacheDir }, parser)

    internal constructor(cacheDirectory: File, parser: PackageParser) :
        this(null, { cacheDirectory }, parser)

    suspend fun exportTemplate(uri: Uri): Unit = withContext(Dispatchers.IO) {
        val staged = createValidatedTemplate()
        try {
            val resolver = requireNotNull(context) {
                "Der Paketvorlagen-Export ist in dieser Umgebung nicht verfügbar."
            }.contentResolver
            currentCoroutineContext().ensureActive()
            try {
                val output = resolver.openOutputStream(uri, "wt")
                    ?: error("Die Exportdatei kann nicht geöffnet werden.")
                output.use { copy(staged, it) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error("Die Paketvorlage konnte nicht geschrieben werden. Die Zieldatei kann unvollständig sein.")
            }
        } finally {
            staged.delete()
        }
    }

    suspend fun writeTemplate(output: OutputStream): Unit = withContext(Dispatchers.IO) {
        val staged = createValidatedTemplate()
        try {
            copy(staged, output)
        } finally {
            staged.delete()
        }
    }

    private suspend fun createValidatedTemplate(): File {
        val directory = cacheDirectory()
        check(directory.isDirectory || directory.mkdirs()) {
            "Das Vorlagen-Exportverzeichnis kann nicht erstellt werden."
        }
        val staged = File(directory, "package-template-${UUID.randomUUID()}.zip")
        try {
            ZipOutputStream(staged.outputStream().buffered(), Charsets.UTF_8).use { zip ->
                TEMPLATE_ENTRIES.toSortedMap().forEach { (path, content) ->
                    currentCoroutineContext().ensureActive()
                    zip.putNextEntry(ZipEntry(path).apply { time = 0L })
                    zip.write(content.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
            }
            staged.inputStream().use(parser::readZip)
            return staged
        } catch (e: Exception) {
            staged.delete()
            throw e
        }
    }

    private suspend fun copy(source: File, output: OutputStream) {
        source.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) error("Die Paketvorlage konnte nicht gelesen werden.")
                output.write(buffer, 0, count)
            }
        }
        output.flush()
    }

    companion object {
        internal val TEMPLATE_ENTRIES = linkedMapOf(
            "manifest.yaml" to """
                |format_version: "2"
                |structure:
                |  checklist_definition: checklist.yaml
                |  form_schema: forms.yaml
                |  package_data: data.sql
                |  tag_definitions: tags.yaml
                |presentation:
                |  ui_definition: presentation.yaml
                |storage:
                |  database_contract: database.yaml
                |  media_contract: media.yaml
                |  media_directory: media
            """.trimMargin() + "\n",
            "checklist.yaml" to """
                |checklist_id: argus_template_replace_me
                |checklist_version: "1.0"
                |sections:
                |  - id: replace_me_section
                |    title: "[PLATZHALTER] Abschnitt ersetzen"
                |    questions:
                |      - id: replace_me_question
                |        question: "[PLATZHALTER] Diese Prüffrage ersetzen."
                |        tags:
                |          - thema.platzhalter
                |        response_schema: replace_me_text
                |        required: true
            """.trimMargin() + "\n",
            "forms.yaml" to """
                |schemas:
                |  replace_me_text:
                |    type: text
            """.trimMargin() + "\n",
            "tags.yaml" to """
                |schema_version: "1.0"
                |categories:
                |  - id: thema
                |    label: Thema
                |    multi_select: true
                |    tags:
                |      - id: platzhalter
                |        label: Platzhalter
            """.trimMargin() + "\n",
            "presentation.yaml" to """
                |schema_version: "1.0"
                |inspection:
                |  section_layout: accordion
                |sections:
                |  defaults:
                |    container: plain
                |  overrides: {}
                |questions:
                |  defaults:
                |    container: card
                |  overrides: {}
            """.trimMargin() + "\n",
            "database.yaml" to """
                |version: "1.0"
                |storage: local
            """.trimMargin() + "\n",
            "media.yaml" to """
                |version: "1.0"
                |storage: local_files
            """.trimMargin() + "\n",
            "data.sql" to """
                |CREATE TABLE package_metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL);
                |CREATE TABLE package_answers (question_id TEXT NOT NULL, field_id TEXT NOT NULL, value_json TEXT NOT NULL, PRIMARY KEY (question_id, field_id));
                |INSERT INTO package_metadata (key, value) VALUES ('package_id', 'argus_template_replace_me');
                |INSERT INTO package_metadata (key, value) VALUES ('package_version', '1.0');
                |INSERT INTO package_metadata (key, value) VALUES ('title', 'ARGUS - Paketvorlage ersetzen');
                |INSERT INTO package_metadata (key, value) VALUES ('facility_id', 'facility_replace_me');
                |INSERT INTO package_metadata (key, value) VALUES ('facility_name', 'Anlage ersetzen');
                |INSERT INTO package_metadata (key, value) VALUES ('location', 'Ort ersetzen');
                |INSERT INTO package_metadata (key, value) VALUES ('permit_number', 'Genehmigung ersetzen');
                |INSERT INTO package_metadata (key, value) VALUES ('checklist_id', 'argus_template_replace_me');
                |INSERT INTO package_metadata (key, value) VALUES ('checklist_version', '1.0');
            """.trimMargin() + "\n",
            "media/ANLEITUNG.txt" to """
                |ARGUS Paketvorlage – Bearbeitung und Neuverpackung
                |
                |Zweck
                |Diese Datei ist eine leere, direkt importierbare Paketvorlage für ARGUS Paketformat 2. Sie enthält bewusst genau einen deutlich mit "[PLATZHALTER]" markierten Abschnitt und eine Prüffrage. Ersetzen Sie diese Platzhalter vollständig durch die fachlichen Inhalte, bevor das Paket verteilt wird.
                |
                |Datei für Datei
                |- manifest.yaml: Einstiegspunkt und einziger Dateivertrag. Seine Pfade referenzieren checklist.yaml, forms.yaml, data.sql, tags.yaml, presentation.yaml, database.yaml und media.yaml. Wenn Dateinamen oder der Medienordner geändert werden, müssen die Referenzen exakt angepasst werden.
                |- checklist.yaml: Checkliste mit checklist_id, checklist_version, Abschnitten, Prüffragen und optionalen Tags. Ersetzen Sie besonders replace_me_section und replace_me_question. Die kanonische Tag-Referenz lautet kategorie.tag.
                |- forms.yaml: Antwortschemata. Ersetzen Sie replace_me_text und wählen Sie den zum Eingabefeld passenden Typ.
                |- tags.yaml: Paketdefinierte Kategorien und Tags in schema_version 1.0. multi_select steuert, ob ein Prüfpunkt mehrere Tags derselben Kategorie verwenden darf.
                |- presentation.yaml: Präsentationsvertrag, Schema-Version 1.0 und optionale Darstellungsregeln für Inspection, Abschnitte und Fragen. Die Vorlage enthält keine Overrides.
                |- data.sql: feste SQL-Metadatengrammatik und optionale initiale package_answers. SQL wird nicht ausgeführt, sondern eng validiert.
                |- database.yaml: minimaler Datenbankvertrag in Version 1.0.
                |- media.yaml: minimaler Medienvertrag in Version 1.0.
                |- media/ANLEITUNG.txt: diese Arbeitsanleitung. Sie liegt im deklarierten Medienordner, weil nicht referenzierte ZIP-Dateien außerhalb dieses Ordners beim Import abgewiesen werden.
                |
                |IDs und Versionen
                |Verwenden Sie stabile, eindeutige Abschnitts-, Fragen- und Schema-IDs. Entfernen Sie replace_me_section, replace_me_question und replace_me_text. checklist_id und checklist_version müssen zwischen checklist.yaml und data.sql konsistent sein. package_id und package_version stehen in data.sql und werden dort versioniert. Die Vorlage verwendet argus_template_replace_me und 1.0 jeweils nur als Platzhalter. Erhöhen Sie die Paketversion bei fachlichen oder strukturellen Änderungen, damit neue Fassungen nicht mit vorhandenen Paketversionen verwechselt werden. Jede ID muss in allen tatsächlichen Referenzen identisch geschrieben sein.
                |
                |Formulare und Darstellung
                |Jede question in checklist.yaml referenziert über response_schema genau ein Schema in forms.yaml. Zulässige Formular-Typen sind text, textarea, integer, date, time, checkbox, checkbox_group, radio, dropdown, media_collection, media_reference und location. Radio, dropdown und checkbox_group benötigen eindeutige, nichtleere options. Die Darstellung wird unabhängig in presentation.yaml geregelt; questions.defaults und sections.defaults liefern Vorgaben, overrides referenzieren nur vorhandene Frage- oder Abschnitts-IDs.
                |Tags werden ausschließlich paketdefiniert: Kategorien und Tag-IDs müssen eindeutig und nicht leer sein. Eine Frage kann Tags mehrerer Kategorien erhalten; bei multi_select: false höchstens einen Tag aus dieser Kategorie. Freie Tags können während der Laufzeit nicht angelegt werden.
                |
                |Fragetext und Markdown
                |Frage und authority_data erlauben ausschließlich ein kleines, HTML-freies Markdown-Subset: Absätze, Zeilenumbrüche, **Fettdruck**, *Kursivschrift*, Listen mit "- " sowie Bilder im Format ![Alt](package://media/datei.png). Externe URLs, HTML und anderes Markdown sind nicht zulässig. Jede Bildreferenz muss exakt mit einem gepackten Medienpfad übereinstimmen und wird beim Import geprüft.
                |
                |Medien
                |Medien gehören ausschließlich unter dem in manifest.yaml deklarierten Pfad, hier media/. Zulässig sind JPEG, JPG, PNG, WebP, HEIC, MP4, MOV, M4A, MP3, WAV, OGG, PDF, TXT und CSV. Dateiendung, Dateisignatur, UTF-8 bei Text und die Größen- und Pfadgrenzen werden geprüft. Keine absoluten, traversierenden oder doppelten Pfade verwenden. Ein Paketbild wird in question oder authority_data mit package://media/... referenziert.
                |
                |data.sql
                |Behalten Sie ausschließlich die beiden erlaubten CREATE-TABLE-Anweisungen und INSERT INTO package_metadata bzw. optional INSERT INTO package_answers bei. Die neun Metadatenschlüssel package_id, package_version, title, facility_id, facility_name, location, permit_number, checklist_id und checklist_version sind vollständig, eindeutig und nicht leer erforderlich. Die Vorlage enthält absichtlich keine package_answers. Initiale Antworten dürfen nur für vorhandene Fragen und mit gültigem JSON in value_json ergänzt werden; der Primärschlüssel aus question_id und field_id darf nicht doppelt sein. SQL wird nicht an SQLite übergeben. SQL-Zeichenketten mit Apostroph werden durch Verdoppelung des Apostrophs maskiert.
                |
                |Integrität, Verpackung und Prüfung
                |Eine optional referenzierte integrity.yaml mit schema_version 1.0 und SHA-256-Werten kann ergänzt werden. Sie erhöht die Erkennbarkeit von Änderungen, ersetzt aber weder Pfad-, Größen- noch Inhaltsprüfung. YAML- und SQL-Vertragsdateien sowie TXT-/CSV-Medien müssen gültiges UTF-8 enthalten; binäre Bild-, Audio-, Video- und PDF-Medien behalten ihr natives Format. Erstellen Sie eine normale ZIP-Datei, deren Einträge relative Pfade haben; komprimieren Sie genau die Vertragsdateien und Medien, nicht einen zusätzlichen äußeren Ordner. Leere, doppelte, unbekannte oder falsch referenzierte Einträge vermeiden. Prüfen Sie danach das fertige ZIP durch Import in ARGUS und korrigieren Sie alle gemeldeten Vertrags- oder Medienfehler.
                |
                |Quelle der Wahrheit
                |Das neu verpackte ZIP ist die kanonische Quelle. Lokale Arbeitskopien, Room-Daten und aus dem Paket abgeleitete Ansichten sind nicht maßgeblich. Nach erfolgreichem Import vorhandene Paketversionen werden nicht überschrieben. Bewahren Sie daher das ursprüngliche ZIP und die Versionierung kontrolliert auf; bearbeiten und verteilen Sie niemals stillschweigend eine gleichnamige Version mit anderem Inhalt.
                """.trimMargin() + "\n"
        )
    }
}
