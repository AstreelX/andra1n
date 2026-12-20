package net.astreel.andra1n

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
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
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
import net.astreel.andra1n.core.DetectedDevice
import net.astreel.andra1n.core.DeviceMode
import net.astreel.andra1n.core.DiagnosticLogger
import net.astreel.andra1n.core.LocaleHelper
import net.astreel.andra1n.core.LogStore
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
import net.astreel.andra1n.ui.BinarySheetDialog
import net.astreel.andra1n.ui.DfuTimerController
import net.astreel.andra1n.ui.UpdateDialog

class MainActivity : AppCompatActivity() {

    companion object {
        private const val STATE_A10_A11_DFU = "state_a10_a11_dfu"
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var binaryManager: BinaryManager
    private lateinit var diagLogger: DiagnosticLogger
    private lateinit var session: ExploitSessionController
    private lateinit var dfuTimer: DfuTimerController

    private var isA10A11Dfu = false
    private var currentToolType = ToolType.CHECKRA1N
    private var lastLoggedMode = DeviceMode.DISCONNECTED
    private var lastLoggedPath: String? = null
    private var usbPollJob: Job? = null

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

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets(binding.rootContainer)

        binaryManager = BinaryManager(this)
        diagLogger = LogStore.ensureLogger(this)
        session = ViewModelProvider(this)[ExploitSessionViewModel::class.java].controller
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

        isA10A11Dfu = savedInstanceState?.getBoolean(STATE_A10_A11_DFU, false) ?: false
        binding.btnDfuChip.text = if (isA10A11Dfu) "A10–A11" else "A7–A9"

        setupListeners()
        observeSession()
        refreshBinaryStatus()
        updateCommandPreview()
        dfuTimer.resetHint(isA10A11Dfu)
        renderLogsToView()

        if (!LogStore.isInitialized) {
            LogStore.markInitialized()
            appendLogRes(R.string.log_init, LogType.INFO, appVer)
            appendLogRes(R.string.log_file_path, LogType.INFO, diagLogger.displayPath)
            checkRootAndUsb(logInit = true)
            checkForUpdatesSilently(appVer)
        } else {
            checkRootAndUsb(logInit = false)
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
        outState.putBoolean(STATE_A10_A11_DFU, isA10A11Dfu)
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

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(usbReceiver)
        } catch (_: Exception) {
        }
        usbPollJob?.cancel()
    }

    override fun onDestroy() {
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
        binding.btnStart.isEnabled = !busy
        binding.btnStart.alpha = if (busy) 0.45f else 1.0f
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

    private fun handleSessionEvent(event: SessionEvent) {
        when (event) {
            is SessionEvent.LogRes -> appendLogRes(
                event.resId,
                event.type,
                *event.args.toTypedArray(),
                writeToFile = event.writeToFile
            )
            is SessionEvent.LogRaw -> appendLogRaw(event.message, event.type, writeToFile = event.writeToFile)
            is SessionEvent.StartAutoDfuTimer -> {
                appendLogRes(R.string.log_dfu_wait_launch, LogType.WARN, localizedModeTitle(event.modeForLog))
                dfuTimer.start(isA10A11 = isA10A11Dfu, fromNormalMode = event.fromNormalMode, autoTriggered = true)
            }
            is SessionEvent.CancelDfuTimer -> {
                if (dfuTimer.isActive) {
                    dfuTimer.stop(isA10A11Dfu, logCancel = event.logCancel)
                }
            }
            is SessionEvent.ShowA7MediaTekWarning -> showA7MediaTekWarningDialog(event.config)
            is SessionEvent.RootAvailabilityChanged -> renderRootBadge(event.hasRoot)
        }
    }

    private fun setupListeners() {
        binding.tvAppTitle.setOnLongClickListener {
            diagLogger.log("UI", "Long-click title: share log file")
            shareLogFile()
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
            lifecycleScope.launch { refreshUsbUi(logChangeToUi = true) }
        }

        binding.btnPickBinary.setOnClickListener {
            if (isDownloadingBinary || session.isRunnerActive) return@setOnClickListener
            diagLogger.log("UI", "Click: Pick binary menu")
            BinarySheetDialog.show(
                context = this,
                binaryManager = binaryManager,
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

        val logFlagsChanged = {
            updateCommandPreview()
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
            isA10A11Dfu = !isA10A11Dfu
            binding.btnDfuChip.text = if (isA10A11Dfu) "A10–A11" else "A7–A9"
            if (!dfuTimer.isActive) {
                dfuTimer.resetHint(isA10A11Dfu)
            }
            diagLogger.log("UI", "Click: DFU chip=${binding.btnDfuChip.text}")
        }

        binding.btnDfuTimer.setOnClickListener {
            if (dfuTimer.isActive) {
                diagLogger.log("UI", "Click: DFU timer cancel")
                dfuTimer.stop(isA10A11Dfu, logCancel = true)
            } else {
                diagLogger.log("UI", "Click: DFU timer start (${binding.btnDfuChip.text})")
                dfuTimer.start(
                    isA10A11 = isA10A11Dfu,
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
            binding.tvLogs.text = ""
            diagLogger.log("UI", "Log view cleared by user")
        }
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
            binding.tvRootBadge.text = getString(R.string.root_ok)
            binding.tvRootBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
        } else {
            binding.tvRootBadge.text = getString(R.string.root_missing)
            binding.tvRootBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_red))
        }
    }

    private fun checkRootAndUsb(logInit: Boolean) {
        lifecycleScope.launch {
            val hasRoot = RootShell.isRootAvailable()
            session.setHasRoot(hasRoot)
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
            refreshUsbUi(logChangeToUi = logInit)
        }
    }

    private fun startUsbPolling() {
        usbPollJob?.cancel()
        usbPollJob = lifecycleScope.launch {
            while (isActive) {
                delay(if (session.isRunnerActive || dfuTimer.isActive) 800 else 2200)
                refreshUsbUi(logChangeToUi = !session.isRunnerActive, allowRootFallbackOverride = false)
            }
        }
    }

    private fun renderUsbDevice(detected: DetectedDevice) {
        val colorRes = when (detected.mode) {
            DeviceMode.DFU, DeviceMode.PWNDFU, DeviceMode.PONGO -> R.color.accent_green
            DeviceMode.RECOVERY, DeviceMode.NORMAL, DeviceMode.WTF -> R.color.accent_amber
            DeviceMode.DISCONNECTED -> R.color.text_secondary
        }

        val modeTitle = localizedModeTitle(detected.mode)
        binding.tvUsbStatus.text = when (detected.mode) {
            DeviceMode.DFU -> getString(R.string.usb_dfu_ready, detected.hexPid)
            DeviceMode.PWNDFU -> getString(R.string.usb_pwndfu_ready, detected.hexPid, detected.pwndTag ?: "PWND")
            DeviceMode.PONGO -> getString(R.string.usb_pongo, detected.hexPid)
            DeviceMode.DISCONNECTED -> getString(R.string.usb_waiting_dfu)
            else -> getString(R.string.usb_need_dfu, modeTitle, detected.hexPid)
        }
        binding.tvUsbStatus.setTextColor(ContextCompat.getColor(this, colorRes))

        val detectedIsA10A11 = detected.isA10A11Chip
        if (detectedIsA10A11 != null && detectedIsA10A11 != isA10A11Dfu && !dfuTimer.isActive) {
            isA10A11Dfu = detectedIsA10A11
            binding.btnDfuChip.text = if (isA10A11Dfu) "A10–A11" else "A7–A9"
            dfuTimer.resetHint(isA10A11Dfu)
            diagLogger.log("USB_CHIP", "Auto-switched DFU timer to ${binding.btnDfuChip.text} (chip=${detected.chipName}, cpid=${detected.cpidHex})")
        }

        if (detected.isAnyDfu && dfuTimer.isActive) {
            dfuTimer.cancelSilent()
            binding.btnDfuTimer.text = getString(R.string.btn_timer)
            binding.tvDfuHint.text = getString(R.string.dfu_detected_hint)
            binding.tvDfuHint.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            appendLogRes(R.string.log_dfu_entered, LogType.SUCCESS, detected.hexPid)
        }
    }

    private suspend fun refreshUsbUi(
        logChangeToUi: Boolean,
        preferSysfs: Boolean = false,
        allowRootFallbackOverride: Boolean = true
    ) {
        val prevMode = lastLoggedMode
        val prevPath = lastLoggedPath
        val detected = session.refreshUsb(
            preferSysfs = preferSysfs,
            allowRootFallbackOverride = allowRootFallbackOverride,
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
        diagLogger.log("BIN", "source=${status.source} tool=${status.toolType} size=${status.sizeBytes}")

        when (status.source) {
            BinaryManager.BinarySource.CUSTOM -> {
                binding.tvBinaryStatus.text = getString(R.string.bin_loaded, status.toolType.displayName)
                binding.tvBinaryStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            }
            BinaryManager.BinarySource.NONE -> {
                binding.tvBinaryStatus.text = getString(R.string.bin_missing)
                binding.tvBinaryStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_red))
            }
        }

        val isGaster = status.isReady && status.toolType == ToolType.GASTER
        val isLegacyPwn = status.isReady && ToolOutputParser.isLegacyHomeButtonPwnTool(status.toolType)
        binding.layoutCommonJbFlags.visibility = if (isGaster || isLegacyPwn) View.GONE else View.VISIBLE
        binding.layoutPalera1nFlags.visibility = if (status.isReady && status.toolType == ToolType.PALERA1N) {
            View.VISIBLE
        } else {
            View.GONE
        }
        binding.layoutGasterFlags.visibility = if (isGaster) View.VISIBLE else View.GONE
        if (isLegacyPwn && isA10A11Dfu && !dfuTimer.isActive) {
            isA10A11Dfu = false
            binding.btnDfuChip.text = "A7–A9"
            dfuTimer.resetHint(false)
        }

        updateCommandPreview()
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
        val args = ToolRunner.buildArgs(currentRunConfig())
        binding.tvCommandPreview.text = "CMD: ${currentToolType.displayName} ${args.joinToString(" ")}"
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
        AlertDialog.Builder(this)
            .setTitle(R.string.dlg_local_import_title)
            .setMessage(R.string.dlg_local_import_message)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_continue) { _, _ ->
                diagLogger.log("UI", "Confirmed local binary import risk warning")
                pickBinaryLauncher.launch(arrayOf("*/*"))
            }
            .show()
    }

    private fun showA7MediaTekWarningDialog(config: ToolRunner.RunConfig) {
        AlertDialog.Builder(this)
            .setTitle(R.string.dlg_a7_mtk_title)
            .setMessage(R.string.dlg_a7_mtk_message)
            .setPositiveButton(R.string.btn_ok, null)
            .setNeutralButton(R.string.btn_try_anyway) { _, _ ->
                appendLogRaw("[APP] WARN: A7 on MTK, user override", LogType.WARN)
                session.start(config, autoRestartAttempt = 0, ignoreA7MtkWarning = true)
            }
            .show()
    }

    private fun appendLogRes(@StringRes resId: Int, type: LogType, vararg args: Any, writeToFile: Boolean = true) {
        val (entry, trimmed) = LogStore.addRes(resId, type, *args)
        if (writeToFile) {
            val resolved = if (args.isEmpty()) getString(resId) else getString(resId, *args)
            diagLogger.log("UI_LOG", resolved)
        }
        appendEntryToView(entry, trimmed)
    }

    private fun appendLogRaw(message: String, type: LogType, writeToFile: Boolean = true) {
        val (entry, trimmed) = LogStore.addRaw(message, type)
        if (writeToFile) {
            diagLogger.log("UI_LOG", message)
        }
        appendEntryToView(entry, trimmed)
    }

    private fun isLogScrolledToBottom(): Boolean {
        val child = binding.scrollLogs.getChildAt(0) ?: return true
        return child.bottom - (binding.scrollLogs.height + binding.scrollLogs.scrollY) <= 48
    }

    private fun scrollLogsToBottom() {
        binding.scrollLogs.post {
            val child = binding.scrollLogs.getChildAt(0) ?: return@post
            val targetY = (child.bottom - binding.scrollLogs.height).coerceAtLeast(0)
            binding.scrollLogs.scrollTo(0, targetY)
        }
    }

    private fun appendEntryToView(entry: LogStore.Entry, trimmed: Boolean) {
        val wasAtBottom = isLogScrolledToBottom()
        if (trimmed) {
            binding.tvLogs.text = LogStore.render(this)
        } else {
            binding.tvLogs.append(LogStore.renderEntry(this, entry))
        }
        if (wasAtBottom) {
            scrollLogsToBottom()
        }
    }

    private fun renderLogsToView() {
        binding.tvLogs.text = LogStore.render(this)
        scrollLogsToBottom()
    }
}
