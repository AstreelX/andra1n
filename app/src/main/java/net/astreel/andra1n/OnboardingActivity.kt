package net.astreel.andra1n

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.astreel.andra1n.core.LocaleHelper
import net.astreel.andra1n.core.UpdateCheckResult
import net.astreel.andra1n.core.UpdateChecker
import net.astreel.andra1n.databinding.ActivityOnboardingBinding
import net.astreel.andra1n.ui.UpdateDialog

/**
 * Экран первоначальной настройки (3 шага: выбор языка, предупреждение с таймером,
 * совместимость и правила GitHub Issues).
 * Также открывается с главного экрана в режиме INFO_ONLY для просмотра памятки и ссылки на Issues.
 */
class OnboardingActivity : AppCompatActivity() {

    companion object {
        private const val PREFS_NAME = "andra1n_settings"
        private const val KEY_COMPLETED = "onboarding_completed"

        const val EXTRA_INFO_ONLY = "extra_info_only"
        const val GITHUB_ISSUES_URL = "https://github.com/AstreelX/andra1n/issues"

        private const val STATE_STEP = "state_step"
        private const val STATE_TIMER_LEFT = "state_timer_left"
        private const val STATE_CHECKED = "state_checked"

        private const val STEP_LANG = 0
        private const val STEP_DISCLAIMER = 1
        private const val STEP_COMPAT = 2
        private const val DISCLAIMER_WAIT_SEC = 10

        fun isCompleted(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_COMPLETED, false)

        fun markCompleted(context: Context) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_COMPLETED, true)
                .apply()
        }

        fun createInfoIntent(context: Context): Intent =
            Intent(context, OnboardingActivity::class.java).apply {
                putExtra(EXTRA_INFO_ONLY, true)
            }
    }

    private lateinit var binding: ActivityOnboardingBinding

    private var infoOnly = false
    private var currentStep = STEP_LANG
    private var timerSecondsLeft = DISCLAIMER_WAIT_SEC
    private var disclaimerTimerJob: Job? = null
    private var appVersionName = ""
    private var isCheckingUpdates = false

    override fun onCreate(savedInstanceState: Bundle?) {
        LocaleHelper.applySavedLocale(this)
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets(binding.rootContainer)

        infoOnly = intent.getBooleanExtra(EXTRA_INFO_ONLY, false)
        currentStep = when {
            infoOnly -> STEP_COMPAT
            savedInstanceState != null -> savedInstanceState.getInt(STATE_STEP, STEP_LANG)
            else -> STEP_LANG
        }
        timerSecondsLeft = savedInstanceState?.getInt(STATE_TIMER_LEFT, DISCLAIMER_WAIT_SEC) ?: DISCLAIMER_WAIT_SEC

        appVersionName = try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (_: Exception) {
            ""
        }
        binding.tvOnbCopyright.text = getString(R.string.onb_copyright_footer, appVersionName)

        if (savedInstanceState != null) {
            binding.cbAcceptRisks.isChecked = savedInstanceState.getBoolean(STATE_CHECKED, false)
        }
        setupListeners()
        renderStep()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_STEP, currentStep)
        outState.putInt(STATE_TIMER_LEFT, timerSecondsLeft)
        outState.putBoolean(STATE_CHECKED, binding.cbAcceptRisks.isChecked)
    }

    override fun onDestroy() {
        super.onDestroy()
        disclaimerTimerJob?.cancel()
    }

    private fun applySystemBarInsets(root: View) {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        val baseBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(
                baseLeft + bars.left,
                baseTop + bars.top,
                baseRight + bars.right,
                baseBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun setupListeners() {
        binding.cardLangRu.setOnClickListener {
            if (!LocaleHelper.isRussian(this)) {
                LocaleHelper.setLanguage(this, "ru")
            } else {
                updateLangSelection()
            }
        }

        binding.cardLangEn.setOnClickListener {
            if (LocaleHelper.isRussian(this)) {
                LocaleHelper.setLanguage(this, "en")
            } else {
                updateLangSelection()
            }
        }

        binding.cbAcceptRisks.setOnCheckedChangeListener { _, _ ->
            if (currentStep == STEP_DISCLAIMER) {
                updateDisclaimerButton()
            }
        }

        binding.btnOpenGithubIssues.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_ISSUES_URL)))
            } catch (_: Exception) {
                Toast.makeText(this, GITHUB_ISSUES_URL, Toast.LENGTH_LONG).show()
            }
        }

        binding.btnCheckUpdates.setOnClickListener {
            if (isCheckingUpdates || appVersionName.isBlank()) return@setOnClickListener
            isCheckingUpdates = true
            binding.btnCheckUpdates.isEnabled = false
            binding.btnCheckUpdates.text = getString(R.string.update_checking)
            val checker = UpdateChecker(this)
            lifecycleScope.launch {
                try {
                    when (val result = checker.checkForUpdate(appVersionName, force = true)) {
                        is UpdateCheckResult.UpdateAvailable -> {
                            if (!isFinishing && !isDestroyed) {
                                UpdateDialog.show(
                                    context = this@OnboardingActivity,
                                    currentVersion = appVersionName,
                                    release = result.release,
                                    onSkipVersion = { checker.skipVersion(it) }
                                )
                            }
                        }
                        is UpdateCheckResult.UpToDate -> {
                            Toast.makeText(
                                this@OnboardingActivity,
                                getString(R.string.update_up_to_date, result.currentVersion),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        is UpdateCheckResult.Error -> {
                            Toast.makeText(
                                this@OnboardingActivity,
                                getString(R.string.update_check_failed),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                } finally {
                    isCheckingUpdates = false
                    binding.btnCheckUpdates.isEnabled = true
                    binding.btnCheckUpdates.text = getString(R.string.onb_btn_check_updates)
                }
            }
        }

        binding.btnOnbBack.setOnClickListener {
            goBackStep()
        }

        binding.btnOnbPrimary.setOnClickListener {
            if (infoOnly) {
                finish()
                return@setOnClickListener
            }
            when (currentStep) {
                STEP_LANG -> {
                    currentStep = STEP_DISCLAIMER
                    renderStep()
                }
                STEP_DISCLAIMER -> {
                    if (timerSecondsLeft == 0 && binding.cbAcceptRisks.isChecked) {
                        currentStep = STEP_COMPAT
                        renderStep()
                    }
                }
                STEP_COMPAT -> {
                    markCompleted(this)
                    startActivity(Intent(this, MainActivity::class.java))
                    finish()
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (infoOnly) {
                    finish()
                } else {
                    goBackStep()
                }
            }
        })
    }

    private fun goBackStep() {
        when (currentStep) {
            STEP_COMPAT -> {
                currentStep = STEP_DISCLAIMER
                renderStep()
            }
            STEP_DISCLAIMER -> {
                disclaimerTimerJob?.cancel()
                currentStep = STEP_LANG
                renderStep()
            }
            else -> finish()
        }
    }

    private fun renderStep() {
        disclaimerTimerJob?.cancel()

        binding.stepLanguage.visibility = if (currentStep == STEP_LANG) View.VISIBLE else View.GONE
        binding.stepDisclaimer.visibility = if (currentStep == STEP_DISCLAIMER) View.VISIBLE else View.GONE
        binding.stepCompat.visibility = if (currentStep == STEP_COMPAT) View.VISIBLE else View.GONE

        if (infoOnly) {
            binding.tvOnbStep.visibility = View.GONE
            binding.btnOnbBack.visibility = View.GONE
            binding.btnCheckUpdates.visibility = View.VISIBLE
            binding.btnOnbPrimary.isEnabled = true
            binding.btnOnbPrimary.alpha = 1.0f
            binding.btnOnbPrimary.text = getString(R.string.onb_btn_close)
            return
        }

        binding.btnCheckUpdates.visibility = View.GONE

        binding.tvOnbStep.visibility = View.VISIBLE
        binding.tvOnbStep.text = getString(R.string.onb_step_counter, currentStep + 1)

        when (currentStep) {
            STEP_LANG -> {
                updateLangSelection()
                binding.btnOnbBack.visibility = View.GONE
                binding.btnOnbPrimary.isEnabled = true
                binding.btnOnbPrimary.alpha = 1.0f
                binding.btnOnbPrimary.text = getString(R.string.onb_btn_next)
            }
            STEP_DISCLAIMER -> {
                binding.btnOnbBack.visibility = View.VISIBLE
                updateDisclaimerButton()
                if (timerSecondsLeft > 0) {
                    startDisclaimerTimer()
                }
            }
            STEP_COMPAT -> {
                binding.btnOnbBack.visibility = View.VISIBLE
                binding.btnOnbPrimary.isEnabled = true
                binding.btnOnbPrimary.alpha = 1.0f
                binding.btnOnbPrimary.text = getString(R.string.onb_btn_start)
            }
        }
    }

    private fun updateLangSelection() {
        val ru = LocaleHelper.isRussian(this)
        binding.tvLangRuCheck.visibility = if (ru) View.VISIBLE else View.INVISIBLE
        binding.tvLangEnCheck.visibility = if (!ru) View.VISIBLE else View.INVISIBLE
        binding.cardLangRu.alpha = if (ru) 1.0f else 0.7f
        binding.cardLangEn.alpha = if (!ru) 1.0f else 0.7f
    }

    private fun startDisclaimerTimer() {
        disclaimerTimerJob?.cancel()
        disclaimerTimerJob = lifecycleScope.launch {
            while (timerSecondsLeft > 0) {
                updateDisclaimerButton()
                delay(1000)
                timerSecondsLeft--
            }
            updateDisclaimerButton()
        }
    }

    private fun updateDisclaimerButton() {
        val canProceed = timerSecondsLeft == 0 && binding.cbAcceptRisks.isChecked
        binding.btnOnbPrimary.isEnabled = canProceed
        binding.btnOnbPrimary.alpha = if (canProceed) 1.0f else 0.45f
        binding.btnOnbPrimary.text = if (timerSecondsLeft > 0) {
            getString(R.string.onb_btn_next_timer, timerSecondsLeft)
        } else {
            getString(R.string.onb_btn_next)
        }
    }
}
