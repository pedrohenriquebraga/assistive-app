package com.eitalab.objectdetection.src.benchmark

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BenchmarkExporter {

    private const val LAST_REPORT_FILE = "last_benchmark_report.json"

    fun buildDefaultFileName(report: BenchmarkReport, extension: String): String {
        val safeModel = report.deviceInfo.model
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
            .ifBlank { "device" }
        val datePart = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)
            .format(Date(report.timestampMs))
        val cleanExt = extension.trimStart('.')
        return "benchmark_${safeModel}_$datePart.$cleanExt"
    }

    fun toJsonString(report: BenchmarkReport): String {
        val root = JSONObject().apply {
            put("reportId", report.reportId)
            put("timestampMs", report.timestampMs)
            put("createdAtIso", report.createdAtIso)

            put("device", JSONObject().apply {
                put("manufacturer", report.deviceInfo.manufacturer)
                put("brand", report.deviceInfo.brand)
                put("model", report.deviceInfo.model)
                put("device", report.deviceInfo.device)
                put("hardware", report.deviceInfo.hardware)
                put("socModel", report.deviceInfo.socModel)
                put("androidVersion", report.deviceInfo.androidVersion)
                put("sdkInt", report.deviceInfo.sdkInt)
                put("supportedAbis", JSONArray(report.deviceInfo.supportedAbis))
                put("cpuCores", report.deviceInfo.cpuCores)
                put("totalRamMb", report.deviceInfo.totalRamMb)
            })

            put("config", JSONObject().apply {
                put("threadsUsed", report.config.threadsUsed)
                put("samplesLimit", report.config.samplesLimit ?: JSONObject.NULL)
                put("warmupRuns", report.config.warmupRuns)
                put("applyCenterCrop", report.config.applyCenterCrop)
                put("applyConfidenceFilter", report.config.applyConfidenceFilter)
            })

            val resultsArray = JSONArray()
            for (r in report.results) {
                val modelObj = JSONObject().apply {
                    put("modelName", r.modelName)
                    put("fileName", r.fileName)
                    put("modelSizeBytes", r.modelSizeBytes)
                    put("formattedSize", r.formattedSize)
                    put("inputDimensions", r.inputDimensions)
                    put("inputDataType", r.inputDataType)
                    put("outputDataType", r.outputDataType)
                    put("threadsUsed", r.threadsUsed)
                    put("samplesUsed", r.samplesUsed)
                    put("hits", r.hits)
                    put("errors", r.errors)
                    put("accuracyPercent", round2(r.accuracyPercent))
                    put("avgInferenceTimeMs", round3(r.avgInferenceTimeMs))
                    put("minInferenceTimeMs", round3(r.minInferenceTimeMs))
                    put("maxInferenceTimeMs", round3(r.maxInferenceTimeMs))
                    put("p50InferenceTimeMs", round3(r.p50InferenceTimeMs))
                    put("p95InferenceTimeMs", round3(r.p95InferenceTimeMs))
                    put("stdDevInferenceTimeMs", round3(r.stdDevInferenceTimeMs))
                    put("totalInferenceTimeMs", round3(r.totalInferenceTimeMs))
                    put("avgPipelineTimeMs", round3(r.avgPipelineTimeMs))
                    put("totalPipelineTimeMs", round3(r.totalPipelineTimeMs))
                    put("inferencesPerSecond", round2(r.inferencesPerSecond))
                    put("pipelineInferencesPerSecond", round2(r.pipelineInferencesPerSecond))
                    put("modelLoadTimeMs", round3(r.modelLoadTimeMs))
                    put("failed", r.failed)
                    put("errorMessage", r.errorMessage ?: JSONObject.NULL)

                    val classesArray = JSONArray()
                    for (c in r.perClassResults) {
                        classesArray.put(
                            JSONObject().apply {
                                put("label", c.label)
                                put("samplesUsed", c.samplesUsed)
                                put("hits", c.hits)
                                put("errors", c.errors)
                                put("accuracyPercent", round2(c.accuracyPercent))
                                put("avgInferenceTimeMs", round3(c.avgInferenceTimeMs))
                            }
                        )
                    }
                    put("perClassResults", classesArray)
                }
                resultsArray.put(modelObj)
            }
            put("results", resultsArray)
        }
        return root.toString(2)
    }

    fun fromJsonString(json: String): BenchmarkReport? {
        return try {
            val root = JSONObject(json)
            val devObj = root.getJSONObject("device")
            val abisArray = devObj.optJSONArray("supportedAbis") ?: JSONArray()
            val abis = (0 until abisArray.length()).map { abisArray.getString(it) }
            val deviceInfo = DeviceInfo(
                manufacturer = devObj.optString("manufacturer", "Unknown"),
                brand = devObj.optString("brand", "Unknown"),
                model = devObj.optString("model", "Unknown"),
                device = devObj.optString("device", "Unknown"),
                hardware = devObj.optString("hardware", "Unknown"),
                socModel = devObj.optString("socModel", "Unknown"),
                androidVersion = devObj.optString("androidVersion", "Unknown"),
                sdkInt = devObj.optInt("sdkInt", 0),
                supportedAbis = abis,
                cpuCores = devObj.optInt("cpuCores", 1),
                totalRamMb = devObj.optLong("totalRamMb", 0L)
            )

            val cfgObj = root.getJSONObject("config")
            val samplesLimit = when {
                cfgObj.has("samplesLimit") && !cfgObj.isNull("samplesLimit") ->
                    cfgObj.optInt("samplesLimit")
                cfgObj.has("samplesPerClassLimit") && !cfgObj.isNull("samplesPerClassLimit") ->
                    cfgObj.optInt("samplesPerClassLimit")
                else -> null
            }
            val config = BenchmarkConfigSummary(
                threadsUsed = cfgObj.optInt("threadsUsed", 4),
                samplesLimit = samplesLimit,
                warmupRuns = cfgObj.optInt("warmupRuns", 3),
                applyCenterCrop = cfgObj.optBoolean("applyCenterCrop", false),
                applyConfidenceFilter = cfgObj.optBoolean("applyConfidenceFilter", false)
            )

            val resArr = root.getJSONArray("results")
            val results = mutableListOf<ModelBenchmarkResult>()
            for (i in 0 until resArr.length()) {
                val rObj = resArr.getJSONObject(i)
                val classArr = rObj.optJSONArray("perClassResults") ?: JSONArray()
                val perClass = (0 until classArr.length()).map { j ->
                    val cObj = classArr.getJSONObject(j)
                    ClassBenchmarkResult(
                        label = cObj.optString("label"),
                        samplesUsed = cObj.optInt("samplesUsed"),
                        hits = cObj.optInt("hits"),
                        errors = cObj.optInt("errors"),
                        accuracyPercent = cObj.optDouble("accuracyPercent"),
                        avgInferenceTimeMs = cObj.optDouble("avgInferenceTimeMs")
                    )
                }

                results.add(
                    ModelBenchmarkResult(
                        modelName = rObj.optString("modelName"),
                        fileName = rObj.optString("fileName"),
                        modelSizeBytes = rObj.optLong("modelSizeBytes"),
                        formattedSize = rObj.optString("formattedSize"),
                        inputDimensions = rObj.optString("inputDimensions"),
                        inputDataType = rObj.optString("inputDataType"),
                        outputDataType = rObj.optString("outputDataType"),
                        threadsUsed = rObj.optInt("threadsUsed"),
                        samplesUsed = rObj.optInt("samplesUsed"),
                        hits = rObj.optInt("hits"),
                        errors = rObj.optInt("errors"),
                        accuracyPercent = rObj.optDouble("accuracyPercent"),
                        avgInferenceTimeMs = rObj.optDouble("avgInferenceTimeMs"),
                        minInferenceTimeMs = rObj.optDouble("minInferenceTimeMs"),
                        maxInferenceTimeMs = rObj.optDouble("maxInferenceTimeMs"),
                        p50InferenceTimeMs = rObj.optDouble("p50InferenceTimeMs"),
                        p95InferenceTimeMs = rObj.optDouble("p95InferenceTimeMs"),
                        stdDevInferenceTimeMs = rObj.optDouble("stdDevInferenceTimeMs"),
                        totalInferenceTimeMs = rObj.optDouble("totalInferenceTimeMs"),
                        avgPipelineTimeMs = rObj.optDouble("avgPipelineTimeMs"),
                        totalPipelineTimeMs = rObj.optDouble("totalPipelineTimeMs"),
                        inferencesPerSecond = rObj.optDouble("inferencesPerSecond"),
                        pipelineInferencesPerSecond = rObj.optDouble("pipelineInferencesPerSecond"),
                        modelLoadTimeMs = rObj.optDouble("modelLoadTimeMs"),
                        perClassResults = perClass,
                        failed = rObj.optBoolean("failed", false),
                        errorMessage = if (rObj.isNull("errorMessage")) null else rObj.optString("errorMessage")
                    )
                )
            }

            BenchmarkReport(
                reportId = root.optString("reportId"),
                timestampMs = root.optLong("timestampMs"),
                createdAtIso = root.optString("createdAtIso"),
                deviceInfo = deviceInfo,
                config = config,
                results = results
            )
        } catch (_: Exception) {
            null
        }
    }

    fun toTxtString(report: BenchmarkReport): String {
        val sb = StringBuilder()
        val formattedDate = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.forLanguageTag("pt-BR"))
            .format(Date(report.timestampMs))

        sb.appendLine("======================================================================")
        sb.appendLine("              RELATÓRIO DE BENCHMARK - OBJECT DETECTION")
        sb.appendLine("======================================================================")
        sb.appendLine("ID do Relatório      : ${report.reportId}")
        sb.appendLine("Data / Hora          : $formattedDate (${report.createdAtIso})")
        sb.appendLine()
        sb.appendLine("--- DISPOSITIVO ------------------------------------------------------")
        sb.appendLine("Dispositivo          : ${report.deviceInfo.displayTitle}")
        sb.appendLine("Modelo / Código      : ${report.deviceInfo.model} (${report.deviceInfo.device})")
        sb.appendLine("Marca / Fabricante   : ${report.deviceInfo.brand} / ${report.deviceInfo.manufacturer}")
        sb.appendLine("SoC / Hardware       : ${report.deviceInfo.socModel} (${report.deviceInfo.hardware})")
        sb.appendLine("Android              : ${report.deviceInfo.androidVersion} (API ${report.deviceInfo.sdkInt})")
        sb.appendLine("ABIs                 : ${report.deviceInfo.supportedAbis.joinToString(", ")}")
        sb.appendLine("Núcleos de CPU       : ${report.deviceInfo.cpuCores}")
        sb.appendLine("Memória RAM Total    : ${report.deviceInfo.totalRamMb} MB")
        sb.appendLine()
        sb.appendLine("--- CONFIGURAÇÃO DO TESTE --------------------------------------------")
        sb.appendLine("Threads usadas       : ${report.config.threadsUsed}")
        sb.appendLine(
            "Limite de amostras   : ${
                report.config.samplesLimit?.toString() ?: "Todas disponíveis"
            }"
        )
        sb.appendLine("Aquecimento (warmup) : ${report.config.warmupRuns} inferências/modelo")
        sb.appendLine("Corte central (70%)  : ${if (report.config.applyCenterCrop) "Sim" else "Não"}")
        sb.appendLine(
            "Filtro de confiança  : ${if (report.config.applyConfidenceFilter) "Sim (limiares do app)" else "Não (Top-1 direto)"}"
        )
        sb.appendLine("Modelos testados     : ${report.results.size}")
        sb.appendLine()

        report.results.forEachIndexed { index, r ->
            sb.appendLine("======================================================================")
            sb.appendLine("MODELO ${index + 1}: ${r.modelName}")
            sb.appendLine("======================================================================")
            sb.appendLine("Arquivo              : ${r.fileName} (${r.formattedSize})")
            sb.appendLine("Entrada / Tipos      : ${r.inputDimensions} | In: ${r.inputDataType} | Out: ${r.outputDataType}")
            sb.appendLine("Threads usadas       : ${r.threadsUsed}")
            if (r.failed) {
                sb.appendLine("Status               : FALHOU (${r.errorMessage ?: "Erro desconhecido"})")
                sb.appendLine()
                return@forEachIndexed
            }
            sb.appendLine("Tempo de carregamento: ${fmt(r.modelLoadTimeMs)} ms")
            sb.appendLine("Nº amostras usadas   : ${r.samplesUsed}")
            sb.appendLine("Acertos              : ${r.hits}")
            sb.appendLine("Erros                : ${r.errors}")
            sb.appendLine("Acurácia             : ${fmt(r.accuracyPercent)}%")
            sb.appendLine("Tempo de inferência  : ${fmt(r.avgInferenceTimeMs)} ms (média)")
            sb.appendLine(
                "  Mín / Máx          : ${fmt(r.minInferenceTimeMs)} ms / ${fmt(r.maxInferenceTimeMs)} ms"
            )
            sb.appendLine(
                "  P50 / P95 / DesvP  : ${fmt(r.p50InferenceTimeMs)} ms / ${fmt(r.p95InferenceTimeMs)} ms / ${fmt(r.stdDevInferenceTimeMs)} ms"
            )
            sb.appendLine("  Total (inferência) : ${fmt(r.totalInferenceTimeMs)} ms")
            sb.appendLine(
                "  Total (c/ pré-proc): ${fmt(r.totalPipelineTimeMs)} ms (média ${fmt(r.avgPipelineTimeMs)} ms)"
            )
            sb.appendLine("Inferências/segundo  : ${fmt(r.inferencesPerSecond)} inf/s")
            sb.appendLine("Throughput completo  : ${fmt(r.pipelineInferencesPerSecond)} inf/s (c/ pré-proc)")
            sb.appendLine()
            if (r.perClassResults.isNotEmpty()) {
                sb.appendLine("Desempenho por classe:")
                sb.appendLine(
                    String.format(
                        Locale.US,
                        "  %-12s | %-8s | %-7s | %-6s | %-8s | %-10s",
                        "Classe", "Amostras", "Acertos", "Erros", "Acurácia", "Inf. Média"
                    )
                )
                sb.appendLine("  -----------------------------------------------------------------")
                for (c in r.perClassResults.sortedByDescending { it.accuracyPercent }) {
                    sb.appendLine(
                        String.format(
                            Locale.US,
                            "  %-12s | %-8d | %-7d | %-6d | %6.2f%%  | %7.2f ms",
                            c.label,
                            c.samplesUsed,
                            c.hits,
                            c.errors,
                            c.accuracyPercent,
                            c.avgInferenceTimeMs
                        )
                    )
                }
                sb.appendLine("  -----------------------------------------------------------------")
                sb.appendLine(
                    String.format(
                        Locale.US,
                        "  %-12s | %-8d | %-7d | %-6d | %6.2f%%  | %7.2f ms",
                        "TOTAL",
                        r.samplesUsed,
                        r.hits,
                        r.errors,
                        r.accuracyPercent,
                        r.avgInferenceTimeMs
                    )
                )
                sb.appendLine()
            }
        }

        return sb.toString()
    }

    fun saveLastReport(context: Context, report: BenchmarkReport) {
        try {
            val file = File(context.filesDir, LAST_REPORT_FILE)
            file.writeText(toJsonString(report), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    fun loadLastReport(context: Context): BenchmarkReport? {
        return try {
            val file = File(context.filesDir, LAST_REPORT_FILE)
            if (!file.exists()) return null
            fromJsonString(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    fun saveToDocuments(
        context: Context,
        fileName: String,
        mimeType: String,
        content: String
    ): Uri? {
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val mimeCandidates = listOfNotNull(
            mimeType,
            if (mimeType != "application/octet-stream") "application/octet-stream" else null
        )

        for (candidateMime in mimeCandidates) {
            var insertedUri: Uri? = null
            try {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, candidateMime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                insertedUri = resolver.insert(collection, values)
                if (insertedUri != null) {
                    val wrote = resolver.openOutputStream(insertedUri)?.use { os ->
                        os.write(content.toByteArray(Charsets.UTF_8))
                        os.flush()
                        true
                    } ?: false

                    if (wrote) {
                        val doneValues = ContentValues().apply {
                            put(MediaStore.MediaColumns.IS_PENDING, 0)
                        }
                        resolver.update(insertedUri, doneValues, null, null)
                        return insertedUri
                    } else {
                        resolver.delete(insertedUri, null, null)
                    }
                }
            } catch (_: Exception) {
                insertedUri?.let {
                    try {
                        resolver.delete(it, null, null)
                    } catch (_: Exception) {
                    }
                }
            }
        }
        return null
    }

    fun writeToUri(context: Context, uri: Uri, content: String): Boolean {
        return try {
            context.contentResolver.openOutputStream(uri)?.use { os ->
                os.write(content.toByteArray(Charsets.UTF_8))
                os.flush()
            } ?: return false
            true
        } catch (_: Exception) {
            false
        }
    }

    fun createShareIntent(
        context: Context,
        fileName: String,
        mimeType: String,
        content: String
    ): Intent {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(exportDir, fileName)
        file.writeText(content, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(shareIntent, "Compartilhar relatório ($fileName)")
    }

    private fun fmt(value: Double): String = String.format(Locale.US, "%.2f", value)
    private fun round2(value: Double): Double = Math.round(value * 100.0) / 100.0
    private fun round3(value: Double): Double = Math.round(value * 1000.0) / 1000.0
}
