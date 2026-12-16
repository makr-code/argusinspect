package de.dataport.argus.ai

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AiAssistantModelPreference @Inject constructor(
    @ApplicationContext context: Context
) {
    private val preferences = context.getSharedPreferences(
        "argus_assistant_model_no_backup",
        Context.MODE_PRIVATE
    )

    fun preferredModelId(): String? =
        preferences.getString(KEY_PREFERRED_MODEL, null)

    fun recordGroundedAnswer(model: AiModelDescriptor) {
        preferences.edit()
            .putString(KEY_PREFERRED_MODEL, model.id)
            .putString(KEY_PREFERRED_SHA256, model.trustedSha256)
            .putLong(KEY_LAST_SUCCESS_EPOCH_MS, System.currentTimeMillis())
            .apply()
    }

    fun lastSuccessEpochMs(): Long =
        preferences.getLong(KEY_LAST_SUCCESS_EPOCH_MS, 0)

    private companion object {
        const val KEY_PREFERRED_MODEL = "preferred_model_id"
        const val KEY_PREFERRED_SHA256 = "preferred_model_sha256"
        const val KEY_LAST_SUCCESS_EPOCH_MS = "last_success_epoch_ms"
    }
}

internal fun selectAssistantModel(
    selectedModelId: String?,
    preferredModelId: String?,
    models: List<AiModelDescriptor>
): String? = selectedModelId
    ?.takeIf { selected -> models.any { it.id == selected } }
    ?: preferredModelId?.takeIf { preferred -> models.any { it.id == preferred } }
    ?: models.firstOrNull()?.id
