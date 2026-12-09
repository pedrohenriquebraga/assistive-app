package com.eitalab.objectdetection.ui.benchmark

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.eitalab.objectdetection.R
import com.eitalab.objectdetection.databinding.ActivityBenchmarkBinding
import com.eitalab.objectdetection.src.benchmark.BenchmarkConfig
import com.eitalab.objectdetection.src.benchmark.BenchmarkExporter
import com.eitalab.objectdetection.src.benchmark.BenchmarkProgress
import com.eitalab.objectdetection.src.benchmark.BenchmarkReport
import com.eitalab.objectdetection.src.benchmark.BenchmarkRunner
import com.eitalab.objectdetection.src.benchmark.DatasetLoader
import com.eitalab.objectdetection.src.benchmark.DeviceInfo
import com.eitalab.objectdetection.src.benchmark.ModelBenchmarkResult
import com.eitalab.objectdetection.src.tensorflow.MlModelInfo
import com.eitalab.objectdetection.src.tensorflow.ModelManager
import com.google.android.material.chip.Chip
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class BenchmarkActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBenchmarkBinding
    private lateinit var runner: BenchmarkRunner
    private lateinit var resultAdapter: BenchmarkResultAdapter

    private val modelManager by lazy { ModelManager.getInstance(this) }
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private var availableModels: List<MlModelInfo> = emptyList()
    private val modelCheckboxes = mutableListOf<Pair<MlModelInfo, CheckBox>>()
    private val liveResults = mutableListOf<ModelBenchmarkResult>()
    private var currentReport: BenchmarkReport? = null
    private var totalDatasetSamples: Int = 0

    private var pendingExportContent: String? = null

    private val createTxtFileLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            val content = pendingExportContent
            pendingExportContent = null
            if (uri != null && content != null) {
                val ok = BenchmarkExporter.writeToUri(this, uri, content)
                Toast.makeText(
                    this,
                    if (ok) "Relatório TXT salvo com sucesso" else "Erro ao salvar relatório TXT",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

    private val createJsonFileLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val content = pendingExportContent
            pendingExportContent = null
            if (uri != null && content != null) {
                val ok = BenchmarkExporter.writeToUri(this, uri, content)
                Toast.makeText(
                    this,
                    if (ok) "Relatório JSON salvo com sucesso" else "Erro ao salvar relatório JSON",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityBenchmarkBinding.inflate(layoutInflater)
        setContentView(binding.root)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        runner = BenchmarkRunner(this)
        resultAdapter = BenchmarkResultAdapter()

        binding.rvResults.layoutManager = LinearLayoutManager(this)
        binding.rvResults.adapter = resultAdapter

        binding.btnBack.setOnClickListener {
            finish()
        }

        setupEnvironmentInfo()
        setupModelCheckboxes()
        setupSampleCountInput()
        setupActions()
        loadPreviousReportIfAvailable()
    }

    private fun setupEnvironmentInfo() {
        val deviceInfo = DeviceInfo.collect(this)
        binding.tvDeviceSubtitle.text = "${deviceInfo.displayTitle} • Android ${deviceInfo.androidVersion}"
        binding.tvDeviceDetails.text = buildString {
            append("${deviceInfo.displayTitle} (${deviceInfo.model})\n")
            append("SoC: ${deviceInfo.socModel} • ${deviceInfo.cpuCores} núcleos (máx. threads TFLite) • ${deviceInfo.totalRamMb} MB RAM\n")
            append("Android ${deviceInfo.androidVersion} (API ${deviceInfo.sdkInt}) • ABIs: ${deviceInfo.supportedAbis.joinToString(", ")}")
        }

        ioExecutor.execute {
            val summary = DatasetLoader.loadDataset(assets)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                totalDatasetSamples = summary.totalSamples
                val classesText = summary.classCounts.keys.joinToString(", ")
                binding.tvDatasetSummary.text =
                    "Dataset (assets/dataset): ${summary.totalSamples} imagens em ${summary.classesCount} classes ($classesText)"
                binding.tilSampleCount.hint = "Quantidade de amostras (máx. ${summary.totalSamples})"
            }
        }
    }

    private fun setupModelCheckboxes() {
        availableModels = modelManager.getAvailableModels()
        binding.llModelCheckboxes.removeAllViews()
        modelCheckboxes.clear()

        val yellow = ContextCompat.getColor(this, R.color.tab_active_yellow)
        val white = ContextCompat.getColor(this, R.color.white)

        for (model in availableModels) {
            val checkBox = CheckBox(this).apply {
                text = "${model.displayName} (${model.getFormattedSize()})"
                setTextColor(white)
                textSize = 13f
                isChecked = true
                buttonTintList = ColorStateList.valueOf(yellow)
                setPadding(8, 8, 8, 8)
            }
            binding.llModelCheckboxes.addView(checkBox)
            modelCheckboxes.add(model to checkBox)
        }

        updateSelectAllLabel()

        binding.btnSelectAllModels.setOnClickListener {
            val allChecked = modelCheckboxes.all { it.second.isChecked }
            val targetState = !allChecked
            modelCheckboxes.forEach { it.second.isChecked = targetState }
            updateSelectAllLabel()
        }

        modelCheckboxes.forEach { (_, cb) ->
            cb.setOnCheckedChangeListener { _, _ -> updateSelectAllLabel() }
        }
    }

    private fun updateSelectAllLabel() {
        val allChecked = modelCheckboxes.isNotEmpty() && modelCheckboxes.all { it.second.isChecked }
        binding.btnSelectAllModels.text = if (allChecked) "Desmarcar todos" else "Marcar todos"
    }

    private fun setupSampleCountInput() {
        val yellow = ContextCompat.getColor(this, R.color.tab_active_yellow)
        val stroke = ContextCompat.getColor(this, R.color.dark_card_stroke)

        binding.chipGroupSamples.setOnCheckedStateChangeListener { group, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: View.NO_ID
            for (i in 0 until group.childCount) {
                val chip = group.getChildAt(i) as? Chip ?: continue
                chip.chipStrokeColor = ColorStateList.valueOf(
                    if (chip.id == checkedId) yellow else stroke
                )
            }

            if (checkedId == R.id.chipSamplesCustom) {
                binding.tilSampleCount.boxStrokeColor = yellow
                binding.etSampleCount.requestFocus()
            } else {
                binding.tilSampleCount.boxStrokeColor = stroke
                binding.etSampleCount.clearFocus()
            }
        }

        binding.etSampleCount.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && binding.chipGroupSamples.checkedChipId != R.id.chipSamplesCustom) {
                binding.chipSamplesCustom.isChecked = true
            }
        }

        binding.etSampleCount.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (!s.isNullOrBlank() && binding.chipGroupSamples.checkedChipId != R.id.chipSamplesCustom) {
                    binding.chipSamplesCustom.isChecked = true
                }
            }
        })
    }

    private fun setupActions() {
        binding.btnRunBenchmark.setOnClickListener {
            if (runner.isRunning()) {
                runner.cancel()
                binding.btnRunBenchmark.isEnabled = false
                binding.btnRunBenchmark.text = "Cancelando..."
            } else {
                startBenchmark()
            }
        }

        binding.btnExportTxt.setOnClickListener {
            val report = currentReport
            if (report == null) {
                Toast.makeText(this, "Execute um benchmark antes de exportar.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            exportReportToDocuments(report, isJson = false)
        }

        binding.btnExportJson.setOnClickListener {
            val report = currentReport
            if (report == null) {
                Toast.makeText(this, "Execute um benchmark antes de exportar.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            exportReportToDocuments(report, isJson = true)
        }
    }

    private fun loadPreviousReportIfAvailable() {
        ioExecutor.execute {
            val saved = BenchmarkExporter.loadLastReport(this) ?: return@execute
            runOnUiThread {
                if (isDestroyed || isFinishing || currentReport != null || runner.isRunning()) {
                    return@runOnUiThread
                }
                showReport(saved)
            }
        }
    }

    private fun startBenchmark() {
        val selectedModels = modelCheckboxes.filter { it.second.isChecked }.map { it.first }
        if (selectedModels.isEmpty()) {
            Toast.makeText(this, "Selecione pelo menos um modelo.", Toast.LENGTH_SHORT).show()
            return
        }

        val maxSamples: Int? = if (binding.chipGroupSamples.checkedChipId == R.id.chipSamplesCustom) {
            val raw = binding.etSampleCount.text?.toString()?.trim().orEmpty()
            val parsed = raw.toIntOrNull()
            if (parsed == null || parsed <= 0) {
                Toast.makeText(
                    this,
                    "Informe uma quantidade válida de amostras (maior que 0).",
                    Toast.LENGTH_SHORT
                ).show()
                binding.etSampleCount.requestFocus()
                return
            }
            parsed
        } else {
            null
        }

        val maxThreads = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val config = BenchmarkConfig(
            models = selectedModels,
            numThreads = maxThreads,
            maxSamples = maxSamples,
            warmupRuns = 3,
            applyCenterCrop = false,
            applyConfidenceFilter = binding.switchConfidenceFilter.isChecked
        )

        setControlsEnabled(false)
        liveResults.clear()
        resultAdapter.submitList(emptyList())
        currentReport = null

        binding.llResultsSection.visibility = View.GONE
        binding.cardProgress.visibility = View.VISIBLE
        binding.progressBenchmark.progress = 0
        binding.tvProgressPercent.text = "0%"
        binding.tvProgressTitle.text = "Iniciando benchmark..."
        binding.tvProgressSubtitle.text = "Carregando dataset e modelos..."

        binding.btnRunBenchmark.text = "Cancelar Benchmark"
        binding.btnRunBenchmark.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, R.color.accent_red)
        )
        binding.btnRunBenchmark.setTextColor(ContextCompat.getColor(this, R.color.white))

        runner.start(config, object : BenchmarkRunner.Listener {
            override fun onProgress(progress: BenchmarkProgress) {
                if (isDestroyed || isFinishing) return
                binding.progressBenchmark.progress = progress.overallProgressPercent
                binding.tvProgressPercent.text = "${progress.overallProgressPercent}%"
                binding.tvProgressTitle.text =
                    "Modelo ${progress.modelIndex}/${progress.totalModels}: ${progress.currentModelName}"

                val predText = progress.lastPredictedLabel ?: "sem detecção"
                val statusIcon = if (progress.lastCorrect == true) "✓" else "✗"
                binding.tvProgressSubtitle.text =
                    "Amostra ${progress.sampleIndex}/${progress.totalSamplesForModel} • Real: ${progress.currentExpectedLabel} | Pred: $predText ($statusIcon)"
            }

            override fun onModelCompleted(result: ModelBenchmarkResult) {
                if (isDestroyed || isFinishing) return
                liveResults.add(result)
                binding.llResultsSection.visibility = View.VISIBLE
                binding.llExportButtons.visibility = View.GONE
                binding.tvResultsTimestamp.text = "Parcial (${liveResults.size} modelo(s) concluídos)..."
                resultAdapter.submitList(liveResults.toList())
            }

            override fun onCompleted(report: BenchmarkReport) {
                if (isDestroyed || isFinishing) return
                resetRunButton()
                setControlsEnabled(true)
                binding.cardProgress.visibility = View.GONE
                showReport(report)
                Toast.makeText(
                    this@BenchmarkActivity,
                    "Benchmark concluído!",
                    Toast.LENGTH_SHORT
                ).show()
            }

            override fun onCancelled() {
                if (isDestroyed || isFinishing) return
                resetRunButton()
                setControlsEnabled(true)
                binding.cardProgress.visibility = View.GONE
                Toast.makeText(
                    this@BenchmarkActivity,
                    "Benchmark cancelado.",
                    Toast.LENGTH_SHORT
                ).show()
            }

            override fun onError(message: String) {
                if (isDestroyed || isFinishing) return
                resetRunButton()
                setControlsEnabled(true)
                binding.cardProgress.visibility = View.GONE
                Toast.makeText(this@BenchmarkActivity, message, Toast.LENGTH_LONG).show()
            }
        })
    }

    private fun showReport(report: BenchmarkReport) {
        currentReport = report
        binding.llResultsSection.visibility = View.VISIBLE
        binding.llExportButtons.visibility = View.VISIBLE

        val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
        binding.tvResultsTimestamp.text =
            "${report.deviceInfo.displayTitle} • ${sdf.format(Date(report.timestampMs))}"
        resultAdapter.submitList(report.results)
    }

    private fun exportReportToDocuments(report: BenchmarkReport, isJson: Boolean) {
        val ext = if (isJson) "json" else "txt"
        val mime = if (isJson) "application/json" else "text/plain"
        val fileName = BenchmarkExporter.buildDefaultFileName(report, ext)
        val content = if (isJson) {
            BenchmarkExporter.toJsonString(report)
        } else {
            BenchmarkExporter.toTxtString(report)
        }

        ioExecutor.execute {
            val savedUri = BenchmarkExporter.saveToDocuments(this, fileName, mime, content)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                if (savedUri != null) {
                    AlertDialog.Builder(this)
                        .setTitle("Exportado para Documents")
                        .setMessage("Arquivo salvo em:\nDocuments/$fileName")
                        .setPositiveButton("OK", null)
                        .setNeutralButton("Compartilhar") { _, _ ->
                            shareReportFile(fileName, mime, content)
                        }
                        .show()
                } else {
                    pendingExportContent = content
                    if (isJson) {
                        createJsonFileLauncher.launch(fileName)
                    } else {
                        createTxtFileLauncher.launch(fileName)
                    }
                }
            }
        }
    }

    private fun shareReportFile(fileName: String, mime: String, content: String) {
        try {
            val shareIntent = BenchmarkExporter.createShareIntent(
                this,
                fileName,
                mime,
                content
            )
            startActivity(shareIntent)
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Erro ao compartilhar: ${e.message}",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun resetRunButton() {
        binding.btnRunBenchmark.isEnabled = true
        binding.btnRunBenchmark.text = "Iniciar Benchmark"
        binding.btnRunBenchmark.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, R.color.tab_active_yellow)
        )
        binding.btnRunBenchmark.setTextColor(
            ContextCompat.getColor(this, R.color.tab_active_dark)
        )
    }

    private fun setControlsEnabled(enabled: Boolean) {
        modelCheckboxes.forEach { it.second.isEnabled = enabled }
        binding.btnSelectAllModels.isEnabled = enabled
        for (i in 0 until binding.chipGroupSamples.childCount) {
            binding.chipGroupSamples.getChildAt(i).isEnabled = enabled
        }
        binding.etSampleCount.isEnabled = enabled
        binding.tilSampleCount.isEnabled = enabled
        binding.switchConfidenceFilter.isEnabled = enabled
    }

    override fun onDestroy() {
        super.onDestroy()
        runner.shutdown()
        ioExecutor.shutdownNow()
    }
}
