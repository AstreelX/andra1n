package net.astreel.andra1n

import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.astreel.andra1n.core.AppleUsbDetector
import net.astreel.andra1n.core.BinaryManager
import net.astreel.andra1n.core.ChipCompatibility
import net.astreel.andra1n.core.CrashRecovery
import net.astreel.andra1n.core.DetectedDevice
import net.astreel.andra1n.core.DeviceMode
import net.astreel.andra1n.core.DfuChipProfile
import net.astreel.andra1n.core.DiagnosticLogger
import net.astreel.andra1n.core.LocaleHelper
import net.astreel.andra1n.core.LogStore
import net.astreel.andra1n.core.LogStore.LogSource
import net.astreel.andra1n.core.LogStore.LogType
import net.astreel.andra1n.core.PresetBinary
import net.astreel.andra1n.core.RootShell
import net.astreel.andra1n.core.ToolRunner
import net.astreel.andra1n.core.ToolType
import net.astreel.andra1n.core.UpdateCheckResult
import net.astreel.andra1n.core.UpdateChecker
import net.astreel.andra1n.databinding.ActivityMainBinding
import net.astreel.andra1n.session.ExploitSessionController
import net.astreel.andra1n.session.ExploitSessionViewModel
import net.astreel.andra1n.session.SessionEvent
import net.astreel.andra1n.session.SessionState
import net.astreel.andra1n.session.ToolOutputParser
import net.astreel.andra1n.ui.AppDialog
import net.astreel.andra1n.ui.BinarySheetDialog
import net.astreel.andra1n.ui.ChipDetectedDialog
import net.astreel.andra1n.ui.DfuTimerController
import net.astreel.andra1n.ui.LogViewController
import net.astreel.andra1n.ui.UpdateDialog
import java.io.File

class MainActivity : AppCompatActivity() {

    companion object {
        private const val STATE_DFU_PROFILE = "state_dfu_profile"
        private const val STATE_LAST_CHIP_POPUP_CPID = "state_last_chip_popup_cpid"
        private const val STATE_LAST_INCOMPATIBLE_WARN_KEY = "state_last_incompatible_warn_key"

        @Volatile
        private var crashHandlerInstalled = false
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var binaryManager: BinaryManager
    private lateinit var diagLogger: DiagnosticLogger
    private lateinit var session: ExploitSessionController
    private lateinit var dfuTimer: DfuTimerController
    private lateinit var logView: LogViewController

    private var dfuProfile = DfuChipProfile.UP_TO_A9
    private var currentToolType = ToolType.CHECKRA1N
    private var isBinaryReady = false
    private var currentDevice = DetectedDevice(DeviceMode.DISCONNECTED)
    private var lastChipPopupCpid: String? = null
    private var lastIncompatibleWarnKey: String? = null
    private var lastLoggedMode = DeviceMode.DISCONNECTED
    private var lastLoggedPath: String? = null
    private var usbPollJob: Job? = null

    private var detectedRootManager: String? = null
    private var chipDialog: Dialog? = null
    private var crashDialog: Dialog? = null
    private var rootCheckInFlight = false
    private var pendingLogUsbToUi = false
    private var hasResumedOnce = false

    @Volatile
    private var isDownloadingBinary = false

    private val pickBinaryLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importBinary(uri)
        }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == UsbManager.ACTION_USB_DEVICE_ATTACHED ||
                action == UsbManager.ACTION_USB_DEVICE_DETACHED
            ) {
                if (action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                    AppleUsbDetector.clearSerialCache()
                }
                diagLogger.log("USB_EVENT", "Broadcast: $action (runnerActive=${session.isRunnerActive})")
                lifecycleScope.launch {
                    refreshUsbUi(logChangeToUi = !session.isRunnerActive)
                    session.precreateNodesOnHotplug(currentToolType, action)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        LocaleHelper.applySavedLocale(this)
        super.onCreate(savedInstanceState)
        if (!OnboardingActivity.isCompleted(this)) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }

        val pendingCrashLog = CrashRecovery.consumePendingCrash(this)
            ?: CrashRecovery.getPendingCrashFile(this)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets(binding.rootContainer)

        binaryManager = BinaryManager(this)
        diagLogger = LogStore.ensureLogger(this)
        installCrashHandler()
        session = ViewModelProvider(this)[ExploitSessionViewModel::class.java].controller
        logView = LogViewController(
            context = this,
            tvLogs = binding.tvLogs,
            scrollLogs = binding.scrollLogs,
            isActivityAlive = { !isFinishing && !isDestroyed }
        )
        dfuTimer = DfuTimerController(
            context = this,
            scope = lifecycleScope,
            onHintUpdate = { text, colorRes ->
                binding.tvDfuHint.text = text
                binding.tvDfuHint.setTextColor(ContextCompat.getColor(this, colorRes))
            },
            onButtonTextUpdate = { text -> binding.btnDfuTimer.text = text },
            onLogRes = { resId, type, args -> appendLogRes(resId, type, *args) },
            onCompleted = { lifecycleScope.launch { refreshUsbUi(logChangeToUi = true) } }
        )

        val appVer = resolveAppVersion()
        applyAppTitleWithVersion(appVer)

        dfuProfile = savedInstanceState?.getString(STATE_DFU_PROFILE)
            ?.let { runCatching { DfuChipProfile.valueOf(it) }.getOrNull() }
            ?: DfuChipProfile.UP_TO_A9
        lastChipPopupCpid = savedInstanceState?.getString(STATE_LAST_CHIP_POPUP_CPID)
        lastIncompatibleWarnKey = savedInstanceState?.getString(STATE_LAST_INCOMPATIBLE_WARN_KEY)
        updateDfuChipButton()

        logView.attach()
        setupListeners()
        observeSession()
        refreshBinaryStatus()
        updateCommandPreview()
        dfuTimer.resetHint(dfuProfile)
        logView.renderInitial()

        if (!LogStore.isInitialized) {
            LogStore.markInitialized()
            appendLogRes(R.string.log_init, LogType.INFO, appVer)
            appendLogRes(R.string.log_file_path, LogType.INFO, diagLogger.displayPath)
            checkRootAndUsb(logInit = true)
            checkForUpdatesSilently(appVer)
        } else {
            checkRootAndUsb(logInit = false)
        }

        if (pendingCrashLog != null) {
            showCrashDialog(pendingCrashLog)
        }
    }

    private fun resolveAppVersion(): String = try {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (_: Exception) {
        "?"
    }

    private fun applyAppTitleWithVersion(appVer: String) {
        val baseTitle = getString(R.string.app_name)
        if (appVer.isBlank() || appVer == "?") {
            binding.tvAppTitle.text = baseTitle
            return
        }
        val sb = SpannableStringBuilder(baseTitle)
        val start = sb.length
        sb.append(" v").append(appVer)
        val end = sb.length
        sb.setSpan(RelativeSizeSpan(0.62f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(StyleSpan(Typeface.NORMAL), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(
            ForegroundColorSpan(ContextCompat.getColor(this, R.color.text_muted)),
            start,
            end,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        binding.tvAppTitle.text = sb
    }

    private fun checkForUpdatesSilently(currentVersion: String) {
        if (currentVersion == "?" || currentVersion.isBlank()) return
        val checker = UpdateChecker(this)
        lifecycleScope.launch {
            when (val result = checker.checkForUpdate(currentVersion, force = false)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    diagLogger.log("UPDATE", "New version available: ${result.release.tagName} (current=$currentVersion)")
                    if (!isFinishing && !isDestroyed) {
                        UpdateDialog.show(
                            context = this@MainActivity,
                            currentVersion = currentVersion,
                            release = result.release,
                            onSkipVersion = { checker.skipVersion(it) }
                        )
                    }
                }
                is UpdateCheckResult.Error -> {
                    diagLogger.log("UPDATE", "Check failed: ${result.message}")
                }
                is UpdateCheckResult.UpToDate -> Unit
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_DFU_PROFILE, dfuProfile.name)
        outState.putString(STATE_LAST_CHIP_POPUP_CPID, lastChipPopupCpid)
        outState.putString(STATE_LAST_INCOMPATIBLE_WARN_KEY, lastIncompatibleWarnKey)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        updateCommandPreview()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        startUsbPolling()
    }

    override fun onResume() {
        super.onResume()
        val state = if (::session.isInitialized) session.state.value else null
        val shouldRecheck = hasResumedOnce && ::session.isInitialized &&
            state !is SessionState.Running &&
            state !is SessionState.AutoExitingRecovery &&
            (!session.hasRoot || RootShell.isRootLikelyLost)
        hasResumedOnce = true
        if (shouldRecheck) {
            checkRootAndUsb(logInit = false)
        }
    }

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(usbReceiver)
        } catch (_: Exception) {
        }
        usbPollJob?.cancel()
    }

    override fun onDestroy() {
        if (::logView.isInitialized) {
            logView.detach()
        }
        chipDialog?.dismiss()
        chipDialog = null
        crashDialog?.let { dlg ->
            if (isChangingConfigurations) {
                dlg.setOnDismissListener(null)
            }
            dlg.dismiss()
        }
        crashDialog = null
        super.onDestroy()
        if (::dfuTimer.isInitialized) {
            dfuTimer.cancelSilent()
        }
        if (isFinishing) {
            RootShell.closeSessionAsync()
            if (::diagLogger.isInitialized) {
                diagLogger.log("APP", "Activity finished")
            }
        }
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
            v.setPadding(baseLeft + bars.left, baseTop + bars.top, baseRight + bars.right, baseBottom + bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun observeSession() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    session.state.collect { state -> renderSessionState(state) }
                }
                launch {
                    session.device.collect { device -> renderUsbDevice(device) }
                }
                launch {
                    session.events.collect { event -> handleSessionEvent(event) }
                }
            }
        }
    }

    private fun renderSessionState(state: SessionState) {
        val busy = state.isBusy
        val chipBlocked = isCurrentToolBlockedByChip()
        binding.btnStart.isEnabled = !busy && !chipBlocked
        binding.btnStart.alpha = if (busy || chipBlocked) 0.45f else 1.0f
        binding.btnStart.text = when {
            state.isWaitingDfu -> getString(R.string.btn_waiting_dfu)
            busy -> getString(R.string.btn_running)
            else -> getString(R.string.btn_start_jailbreak)
        }
        binding.btnStop.isEnabled = busy
        binding.btnStop.alpha = if (busy) 1.0f else 0.45f

        if (busy) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun updateStartButtonIfIdle() {
        if (!::binding.isInitialized) return
        val state = session.state.value
        if (!state.isBusy) {
            renderSessionState(state)
        }
    }

    private fun isCurrentToolBlockedByChip(): Boolean =
        isBinaryReady && ChipCompatibility.isSupported(currentToolType, currentDevice.cpidHex) == false

    private fun chipDisplayName(device: DetectedDevice): String {
        val chip = device.chipName ?: return "Apple"
        return if (chip.startsWith("A") && !chip.startsWith("Apple")) "Apple $chip" else chip
    }

    private fun handleSessionEvent(event: SessionEvent) {
        when (event) {
            is SessionEvent.LogRes -> appendLogRes(
                event.resId,
                event.type,
                *event.args.toTypedArray(),
                writeToFile = event.writeToFile
            )
            is SessionEvent.LogRaw -> appendLogRaw(
                event.message,
                event.type,
                writeToFile = event.writeToFile,
                source = event.source
            )
            is SessionEvent.StartAutoDfuTimer -> {
                appendLogRes(R.string.log_dfu_wait_launch, LogType.WARN, localizedModeTitle(event.modeForLog))
                dfuTimer.start(profile = dfuProfile, fromNormalMode = event.fromNormalMode, autoTriggered = true)
            }
            is SessionEvent.CancelDfuTimer -> {
                if (dfuTimer.isActive) {
                    dfuTimer.stop(dfuProfile, logCancel = event.logCancel)
                }
            }
            is SessionEvent.ShowA7MediaTekWarning -> showA7MediaTekWarningDialog(event.config)
            is SessionEvent.RootAvailabilityChanged -> renderRootBadge(event.hasRoot)
        }
    }

    private fun setupListeners() {
        binding.tvAppTitle.setOnLongClickListener {
            diagLogger.log("UI", "Long-click title: collect system dump & share log")
            lifecycleScope.launch {
                val dump = AppleUsbDetector.collectSystemDump()
                diagLogger.logBlock("SYSDIAG", "System USB services dump", dump)
                diagLogger.flush()
                shareLogFile()
            }
            true
        }

        binding.btnInfo.setOnClickListener {
            diagLogger.log("UI", "Click: Info / Compatibility")
            startActivity(OnboardingActivity.createInfoIntent(this))
        }

        binding.btnLangSwitch.setOnClickListener {
            diagLogger.log("UI", "Click: Toggle language")
            LocaleHelper.toggleLanguage(this)
        }

        binding.btnRefreshUsb.setOnClickListener {
            diagLogger.log("UI", "Click: Refresh USB")
            val state = session.state.value
            if (state is SessionState.Running || state is SessionState.AutoExitingRecovery) {
                lifecycleScope.launch {
                    refreshUsbUi(logChangeToUi = true, blockRootDuringSessionPrep = true)
                }
            } else {
                checkRootAndUsb(logInit = false, logUsbToUi = true)
            }
        }

        binding.btnPickBinary.setOnClickListener {
            if (isDownloadingBinary || session.isRunnerActive) return@setOnClickListener
            diagLogger.log("UI", "Click: Pick binary menu")
            openBinarySheet()
        }

        val logFlagsChanged = {
            updateCommandPreview()
            updateStartButtonIfIdle()
            diagLogger.log(
                "UI",
                "Flags changed (${currentToolType.displayName}): ${ToolRunner.buildArgs(currentRunConfig()).joinToString(" ")}"
            )
        }

        val flagChangeListener = { _: Any?, _: Boolean -> logFlagsChanged() }
        binding.cbFlagVerboseLog.setOnCheckedChangeListener(flagChangeListener)
        binding.cbFlagVerboseBoot.setOnCheckedChangeListener(flagChangeListener)
        binding.cbFlagSafeMode.setOnCheckedChangeListener(flagChangeListener)
        binding.cbFlagForceRevert.setOnCheckedChangeListener(flagChangeListener)
        binding.cbFlagGasterReset.setOnCheckedChangeListener(flagChangeListener)

        binding.cbFlagRootful.setOnCheckedChangeListener { _, isChecked ->
            if (!isChecked) {
                if (binding.cbFlagCreateFakefs.isChecked) binding.cbFlagCreateFakefs.isChecked = false
                if (binding.cbFlagPartialFakefs.isChecked) binding.cbFlagPartialFakefs.isChecked = false
            }
            logFlagsChanged()
        }

        binding.cbFlagCreateFakefs.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (!binding.cbFlagRootful.isChecked) binding.cbFlagRootful.isChecked = true
                if (binding.cbFlagPartialFakefs.isChecked) binding.cbFlagPartialFakefs.isChecked = false
            }
            logFlagsChanged()
        }

        binding.cbFlagPartialFakefs.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (!binding.cbFlagRootful.isChecked) binding.cbFlagRootful.isChecked = true
                if (binding.cbFlagCreateFakefs.isChecked) binding.cbFlagCreateFakefs.isChecked = false
            }
            logFlagsChanged()
        }

        binding.btnDfuChip.setOnClickListener {
            dfuProfile = when (dfuProfile) {
                DfuChipProfile.UP_TO_A9 -> DfuChipProfile.A10
                DfuChipProfile.A10 -> DfuChipProfile.A11
                DfuChipProfile.A11 -> DfuChipProfile.UP_TO_A9
            }
            updateDfuChipButton()
            if (!dfuTimer.isActive) {
                dfuTimer.resetHint(dfuProfile)
            }
            diagLogger.log("UI", "Click: DFU chip=${binding.btnDfuChip.text}")
        }

        binding.btnDfuTimer.setOnClickListener {
            if (dfuTimer.isActive) {
                diagLogger.log("UI", "Click: DFU timer cancel")
                dfuTimer.stop(dfuProfile, logCancel = true)
            } else {
                diagLogger.log("UI", "Click: DFU timer start (${binding.btnDfuChip.text})")
                dfuTimer.start(
                    profile = dfuProfile,
                    fromNormalMode = session.device.value.mode == DeviceMode.NORMAL,
                    autoTriggered = false
                )
            }
        }

        binding.btnStart.setOnClickListener {
            diagLogger.log("UI", "Click: Start")
            session.start(currentRunConfig(), autoRestartAttempt = 0)
        }

        binding.btnStop.setOnClickListener {
            diagLogger.log("UI", "Click: Stop")
            session.stop(currentToolType)
        }

        binding.btnCopyLog.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("andra1n_log", LogStore.plainText(this)))
            Toast.makeText(this, getString(R.string.toast_log_copied), Toast.LENGTH_SHORT).show()
        }

        binding.btnClearLog.setOnClickListener {
            LogStore.clearScreen()
            logView.clear()
            diagLogger.log("UI", "Log view cleared by user")
        }

        binding.btnFontMinus.setOnClickListener {
            val newSize = logView.zoomOut() ?: return@setOnClickListener
            diagLogger.log("UI", "Log font size changed to $newSize sp")
        }

        binding.btnFontPlus.setOnClickListener {
            val newSize = logView.zoomIn() ?: return@setOnClickListener
            diagLogger.log("UI", "Log font size changed to $newSize sp")
        }
    }

    private fun updateDfuChipButton() {
        val res = when (dfuProfile) {
            DfuChipProfile.UP_TO_A9 -> R.string.dfu_chip_up_to_a9
            DfuChipProfile.A10 -> R.string.dfu_chip_a10
            DfuChipProfile.A11 -> R.string.dfu_chip_a11_plus
        }
        binding.btnDfuChip.text = getString(res)
    }

    private fun openBinarySheet() {
        BinarySheetDialog.show(
            context = this,
            binaryManager = binaryManager,
            connectedCpid = currentDevice.cpidHex,
            onSelectPreset = { preset ->
                if (binaryManager.selectPreset(preset)) {
                    refreshBinaryStatus()
                    appendLogRes(R.string.log_switched_preset, LogType.SUCCESS, preset.displayTitle)
                }
            },
            onDownloadPreset = { preset -> downloadPresetBinary(preset) },
            onPickLocalFile = {
                diagLogger.log("UI", "Click: Pick local binary file")
                showLocalImportWarningDialog()
            }
        )
    }

    private fun shareLogFile() {
        val intent = diagLogger.createShareIntent()
        if (intent != null) {
            startActivity(Intent.createChooser(intent, getString(R.string.share_log_title)))
        } else {
            Toast.makeText(this, getString(R.string.toast_log_saved, diagLogger.displayPath), Toast.LENGTH_LONG).show()
        }
    }

    private fun localizedModeTitle(mode: DeviceMode): String = when (mode) {
        DeviceMode.DISCONNECTED -> getString(R.string.mode_disconnected)
        DeviceMode.DFU -> getString(R.string.mode_dfu)
        DeviceMode.PWNDFU -> getString(R.string.mode_pwndfu)
        DeviceMode.RECOVERY -> getString(R.string.mode_recovery)
        DeviceMode.NORMAL -> getString(R.string.mode_normal)
        DeviceMode.PONGO -> getString(R.string.mode_pongo)
        DeviceMode.WTF -> getString(R.string.mode_wtf)
    }

    private fun renderRootBadge(hasRoot: Boolean) {
        if (hasRoot) {
            binding.tvRootBadge.text = detectedRootManager?.let {
                getString(R.string.root_ok_type, it)
            } ?: getString(R.string.root_ok)
            binding.tvRootBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
        } else {
            binding.tvRootBadge.text = getString(R.string.root_missing)
            binding.tvRootBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_red))
        }
    }

    private fun checkRootAndUsb(logInit: Boolean, logUsbToUi: Boolean = logInit) {
        if (rootCheckInFlight) {
            if (logUsbToUi) pendingLogUsbToUi = true
            return
        }
        rootCheckInFlight = true
        pendingLogUsbToUi = logUsbToUi
        lifecycleScope.launch {
            try {
                val hasRoot = RootShell.isRootAvailable()
                session.setHasRoot(hasRoot)
                if (hasRoot) {
                    detectedRootManager = RootShell.detectRootType()
                    diagLogger.log("ROOT", "Root manager detected: ${detectedRootManager ?: "unknown"}")
                }
                renderRootBadge(hasRoot)
                if (logInit) {
                    if (hasRoot) {
                        appendLogRes(R.string.log_root_ok, LogType.SUCCESS)
                        val envSnap = AppleUsbDetector.collectEnvSnapshot()
                        diagLogger.logBlock("ENV", "Root environment snapshot", envSnap)
                    } else {
                        appendLogRes(R.string.log_root_fail, LogType.ERROR)
                    }
                }
                val shouldLogUsb = pendingLogUsbToUi
                pendingLogUsbToUi = false
                refreshUsbUi(logChangeToUi = shouldLogUsb)
            } finally {
                val needsFollowupUsbLog = pendingLogUsbToUi
                pendingLogUsbToUi = false
                rootCheckInFlight = false
                if (needsFollowupUsbLog) {
                    lifecycleScope.launch { refreshUsbUi(logChangeToUi = true) }
                }
            }
        }
    }

    private fun startUsbPolling() {
        usbPollJob?.cancel()
        usbPollJob = lifecycleScope.launch {
            var disconnectedTicks = 0
            while (isActive) {
                val busy = session.isRunnerActive || dfuTimer.isActive
                delay(if (busy) 800 else 2200)
                val allowRoot = if (busy || session.device.value.isConnected) {
                    disconnectedTicks = 0
                    true
                } else {
                    val allow = disconnectedTicks % 3 == 0
                    disconnectedTicks++
                    allow
                }
                refreshUsbUi(
                    logChangeToUi = !session.isRunnerActive,
                    allowRootFallbackOverride = allowRoot,
                    blockRootDuringSessionPrep = true
                )
            }
        }
    }

    private fun renderUsbDevice(detected: DetectedDevice) {
        currentDevice = detected
        val colorRes = when (detected.mode) {
            DeviceMode.DFU -> R.color.accent_amber
            DeviceMode.PWNDFU -> R.color.accent_purple
            DeviceMode.PONGO -> R.color.accent_purple
            DeviceMode.RECOVERY -> R.color.accent_amber
            DeviceMode.NORMAL, DeviceMode.WTF -> R.color.text_secondary
            DeviceMode.DISCONNECTED -> R.color.text_muted
        }

        val modeTitle = localizedModeTitle(detected.mode)
        val chip = chipDisplayName(detected)
        binding.tvUsbStatus.text = when (detected.mode) {
            DeviceMode.DFU -> getString(R.string.usb_dfu_ready, chip, detected.hexPid)
            DeviceMode.PWNDFU -> getString(R.string.usb_pwndfu_ready, chip, detected.hexPid, detected.pwndTag ?: "PWND")
            DeviceMode.PONGO -> getString(R.string.usb_pongo, chip, detected.hexPid)
            DeviceMode.DISCONNECTED -> getString(R.string.usb_waiting_dfu)
            else -> getString(R.string.usb_need_dfu, modeTitle, chip, detected.hexPid)
        }
        binding.tvUsbStatus.setTextColor(ContextCompat.getColor(this, colorRes))

        val detectedProfile = detected.dfuProfile
        if (detectedProfile != null && detectedProfile != dfuProfile && !dfuTimer.isActive) {
            dfuProfile = detectedProfile
            updateDfuChipButton()
            dfuTimer.resetHint(dfuProfile)
            diagLogger.log(
                "USB_CHIP",
                "Auto-switched DFU timer to ${dfuProfile.name} (chip=${detected.chipName}, cpid=${detected.cpidHex})"
            )
        }

        if (detected.isAnyDfu && dfuTimer.isActive) {
            dfuTimer.cancelSilent()
            binding.btnDfuTimer.text = getString(R.string.btn_timer)
            binding.tvDfuHint.text = getString(R.string.dfu_detected_hint)
            binding.tvDfuHint.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            appendLogRes(R.string.log_dfu_entered, LogType.SUCCESS, detected.hexPid)
        }

        if (!detected.isConnected) {
            lastChipPopupCpid = null
            lastIncompatibleWarnKey = null
        } else if (detected.isAnyDfu) {
            // Подходящий бинарник подбираем и в DFU, и в уже готовом pwnDFU.
            val cpid = detected.cpidHex?.uppercase()
            if (cpid != null && detected.chipName != null && cpid != lastChipPopupCpid) {
                val status = binaryManager.getStatus()
                val alreadyCompatible = status.isReady &&
                    ChipCompatibility.isSupported(status.toolType, detected.cpidHex) == true
                if (alreadyCompatible) {
                    lastChipPopupCpid = cpid
                } else if (session.state.value is SessionState.Idle &&
                    !session.isRunnerActive &&
                    !dfuTimer.isActive &&
                    !isDownloadingBinary
                ) {
                    lastChipPopupCpid = cpid
                    showChipDetectedDialog(detected)
                }
            }
        }

        maybeWarnIncompatibleBinary(detected)
        updateCommandPreview()
        updateStartButtonIfIdle()
    }

    private fun showChipDetectedDialog(detected: DetectedDevice) {
        chipDialog?.dismiss()
        val dialog = ChipDetectedDialog.show(
            context = this,
            detected = detected,
            binaryManager = binaryManager,
            onSelectPreset = { preset ->
                if (binaryManager.selectPreset(preset)) {
                    refreshBinaryStatus()
                    appendLogRes(R.string.log_switched_preset, LogType.SUCCESS, preset.displayTitle)
                }
            },
            onDownloadPreset = { preset -> downloadPresetBinary(preset) }
        )
        chipDialog = dialog
        diagLogger.log(
            "USB_CHIP",
            if (dialog != null) {
                "Popup shown: chip=${detected.chipName} cpid=${detected.cpidHex} supported=${ChipCompatibility.supportedPresetNames(detected.cpidHex).joinToString(",")}"
            } else {
                "Auto-selected single compatible binary for chip=${detected.chipName} cpid=${detected.cpidHex}"
            }
        )
    }

    private fun maybeWarnIncompatibleBinary(detected: DetectedDevice) {
        if (!detected.isConnected || !isBinaryReady) return
        val supported = ChipCompatibility.isSupported(currentToolType, detected.cpidHex)
        if (supported == false) {
            val key = "${currentToolType.name}:${detected.cpidHex}"
            if (key != lastIncompatibleWarnKey) {
                lastIncompatibleWarnKey = key
                appendLogRes(
                    R.string.log_bin_incompatible,
                    LogType.WARN,
                    currentToolType.displayName,
                    chipDisplayName(detected)
                )
            }
        } else if (supported == true) {
            lastIncompatibleWarnKey = null
        }
    }

    private suspend fun refreshUsbUi(
        logChangeToUi: Boolean,
        preferSysfs: Boolean = false,
        allowRootFallbackOverride: Boolean = true,
        blockRootDuringSessionPrep: Boolean = false
    ) {
        val prevMode = lastLoggedMode
        val prevPath = lastLoggedPath
        val detected = session.refreshUsb(
            preferSysfs = preferSysfs,
            allowRootFallbackOverride = allowRootFallbackOverride,
            blockRootDuringSessionPrep = blockRootDuringSessionPrep,
            dfuTimerActive = dfuTimer.isActive,
            activeToolType = currentToolType
        )

        val stateChanged = prevMode != detected.mode || prevPath != detected.devicePath
        lastLoggedMode = detected.mode
        lastLoggedPath = detected.devicePath
        if (stateChanged) {
            diagLogger.log(
                "USB_STATE",
                "mode=${detected.mode} pid=${detected.hexPid} path=${detected.devicePath} ifaces=${detected.interfaceCount} name=${detected.productName} chip=${detected.chipName} cpid=${detected.cpidHex} pwnd=${detected.pwndTag} src=${detected.source}"
            )
        }

        if (logChangeToUi && stateChanged) {
            if (detected.isConnected) {
                val extraParts = listOfNotNull(detected.productName, detected.pwndTag)
                val extra = if (extraParts.isNotEmpty()) " [${extraParts.joinToString(" · ")}]" else ""
                appendLogRaw(
                    "[USB] ${localizedModeTitle(detected.mode)} (${detected.hexPid})$extra",
                    if (detected.isAnyDfu || detected.mode == DeviceMode.PONGO) LogType.SUCCESS else LogType.WARN,
                    writeToFile = false
                )
            } else if (prevMode != DeviceMode.DISCONNECTED) {
                appendLogRes(R.string.log_usb_disconnected, LogType.NORMAL, writeToFile = false)
            }
        }
    }

    private fun refreshBinaryStatus() {
        val status = binaryManager.getStatus()
        currentToolType = status.toolType
        isBinaryReady = status.isReady
        diagLogger.log("BIN", "source=${status.source} tool=${status.toolType} size=${status.sizeBytes}")

        val isGaster = status.isReady && status.toolType == ToolType.GASTER
        val isLegacyPwn = status.isReady && ToolOutputParser.isLegacyHomeButtonPwnTool(status.toolType)
        binding.layoutCommonJbFlags.visibility = if (isGaster || isLegacyPwn) View.GONE else View.VISIBLE
        binding.layoutPalera1nFlags.visibility = if (status.isReady && status.toolType == ToolType.PALERA1N) {
            View.VISIBLE
        } else {
            View.GONE
        }
        binding.layoutGasterFlags.visibility = if (isGaster) View.VISIBLE else View.GONE

        updateCommandPreview()
        maybeWarnIncompatibleBinary(currentDevice)
        updateStartButtonIfIdle()
    }

    private fun currentRunConfig(): ToolRunner.RunConfig = ToolRunner.RunConfig(
        toolType = currentToolType,
        verboseLogging = binding.cbFlagVerboseLog.isChecked,
        verboseBoot = binding.cbFlagVerboseBoot.isChecked,
        safeMode = binding.cbFlagSafeMode.isChecked,
        forceRevert = binding.cbFlagForceRevert.isChecked,
        palera1nRootful = binding.cbFlagRootful.isChecked,
        palera1nCreateFakefs = binding.cbFlagCreateFakefs.isChecked,
        palera1nPartialFakefs = binding.cbFlagPartialFakefs.isChecked,
        gasterReset = binding.cbFlagGasterReset.isChecked
    )

    private fun updateCommandPreview() {
        val status = binaryManager.getStatus()
        val args = ToolRunner.buildArgs(currentRunConfig())
        val sb = SpannableStringBuilder()
        if (status.source == BinaryManager.BinarySource.CUSTOM) {
            val compat = ChipCompatibility.isSupported(status.toolType, currentDevice.cpidHex)
            val start = sb.length
            if (args.isNotEmpty()) {
                sb.append(
                    getString(
                        R.string.cmd_preview_inline,
                        status.toolType.displayName,
                        args.joinToString(" ")
                    )
                )
            } else {
                sb.append(getString(R.string.bin_loaded, status.toolType.displayName))
            }
            sb.setSpan(
                ForegroundColorSpan(
                    ContextCompat.getColor(
                        this,
                        if (compat == false) R.color.accent_amber else R.color.accent_green
                    )
                ),
                start,
                sb.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        } else {
            val start = sb.length
            sb.append(getString(R.string.bin_missing))
            sb.setSpan(
                ForegroundColorSpan(ContextCompat.getColor(this, R.color.accent_red)),
                start,
                sb.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        binding.tvBinaryStatus.text = sb
    }

    private fun downloadPresetBinary(preset: PresetBinary) {
        if (isDownloadingBinary) return
        isDownloadingBinary = true
        binding.btnPickBinary.isEnabled = false
        binding.btnPickBinary.alpha = 0.5f
        binding.btnPickBinary.text = getString(R.string.btn_downloading_pct, 0)
        appendLogRes(R.string.log_downloading_bin, LogType.INFO, preset.displayTitle)
        diagLogger.log("BIN_DL", "Start download preset=${preset.name} url=${preset.downloadUrl}")

        lifecycleScope.launch {
            try {
                val res = binaryManager.downloadPreset(
                    preset = preset,
                    onProgress = { pct ->
                        runOnUiThread {
                            if (isDownloadingBinary) {
                                binding.btnPickBinary.text = getString(R.string.btn_downloading_pct, pct)
                            }
                        }
                    },
                    onHashRetry = { attempt, maxAttempts, actualSha256 ->
                        diagLogger.log(
                            "BIN_DL",
                            "SHA-256 mismatch for ${preset.name} (attempt $attempt/$maxAttempts): expected=${preset.sha256} actual=$actualSha256"
                        )
                        runOnUiThread {
                            appendLogRes(
                                R.string.log_download_hash_retry,
                                LogType.WARN,
                                preset.displayTitle,
                                attempt,
                                maxAttempts
                            )
                        }
                    }
                )
                if (res.success) {
                    appendLogRaw("[APP] ${res.message}", LogType.SUCCESS)
                } else {
                    appendLogRaw("[ERR] ${res.message}", LogType.ERROR)
                }
                refreshBinaryStatus()
            } finally {
                isDownloadingBinary = false
                binding.btnPickBinary.isEnabled = true
                binding.btnPickBinary.alpha = 1.0f
                binding.btnPickBinary.text = getString(R.string.btn_pick_binary)
            }
        }
    }

    private fun importBinary(uri: Uri) {
        val displayName = resolveFileName(uri)
        appendLogRes(R.string.log_importing_bin, LogType.INFO, displayName ?: uri.lastPathSegment ?: "file")
        lifecycleScope.launch {
            val res = binaryManager.importFromUri(uri, displayName)
            if (res.success) {
                appendLogRaw("[APP] ${res.message}", LogType.SUCCESS)
            } else {
                appendLogRaw("[ERR] ${res.message}", LogType.ERROR)
            }
            refreshBinaryStatus()
        }
    }

    private fun resolveFileName(uri: Uri): String? {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun showLocalImportWarningDialog() {
        AppDialog.show(
            context = this,
            title = getString(R.string.dlg_local_import_title),
            message = getString(R.string.dlg_local_import_message),
            positiveText = getString(R.string.btn_continue),
            onPositive = {
                diagLogger.log("UI", "Confirmed local binary import risk warning")
                pickBinaryLauncher.launch(arrayOf("*/*"))
            },
            negativeText = getString(R.string.btn_cancel)
        )
    }

    private fun showA7MediaTekWarningDialog(config: ToolRunner.RunConfig) {
        AppDialog.show(
            context = this,
            title = getString(R.string.dlg_a7_mtk_title),
            message = getString(R.string.dlg_a7_mtk_message),
            positiveText = getString(R.string.btn_ok),
            neutralText = getString(R.string.btn_try_anyway),
            onNeutral = {
                appendLogRaw("[APP] WARN: A7 on MTK, user override", LogType.WARN)
                session.start(config, autoRestartAttempt = 0, ignoreA7MtkWarning = true)
            }
        )
    }

    private fun appendLogRes(@StringRes resId: Int, type: LogType, vararg args: Any, writeToFile: Boolean = true) {
        val (entry, trimmed) = LogStore.addRes(resId, type, *args)
        if (writeToFile) {
            val resolved = if (args.isEmpty()) getString(resId) else getString(resId, *args)
            diagLogger.log("UI_LOG", resolved)
        }
        logView.appendEntry(entry, trimmed)
    }

    private fun appendLogRaw(
        message: String,
        type: LogType,
        writeToFile: Boolean = true,
        source: LogSource? = null
    ) {
        val (entry, trimmed) = LogStore.addRaw(message, type, source)
        if (writeToFile) {
            diagLogger.log("UI_LOG", message)
        }
        logView.appendEntry(entry, trimmed)
    }

    private fun installCrashHandler() {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val appContext = applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                CrashRecovery.markCrashPendingSync(appContext)
                val logger = LogStore.ensureLogger(appContext)
                logger.logBlock(
                    "CRASH",
                    "Uncaught exception in ${thread.name}",
                    Log.getStackTraceString(throwable)
                )
                logger.flush()
            } catch (_: Throwable) {
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    private fun showCrashDialog(logFile: File) {
        crashDialog?.let {
            it.setOnDismissListener(null)
            it.dismiss()
        }
        var saveFailed = false
        val dialog = AppDialog.show(
            context = this,
            title = getString(R.string.dlg_crash_title),
            message = getString(R.string.dlg_crash_message, logFile.name),
            positiveText = getString(R.string.dlg_crash_btn_save),
            onPositive = {
                if (saveCrashLog(logFile) == null) saveFailed = true
            },
            neutralText = getString(R.string.dlg_crash_btn_issue),
            onNeutral = {
                if (saveCrashLog(logFile) != null) {
                    openIssuesPage()
                } else {
                    saveFailed = true
                }
            },
            negativeText = getString(R.string.btn_cancel)
        )
        dialog.setOnDismissListener {
            if (!saveFailed) {
                CrashRecovery.clearPendingFile(applicationContext)
            }
            if (crashDialog === dialog) crashDialog = null
        }
        crashDialog = dialog
        diagLogger.log("CRASH", "Crash recovery dialog shown for ${logFile.name}")
    }

    private fun saveCrashLog(logFile: File): String? {
        val saved = CrashRecovery.saveToUserStorage(this, logFile)
        val msg = if (saved != null) {
            getString(R.string.dlg_crash_saved, saved)
        } else {
            getString(R.string.dlg_crash_save_failed)
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        diagLogger.log("CRASH", "Save crash log result: ${saved ?: "failed"}")
        return saved
    }

    private fun openIssuesPage() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OnboardingActivity.GITHUB_ISSUES_URL)))
        } catch (_: Exception) {
            Toast.makeText(this, OnboardingActivity.GITHUB_ISSUES_URL, Toast.LENGTH_LONG).show()
        }
    }
}
