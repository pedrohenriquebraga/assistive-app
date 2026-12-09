package com.eitalab.objectdetection.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

object ObjectLabelTranslator {
    private val translations = mapOf(
        "bed" to "Cama",
        "cama" to "Cama",
        "bus_stops" to "Ponto de ônibus",
        "pontos de ônibus" to "Ponto de ônibus",
        "cat" to "Gato",
        "gatos" to "Gato",
        "chair" to "Cadeira",
        "cadeiras" to "Cadeira",
        "closets" to "Armário",
        "armários" to "Armário",
        "couch" to "Sofá",
        "sofás" to "Sofá",
        "crosswalks" to "Faixa de pedestre",
        "faixas de pedestre" to "Faixa de pedestre",
        "dog" to "Cachorro",
        "cachorros" to "Cachorro",
        "door" to "Porta",
        "portas" to "Porta",
        "fridges" to "Geladeira",
        "geladeiras" to "Geladeira",
        "person" to "Pessoa",
        "pessoas" to "Pessoa",
        "stair" to "Escada",
        "escadas" to "Escada",
        "table" to "Mesa",
        "mesas" to "Mesa",
        "trees" to "Árvore",
        "árvores" to "Árvore",
        "tv" to "Televisão",
        "vehicle" to "Veículo",
        "veículos" to "Veículo"
    )

    fun translate(label: String): String {
        val clean = label.lowercase().trim()
        return translations[clean] ?: label.replaceFirstChar { it.uppercase() }
    }
}

data class DetectionResult(
    val label: String,
    val confidence: Float
) {
    val localizedLabel: String
        get() = ObjectLabelTranslator.translate(label)

    val confidencePercent: Int
        get() = (confidence * 100).toInt()
}

class DetectionOverlay @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private var results: List<DetectionResult> = emptyList()

    private val focusRect = RectF()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 8f
        strokeCap = Paint.Cap.ROUND
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D0FFFFFF")
        textSize = 34f
        textAlign = Paint.Align.CENTER
    }

    fun setResults(detections: List<DetectionResult>) {
        this.results = detections
        invalidate()
    }

    fun clear() {
        this.results = emptyList()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        // 70% da menor dimensão para indicar a área de foco do objeto em destaque
        val boxSize = kotlin.math.min(w, h) * 0.70f
        val left = (w - boxSize) / 2f
        val top = (h - boxSize) / 2f
        val right = left + boxSize
        val bottom = top + boxSize

        val hasResult = results.any { it.confidence >= 0.80f }

        val strokeColor = if (hasResult) Color.parseColor("#FFCC00") else Color.parseColor("#A0FFFFFF")
        val fillColor = if (hasResult) Color.parseColor("#33FFCC00") else Color.parseColor("#15FFFFFF")

        fillPaint.color = fillColor
        cornerPaint.color = strokeColor

        focusRect.set(left, top, right, bottom)
        canvas.drawRoundRect(focusRect, 24f, 24f, fillPaint)

        // Desenhar retículo nos 4 cantos da caixa de foco
        val cornerLength = 48f
        // Canto Superior Esquerdo
        canvas.drawLine(left, top + cornerLength, left, top, cornerPaint)
        canvas.drawLine(left, top, left + cornerLength, top, cornerPaint)

        // Canto Superior Direito
        canvas.drawLine(right - cornerLength, top, right, top, cornerPaint)
        canvas.drawLine(right, top, right, top + cornerLength, cornerPaint)

        // Canto Inferior Esquerdo
        canvas.drawLine(left, bottom - cornerLength, left, bottom, cornerPaint)
        canvas.drawLine(left, bottom, left + cornerLength, bottom, cornerPaint)

        // Canto Inferior Direito
        canvas.drawLine(right - cornerLength, bottom, right, bottom, cornerPaint)
        canvas.drawLine(right, bottom - cornerLength, right, bottom, cornerPaint)
    }
}
