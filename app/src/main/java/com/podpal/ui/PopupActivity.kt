package com.podpal.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import com.podpal.R
import com.podpal.databinding.ActivityPopupBinding
import com.podpal.service.PodMonitorService

/** iOS-style card shown when the case lid opens. Dismisses itself. */
class PopupActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPopupBinding
    private val handler = Handler(Looper.getMainLooper())
    private val dismiss = Runnable { finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPopupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )

        val state = PodMonitorService.state.value
        if (state == null) {
            finish()
            return
        }

        binding.rowLeft.label.setText(R.string.left)
        binding.rowRight.label.setText(R.string.right)
        binding.rowCase.label.setText(R.string.case_label)
        binding.rowLeft.icon.setImageResource(R.drawable.ic_pod)
        binding.rowRight.icon.setImageResource(R.drawable.ic_pod)
        binding.rowCase.icon.setImageResource(R.drawable.ic_case)

        binding.title.text = state.modelName
        bind(binding.rowLeft, state.left.percent, state.left.charging)
        bind(binding.rowRight, state.right.percent, state.right.charging)
        bind(binding.rowCase, state.caseBattery.percent, state.caseBattery.charging)

        binding.root.setOnClickListener {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
            finish()
        }

        handler.postDelayed(dismiss, AUTO_DISMISS_MS)
    }

    private fun bind(row: com.podpal.databinding.ViewBatteryBinding, percent: Int?, charging: Boolean) {
        row.percent.text = when {
            percent == null -> getString(R.string.unknown_battery)
            charging -> "$percent% ⚡"
            else -> "$percent%"
        }
        row.bar.progress = percent ?: 0
    }

    override fun onDestroy() {
        handler.removeCallbacks(dismiss)
        super.onDestroy()
    }

    private companion object {
        const val AUTO_DISMISS_MS = 5000L
    }
}
