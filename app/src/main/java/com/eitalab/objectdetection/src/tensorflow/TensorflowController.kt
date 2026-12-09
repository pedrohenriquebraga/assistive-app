package com.eitalab.objectdetection.src.tensorflow

import android.graphics.Bitmap
import android.util.Log
import com.eitalab.objectdetection.ui.DetectionResult
import org.tensorflow.lite.DataType
import org.tensorflow.lite.InterpreterApi as TfInterpreter
import org.tensorflow.lite.support.image.ImageProcessor
import org.tensorflow.lite.support.image.TensorImage
import org.tensorflow.lite.support.image.ops.ResizeOp
import org.tensorflow.lite.support.metadata.MetadataExtractor
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

class TensorflowController(private var modelFile: File) {

    private var interpreter: TfInterpreter? = null
    private val lock = Any()

    @Volatile
    var started = false
        private set

    var inputWidth = 300
        private set
    var inputHeight = 300
        private set
    var numClasses = 11
        private set

    private var inputDataType: DataType = DataType.FLOAT32
    private var outputDataType: DataType = DataType.FLOAT32
    private var labels: List<String> = emptyList()

    private val utils = Utils()
    var minConf: Float = 0.5f
    var minPctSuperiority: Float = 0.60f

    init {
        initTensorflow()
    }

    private fun initTensorflow() {
        val options = TfInterpreter.Options().apply {
            setRuntime(TfInterpreter.Options.TfLiteRuntime.PREFER_SYSTEM_OVER_APPLICATION)
            setNumThreads(4)
        }
        try {
            val createdInterpreter = TfInterpreter.create(modelFile, options)
            interpreter = createdInterpreter

            val inputTensor = createdInterpreter.getInputTensor(0)
            val inputShape = inputTensor.shape()
            inputDataType = inputTensor.dataType()
            if (inputShape.size >= 3) {
                inputHeight = inputShape[1]
                inputWidth = inputShape[2]
            } else if (inputShape.size >= 2) {
                inputHeight = inputShape[1]
                inputWidth = inputShape[1]
            }

            val outputTensor = createdInterpreter.getOutputTensor(0)
            val outputShape = outputTensor.shape()
            outputDataType = outputTensor.dataType()
            if (outputShape.size >= 2) {
                numClasses = outputShape[1]
            }

            labels = resolveLabels()
            started = true

            Log.i(
                "TensorflowController",
                "Modelo ${modelFile.name} carregado. Input: ${inputShape.contentToString()} ($inputDataType), Output: ${outputShape.contentToString()} ($outputDataType)"
            )
        } catch (e: Exception) {
            started = false
            Log.e("TensorflowController", "Erro ao iniciar Tensorflow (${modelFile.name}): ${e.message}", e)
        }
    }

    private fun resolveLabels(): List<String> {
        try {
            val labelFile = File(modelFile.parentFile, "labels.txt")
            if (labelFile.exists()) {
                val lines = labelFile.readLines().map { it.trim() }.filter { it.isNotEmpty() }
                if (lines.isNotEmpty()) {
                    return lines
                }
            }
        } catch (_: Exception) {
        }

        try {
            FileInputStream(modelFile).use { fis ->
                val channel = fis.channel
                val buffer = channel.map(FileChannel.MapMode.READ_ONLY, 0, modelFile.length())
                val extractor = MetadataExtractor(buffer)
                val labelFileName = extractor.associatedFileNames.firstOrNull {
                    it.contains("label", ignoreCase = true) || it.endsWith(".txt", ignoreCase = true)
                }
                if (labelFileName != null) {
                    val lines = BufferedReader(
                        InputStreamReader(extractor.getAssociatedFile(labelFileName))
                    ).readLines().map { it.trim() }.filter { it.isNotEmpty() }
                    if (lines.isNotEmpty()) {
                        return lines
                    }
                }
            }
        } catch (_: Exception) {
        }

        return emptyList()
    }

    fun detect(imgInput: Bitmap): MutableList<DetectionResult>? {
        synchronized(lock) {
            val activeInterpreter = interpreter
            if (!started || activeInterpreter == null) return null

            val tensorImage = processImage(imgInput)
            val rawOutputs: FloatArray = try {
                if (outputDataType == DataType.UINT8) {
                    val outputByte = ByteBuffer.allocateDirect(numClasses).order(ByteOrder.nativeOrder())
                    activeInterpreter.run(tensorImage.buffer, outputByte)
                    outputByte.rewind()
                    FloatArray(numClasses) {
                        (outputByte.get().toInt() and 0xFF) / 255.0f
                    }
                } else {
                    val outputProbability = Array(1) { FloatArray(numClasses) }
                    activeInterpreter.run(tensorImage.buffer, outputProbability)
                    outputProbability[0]
                }
            } catch (e: Exception) {
                Log.e("TensorflowController", "Erro na inferência: ${e.message}", e)
                return null
            }

            val probabilities = normalizeProbabilities(rawOutputs)

            val allDetections = mutableListOf<DetectionResult>()
            for (i in probabilities.indices) {
                val score = probabilities[i]
                val label = labels.getOrNull(i) ?: "Classe $i"
                if (label.equals("null", ignoreCase = true)) continue
                allDetections.add(DetectionResult(label, score))
            }

            allDetections.sortByDescending { data -> data.confidence }

            if (allDetections.isEmpty()) return mutableListOf()

            val top1 = allDetections[0]
            val top2Score = if (allDetections.size > 1) allDetections[1].confidence else 0f

            val pctSuperiority = if (top2Score > 0f) {
                (top1.confidence - top2Score) / top2Score
            } else {
                1.0f
            }

            val pctSuperiorityDisplay = (pctSuperiority * 100).toInt()
            Log.d(
                "TensorflowController",
                "Top 1: ${top1.label} (${(top1.confidence * 100).toInt()}%), Top 2: $top2Score (${(top2Score * 100).toInt()}%), Vantagem: $pctSuperiorityDisplay% (Mínima: ${(minPctSuperiority * 100).toInt()}%)"
            )

            return if (top1.confidence >= minConf && pctSuperiority >= minPctSuperiority) {
                mutableListOf(top1)
            } else {
                mutableListOf()
            }
        }
    }

    private fun normalizeProbabilities(values: FloatArray): FloatArray {
        if (values.isEmpty()) return values
        val needsSoftmax = values.any { it !in 0f..1f }
        if (!needsSoftmax) return values

        val maxLogit = values.maxOrNull() ?: 0f
        val exps = FloatArray(values.size)
        var sum = 0.0
        for (i in values.indices) {
            val e = kotlin.math.exp((values[i] - maxLogit).toDouble())
            exps[i] = e.toFloat()
            sum += e
        }
        if (sum <= 0.0) return values
        for (i in exps.indices) {
            exps[i] = (exps[i] / sum).toFloat()
        }
        return exps
    }

    private fun processImage(bitmap: Bitmap): TensorImage {
        val targetType = if (inputDataType == DataType.UINT8) DataType.UINT8 else DataType.FLOAT32
        val tensorImage = TensorImage(targetType)
        val croppedBitmap = utils.cropCenterSquare(bitmap, 0.70f)
        tensorImage.load(croppedBitmap)

        val imageProcessor = ImageProcessor.Builder()
            .add(ResizeOp(inputHeight, inputWidth, ResizeOp.ResizeMethod.BILINEAR))
            .build()

        return imageProcessor.process(tensorImage)
    }

    fun rotateBitmap(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
        if (rotationDegrees == 0) return bitmap
        val matrix = android.graphics.Matrix()
        matrix.postRotate(rotationDegrees.toFloat())
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    fun close() {
        synchronized(lock) {
            started = false
            try {
                interpreter?.close()
            } catch (_: Exception) {
            }
            interpreter = null
        }
    }
}
