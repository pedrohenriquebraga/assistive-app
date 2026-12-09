package com.eitalab.objectdetection.src.benchmark

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import java.util.Locale

object DatasetLoader {

    private const val TAG = "DatasetLoader"
    private const val DATASET_ROOT = "dataset"
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "bmp")

    fun loadDataset(
        assetManager: AssetManager,
        maxTotalSamples: Int? = null
    ): DatasetSummary {
        val classDirs = try {
            (assetManager.list(DATASET_ROOT) ?: emptyArray())
                .filter { entry ->
                    val children = assetManager.list("$DATASET_ROOT/$entry")
                    !children.isNullOrEmpty()
                }
                .sorted()
        } catch (e: Exception) {
            Log.e(TAG, "Erro ao listar pasta dataset: ${e.message}", e)
            emptyList()
        }

        val perClassSamples = mutableListOf<Pair<String, List<DatasetSample>>>()
        for (className in classDirs) {
            val classPath = "$DATASET_ROOT/$className"
            val files = try {
                (assetManager.list(classPath) ?: emptyArray())
                    .filter { isImageFile(it) }
                    .sortedWith(naturalFileNameComparator)
            } catch (e: Exception) {
                Log.e(TAG, "Erro ao listar classe $className: ${e.message}", e)
                emptyList()
            }

            if (files.isNotEmpty()) {
                val list = files.map { fileName ->
                    DatasetSample(
                        assetPath = "$classPath/$fileName",
                        expectedLabel = className,
                        fileName = fileName
                    )
                }
                perClassSamples.add(className to list)
            }
        }

        val samples = mutableListOf<DatasetSample>()
        val classCounts = linkedMapOf<String, Int>()

        if (maxTotalSamples == null || maxTotalSamples <= 0) {
            for ((className, list) in perClassSamples) {
                classCounts[className] = list.size
                samples.addAll(list)
            }
        } else {
            // Amostragem balanceada (round-robin entre classes) até atingir maxTotalSamples
            val maxClassSize = perClassSamples.maxOfOrNull { it.second.size } ?: 0
            outer@ for (index in 0 until maxClassSize) {
                for ((className, list) in perClassSamples) {
                    if (index < list.size) {
                        samples.add(list[index])
                        classCounts[className] = (classCounts[className] ?: 0) + 1
                        if (samples.size >= maxTotalSamples) {
                            break@outer
                        }
                    }
                }
            }
        }

        return DatasetSummary(
            totalSamples = samples.size,
            classesCount = classCounts.size,
            classCounts = classCounts,
            samples = samples
        )
    }

    fun decodeSampleBitmap(assetManager: AssetManager, assetPath: String): Bitmap? {
        return try {
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            assetManager.open(assetPath).use { inputStream ->
                BitmapFactory.decodeStream(inputStream, null, options)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Erro ao decodificar imagem $assetPath: ${e.message}", e)
            null
        }
    }

    private fun isImageFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in IMAGE_EXTENSIONS
    }

    private val naturalFileNameComparator = Comparator<String> { a, b ->
        val numA = a.substringBeforeLast('.').toIntOrNull()
        val numB = b.substringBeforeLast('.').toIntOrNull()
        if (numA != null && numB != null) {
            numA.compareTo(numB)
        } else {
            a.compareTo(b, ignoreCase = true)
        }
    }
}
