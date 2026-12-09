package com.eitalab.objectdetection

import com.eitalab.objectdetection.src.benchmark.BenchmarkConfigSummary
import com.eitalab.objectdetection.src.benchmark.BenchmarkExporter
import com.eitalab.objectdetection.src.benchmark.BenchmarkReport
import com.eitalab.objectdetection.src.benchmark.BenchmarkStatsCalculator
import com.eitalab.objectdetection.src.benchmark.ClassBenchmarkResult
import com.eitalab.objectdetection.src.benchmark.DeviceInfo
import com.eitalab.objectdetection.src.benchmark.ModelBenchmarkResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkTest {

    @Test
    fun calculateLatencyStats_computesCorrectMetrics() {
        // 10ms, 20ms, 30ms, 40ms, 50ms in nanoseconds
        val timesNs = listOf(10L, 20L, 30L, 40L, 50L).map { it * 1_000_000L }
        val stats = BenchmarkStatsCalculator.calculateLatencyStats(timesNs)

        assertEquals(30.0, stats.avgMs, 0.001)
        assertEquals(10.0, stats.minMs, 0.001)
        assertEquals(50.0, stats.maxMs, 0.001)
        assertEquals(30.0, stats.p50Ms, 0.001)
        assertEquals(40.0, stats.p95Ms, 0.001)
        assertEquals(150.0, stats.totalMs, 0.001)
        assertTrue(stats.stdDevMs > 14.0 && stats.stdDevMs < 14.2)
    }

    @Test
    fun calculateAccuracyAndIps_handleNormalAndZeroCases() {
        assertEquals(80.0, BenchmarkStatsCalculator.calculateAccuracyPercent(80, 100), 0.001)
        assertEquals(0.0, BenchmarkStatsCalculator.calculateAccuracyPercent(0, 0), 0.001)

        // 100 samples in 2000ms = 50 inf/s
        assertEquals(50.0, BenchmarkStatsCalculator.calculateInferencesPerSecond(100, 2000.0), 0.001)
        assertEquals(0.0, BenchmarkStatsCalculator.calculateInferencesPerSecond(0, 1000.0), 0.001)
        assertEquals(0.0, BenchmarkStatsCalculator.calculateInferencesPerSecond(10, 0.0), 0.001)
    }

    @Test
    fun exporter_generatesValidTxtAndFileName() {
        val device = DeviceInfo(
            manufacturer = "Samsung",
            brand = "samsung",
            model = "SM-S918B",
            device = "dm3q",
            hardware = "qcom",
            socModel = "SM8550",
            androidVersion = "14",
            sdkInt = 34,
            supportedAbis = listOf("arm64-v8a"),
            cpuCores = 8,
            totalRamMb = 12000L
        )
        val report = BenchmarkReport(
            reportId = "test-id",
            timestampMs = 1700000000000L,
            createdAtIso = "2023-11-14T22:13:20+0000",
            deviceInfo = device,
            config = BenchmarkConfigSummary(
                threadsUsed = 4,
                samplesLimit = null,
                warmupRuns = 3,
                applyCenterCrop = false,
                applyConfidenceFilter = false
            ),
            results = listOf(
                ModelBenchmarkResult(
                    modelName = "MobileNet V3 Small (300x300)",
                    fileName = "mobile_net_v3_small_300x300.tflite",
                    modelSizeBytes = 1907008L,
                    formattedSize = "1.8 MB",
                    inputDimensions = "300x300",
                    inputDataType = "FLOAT32",
                    outputDataType = "FLOAT32",
                    threadsUsed = 4,
                    samplesUsed = 396,
                    hits = 350,
                    errors = 46,
                    accuracyPercent = 88.38,
                    avgInferenceTimeMs = 12.5,
                    minInferenceTimeMs = 9.1,
                    maxInferenceTimeMs = 24.0,
                    p50InferenceTimeMs = 12.0,
                    p95InferenceTimeMs = 18.0,
                    stdDevInferenceTimeMs = 2.1,
                    totalInferenceTimeMs = 4950.0,
                    avgPipelineTimeMs = 14.0,
                    totalPipelineTimeMs = 5544.0,
                    inferencesPerSecond = 80.0,
                    pipelineInferencesPerSecond = 71.43,
                    modelLoadTimeMs = 35.2,
                    perClassResults = listOf(
                        ClassBenchmarkResult("cat", 36, 34, 2, 94.44, 12.1)
                    )
                )
            )
        )

        val txt = BenchmarkExporter.toTxtString(report)
        assertTrue(txt.contains("MobileNet V3 Small (300x300)"))
        assertTrue(txt.contains("Threads usadas       : 4"))
        assertTrue(txt.contains("Nº amostras usadas   : 396"))
        assertTrue(txt.contains("Acertos              : 350"))
        assertTrue(txt.contains("Erros                : 46"))
        assertTrue(txt.contains("Acurácia             : 88.38%"))
        assertTrue(txt.contains("80.00 inf/s"))
        assertTrue(txt.contains("cat"))

        val fileName = BenchmarkExporter.buildDefaultFileName(report, "json")
        assertTrue(fileName.startsWith("benchmark_SM-S918B_"))
        assertTrue(fileName.endsWith(".json"))
    }
}
