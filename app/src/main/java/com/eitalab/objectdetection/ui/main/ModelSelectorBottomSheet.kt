package com.eitalab.objectdetection.ui.main

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.eitalab.objectdetection.R
import com.eitalab.objectdetection.databinding.BottomSheetModelSelectorBinding
import com.eitalab.objectdetection.databinding.ItemModelOptionBinding
import com.eitalab.objectdetection.src.tensorflow.MlModelInfo
import com.eitalab.objectdetection.src.tensorflow.ModelManager
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class ModelSelectorBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetModelSelectorBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetModelSelectorBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val manager = ModelManager.getInstance(requireContext())
        val models = manager.getAvailableModels()
        val selected = manager.getSelectedModel()

        binding.tvModelSelectorSubtitle.text =
            "${models.size} modelo(s) disponíveis na pasta ml • troca em tempo real"

        binding.rvModels.layoutManager = LinearLayoutManager(requireContext())
        binding.rvModels.adapter = ModelOptionsAdapter(models, selected.fileName) { chosen ->
            manager.selectModel(chosen.fileName)
            dismiss()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private class ModelOptionsAdapter(
        private val items: List<MlModelInfo>,
        private val activeFileName: String,
        private val onClick: (MlModelInfo) -> Unit
    ) : RecyclerView.Adapter<ModelOptionsAdapter.ViewHolder>() {

        class ViewHolder(val binding: ItemModelOptionBinding) :
            RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemModelOptionBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            val ctx = holder.itemView.context
            val isSelected = item.fileName == activeFileName

            holder.binding.tvModelDisplayName.text = item.displayName
            holder.binding.tvModelFileInfo.text =
                "${item.fileName} • ${item.getFormattedSize()}"

            if (isSelected) {
                val yellow = ContextCompat.getColor(ctx, R.color.tab_active_yellow)
                val dark = ContextCompat.getColor(ctx, R.color.tab_active_dark)
                holder.binding.cardModelItem.strokeColor = yellow
                holder.binding.cardModelItem.strokeWidth =
                    (1.5f * ctx.resources.displayMetrics.density).toInt()
                holder.binding.flModelIconBg.setBackgroundResource(R.drawable.bg_tab_active)
                holder.binding.ivModelIcon.imageTintList = ColorStateList.valueOf(dark)
                holder.binding.tvModelActiveBadge.visibility = View.VISIBLE
            } else {
                val stroke = ContextCompat.getColor(ctx, R.color.dark_card_stroke)
                val white = ContextCompat.getColor(ctx, R.color.white)
                holder.binding.cardModelItem.strokeColor = stroke
                holder.binding.cardModelItem.strokeWidth =
                    (1f * ctx.resources.displayMetrics.density).toInt()
                holder.binding.flModelIconBg.setBackgroundResource(R.drawable.bg_circle_dark)
                holder.binding.ivModelIcon.imageTintList = ColorStateList.valueOf(white)
                holder.binding.tvModelActiveBadge.visibility = View.GONE
            }

            holder.binding.cardModelItem.setOnClickListener {
                onClick(item)
            }
        }

        override fun getItemCount(): Int = items.size
    }

    companion object {
        const val TAG = "ModelSelectorBottomSheet"
        fun newInstance() = ModelSelectorBottomSheet()
    }
}
