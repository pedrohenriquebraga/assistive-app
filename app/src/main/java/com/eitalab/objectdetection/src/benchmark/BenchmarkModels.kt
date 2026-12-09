package com.eitalab.objectdetection.src.benchmark

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.eitalab.objectdetection.src.tensorflow.MlModelInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.sqrt

data class DatasetSample(
    val assetPath: String,
    val expectedLabel: String,
    val fileName: String
)

data class DatasetSummary(
    val totalSamples: Int,
    val classesCount: Int,
    val classCounts: Map<String, Int>,
    val samples: List<DatasetSample>
)

data class DeviceInfo(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val device: String,
    val hardware: String,
    val socModel: String,
    val androidVersion: String,
    val sdkInt: Int,
    val supportedAbis: List<String>,
    val cpuCores: Int,
    val totalRamMb: Long
) {
    val displayTitle: String
        get() {
            val mfg = manufacturer.replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
            }
            return if (model.startsWith(mfg, ignoreCase = true)) model else "$mfg $model"
        }

    companion object {
        fun collect(context: Context): DeviceInfo {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            val totalRamMb = if (am != null) {
                am.getMemoryInfo(memInfo)
                memInfo.totalMem / (1024L * 1024L)
            } else {
                0L
            }

            val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN } ?: Build.HARDWARE
            } else {
                Build.HARDWARE
            }

            return DeviceInfo(
                manufacturer = Build.MANUFACTURER ?: "Unknown",
                brand = Build.BRAND ?: "Unknown",
                model = Build.MODEL ?: "Unknown",
                device = Build.DEVICE ?: "Unknown",
                hardware = Build.HARDWARE ?: "Unknown",
                socModel = soc,
                androidVersion = Build.VERSION.RELEASE ?: "Unknown",
                sdkInt = Build.VERSION.SDK_INT,
                supportedAbis = Build.SUPPORTED_ABIS?.toList() ?: emptyList(),
                cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
                totalRamMb = totalRamMb
            )
        }
    }
}

data class BenchmarkConfig(
    val models: List<MlModelInfo>,
    val numThreads: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
    val maxSamples: Int? = null,
    val warmupRuns: Int = 3,
    val applyCenterCrop: Boolean = false,
    val applyConfidenceFilter: Boolean = false
)

data class BenchmarkConfigSummary(
    val threadsUsed: Int,
    val samplesLimit: Int?,
    val warmupRuns: Int,
    val applyCenterCrop: Boolean,
    val applyConfidenceFilter: Boolean
)

data class ClassBenchmarkResult(
    val label: String,
    val samplesUsed: Int,
    val hits: Int,
    val errors: Int,
    val accuracyPercent: Double,
    val avgInferenceTimeMs: Double
)

data class ModelBenchmarkResult(
    val modelName: String,
    val fileName: String,
    val modelSizeBytes: Long,
    val formattedSize: String,
    val inputDimensions: String,
    val inputDataType: String,
    val outputDataType: String,
    val threadsUsed: Int,
    val samplesUsed: Int,
    val hits: Int,
    val errors: Int,
    val accuracyPercent: Double,
    val avgInferenceTimeMs: Double,
    val minInferenceTimeMs: Double,
    val maxInferenceTimeMs: Double,
    val p50InferenceTimeMs: Double,
    val p95InferenceTimeMs: Double,
    val stdDevInferenceTimeMs: Double,
    val totalInferenceTimeMs: Double,
    val avgPipelineTimeMs: Double,
    val totalPipelineTimeMs: Double,
    val inferencesPerSecond: Double,
    val pipelineInferencesPerSecond: Double,
    val modelLoadTimeMs: Double,
    val perClassResults: List<ClassBenchmarkResult>,
    val failed: Boolean = false,
    val errorMessage: String? = null
)

data class BenchmarkReport(
    val reportId: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val createdAtIso: String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date(timestampMs)),
    val deviceInfo: DeviceInfo,
    val config: BenchmarkConfigSummary,
    val results: List<ModelBenchmarkResult>
)

data class BenchmarkProgress(
    val modelIndex: Int,
    val totalModels: Int,
    val currentModelName: String,
    val sampleIndex: Int,
    val totalSamplesForModel: Int,
    val overallProgressPercent: Int,
    val currentExpectedLabel: String,
    val lastPredictedLabel: String?,
    val lastCorrect: Boolean?
)

data class LatencyStats(
    val avgMs: Double,
    val minMs: Double,
    val maxMs: Double,
    val p50Ms: Double,
    val p95Ms: Double,
    val stdDevMs: Double,
    val totalMs: Double
)

object BenchmarkStatsCalculator {

    fun calculateLatencyStats(timesNs: List<Long>): LatencyStats {
        if (timesNs.isEmpty()) {
            return LatencyStats(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        }
        val timesMs = timesNs.map { it / 1_000_000.0 }.sorted()
        val count = timesMs.size
        val total = timesMs.sum()
        val avg = total / count
        val min = timesMs.first()
        val max = timesMs.last()
        val p50 = percentile(timesMs, 0.50)
        val p95 = percentile(timesMs, 0.95)
        var varianceSum = 0.0
        for (t in timesMs) {
            val diff = t - avg
            varianceSum += diff * diff
        }
        val stdDev = sqrt(varianceSum / count)
        return LatencyStats(
            avgMs = avg,
            minMs = min,
            maxMs = max,
            p50Ms = p50,
            p95Ms = p95,
            stdDevMs = stdDev,
            totalMs = total
        )
    }

    private fun percentile(sortedValues: List<Double>, p: Double): Double {
        if (sortedValues.isEmpty()) return 0.0
        if (sortedValues.size == 1) return sortedValues[0]
        val index = (p * (sortedValues.size - 1)).toInt().coerceIn(0, sortedValues.size - 1)
        return sortedValues[index]
    }

    fun calculateInferencesPerSecond(samplesUsed: Int, totalTimeMs: Double): Double {
        if (samplesUsed <= 0 || totalTimeMs <= 0.0) return 0.0
        return samplesUsed / (totalTimeMs / 1000.0)
    }

    fun calculateAccuracyPercent(hits: Int, samplesUsed: Int): Double {
        if (samplesUsed <= 0) return 0.0
        return (hits * 100.0) / samplesUsed
    }
}
