package com.eitalab.objectdetection.ui.benchmark

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.eitalab.objectdetection.R
import com.eitalab.objectdetection.databinding.ItemBenchmarkClassRowBinding
import com.eitalab.objectdetection.databinding.ItemBenchmarkResultBinding
import com.eitalab.objectdetection.src.benchmark.ModelBenchmarkResult
import com.eitalab.objectdetection.ui.ObjectLabelTranslator
import java.util.Locale

class BenchmarkResultAdapter : RecyclerView.Adapter<BenchmarkResultAdapter.ViewHolder>() {

    private val items = mutableListOf<ModelBenchmarkResult>()
    private val expandedPositions = mutableSetOf<Int>()

    fun submitList(newItems: List<ModelBenchmarkResult>) {
        items.clear()
        items.addAll(newItems)
        expandedPositions.clear()
        notifyDataSetChanged()
    }

    class ViewHolder(val binding: ItemBenchmarkResultBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemBenchmarkResultBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val b = holder.binding
        val ctx = holder.itemView.context

        b.tvModelName.text = item.modelName
        b.tvModelMeta.text = "${item.fileName} • ${item.inputDimensions} • ${item.formattedSize}"
        b.tvThreadsBadge.text = "${item.threadsUsed} thread${if (item.threadsUsed == 1) "" else "s"}"

        if (item.failed) {
            b.tvModelError.visibility = View.VISIBLE
            b.tvModelError.text = item.errorMessage ?: "Falha ao executar benchmark neste modelo."
            b.llMetricsContainer.visibility = View.GONE
            return
        }

        b.tvModelError.visibility = View.GONE
        b.llMetricsContainer.visibility = View.VISIBLE

        b.tvAccuracy.text = String.format(Locale.US, "%.2f%%", item.accuracyPercent)
        b.tvAccuracy.setTextColor(ContextCompat.getColor(ctx, accuracyColorRes(item.accuracyPercent)))

        b.tvInferenceTime.text = String.format(Locale.US, "%.2f ms", item.avgInferenceTimeMs)
        b.tvIps.text = String.format(Locale.US, "%.1f inf/s", item.inferencesPerSecond)
        b.tvSamplesUsed.text = item.samplesUsed.toString()
        b.tvHits.text = item.hits.toString()
        b.tvErrors.text = item.errors.toString()
        b.tvThreadsCount.text = item.threadsUsed.toString()

        b.tvLatencyBreakdown.text = String.format(
            Locale.US,
            "Mín: %.2f ms • P50: %.2f ms • P95: %.2f ms • Máx: %.2f ms • Load: %.1f ms",
            item.minInferenceTimeMs,
            item.p50InferenceTimeMs,
            item.p95InferenceTimeMs,
            item.maxInferenceTimeMs,
            item.modelLoadTimeMs
        )

        val isExpanded = expandedPositions.contains(position)
        b.cardClassDetails.visibility = if (isExpanded) View.VISIBLE else View.GONE
        b.btnToggleClassDetails.text = if (isExpanded) {
            "Ocultar detalhes por classe ▴"
        } else {
            "Ver detalhes por classe (${item.perClassResults.size}) ▾"
        }

        if (item.perClassResults.isEmpty()) {
            b.btnToggleClassDetails.visibility = View.GONE
            b.cardClassDetails.visibility = View.GONE
        } else {
            b.btnToggleClassDetails.visibility = View.VISIBLE
            if (isExpanded) {
                populateClassTable(b, item)
            }
            b.btnToggleClassDetails.setOnClickListener {
                if (expandedPositions.contains(position)) {
                    expandedPositions.remove(position)
                } else {
                    expandedPositions.add(position)
                }
                notifyItemChanged(position)
            }
        }
    }

    private fun populateClassTable(b: ItemBenchmarkResultBinding, item: ModelBenchmarkResult) {
        val ctx = b.root.context
        val inflater = LayoutInflater.from(ctx)
        b.llClassRows.removeAllViews()

        val evenBg = ContextCompat.getColor(ctx, R.color.dark_surface)
        val oddBg = Color.parseColor("#1D2230")
        val dividerColor = ContextCompat.getColor(ctx, R.color.dark_card_stroke)
        val redColor = ContextCompat.getColor(ctx, R.color.accent_red)
        val mutedColor = ContextCompat.getColor(ctx, R.color.text_secondary)

        val sortedClasses = item.perClassResults.sortedByDescending { it.accuracyPercent }

        sortedClasses.forEachIndexed { index, c ->
            if (index > 0) {
                val divider = View(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        1
                    )
                    setBackgroundColor(dividerColor)
                }
                b.llClassRows.addView(divider)
            }

            val rowBinding = ItemBenchmarkClassRowBinding.inflate(inflater, b.llClassRows, false)
            rowBinding.root.setBackgroundColor(if (index % 2 == 0) evenBg else oddBg)

            val translated = ObjectLabelTranslator.translate(c.label)
            rowBinding.tvClassLabel.text = translated
            if (translated.equals(c.label, ignoreCase = true)) {
                rowBinding.tvClassRawLabel.visibility = View.GONE
            } else {
                rowBinding.tvClassRawLabel.visibility = View.VISIBLE
                rowBinding.tvClassRawLabel.text = c.label
            }

            rowBinding.tvClassHits.text = "${c.hits}/${c.samplesUsed}"
            rowBinding.tvClassErrors.text = c.errors.toString()
            rowBinding.tvClassErrors.setTextColor(if (c.errors > 0) redColor else mutedColor)

            rowBinding.tvClassAccuracy.text = String.format(Locale.US, "%.1f%%", c.accuracyPercent)
            rowBinding.tvClassAccuracy.setTextColor(
                ContextCompat.getColor(ctx, accuracyColorRes(c.accuracyPercent))
            )

            rowBinding.tvClassLatency.text = String.format(Locale.US, "%.1f ms", c.avgInferenceTimeMs)

            b.llClassRows.addView(rowBinding.root)
        }

        b.tvClassTotalHits.text = "${item.hits}/${item.samplesUsed}"
        b.tvClassTotalErrors.text = item.errors.toString()
        b.tvClassTotalErrors.setTextColor(if (item.errors > 0) redColor else mutedColor)
        b.tvClassTotalAccuracy.text = String.format(Locale.US, "%.1f%%", item.accuracyPercent)
        b.tvClassTotalAccuracy.setTextColor(
            ContextCompat.getColor(ctx, accuracyColorRes(item.accuracyPercent))
        )
        b.tvClassTotalLatency.text = String.format(Locale.US, "%.1f ms", item.avgInferenceTimeMs)
    }

    private fun accuracyColorRes(accuracyPercent: Double): Int {
        return when {
            accuracyPercent >= 70.0 -> R.color.accent_green
            accuracyPercent >= 40.0 -> R.color.tab_active_yellow
            else -> R.color.accent_red
        }
    }

    override fun getItemCount(): Int = items.size
}
