package com.eitalab.assistiveapp.ui.main

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.eitalab.assistiveapp.Home
import com.eitalab.assistiveapp.R
import com.eitalab.assistiveapp.databinding.FragmentHomeDashboardBinding
import com.eitalab.assistiveapp.ui.benchmark.BenchmarkActivity

class HomeDashboardFragment : Fragment() {

    private var _binding: FragmentHomeDashboardBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeDashboardBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.cardStartDetection.setOnClickListener {
            (activity as? Home)?.selectTab(1)
        }

        val toggleBle = {
            val homeActivity = activity as? Home
            if (homeActivity?.isDeviceConnected == true) {
                homeActivity.disconnectBle()
            } else {
                homeActivity?.triggerBleScan()
            }
        }

        binding.cardManageDevice.setOnClickListener {
            toggleBle()
        }

        binding.cardDeviceStatus.setOnClickListener {
            toggleBle()
        }

        binding.btnBleAction.setOnClickListener {
            toggleBle()
        }

        val openBenchmark = {
            startActivity(Intent(requireContext(), BenchmarkActivity::class.java))
        }
        binding.cardBenchmarkHome.setOnClickListener { openBenchmark() }

        updateBleStatus()
    }

    override fun onResume() {
        super.onResume()
        updateBleStatus()
    }

    fun updateBleStatus() {
        if (_binding == null) return
        val isConnected = (activity as? Home)?.isDeviceConnected ?: false
        if (isConnected) {
            binding.ivStatusDot.setImageResource(R.drawable.bg_dot_green)
            binding.tvStatusText.text = "Dispositivo conectado"
            binding.tvDeviceName.text = "Assistive Device"
            binding.ivBleActionIcon.setImageResource(R.drawable.ic_bluetooth)
            binding.ivBleActionIcon.imageTintList = android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.accent_red))
        } else {
            binding.ivStatusDot.setImageResource(R.drawable.bg_dot_amber)
            binding.tvStatusText.text = "Desconectado"
            binding.tvDeviceName.text = "Assistive Device"
            binding.ivBleActionIcon.setImageResource(R.drawable.ic_bluetooth)
            binding.ivBleActionIcon.imageTintList = android.content.res.ColorStateList.valueOf(requireContext().getColor(R.color.tab_active_yellow))
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        fun newInstance() = HomeDashboardFragment()
    }
}
