package de.dataport.argus.ui

internal data class AnswerKey(val inspectionId: String, val questionId: String, val fieldId: String)

internal enum class AnswerSaveStatus { SAVING, SAVED, FAILED }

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

internal fun Map<AnswerKey, AnswerDraft>.finishAnswerSave(
    key: AnswerKey,
    revision: Long,
    succeeded: Boolean
): Map<AnswerKey, AnswerDraft> {
    val draft = get(key) ?: return this
    if (draft.revision != revision) return this
    return this + (key to draft.copy(status = if (succeeded) AnswerSaveStatus.SAVED else AnswerSaveStatus.FAILED))
}
