package com.eitalab.objectdetection.src.benchmark

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.eitalab.objectdetection.src.tensorflow.MlModelInfo
import com.eitalab.objectdetection.src.tensorflow.TensorflowController
import com.eitalab.objectdetection.src.tensorflow.Utils
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class BenchmarkRunner(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val cancelled = AtomicBoolean(false)
    private val running = AtomicBoolean(false)

    interface Listener {
        fun onProgress(progress: BenchmarkProgress)
        fun onModelCompleted(result: ModelBenchmarkResult)
        fun onCompleted(report: BenchmarkReport)
        fun onCancelled()
        fun onError(message: String)
    }

    fun isRunning(): Boolean = running.get()

    fun cancel() {
        cancelled.set(true)
    }

    fun start(config: BenchmarkConfig, listener: Listener) {
        if (running.getAndSet(true)) {
            mainHandler.post { listener.onError("Já existe um benchmark em execução.") }
            return
        }
        cancelled.set(false)

        executor.execute {
            try {
                val dataset = DatasetLoader.loadDataset(
                    appContext.assets,
                    maxTotalSamples = config.maxSamples
                )
                if (dataset.totalSamples == 0) {
                    running.set(false)
                    mainHandler.post {
                        listener.onError("Nenhuma imagem encontrada em assets/dataset.")
                    }
                    return@execute
                }

                if (config.models.isEmpty()) {
                    running.set(false)
                    mainHandler.post {
                        listener.onError("Selecione pelo menos um modelo para testar.")
                    }
                    return@execute
                }

                val deviceInfo = DeviceInfo.collect(appContext)
                val utils = Utils()
                val results = mutableListOf<ModelBenchmarkResult>()
                val totalModels = config.models.size
                val totalWorkUnits = totalModels * dataset.totalSamples

                for ((modelIndex, modelInfo) in config.models.withIndex()) {
                    if (cancelled.get()) {
                        running.set(false)
                        mainHandler.post { listener.onCancelled() }
                        return@execute
                    }

                    val modelResult = benchmarkSingleModel(
                        modelInfo = modelInfo,
                        modelIndex = modelIndex,
                        totalModels = totalModels,
                        totalWorkUnits = totalWorkUnits,
                        samples = dataset.samples,
                        config = config,
                        utils = utils,
                        listener = listener
                    )

                    if (modelResult == null) {
                        // Cancelled mid-model
                        running.set(false)
                        mainHandler.post { listener.onCancelled() }
                        return@execute
                    }

                    results.add(modelResult)
                    mainHandler.post { listener.onModelCompleted(modelResult) }
                }

                val report = BenchmarkReport(
                    deviceInfo = deviceInfo,
                    config = BenchmarkConfigSummary(
                        threadsUsed = config.numThreads,
                        samplesLimit = config.maxSamples,
                        warmupRuns = config.warmupRuns,
                        applyCenterCrop = config.applyCenterCrop,
                        applyConfidenceFilter = config.applyConfidenceFilter
                    ),
                    results = results
                )

                BenchmarkExporter.saveLastReport(appContext, report)
                running.set(false)
                mainHandler.post { listener.onCompleted(report) }
            } catch (e: Exception) {
                running.set(false)
                mainHandler.post {
                    listener.onError("Erro ao executar benchmark: ${e.message ?: "desconhecido"}")
                }
            }
        }
    }

    private fun benchmarkSingleModel(
        modelInfo: MlModelInfo,
        modelIndex: Int,
        totalModels: Int,
        totalWorkUnits: Int,
        samples: List<DatasetSample>,
        config: BenchmarkConfig,
        utils: Utils,
        listener: Listener
    ): ModelBenchmarkResult? {
        val loadStartNs = System.nanoTime()
        val modelFile = utils.getModelFileFromAssets(
            modelInfo.assetPath,
            appContext.filesDir,
            appContext.assets
        )
        val controller = TensorflowController(modelFile, numThreads = config.numThreads)
        val loadTimeMs = (System.nanoTime() - loadStartNs) / 1_000_000.0

        if (!controller.started) {
            controller.close()
            return ModelBenchmarkResult(
                modelName = modelInfo.displayName,
                fileName = modelInfo.fileName,
                modelSizeBytes = modelInfo.sizeBytes,
                formattedSize = modelInfo.getFormattedSize(),
                inputDimensions = "?",
                inputDataType = "?",
                outputDataType = "?",
                threadsUsed = config.numThreads,
                samplesUsed = 0,
                hits = 0,
                errors = 0,
                accuracyPercent = 0.0,
                avgInferenceTimeMs = 0.0,
                minInferenceTimeMs = 0.0,
                maxInferenceTimeMs = 0.0,
                p50InferenceTimeMs = 0.0,
                p95InferenceTimeMs = 0.0,
                stdDevInferenceTimeMs = 0.0,
                totalInferenceTimeMs = 0.0,
                avgPipelineTimeMs = 0.0,
                totalPipelineTimeMs = 0.0,
                inferencesPerSecond = 0.0,
                pipelineInferencesPerSecond = 0.0,
                modelLoadTimeMs = loadTimeMs,
                perClassResults = emptyList(),
                failed = true,
                errorMessage = "Falha ao inicializar interpretador TFLite"
            )
        }

        try {
            // Aquecimento (não contabilizado nas métricas)
            if (config.warmupRuns > 0 && samples.isNotEmpty()) {
                val warmupBitmap = DatasetLoader.decodeSampleBitmap(
                    appContext.assets,
                    samples.first().assetPath
                )
                if (warmupBitmap != null) {
                    repeat(config.warmupRuns) {
                        if (cancelled.get()) {
                            warmupBitmap.recycle()
                            return null
                        }
                        controller.detectForBenchmark(
                            warmupBitmap,
                            applyCenterCrop = config.applyCenterCrop
                        )
                    }
                    warmupBitmap.recycle()
                }
            }

            val inferenceTimesNs = ArrayList<Long>(samples.size)
            val pipelineTimesNs = ArrayList<Long>(samples.size)
            var hits = 0
            var errors = 0
            var samplesUsed = 0

            val classStatsMap = linkedMapOf<String, MutableClassAccumulator>()
            var lastProgressDispatchMs = 0L

            for ((sampleIndex, sample) in samples.withIndex()) {
                if (cancelled.get()) {
                    return null
                }

                val bitmap = DatasetLoader.decodeSampleBitmap(appContext.assets, sample.assetPath)
                if (bitmap == null) {
                    continue
                }

                val output = controller.detectForBenchmark(
                    bitmap,
                    applyCenterCrop = config.applyCenterCrop
                )
                bitmap.recycle()

                if (output == null) {
                    errors++
                    samplesUsed++
                    val acc = classStatsMap.getOrPut(sample.expectedLabel) { MutableClassAccumulator() }
                    acc.samples++
                    acc.errors++
                    continue
                }

                val predictedLabel = if (config.applyConfidenceFilter) {
                    output.filteredDetection?.label
                } else {
                    output.top1Label
                }

                val isHit = predictedLabel != null &&
                    predictedLabel.equals(sample.expectedLabel, ignoreCase = true)

                samplesUsed++
                if (isHit) hits++ else errors++

                inferenceTimesNs.add(output.inferenceTimeNs)
                pipelineTimesNs.add(output.totalTimeNs)

                val acc = classStatsMap.getOrPut(sample.expectedLabel) { MutableClassAccumulator() }
                acc.samples++
                if (isHit) acc.hits++ else acc.errors++
                acc.inferenceTimesNs.add(output.inferenceTimeNs)

                val nowMs = System.currentTimeMillis()
                val isLastSample = sampleIndex == samples.lastIndex
                if (isLastSample || nowMs - lastProgressDispatchMs >= 60L) {
                    lastProgressDispatchMs = nowMs
                    val completedUnits = modelIndex * samples.size + (sampleIndex + 1)
                    val overallPct = ((completedUnits * 100.0) / totalWorkUnits).toInt().coerceIn(0, 100)
                    val progress = BenchmarkProgress(
                        modelIndex = modelIndex + 1,
                        totalModels = totalModels,
                        currentModelName = modelInfo.displayName,
                        sampleIndex = sampleIndex + 1,
                        totalSamplesForModel = samples.size,
                        overallProgressPercent = overallPct,
                        currentExpectedLabel = sample.expectedLabel,
                        lastPredictedLabel = predictedLabel,
                        lastCorrect = isHit
                    )
                    mainHandler.post { listener.onProgress(progress) }
                }
            }

            val inferStats = BenchmarkStatsCalculator.calculateLatencyStats(inferenceTimesNs)
            val pipelineStats = BenchmarkStatsCalculator.calculateLatencyStats(pipelineTimesNs)
            val accuracy = BenchmarkStatsCalculator.calculateAccuracyPercent(hits, samplesUsed)
            val ips = BenchmarkStatsCalculator.calculateInferencesPerSecond(
                samplesUsed,
                inferStats.totalMs
            )
            val pipelineIps = BenchmarkStatsCalculator.calculateInferencesPerSecond(
                samplesUsed,
                pipelineStats.totalMs
            )

            val perClassResults = classStatsMap.entries.map { (label, acc) ->
                val classStats = BenchmarkStatsCalculator.calculateLatencyStats(acc.inferenceTimesNs)
                ClassBenchmarkResult(
                    label = label,
                    samplesUsed = acc.samples,
                    hits = acc.hits,
                    errors = acc.errors,
                    accuracyPercent = BenchmarkStatsCalculator.calculateAccuracyPercent(
                        acc.hits,
                        acc.samples
                    ),
                    avgInferenceTimeMs = classStats.avgMs
                )
            }

            return ModelBenchmarkResult(
                modelName = modelInfo.displayName,
                fileName = modelInfo.fileName,
                modelSizeBytes = modelInfo.sizeBytes,
                formattedSize = modelInfo.getFormattedSize(),
                inputDimensions = "${controller.inputWidth}x${controller.inputHeight}",
                inputDataType = controller.inputDataTypeName,
                outputDataType = controller.outputDataTypeName,
                threadsUsed = controller.numThreads,
                samplesUsed = samplesUsed,
                hits = hits,
                errors = errors,
                accuracyPercent = accuracy,
                avgInferenceTimeMs = inferStats.avgMs,
                minInferenceTimeMs = inferStats.minMs,
                maxInferenceTimeMs = inferStats.maxMs,
                p50InferenceTimeMs = inferStats.p50Ms,
                p95InferenceTimeMs = inferStats.p95Ms,
                stdDevInferenceTimeMs = inferStats.stdDevMs,
                totalInferenceTimeMs = inferStats.totalMs,
                avgPipelineTimeMs = pipelineStats.avgMs,
                totalPipelineTimeMs = pipelineStats.totalMs,
                inferencesPerSecond = ips,
                pipelineInferencesPerSecond = pipelineIps,
                modelLoadTimeMs = loadTimeMs,
                perClassResults = perClassResults,
                failed = false,
                errorMessage = null
            )
        } finally {
            controller.close()
        }
    }

    fun shutdown() {
        cancel()
        executor.shutdownNow()
    }

    private class MutableClassAccumulator {
        var samples: Int = 0
        var hits: Int = 0
        var errors: Int = 0
        val inferenceTimesNs = mutableListOf<Long>()
    }
}
