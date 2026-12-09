package com.eitalab.objectdetection.src.tensorflow

import android.content.Context
import android.content.res.AssetManager
import com.eitalab.objectdetection.src.services.StorageService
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
        val discovered = mutableListOf<MlModelInfo>()

        // Modelos na pasta app/src/main/ml são empacotados na raiz de assets pelo AGP
        scanAssetsDirectory(assets, "", discovered)
        scanAssetsDirectory(assets, "ml", discovered)

        return discovered
            .distinctBy { it.fileName }
            .sortedWith(
                compareBy<MlModelInfo> { it.fileName != DEFAULT_MODEL_FILE }
                    .thenBy { it.displayName.lowercase() }
            )
    }

    private fun scanAssetsDirectory(
        assets: AssetManager,
        dir: String,
        outList: MutableList<MlModelInfo>
    ) {
        try {
            val entries = assets.list(dir) ?: return
            for (entry in entries) {
                if (entry.endsWith(".tflite", ignoreCase = true)) {
                    val assetPath = if (dir.isEmpty()) entry else "$dir/$entry"
                    val sizeBytes = readAssetSize(assets, assetPath)
                    outList.add(
                        MlModelInfo(
                            fileName = entry,
                            assetPath = assetPath,
                            displayName = formatDisplayName(entry),
                            shortName = formatShortName(entry),
                            sizeBytes = sizeBytes
                        )
                    )
                }
            }
        } catch (_: Exception) {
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
