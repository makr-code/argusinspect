package de.dataport.argus.ai

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AiCapabilityService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modelCatalog: AiModelCatalog
) {
    fun availability(modelId: String? = null): AiRuntimeAvailability {
        val abi = Build.SUPPORTED_ABIS.firstOrNull { it in SUPPORTED_ABIS }
        if (abi == null) {
            return AiRuntimeAvailability.Unsupported(
                AiUnsupportedReason.ABI_NOT_SUPPORTED,
                "Dieses Gerät stellt keine unterstützte 64-Bit-ABI bereit."
            )
        }

        val models = modelCatalog.listModels()
        if (models.isEmpty()) {
            return AiRuntimeAvailability.Unsupported(
                AiUnsupportedReason.MODEL_NOT_INSTALLED,
                "Kein lokales .litertlm-Modell im privaten Modellverzeichnis vorhanden."
            )
        }

        val model = modelId?.let { id -> models.firstOrNull { it.id == id } } ?: models.first()
        if (model == null) {
            return AiRuntimeAvailability.Unsupported(
                AiUnsupportedReason.MODEL_NOT_READABLE,
                "Das ausgewählte Modell ist nicht mehr verfügbar."
            )
        }
        if (model.trustedSha256 == null) {
            return AiRuntimeAvailability.Unsupported(
                AiUnsupportedReason.MODEL_NOT_READABLE,
                "Das Modell besitzt keine vertrauenswürdige Import-SHA-256-Datei."
            )
        }
        if (!sha256(model.path).equals(model.trustedSha256, ignoreCase = true)) {
            return AiRuntimeAvailability.Unsupported(
                AiUnsupportedReason.MODEL_NOT_READABLE,
                "Das Modell wurde seit dem Import verändert."
            )
        }
        if (!isModelSizeSupported(model.byteSize)) {
            return AiRuntimeAvailability.Unsupported(
                AiUnsupportedReason.MODEL_TOO_LARGE,
                "Das Modell überschreitet die Grenze von 8 GiB oder ist leer."
            )
        }

        val memoryInfo = ActivityManager.MemoryInfo()
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        activityManager.getMemoryInfo(memoryInfo)
        val warnings = buildList {
            if (memoryInfo.lowMemory || activityManager.isLowRamDevice) {
                add("Der verfügbare Arbeitsspeicher ist niedrig; ein Benchmark kann abgebrochen werden.")
            }
            if (model.byteSize > memoryInfo.availMem) {
                add("Das Modell ist größer als der aktuell verfügbare Arbeitsspeicher.")
            }
            add("GPU-Unterstützung wurde in Phase 0 nicht geprüft.")
        }
        return AiRuntimeAvailability.Available(
            deviceTier = deviceTier(memoryInfo.totalMem),
            runtime = "litertlm",
            abi = abi,
            model = model,
            freeMemoryBytes = memoryInfo.availMem,
            warnings = warnings
        )
    }

    companion object {
        internal val SUPPORTED_ABIS = setOf("arm64-v8a", "x86_64")

        internal fun deviceTier(totalMemoryBytes: Long): String = when {
            totalMemoryBytes >= 8L * 1024L * 1024L * 1024L -> "high"
            totalMemoryBytes >= 4L * 1024L * 1024L * 1024L -> "standard"
            else -> "low"
        }

        internal fun isModelSizeSupported(byteSize: Long): Boolean =
            byteSize in 1..MAX_AI_MODEL_BYTES

        private fun sha256(path: String): String =
            java.io.File(path).inputStream().buffered().use { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
    }
}
