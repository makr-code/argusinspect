package de.dataport.argus.diagnostics

import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable
enum class DiagnosticOperation {
    PACKAGE_IMPORT,
    ANSWER_SAVE,
    MEDIA_CAPTURE,
    MEDIA_IMPORT,
    MEDIA_RECOVERY,
    MEDIA_RETARGET,
    INSPECTION_COMPLETION,
    INSPECTION_EXPORT,
    DATABASE_MIGRATION
}

@Serializable
enum class DiagnosticOutcome {
    STARTED,
    SUCCEEDED,
    FAILED,
    CANCELLED
}

enum class DiagnosticSource {
    DEMO,
    FILE
}

enum class DiagnosticPackageFormat {
    ARGUS_ZIP
}

enum class DiagnosticMediaKind {
    IMAGE,
    VIDEO,
    AUDIO,
    DOCUMENT,
    OTHER
}

@Serializable
enum class DiagnosticField(val key: String) {
    SOURCE("source"),
    COUNT("count"),
    PACKAGE_FORMAT("package_format"),
    MEDIA_KIND("media_kind"),
    RECOVERY_COUNT("recovery_count");

    internal fun accepts(value: String): Boolean = when (this) {
        SOURCE -> value in DiagnosticDetailValue.sourceValues
        COUNT, RECOVERY_COUNT -> value.matches(Regex("""0|[1-9][0-9]{0,9}"""))
        PACKAGE_FORMAT -> value in DiagnosticDetailValue.packageFormatValues
        MEDIA_KIND -> value in DiagnosticDetailValue.mediaKindValues
    }
}

object DiagnosticDetailValue {
    internal val sourceValues = setOf("DEMO", "FILE")
    internal val packageFormatValues = setOf("ARGUS_ZIP")
    internal val mediaKindValues = setOf("IMAGE", "VIDEO", "AUDIO", "DOCUMENT", "OTHER")

    fun source(value: DiagnosticSource): DiagnosticFieldValue =
        allowed(DiagnosticField.SOURCE, value.name)

    fun sourceDemo(): DiagnosticFieldValue = source(DiagnosticSource.DEMO)
    fun sourceFile(): DiagnosticFieldValue = source(DiagnosticSource.FILE)
    fun count(value: Int): DiagnosticFieldValue = numeric(DiagnosticField.COUNT, value)

    fun packageFormat(value: DiagnosticPackageFormat): DiagnosticFieldValue =
        allowed(DiagnosticField.PACKAGE_FORMAT, value.name)

    fun packageFormatArgusZip(): DiagnosticFieldValue =
        packageFormat(DiagnosticPackageFormat.ARGUS_ZIP)

    fun mediaKind(value: DiagnosticMediaKind): DiagnosticFieldValue =
        allowed(DiagnosticField.MEDIA_KIND, value.name)

    fun recoveryCount(value: Int): DiagnosticFieldValue =
        numeric(DiagnosticField.RECOVERY_COUNT, value)

    private fun numeric(field: DiagnosticField, value: Int): DiagnosticFieldValue {
        require(value >= 0) { "Diagnostic counts must be non-negative" }
        return DiagnosticFieldValue(field, value.toString())
    }

    private fun allowed(field: DiagnosticField, value: String): DiagnosticFieldValue =
        DiagnosticFieldValue(field, value)
}

@Serializable
data class DiagnosticFieldValue(
    val field: DiagnosticField,
    val value: String
) {
    init {
        require(value.length <= MAX_DETAIL_VALUE_LENGTH && field.accepts(value)) {
            "Unsafe diagnostic detail"
        }
    }
}

@Serializable
data class DiagnosticEvent(
    val timestamp: String,
    val event: DiagnosticOperation,
    val outcome: DiagnosticOutcome,
    val durationMs: Long?,
    val errorType: String?,
    val correlationId: String,
    val details: Map<String, String>
) {
    init {
        require(runCatching { Instant.parse(timestamp) }.isSuccess) {
            "Diagnostic timestamp must be an instant"
        }
        require(correlationId.matches(UUID_PATTERN)) { "Diagnostic correlation ID must be a UUID" }
        require(durationMs == null || durationMs >= 0) { "Diagnostic duration must be non-negative" }
        require(errorType == null || errorType.matches(ERROR_TYPE_PATTERN)) {
            "Diagnostic error type must be a simple class name"
        }
        require(details.size <= DiagnosticField.entries.size)
        require(details.all { (key, value) ->
            DiagnosticField.entries.singleOrNull { it.key == key }?.accepts(value) == true
        })
    }
}

internal fun diagnosticDetails(values: List<DiagnosticFieldValue>): Map<String, String> =
    values.associate { it.field.key to it.value }

internal fun Throwable.diagnosticType(): String? = javaClass.simpleName
    .takeIf { it.isNotBlank() && it.matches(ERROR_TYPE_PATTERN) }

private const val MAX_DETAIL_VALUE_LENGTH = 32
private val UUID_PATTERN = Regex(
    "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}"
)
private val ERROR_TYPE_PATTERN = Regex("[A-Za-z_$][A-Za-z0-9_$]{0,127}")
