package com.podpal.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.podpal.R
import com.podpal.core.PodColors
import com.podpal.core.PodModels
import com.podpal.core.PodState
import com.podpal.data.Prefs
import com.podpal.databinding.ActivityPopupBinding
import com.podpal.service.PodMonitorService
import kotlinx.coroutines.launch

/**
 * Authentic iOS-style bottom-sheet AirPods popup shown when the case opens,
 * with smooth sheet slide-up, floating 3D product animation, and live updates.
 */
class PopupActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPopupBinding
    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())
    private val dismissRunnable = Runnable { animateOutAndFinish() }
    private val iosSpring = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private val showcaseAnimators = mutableListOf<ObjectAnimator>()
    private var closing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPopupBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = Prefs(this)

        window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setGravity(Gravity.BOTTOM)
        }

        binding.popupBackdrop.setOnClickListener {
            Haptics.tick(it)
            animateOutAndFinish()
        }
        binding.btnClose.setOnClickListener {
            Haptics.tick(it)
            animateOutAndFinish()
        }
        binding.btnOpenApp.setOnClickListener {
            Haptics.tap(it)
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
            finish()
        }

        render(PodMonitorService.state.value)
        animateIn()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                PodMonitorService.state.collect { render(it) }
            }
        }

        handler.postDelayed(dismissRunnable, AUTO_DISMISS_MS)
    }

    private fun animateIn() {
        binding.popupBackdrop.alpha = 0f
        binding.popupBackdrop.animate().alpha(1f).setDuration(240).start()

        binding.popupCard.translationY = 420f
        binding.popupCard.alpha = 0f
        binding.popupCard.animate()
            .translationY(0f)
            .alpha(1f)
            .setDuration(360)
            .setInterpolator(iosSpring)
            .start()

        // Synchronized slow 3D axis turn + subtle hover on the original studio renders
        startShowcase(binding.ivPopupLeft)
        startShowcase(binding.ivPopupRight)
        startShowcase(binding.ivPopupCase)
        startShowcase(binding.ivPopupSingle)
    }

    private fun startShowcase(view: View) {
        view.cameraDistance = 12000f * resources.displayMetrics.density
        view.scaleX = 0.90f
        view.scaleY = 0.90f
        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(420)
            .setInterpolator(iosSpring)
            .start()

        val ease = AccelerateDecelerateInterpolator()
        val yawAnim = ObjectAnimator.ofFloat(view, View.ROTATION_Y, -22f, 22f).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = ease
            start()
        }
        val pitchAnim = ObjectAnimator.ofFloat(view, View.ROTATION_X, -4f, 4f).apply {
            duration = 3400L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = ease
            start()
        }
        val floatAnim = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, 0f, -8f).apply {
            duration = 2200L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = ease
            start()
        }
        showcaseAnimators += yawAnim
        showcaseAnimators += pitchAnim
        showcaseAnimators += floatAnim
    }

    private fun animateOutAndFinish() {
        if (closing) return
        closing = true
        handler.removeCallbacks(dismissRunnable)
        binding.popupBackdrop.animate().alpha(0f).setDuration(180).start()
        binding.popupCard.animate()
            .translationY(380f)
            .alpha(0f)
            .setDuration(200)
            .withEndAction { finish() }
            .start()
    }

    private fun render(state: PodState?) {
        val modelId = state?.modelId?.takeIf { it != PodModels.ANY } ?: prefs.modelId
        val model = PodModels.byId(modelId)
            ?: PodModels.inferFromName(state?.modelName ?: prefs.lastName())
        val isSingle = model?.isSingleHeadset == true

        binding.title.text = prefs.displayName(state?.modelName)
        binding.tvPopupSubtitle.text = when {
            state == null -> model?.name ?: PodModels.nameOf(modelId)
            isSingle -> getString(R.string.status_connected)
            state.lidOpen == true -> getString(R.string.status_case_open)
            state.wearingAny -> getString(R.string.status_in_ear)
            else -> getString(R.string.status_connected)
        }

        binding.popupDualShowcase.visibility = if (isSingle) View.GONE else View.VISIBLE
        binding.popupDualBatteries.visibility = if (isSingle) View.GONE else View.VISIBLE
        binding.ivPopupSingle.visibility = if (isSingle) View.VISIBLE else View.GONE
        binding.popupSingleBattery.visibility = if (isSingle) View.VISIBLE else View.GONE

        val colorCode = state?.colorCode?.takeIf { it >= 0 } ?: prefs.lastColor()
        val cChg = if (state?.caseBattery?.percent != null || state?.caseBattery?.charging == true) {
            state.caseBattery.charging
        } else {
            prefs.lastCaseCharging()
        }

        if (isSingle) {
            binding.ivPopupSingle.setImageResource(model?.singleIcon ?: R.drawable.pod_max)
            PodColors.applyHeadsetTint(binding.ivPopupSingle, model, colorCode)
            val singleKnown = state?.left?.percent != null || state?.left?.charging == true ||
                state?.right?.percent != null || state?.right?.charging == true
            val pct = state?.left?.percent ?: state?.right?.percent ?: prefs.lastLeft().takeIf { it >= 0 }
            val chg = if (singleKnown) {
                state?.left?.charging == true || state?.right?.charging == true
            } else {
                prefs.lastLeftCharging()
            }
            bindMetric(binding.tvPopupSinglePct, binding.ivPopupSingleBolt, binding.pbPopupSingle, pct, chg)
        } else {
            binding.ivPopupLeft.setImageResource(model?.leftIcon ?: R.drawable.pod_pro_left)
            binding.ivPopupRight.setImageResource(model?.rightIcon ?: R.drawable.pod_pro_right)
            binding.ivPopupCase.setImageResource(model?.caseIcon ?: R.drawable.pod_pro_case)

            val l = state?.left?.percent ?: prefs.lastLeft().takeIf { it >= 0 }
            val lChg = if (state?.left?.percent != null || state?.left?.charging == true) {
                state.left.charging
            } else {
                prefs.lastLeftCharging()
            }
            val r = state?.right?.percent ?: prefs.lastRight().takeIf { it >= 0 }
            val rChg = if (state?.right?.percent != null || state?.right?.charging == true) {
                state.right.charging
            } else {
                prefs.lastRightCharging()
            }
            val c = state?.caseBattery?.percent ?: prefs.lastCase().takeIf { it >= 0 }

            bindMetric(binding.tvPopupLeftPct, binding.ivPopupLeftBolt, binding.pbPopupLeft, l, lChg)
            bindMetric(binding.tvPopupRightPct, binding.ivPopupRightBolt, binding.pbPopupRight, r, rChg)
            bindMetric(binding.tvPopupCasePct, binding.ivPopupCaseBolt, binding.pbPopupCase, c, cChg)
        }
    }

    private fun bindMetric(
        text: TextView,
        bolt: ImageView,
        bar: LinearProgressIndicator,
        percent: Int?,
        charging: Boolean,
    ) {
        val green = ContextCompat.getColor(this, R.color.apple_green)
        val blue = ContextCompat.getColor(this, R.color.apple_blue)
        text.text = when {
            percent != null -> "$percent%"
            charging -> getString(R.string.charging)
            else -> getString(R.string.unknown_battery)
        }
        bolt.visibility = if (charging) View.VISIBLE else View.GONE
        bar.setIndicatorColor(if (charging) green else blue)
        bar.setProgressCompat(percent ?: if (charging) 100 else 0, true)
    }

    override fun onDestroy() {
        handler.removeCallbacks(dismissRunnable)
        showcaseAnimators.forEach { it.cancel() }
        showcaseAnimators.clear()
        super.onDestroy()
    }

    private companion object {
        const val AUTO_DISMISS_MS = 7000L
    }
}
