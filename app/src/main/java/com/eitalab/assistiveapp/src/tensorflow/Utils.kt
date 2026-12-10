package com.eitalab.assistiveapp.src.tensorflow

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.util.Log
import androidx.camera.core.ImageProxy
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

class Utils {
    fun capturedImageToBitmap(imageProxy: ImageProxy, tf: TensorflowController): Bitmap {
        val bitmap = imageProxy.toBitmap()
        val copiedBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        imageProxy.close()
        val rotatedBitmap = tf.rotateBitmap(copiedBitmap, imageProxy.imageInfo.rotationDegrees)
        if (copiedBitmap != rotatedBitmap) {
            copiedBitmap.recycle()
        }
        return rotatedBitmap
    }

    fun cropCenterSquare(bitmap: Bitmap, scale: Float = 0.70f): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val minDim = kotlin.math.min(width, height)
        val size = (minDim * scale).toInt().coerceAtLeast(1)

        val startX = (width - size) / 2
        val startY = (height - size) / 2

        val x = startX.coerceIn(0, width - 1)
        val y = startY.coerceIn(0, height - 1)
        val cropW = size.coerceAtMost(width - x)
        val cropH = size.coerceAtMost(height - y)

        return Bitmap.createBitmap(bitmap, x, y, cropW, cropH)
    }

    fun cropCenter(bitmap: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        val width = bitmap.width
        val height = bitmap.height

        val startX = (width - targetWidth) / 2
        val startY = (height - targetHeight) / 2

        val x = if (startX < 0) 0 else startX
        val y = if (startY < 0) 0 else startY

        val cropWidth = if (targetWidth > width) width else targetWidth
        val cropHeight = if (targetHeight > height) height else targetHeight

        return Bitmap.createBitmap(bitmap, x, y, cropWidth, cropHeight)
    }

    fun getModelFileFromAssets(fileName: String, filesDir: File, assets: AssetManager): File {
        copyAssetToFilesDir("labels.txt", "labels.txt", filesDir, assets)

        val safeLocalName = fileName.replace("/", "_")
        val file = File(filesDir, safeLocalName)
        if (file.exists() && file.length() > 0L) {
            return file
        }

        val tempFile = File(filesDir, "$safeLocalName.tmp")
        try {
            assets.open(fileName).use { inputStream ->
                FileOutputStream(tempFile).use { outputStream ->
                    val buffer = ByteArray(16 * 1024)
                    var read: Int
                    while (inputStream.read(buffer).also { read = it } != -1) {
                        outputStream.write(buffer, 0, read)
                    }
                    outputStream.flush()
                }
            }
            if (file.exists()) {
                file.delete()
            }
            tempFile.renameTo(file)
        } catch (e: IOException) {
            Log.e("Utils", "Error copying model from assets: $fileName", e)
            tempFile.delete()
        }
        return file
    }

    private fun copyAssetToFilesDir(assetPath: String, targetFileName: String, filesDir: File, assets: AssetManager) {
        val targetFile = File(filesDir, targetFileName)
        try {
            assets.open(assetPath).use { inputStream ->
                FileOutputStream(targetFile).use { outputStream ->
                    inputStream.copyTo(outputStream)
                }
            }
        } catch (_: Exception) {
        }
    }
}
