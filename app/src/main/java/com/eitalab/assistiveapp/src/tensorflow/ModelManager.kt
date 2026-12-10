package com.eitalab.assistiveapp.src.tensorflow

import android.content.Context
import android.content.res.AssetManager
import com.eitalab.assistiveapp.R
import com.eitalab.assistiveapp.src.services.StorageService
import java.util.Locale

data class MlModelInfo(
    val fileName: String,
    val assetPath: String,
    val displayName: String,
    val shortName: String,
    val sizeBytes: Long
) {
    fun getFormattedSize(): String {
        if (sizeBytes <= 0L) return "?"
        val kb = sizeBytes / 1024.0
        val mb = kb / 1024.0
        return if (mb >= 1.0) {
            String.format(Locale.US, "%.1f MB", mb)
        } else {
            String.format(Locale.US, "%.0f KB", kb)
        }
    }
}

class ModelManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val storage = StorageService(appContext)
    private val listeners = mutableListOf<(MlModelInfo) -> Unit>()

    companion object {
        private const val KEY_SELECTED_MODEL = "pref_selected_model"
        private const val DEFAULT_MODEL_FILE = "mobile_net_v3_small_300x300.tflite"

        @Volatile
        private var INSTANCE: ModelManager? = null

        fun getInstance(context: Context): ModelManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ModelManager(context).also { INSTANCE = it }
            }
        }
    }

    fun addListener(listener: (MlModelInfo) -> Unit) {
        if (!listeners.contains(listener)) {
            listeners.add(listener)
        }
    }

    fun removeListener(listener: (MlModelInfo) -> Unit) {
        listeners.remove(listener)
    }

    fun getAvailableModels(): List<MlModelInfo> {
        val assets = appContext.assets
        // Lista gerada no build exclusivamente a partir de app/src/main/ml/*.tflite
        // (o AGP empacota os arquivos de app/src/main/ml/ na raiz de assets do APK)
        val mlModelNames = try {
            appContext.resources.getStringArray(R.array.ml_models_list)
                .map { it.trim() }
                .filter { it.endsWith(".tflite", ignoreCase = true) }
        } catch (_: Exception) {
            emptyList()
        }

        val discovered = mlModelNames.mapNotNull { fileName ->
            val sizeBytes = readAssetSize(assets, fileName)
            if (sizeBytes <= 0L && !assetExists(assets, fileName)) {
                null
            } else {
                MlModelInfo(
                    fileName = fileName,
                    assetPath = fileName,
                    displayName = formatDisplayName(fileName),
                    shortName = formatShortName(fileName),
                    sizeBytes = sizeBytes
                )
            }
        }

        return discovered
            .distinctBy { it.fileName }
            .sortedWith(
                compareBy<MlModelInfo> { it.fileName != DEFAULT_MODEL_FILE }
                    .thenBy { it.displayName.lowercase() }
            )
    }

    private fun assetExists(assets: AssetManager, assetPath: String): Boolean {
        return try {
            assets.open(assetPath).use { true }
        } catch (_: Exception) {
            false
        }
    }

    private fun readAssetSize(assets: AssetManager, assetPath: String): Long {
        return try {
            assets.openFd(assetPath).use { it.length }
        } catch (_: Exception) {
            -1L
        }
    }

    fun getSelectedModel(): MlModelInfo {
        val models = getAvailableModels()
        val savedFileName = storage.getData(KEY_SELECTED_MODEL, DEFAULT_MODEL_FILE)

        return models.firstOrNull { it.fileName == savedFileName }
            ?: models.firstOrNull { it.fileName == DEFAULT_MODEL_FILE }
            ?: models.firstOrNull()
            ?: MlModelInfo(
                fileName = DEFAULT_MODEL_FILE,
                assetPath = DEFAULT_MODEL_FILE,
                displayName = formatDisplayName(DEFAULT_MODEL_FILE),
                shortName = formatShortName(DEFAULT_MODEL_FILE),
                sizeBytes = -1L
            )
    }

    fun selectModel(fileName: String) {
        val models = getAvailableModels()
        val target = models.firstOrNull { it.fileName == fileName } ?: return
        val current = storage.getData(KEY_SELECTED_MODEL, DEFAULT_MODEL_FILE)
        storage.saveData(KEY_SELECTED_MODEL, target.fileName)
        if (current != target.fileName || listeners.isNotEmpty()) {
            listeners.toList().forEach { it.invoke(target) }
        }
    }

    private fun formatDisplayName(fileName: String): String {
        val base = fileName.removeSuffix(".tflite")
        return when {
            base.contains("mobile_net_v3_small", ignoreCase = true) -> "MobileNet V3 Small (300x300)"
            base.contains("efficientnet_320x320", ignoreCase = true) -> "EfficientNet Lite0 (320x320)"
            base.contains("efficient_det_300x300", ignoreCase = true) -> "EfficientDet (300x300)"
            base.contains("resnet_50_v2", ignoreCase = true) -> "ResNet-50 V2"
            else -> base.split("_", "-")
                .filter { it.isNotBlank() }
                .joinToString(" ") { token ->
                    token.replaceFirstChar { c ->
                        if (c.isLowerCase()) c.titlecase(Locale.getDefault()) else c.toString()
                    }
                }
        }
    }

    private fun formatShortName(fileName: String): String {
        val base = fileName.removeSuffix(".tflite")
        return when {
            base.contains("mobile_net_v3", ignoreCase = true) -> "MobileNet V3"
            base.contains("efficient_det", ignoreCase = true) -> "EfficientDet"
            base.contains("efficientnet", ignoreCase = true) -> "EfficientNet"
            base.contains("resnet_50", ignoreCase = true) -> "ResNet-50 V2"
            else -> formatDisplayName(fileName).take(18)
        }
    }
}
