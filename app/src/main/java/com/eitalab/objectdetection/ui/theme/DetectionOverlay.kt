package com.eitalab.objectdetection.ui

import android.content.Context
import android.graphics.Canvas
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
        // O pill de texto sobreposto foi removido para manter a visualização limpa,
        // concentrando os dados no card flutuante inferior.
    }
}
