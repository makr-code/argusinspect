package de.dataport.argus.domain.model

import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Stable string values used by the Room persistence contract. */
enum class FollowUpKind(val value: String, val label: String) {
    ACTION("action", "Maßnahme"),
    DOCUMENT("document", "Dokument");

    companion object {
        fun fromValue(value: String): FollowUpKind =
            entries.firstOrNull { it.value == value }
                ?: throw IllegalArgumentException("Unbekannte Nachbearbeitungsart: $value")
    }
}

/** Stable string values used by the Room persistence contract. */
enum class FollowUpStatus(val value: String, val label: String) {
    OPEN("open", "Offen"),
    SUBMITTED("submitted", "Eingereicht"),
    COMPLETED("completed", "Abgeschlossen"),
    CANCELLED("cancelled", "Abgebrochen");

    val isTerminal: Boolean
        get() = this == COMPLETED || this == CANCELLED

    val isOutstanding: Boolean
        get() = this == OPEN || this == SUBMITTED

    fun canTransitionTo(target: FollowUpStatus): Boolean = when (this) {
        OPEN -> target == SUBMITTED || target == COMPLETED || target == CANCELLED
        SUBMITTED -> target == OPEN || target == COMPLETED || target == CANCELLED
        COMPLETED, CANCELLED -> false
    }

    companion object {
        fun fromValue(value: String): FollowUpStatus =
            entries.firstOrNull { it.value == value }
                ?: throw IllegalArgumentException("Unbekannter Nachbearbeitungsstatus: $value")
    }
}

fun followUpTitle(title: String, description: String): String =
    title.ifBlank { description }.trim()

fun validateFollowUp(
    kind: String,
    title: String,
    description: String,
    questionId: String?,
    findingId: String?,
    status: String,
    dueDate: String,
    evidence: String
) {
    val parsedKind = FollowUpKind.fromValue(kind)
    val parsedStatus = FollowUpStatus.fromValue(status)
    require(!(questionId != null && findingId != null)) {
        "Eine Nachbearbeitung darf höchstens einen Prüfpunkt oder eine Feststellung referenzieren."
    }
    when (parsedKind) {
        FollowUpKind.DOCUMENT -> require(title.isNotBlank()) {
            "Ein Dokument benötigt einen Titel."
        }
        FollowUpKind.ACTION -> require(title.isNotBlank() || description.isNotBlank()) {
            "Eine Maßnahme benötigt einen Titel oder eine Beschreibung."
        }
    }
    if (dueDate.isNotBlank()) {
        try {
            LocalDate.parse(dueDate)
        } catch (_: DateTimeParseException) {
            throw IllegalArgumentException("Das Fälligkeitsdatum muss dem Format JJJJ-MM-TT entsprechen.")
        }
    }
    if (parsedStatus == FollowUpStatus.COMPLETED) {
        require(evidence.isNotBlank()) { "Ein Abschluss benötigt einen Nachweis." }
    }
}

fun validateFollowUpTransition(from: String, to: String, evidence: String) {
    val source = FollowUpStatus.fromValue(from)
    val target = FollowUpStatus.fromValue(to)
    require(source == target || source.canTransitionTo(target)) {
        "Der Statuswechsel von ${source.label} nach ${target.label} ist nicht zulässig."
    }
    if (target == FollowUpStatus.COMPLETED) {
        require(evidence.isNotBlank()) { "Ein Abschluss benötigt einen Nachweis." }
    }
}
