package de.dataport.argus.ui

import de.dataport.argus.data.local.AnswerDraftEntity

internal data class AnswerKey(val inspectionId: String, val questionId: String, val fieldId: String)

internal enum class AnswerSaveStatus { SAVING, SAVED, RECOVERED, FAILED }

internal data class AnswerDraft(
    val valueJson: String,
    val revision: Long,
    val status: AnswerSaveStatus
)

internal fun Map<AnswerKey, AnswerDraft>.hasUnsavedAnswers(inspectionId: String): Boolean =
    any { (key, draft) -> key.inspectionId == inspectionId && draft.status != AnswerSaveStatus.SAVED }

internal fun Map<AnswerKey, AnswerDraft>.beginAnswerSave(
    key: AnswerKey,
    valueJson: String
): Map<AnswerKey, AnswerDraft> = this + (
    key to AnswerDraft(valueJson, (get(key)?.revision ?: 0) + 1, AnswerSaveStatus.SAVING)
)

internal fun Map<AnswerKey, AnswerDraft>.restoreAnswerDrafts(
    persisted: List<AnswerDraftEntity>
): Map<AnswerKey, AnswerDraft> {
    if (persisted.isEmpty()) return this
    val restored = toMutableMap()
    persisted.forEach { entity ->
        val key = AnswerKey(entity.inspectionId, entity.questionId, entity.fieldId)
        val current = restored[key]
        if (current == null) {
            restored[key] = AnswerDraft(
                entity.valueJson,
                entity.revision,
                AnswerSaveStatus.RECOVERED
            )
        } else if (entity.revision >= current.revision &&
            current.status != AnswerSaveStatus.SAVED
        ) {
            restored[key] = current.copy(revision = entity.revision + 1)
        } else if (entity.revision >= current.revision) {
            restored[key] = AnswerDraft(
                entity.valueJson,
                entity.revision,
                AnswerSaveStatus.RECOVERED
            )
        }
    }
    return restored
}

internal fun List<AnswerDraftEntity>.discardCommittedAnswerDraft(
    key: AnswerKey,
    revision: Long
): List<AnswerDraftEntity> = filterNot {
    it.inspectionId == key.inspectionId &&
        it.questionId == key.questionId &&
        it.fieldId == key.fieldId &&
        it.revision == revision
}

internal fun Map<AnswerKey, AnswerDraft>.finishAnswerSave(
    key: AnswerKey,
    revision: Long,
    succeeded: Boolean
): Map<AnswerKey, AnswerDraft> {
    val draft = get(key) ?: return this
    if (draft.revision != revision) return this
    return this + (key to draft.copy(status = if (succeeded) AnswerSaveStatus.SAVED else AnswerSaveStatus.FAILED))
}
