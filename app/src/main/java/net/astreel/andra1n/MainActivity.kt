package net.astreel.andra1n

import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.astreel.andra1n.core.AppleUsbDetector
import net.astreel.andra1n.core.BinaryManager
import net.astreel.andra1n.core.Checkra1nRunner
import net.astreel.andra1n.core.DiagnosticLogger
import net.astreel.andra1n.core.LocaleHelper
import net.astreel.andra1n.core.LogStore
import net.astreel.andra1n.core.LogStore.LogType
import net.astreel.andra1n.core.RootShell
import java.util.Collections
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var tvAppTitle: TextView
    private lateinit var btnInfo: TextView
    private lateinit var btnLangSwitch: TextView
    private lateinit var tvRootBadge: TextView
    private lateinit var tvUsbStatus: TextView
    private lateinit var btnRefreshUsb: TextView
    private lateinit var tvBinaryStatus: TextView
    private lateinit var btnUseBundled: TextView
    private lateinit var btnPickBinary: TextView
    private lateinit var tvCommandPreview: TextView

    private lateinit var layoutCommonJbFlags: LinearLayout
    private lateinit var cbFlagVerboseLog: CheckBox
    private lateinit var cbFlagVerboseBoot: CheckBox
    private lateinit var cbFlagSafeMode: CheckBox
    private lateinit var cbFlagForceRevert: CheckBox
    private lateinit var layoutPalera1nFlags: LinearLayout
    private lateinit var cbFlagRootful: CheckBox
    private lateinit var cbFlagCreateFakefs: CheckBox
    private lateinit var cbFlagPartialFakefs: CheckBox
    private lateinit var layoutGasterFlags: LinearLayout
    private lateinit var cbFlagGasterReset: CheckBox

    private lateinit var tvDfuHint: TextView
    private lateinit var btnDfuChip: TextView
    private lateinit var btnDfuTimer: TextView
    private lateinit var btnStart: TextView
    private lateinit var btnStop: TextView
    private lateinit var btnCopyLog: TextView
    private lateinit var btnClearLog: TextView
    private lateinit var scrollLogs: ScrollView
    private lateinit var tvLogs: TextView

    private lateinit var binaryManager: BinaryManager
    private lateinit var diagLogger: DiagnosticLogger
    private val runner = Checkra1nRunner()

    private var hasRoot = false
    private var isA10A11Dfu = false
    private var currentToolType = BinaryManager.ToolType.CHECKRA1N
    private var currentDevice = AppleUsbDetector.DetectedDevice(AppleUsbDetector.DeviceMode.DISCONNECTED)
    private var jailbreakJob: Job? = null
    private var usbPollJob: Job? = null
    private var dfuTimerJob: Job? = null
    private var pongoWatchdogJob: Job? = null
    private var pongoStallCheckJob: Job? = null
    private var checkra1nBootStallJob: Job? = null
    private var palera1nPongoRetryJob: Job? = null
    private var pongoReplugJob: Job? = null
    private var gasterPostPatchWatchdogJob: Job? = null
    private var gasterStallWatchdogJob: Job? = null
    private var autoStopJob: Job? = null

    private var lastErrorSnapshotMs = 0L

    @Volatile
    private var reachedBootStage = false

    @Volatile
    private var checkra1nAllDone = false

    @Volatile
    private var gasterSawAnyStage = false

    @Volatile
    private var gasterReachedPatch = false

    @Volatile
    private var gasterCompleted = false

    @Volatile
    private var gasterRequiresReplug = false

    @Volatile
    private var runDetectedCpid: String? = null

    @Volatile
    private var a7ReplugHintShown = false

    @Volatile
    private var isDownloadingBinary = false

    @Volatile
    private var currentAutoRestartAttempt = 0

    @Volatile
    private var waitingForDfuToLaunch = false

    @Volatile
    private var launchedDirectlyFromPongo = false

    @Volatile
    private var usbTimeoutHintShown = false

    @Volatile
    private var pendingRootfulRecoveryExit = false

    @Volatile
    private var isAutoExitingRecovery = false

    private val activePrecreatedNodes = Collections.synchronizedSet(mutableSetOf<String>())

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
                diagLogger.log("USB_EVENT", "Broadcast: $action (runnerActive=${runner.isRunning})")
                lifecycleScope.launch {
                    refreshUsbState(logChangeToUi = !runner.isRunning)
                    // При переподключении кабеля на ходу ядро/ueventd может удалить старые ноды —
                    // досоздаём недостающие для checkra1n/palera1n/gaster (обход гонки ueventd -76 ENOENT).
                    if (runner.isRunning && hasRoot && needsPrecreatedUsbNodes(currentToolType)) {
                        val (nodes, report) = AppleUsbDetector.precreateNextUsbNodes(currentDevice.devicePath)
                        if (nodes.isNotEmpty()) {
                            activePrecreatedNodes.addAll(nodes)
                            diagLogger.log("USB_PREMKNOD", "recreate($action): $report")
                        }
                    }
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
        setContentView(R.layout.activity_main)
        applySystemBarInsets(findViewById(R.id.rootContainer))

        binaryManager = BinaryManager(this)
        diagLogger = LogStore.ensureLogger(this)

        bindViews()
        setupListeners()
        refreshBinaryStatus()
        updateCommandPreview()
        resetDfuHint()

        // Восстанавливаем логи с перерисовкой на текущем языке (при смене языка ничего не теряется!)
        renderLogsToView()

        if (!LogStore.isInitialized) {
            LogStore.markInitialized()
            val appVer = try {
                packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
            } catch (_: Exception) {
                "?"
            }
            appendLogRes(R.string.log_init, LogType.INFO, appVer)
            appendLogRes(R.string.log_file_path, LogType.INFO, diagLogger.displayPath)
            checkRootAndUsb(logInit = true)
        } else {
            checkRootAndUsb(logInit = false)
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            this,
            usbReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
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
        dfuTimerJob?.cancel()
        pongoWatchdogJob?.cancel()
        pongoStallCheckJob?.cancel()
        checkra1nBootStallJob?.cancel()
        palera1nPongoRetryJob?.cancel()
        pongoReplugJob?.cancel()
        gasterPostPatchWatchdogJob?.cancel()
        gasterStallWatchdogJob?.cancel()
        autoStopJob?.cancel()
        if (isFinishing) {
            if (runner.isRunning) {
                lifecycleScope.launch {
                    runner.stop()
                    RootShell.closeSessionAsync()
                }
            } else {
                RootShell.closeSessionAsync()
            }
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

    private fun bindViews() {
        tvAppTitle = findViewById(R.id.tvAppTitle)
        btnInfo = findViewById(R.id.btnInfo)
        btnLangSwitch = findViewById(R.id.btnLangSwitch)
        tvRootBadge = findViewById(R.id.tvRootBadge)
        tvUsbStatus = findViewById(R.id.tvUsbStatus)
        btnRefreshUsb = findViewById(R.id.btnRefreshUsb)
        tvBinaryStatus = findViewById(R.id.tvBinaryStatus)
        btnUseBundled = findViewById(R.id.btnUseBundled)
        btnPickBinary = findViewById(R.id.btnPickBinary)
        tvCommandPreview = findViewById(R.id.tvCommandPreview)

        layoutCommonJbFlags = findViewById(R.id.layoutCommonJbFlags)
        cbFlagVerboseLog = findViewById(R.id.cbFlagVerboseLog)
        cbFlagVerboseBoot = findViewById(R.id.cbFlagVerboseBoot)
        cbFlagSafeMode = findViewById(R.id.cbFlagSafeMode)
        cbFlagForceRevert = findViewById(R.id.cbFlagForceRevert)
        layoutPalera1nFlags = findViewById(R.id.layoutPalera1nFlags)
        cbFlagRootful = findViewById(R.id.cbFlagRootful)
        cbFlagCreateFakefs = findViewById(R.id.cbFlagCreateFakefs)
        cbFlagPartialFakefs = findViewById(R.id.cbFlagPartialFakefs)
        layoutGasterFlags = findViewById(R.id.layoutGasterFlags)
        cbFlagGasterReset = findViewById(R.id.cbFlagGasterReset)

        tvDfuHint = findViewById(R.id.tvDfuHint)
        btnDfuChip = findViewById(R.id.btnDfuChip)
        btnDfuTimer = findViewById(R.id.btnDfuTimer)
        btnStart = findViewById(R.id.btnStart)
        btnStop = findViewById(R.id.btnStop)
        btnCopyLog = findViewById(R.id.btnCopyLog)
        btnClearLog = findViewById(R.id.btnClearLog)
        scrollLogs = findViewById(R.id.scrollLogs)
        tvLogs = findViewById(R.id.tvLogs)

        setRunningUi(false)
    }

    private fun setupListeners() {
        tvAppTitle.setOnLongClickListener {
            shareLogFile()
            true
        }

        btnInfo.setOnClickListener {
            startActivity(OnboardingActivity.createInfoIntent(this))
        }

        btnLangSwitch.setOnClickListener {
            if (runner.isRunning || waitingForDfuToLaunch) return@setOnClickListener
            LocaleHelper.toggleLanguage(this)
        }

        btnRefreshUsb.setOnClickListener {
            diagLogger.log("UI", "Click: Refresh USB")
            lifecycleScope.launch {
                refreshUsbState(logChangeToUi = true, preferSysfs = true)
            }
        }

        btnPickBinary.setOnClickListener {
            if (isDownloadingBinary || runner.isRunning) return@setOnClickListener
            diagLogger.log("UI", "Click: Pick binary menu")
            showBinaryActionSheet()
        }

        btnUseBundled.setOnClickListener {
            if (binaryManager.switchToBundled()) {
                refreshBinaryStatus()
                appendLogRes(R.string.log_switched_bundled, LogType.INFO)
            }
        }

        val flagChangeListener = { _: Any?, _: Boolean ->
            updateCommandPreview()
            diagLogger.log(
                "UI",
                "Flags changed (${currentToolType.displayName}): ${Checkra1nRunner.buildArgs(currentRunConfig()).joinToString(" ")}"
            )
        }
        cbFlagVerboseLog.setOnCheckedChangeListener(flagChangeListener)
        cbFlagVerboseBoot.setOnCheckedChangeListener(flagChangeListener)
        cbFlagSafeMode.setOnCheckedChangeListener(flagChangeListener)
        cbFlagForceRevert.setOnCheckedChangeListener(flagChangeListener)
        cbFlagGasterReset.setOnCheckedChangeListener(flagChangeListener)

        cbFlagRootful.setOnCheckedChangeListener { _, isChecked ->
            if (!isChecked) {
                if (cbFlagCreateFakefs.isChecked) cbFlagCreateFakefs.isChecked = false
                if (cbFlagPartialFakefs.isChecked) cbFlagPartialFakefs.isChecked = false
            }
            updateCommandPreview()
            diagLogger.log(
                "UI",
                "Flags changed (${currentToolType.displayName}): ${Checkra1nRunner.buildArgs(currentRunConfig()).joinToString(" ")}"
            )
        }

        cbFlagCreateFakefs.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (!cbFlagRootful.isChecked) cbFlagRootful.isChecked = true
                if (cbFlagPartialFakefs.isChecked) cbFlagPartialFakefs.isChecked = false
            }
            updateCommandPreview()
            diagLogger.log(
                "UI",
                "Flags changed (${currentToolType.displayName}): ${Checkra1nRunner.buildArgs(currentRunConfig()).joinToString(" ")}"
            )
        }

        cbFlagPartialFakefs.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (!cbFlagRootful.isChecked) cbFlagRootful.isChecked = true
                if (cbFlagCreateFakefs.isChecked) cbFlagCreateFakefs.isChecked = false
            }
            updateCommandPreview()
            diagLogger.log(
                "UI",
                "Flags changed (${currentToolType.displayName}): ${Checkra1nRunner.buildArgs(currentRunConfig()).joinToString(" ")}"
            )
        }

        btnDfuChip.setOnClickListener {
            if (dfuTimerJob?.isActive == true) return@setOnClickListener
            isA10A11Dfu = !isA10A11Dfu
            btnDfuChip.text = if (isA10A11Dfu) "A10–A11" else "A7–A9"
            resetDfuHint()
        }

        btnDfuTimer.setOnClickListener {
            if (dfuTimerJob?.isActive == true) {
                stopDfuTimer(logCancel = true)
            } else {
                startDfuTimer(autoTriggered = false)
            }
        }

        btnStart.setOnClickListener {
            diagLogger.log("UI", "Click: Start jailbreak")
            startJailbreak(autoRestartAttempt = 0)
        }

        btnStop.setOnClickListener {
            diagLogger.log("UI", "Click: Stop jailbreak")
            stopJailbreak()
        }

        btnCopyLog.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("andra1n_log", LogStore.plainText(this)))
            Toast.makeText(this, getString(R.string.toast_log_copied), Toast.LENGTH_SHORT).show()
        }

        btnClearLog.setOnClickListener {
            LogStore.clearScreen()
            tvLogs.text = ""
            diagLogger.log("UI", "Screen log cleared (file log preserved)")
        }
    }

    private fun shareLogFile() {
        val shareIntent = diagLogger.createShareIntent()
        if (shareIntent != null) {
            startActivity(Intent.createChooser(shareIntent, getString(R.string.share_log_title)))
        } else {
            Toast.makeText(this, getString(R.string.toast_log_saved, diagLogger.displayPath), Toast.LENGTH_LONG).show()
        }
    }

    private fun resetDfuHint() {
        tvDfuHint.text = getString(
            if (isA10A11Dfu) R.string.dfu_hint_a10_a11 else R.string.dfu_hint_a7_a9
        )
        tvDfuHint.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
    }

    private fun localizedModeTitle(mode: AppleUsbDetector.DeviceMode): String = when (mode) {
        AppleUsbDetector.DeviceMode.DISCONNECTED -> getString(R.string.mode_disconnected)
        AppleUsbDetector.DeviceMode.DFU -> getString(R.string.mode_dfu)
        AppleUsbDetector.DeviceMode.PWNDFU -> getString(R.string.mode_pwndfu)
        AppleUsbDetector.DeviceMode.RECOVERY -> getString(R.string.mode_recovery)
        AppleUsbDetector.DeviceMode.NORMAL -> getString(R.string.mode_normal)
        AppleUsbDetector.DeviceMode.PONGO -> getString(R.string.mode_pongo)
        AppleUsbDetector.DeviceMode.WTF -> getString(R.string.mode_wtf)
    }

    private fun checkRootAndUsb(logInit: Boolean) {
        lifecycleScope.launch {
            hasRoot = RootShell.isRootAvailable()
            if (hasRoot) {
                tvRootBadge.text = getString(R.string.root_ok)
                tvRootBadge.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_green))
                if (logInit) {
                    appendLogRes(R.string.log_root_ok, LogType.SUCCESS)
                    val envSnapshot = AppleUsbDetector.collectEnvSnapshot()
                    diagLogger.logBlock("ENV", "System & USB environment", envSnapshot)
                }
            } else {
                tvRootBadge.text = getString(R.string.root_missing)
                tvRootBadge.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_red))
                if (logInit) {
                    appendLogRes(R.string.log_root_fail, LogType.ERROR)
                }
            }
            refreshUsbState(logChangeToUi = logInit)
        }
    }

    private fun startUsbPolling() {
        usbPollJob?.cancel()
        usbPollJob = lifecycleScope.launch {
            var idleTick = 0
            while (isActive) {
                val isIdleDisconnected = !currentDevice.isConnected &&
                    !waitingForDfuToLaunch &&
                    dfuTimerJob?.isActive != true
                val allowRootFallback = if (isIdleDisconnected) {
                    (idleTick++ % 3 == 0)
                } else {
                    idleTick = 0
                    true
                }
                refreshUsbState(
                    logChangeToUi = !runner.isRunning,
                    allowRootFallbackOverride = allowRootFallback
                )
                val pollDelayMs = if (waitingForDfuToLaunch || dfuTimerJob?.isActive == true) 400L else 1000L
                delay(pollDelayMs)
            }
        }
    }

    private fun isLegacyHomeButtonPwnTool(type: BinaryManager.ToolType): Boolean =
        type == BinaryManager.ToolType.PRIMEPWN ||
            type == BinaryManager.ToolType.A6BARKING ||
            type == BinaryManager.ToolType.A6MEOWING

    private fun isPwnOnlyMode(type: BinaryManager.ToolType): Boolean = when (type) {
        BinaryManager.ToolType.GASTER -> !cbFlagGasterReset.isChecked
        BinaryManager.ToolType.PRIMEPWN,
        BinaryManager.ToolType.A6BARKING,
        BinaryManager.ToolType.A6MEOWING -> true
        BinaryManager.ToolType.CHECKRA1N,
        BinaryManager.ToolType.PALERA1N -> false
    }

    private fun needsDfuBeforeLaunch(type: BinaryManager.ToolType): Boolean =
        type == BinaryManager.ToolType.GASTER || isLegacyHomeButtonPwnTool(type)

    private fun needsPrecreatedUsbNodes(type: BinaryManager.ToolType): Boolean =
        type == BinaryManager.ToolType.CHECKRA1N ||
            type == BinaryManager.ToolType.PALERA1N ||
            type == BinaryManager.ToolType.GASTER

    private fun updateUsbStatusView(detected: AppleUsbDetector.DetectedDevice): String {
        val colorRes = when (detected.mode) {
            AppleUsbDetector.DeviceMode.DFU,
            AppleUsbDetector.DeviceMode.PWNDFU,
            AppleUsbDetector.DeviceMode.PONGO -> R.color.accent_green
            AppleUsbDetector.DeviceMode.RECOVERY,
            AppleUsbDetector.DeviceMode.NORMAL,
            AppleUsbDetector.DeviceMode.WTF -> R.color.accent_amber
            AppleUsbDetector.DeviceMode.DISCONNECTED -> R.color.text_secondary
        }

        val modeTitle = localizedModeTitle(detected.mode)
        val label = when (detected.mode) {
            AppleUsbDetector.DeviceMode.DFU -> getString(R.string.usb_dfu_ready, detected.hexPid)
            AppleUsbDetector.DeviceMode.PWNDFU -> getString(R.string.usb_pwndfu_ready, detected.hexPid, detected.pwndTag ?: "PWND")
            AppleUsbDetector.DeviceMode.PONGO -> getString(R.string.usb_pongo, detected.hexPid)
            AppleUsbDetector.DeviceMode.DISCONNECTED -> getString(R.string.usb_waiting_dfu)
            else -> getString(R.string.usb_need_dfu, modeTitle, detected.hexPid)
        }

        tvUsbStatus.text = label
        tvUsbStatus.setTextColor(ContextCompat.getColor(this, colorRes))
        return modeTitle
    }

    private suspend fun refreshUsbState(
        logChangeToUi: Boolean,
        preferSysfs: Boolean = false,
        allowRootFallbackOverride: Boolean = true
    ) {
        val prevMode = currentDevice.mode
        val prevPath = currentDevice.devicePath
        val detected = AppleUsbDetector.detect(
            context = this,
            allowRootFallback = hasRoot && !runner.isRunning && allowRootFallbackOverride,
            preferSysfs = preferSysfs
        )
        currentDevice = detected
        if (detected.devicePath != null) {
            AppleUsbDetector.rememberDevicePath(detected.devicePath)
        }

        val modeTitle = updateUsbStatusView(detected)

        // Автопереключение типа DFU-таймера по CPID устройства (Recovery / DFU / pwnDFU / PongoOS)
        val detectedIsA10A11 = detected.isA10A11Chip
        if (detectedIsA10A11 != null && detectedIsA10A11 != isA10A11Dfu && dfuTimerJob?.isActive != true) {
            isA10A11Dfu = detectedIsA10A11
            btnDfuChip.text = if (isA10A11Dfu) "A10–A11" else "A7–A9"
            resetDfuHint()
            diagLogger.log("USB_CHIP", "Auto-switched DFU timer to ${btnDfuChip.text} (chip=${detected.chipName}, cpid=${detected.cpidHex})")
        }

        if (detected.isAnyDfu) {
            if (dfuTimerJob?.isActive == true) {
                dfuTimerJob?.cancel()
                btnDfuTimer.text = getString(R.string.btn_timer)
                tvDfuHint.text = getString(R.string.dfu_detected_hint)
                tvDfuHint.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
                appendLogRes(R.string.log_dfu_entered, LogType.SUCCESS, detected.hexPid)
            }
            if (waitingForDfuToLaunch && !runner.isRunning) {
                waitingForDfuToLaunch = false
                if (isPwnOnlyMode(currentToolType) && detected.mode == AppleUsbDetector.DeviceMode.PWNDFU) {
                    appendLogRes(R.string.log_gaster_already_pwndfu, LogType.SUCCESS, detected.pwndTag ?: "PWND")
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    setRunningUi(false)
                } else {
                    appendLogRes(R.string.log_dfu_detected_launch, LogType.SUCCESS, currentToolType.displayName)
                    startJailbreak(autoRestartAttempt = 0)
                }
            }
        } else if (waitingForDfuToLaunch && !runner.isRunning && dfuTimerJob?.isActive != true &&
            (detected.mode == AppleUsbDetector.DeviceMode.NORMAL ||
                detected.mode == AppleUsbDetector.DeviceMode.RECOVERY)
        ) {
            // Если во время ожидания DFU подключили устройство в Normal/Recovery — сразу запускаем таймер
            val fromNormal = detected.mode == AppleUsbDetector.DeviceMode.NORMAL
            appendLogRes(R.string.log_dfu_wait_launch, LogType.WARN, modeTitle)
            startDfuTimer(autoTriggered = true, fromNormalMode = fromNormal)
        }

        if (runner.isRunning &&
            (currentToolType == BinaryManager.ToolType.CHECKRA1N || currentToolType == BinaryManager.ToolType.PALERA1N) &&
            detected.mode == AppleUsbDetector.DeviceMode.PONGO &&
            !reachedBootStage &&
            !launchedDirectlyFromPongo &&
            currentAutoRestartAttempt == 0
        ) {
            schedulePongoAutoBoot()
        }

        // Автовывод из Recovery (palera1n -n), если устройство попало в Recovery после rootful-попытки
        if (!runner.isRunning && jailbreakJob?.isActive != true && !waitingForDfuToLaunch) {
            if (detected.mode == AppleUsbDetector.DeviceMode.NORMAL) {
                pendingRootfulRecoveryExit = false
            } else if (pendingRootfulRecoveryExit &&
                !isAutoExitingRecovery &&
                dfuTimerJob?.isActive != true &&
                hasRoot &&
                currentToolType == BinaryManager.ToolType.PALERA1N &&
                detected.mode == AppleUsbDetector.DeviceMode.RECOVERY
            ) {
                pendingRootfulRecoveryExit = false
                triggerAutoExitRecovery()
            }
        }

        val stateChanged = prevMode != detected.mode || prevPath != detected.devicePath
        if (stateChanged) {
            diagLogger.log(
                "USB_STATE",
                "mode=${detected.mode} pid=${detected.hexPid} path=${detected.devicePath} ifaces=${detected.interfaceCount} name=${detected.productName} chip=${detected.chipName} cpid=${detected.cpidHex} pwnd=${detected.pwndTag} src=${detected.source}"
            )
        }

        if (logChangeToUi && (stateChanged || prevMode != detected.mode)) {
            if (detected.isConnected) {
                val extraParts = listOfNotNull(detected.productName, detected.pwndTag)
                val extra = if (extraParts.isNotEmpty()) " [${extraParts.joinToString(" · ")}]" else ""
                appendLogRaw(
                    "[USB] $modeTitle (${detected.hexPid})$extra",
                    if (detected.isAnyDfu || detected.mode == AppleUsbDetector.DeviceMode.PONGO) LogType.SUCCESS else LogType.WARN,
                    writeToFile = false
                )
            } else if (prevMode != AppleUsbDetector.DeviceMode.DISCONNECTED) {
                appendLogRes(R.string.log_usb_disconnected, LogType.NORMAL, writeToFile = false)
            }
        }
    }

    private fun schedulePongoAutoBoot() {
        if (pongoWatchdogJob?.isActive == true) return
        pongoWatchdogJob = lifecycleScope.launch {
            diagLogger.log("PONGO", "Detected PongoOS (${currentDevice.hexPid}) during run, waiting 2500ms for Booting...")
            delay(2500)
            if (runner.isRunning &&
                !reachedBootStage &&
                currentDevice.mode == AppleUsbDetector.DeviceMode.PONGO &&
                currentAutoRestartAttempt == 0
            ) {
                appendLogRes(R.string.log_pongo_restart, LogType.WARN, currentDevice.hexPid, currentToolType.displayName)
                lifecycleScope.launch {
                    runner.stop()
                    delay(250)
                    startJailbreak(autoRestartAttempt = 1)
                }
            }
        }
    }

    private fun refreshBinaryStatus() {
        val status = binaryManager.getStatus()
        currentToolType = status.toolType
        diagLogger.log("BIN", "source=${status.source} tool=${status.toolType} size=${status.sizeBytes}")

        when (status.source) {
            BinaryManager.BinarySource.CUSTOM -> {
                tvBinaryStatus.text = getString(R.string.bin_loaded, status.toolType.displayName)
                tvBinaryStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            }
            BinaryManager.BinarySource.BUNDLED -> {
                tvBinaryStatus.text = getString(R.string.bin_bundled, status.toolType.displayName)
                tvBinaryStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            }
            BinaryManager.BinarySource.NONE -> {
                tvBinaryStatus.text = getString(R.string.bin_missing)
                tvBinaryStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_red))
            }
        }

        val isGaster = status.isReady && status.toolType == BinaryManager.ToolType.GASTER
        val isLegacyPwn = status.isReady && isLegacyHomeButtonPwnTool(status.toolType)
        layoutCommonJbFlags.visibility = if (isGaster || isLegacyPwn) View.GONE else View.VISIBLE
        layoutPalera1nFlags.visibility = if (status.isReady && status.toolType == BinaryManager.ToolType.PALERA1N) {
            View.VISIBLE
        } else {
            View.GONE
        }
        layoutGasterFlags.visibility = if (isGaster) View.VISIBLE else View.GONE
        if (isLegacyPwn && isA10A11Dfu && dfuTimerJob?.isActive != true) {
            isA10A11Dfu = false
            btnDfuChip.text = "A7–A9"
            resetDfuHint()
        }

        btnUseBundled.visibility = if (status.hasBundled && status.source == BinaryManager.BinarySource.CUSTOM) {
            View.VISIBLE
        } else {
            View.GONE
        }

        updateCommandPreview()
    }

    private fun currentRunConfig(): Checkra1nRunner.RunConfig = Checkra1nRunner.RunConfig(
        toolType = currentToolType,
        verboseLogging = cbFlagVerboseLog.isChecked,
        verboseBoot = cbFlagVerboseBoot.isChecked,
        safeMode = cbFlagSafeMode.isChecked,
        forceRevert = cbFlagForceRevert.isChecked,
        palera1nRootful = cbFlagRootful.isChecked,
        palera1nCreateFakefs = cbFlagCreateFakefs.isChecked,
        palera1nPartialFakefs = cbFlagPartialFakefs.isChecked,
        gasterReset = cbFlagGasterReset.isChecked
    )

    private fun updateCommandPreview() {
        val args = Checkra1nRunner.buildArgs(currentRunConfig())
        tvCommandPreview.text = "CMD: ${currentToolType.displayName} ${args.joinToString(" ")}"
    }

    private fun showBinaryActionSheet() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_binary_sheet)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            attributes = attributes.apply {
                windowAnimations = android.R.style.Animation_InputMethod
            }
        }

        val status = binaryManager.getStatus()

        fun bindPresetRow(
            rowId: Int,
            badgeId: Int,
            preset: BinaryManager.PresetBinary
        ) {
            val row = dialog.findViewById<View>(rowId)
            val badge = dialog.findViewById<TextView>(badgeId)
            val isActive = status.activePreset == preset
            val isDownloaded = binaryManager.isPresetDownloaded(preset)

            when {
                isActive -> {
                    badge.text = getString(R.string.sheet_badge_active)
                    badge.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
                }
                isDownloaded -> {
                    badge.text = getString(R.string.sheet_badge_ready)
                    badge.setTextColor(ContextCompat.getColor(this, R.color.accent_blue))
                }
                else -> {
                    badge.text = getString(R.string.sheet_badge_download)
                    badge.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
                }
            }

            row.setOnClickListener {
                dialog.dismiss()
                if (isDownloaded) {
                    if (binaryManager.selectPreset(preset)) {
                        refreshBinaryStatus()
                        appendLogRes(R.string.log_switched_preset, LogType.SUCCESS, preset.displayTitle)
                    }
                } else {
                    downloadPresetBinary(preset)
                }
            }

            row.setOnLongClickListener {
                dialog.dismiss()
                downloadPresetBinary(preset)
                true
            }
        }

        bindPresetRow(R.id.itemPresetPrimepwn, R.id.tvBadgePrimepwn, BinaryManager.PresetBinary.PRIMEPWN)
        bindPresetRow(R.id.itemPresetA6Barking, R.id.tvBadgeA6Barking, BinaryManager.PresetBinary.A6BARKING)
        bindPresetRow(R.id.itemPresetGaster, R.id.tvBadgeGaster, BinaryManager.PresetBinary.GASTER)
        bindPresetRow(R.id.itemPresetCheckra1n, R.id.tvBadgeCheckra1n, BinaryManager.PresetBinary.CHECKRA1N)
        bindPresetRow(R.id.itemPresetPalera1n, R.id.tvBadgePalera1n, BinaryManager.PresetBinary.PALERA1N)

        dialog.findViewById<View>(R.id.itemPickLocalFile).setOnClickListener {
            dialog.dismiss()
            diagLogger.log("UI", "Click: Pick local binary file")
            showLocalImportWarningDialog()
        }

        dialog.findViewById<View>(R.id.btnSheetCancel).setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun downloadPresetBinary(preset: BinaryManager.PresetBinary) {
        if (isDownloadingBinary) return
        isDownloadingBinary = true
        btnPickBinary.isEnabled = false
        btnPickBinary.alpha = 0.5f
        btnPickBinary.text = getString(R.string.btn_downloading_pct, 0)
        appendLogRes(R.string.log_downloading_bin, LogType.INFO, preset.displayTitle)
        diagLogger.log("BIN_DL", "Start download preset=${preset.name} url=${preset.downloadUrl}")

        lifecycleScope.launch {
            try {
                val res = binaryManager.downloadPreset(
                    preset = preset,
                    onProgress = { pct ->
                        runOnUiThread {
                            if (isDownloadingBinary) {
                                btnPickBinary.text = getString(R.string.btn_downloading_pct, pct)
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
                btnPickBinary.isEnabled = true
                btnPickBinary.alpha = 1.0f
                btnPickBinary.text = getString(R.string.btn_pick_binary)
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

    private fun showA7MediaTekWarningDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.dlg_a7_mtk_title)
            .setMessage(R.string.dlg_a7_mtk_message)
            .setPositiveButton(R.string.btn_ok, null)
            .setNeutralButton(R.string.btn_try_anyway) { _, _ ->
                appendLogRaw("[APP] WARN: A7 on MTK, user override", LogType.WARN)
                startJailbreak(autoRestartAttempt = 0, ignoreA7MtkWarning = true)
            }
            .show()
    }

    private fun startJailbreak(autoRestartAttempt: Int, ignoreA7MtkWarning: Boolean = false) {
        if (autoRestartAttempt == 0 && (runner.isRunning || jailbreakJob?.isActive == true)) {
            appendLogRes(R.string.log_already_running, LogType.WARN)
            return
        }

        pongoWatchdogJob?.cancel()
        pongoStallCheckJob?.cancel()
        checkra1nBootStallJob?.cancel()
        palera1nPongoRetryJob?.cancel()
        pongoReplugJob?.cancel()
        gasterPostPatchWatchdogJob?.cancel()
        gasterStallWatchdogJob?.cancel()
        autoStopJob?.cancel()
        reachedBootStage = false
        checkra1nAllDone = false
        gasterSawAnyStage = false
        gasterReachedPatch = false
        gasterCompleted = false
        gasterRequiresReplug = false
        runDetectedCpid = currentDevice.cpidHex
        a7ReplugHintShown = false
        currentAutoRestartAttempt = autoRestartAttempt
        waitingForDfuToLaunch = false
        launchedDirectlyFromPongo = false
        usbTimeoutHintShown = false
        if (autoRestartAttempt == 0) {
            pendingRootfulRecoveryExit = false
        }

        // Блокируем кнопку сразу, до копирования бинарника и подготовки USB, чтобы исключить двойной клик
        setRunningUi(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val job = lifecycleScope.launch(start = CoroutineStart.LAZY) {
            var enteredDfuWait = false
            try {
                if (!hasRoot) {
                    hasRoot = RootShell.isRootAvailable()
                    if (!hasRoot) {
                        appendLogRes(R.string.log_root_fail, LogType.ERROR)
                        return@launch
                    }
                    tvRootBadge.text = getString(R.string.root_ok)
                    tvRootBadge.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_green))
                }

                if (autoRestartAttempt == 0) {
                    refreshUsbState(logChangeToUi = false, preferSysfs = true)
                    runDetectedCpid = currentDevice.cpidHex ?: runDetectedCpid
                }

                if (autoRestartAttempt == 0 &&
                    !ignoreA7MtkWarning &&
                    AppleUsbDetector.isMediaTekHost &&
                    isA7Cpid(currentDevice.cpidHex)
                ) {
                    diagLogger.log("WARN", "Blocked start: A7 (cpid=${currentDevice.cpidHex}) on MediaTek host")
                    showA7MediaTekWarningDialog()
                    return@launch
                }

                val (execPath, prepMsg) = binaryManager.prepareForExecution()
                if (execPath == null) {
                    appendLogRes(R.string.log_bin_missing, LogType.ERROR)
                    diagLogger.log("ERR", prepMsg)
                    return@launch
                }
                if (autoRestartAttempt == 0) {
                    appendLogRes(R.string.log_bin_ready, LogType.INFO, currentToolType.displayName)
                }

                if (autoRestartAttempt == 0 &&
                    (currentDevice.mode == AppleUsbDetector.DeviceMode.NORMAL ||
                        currentDevice.mode == AppleUsbDetector.DeviceMode.RECOVERY)
                ) {
                    val fromNormal = currentDevice.mode == AppleUsbDetector.DeviceMode.NORMAL
                    waitingForDfuToLaunch = true
                    enteredDfuWait = true
                    setRunningUi(true, waitingDfu = true)
                    appendLogRaw("----------------------------------------", LogType.NORMAL)
                    appendLogRes(R.string.log_dfu_wait_launch, LogType.WARN, localizedModeTitle(currentDevice.mode))
                    startDfuTimer(autoTriggered = true, fromNormalMode = fromNormal)
                    return@launch
                }

                // Если устройство уже в pwnDFU и выбран pwn-only режим (gaster pwn / a6barking / a6meowing / primepwn) — пропускаем
                if (autoRestartAttempt == 0 &&
                    isPwnOnlyMode(currentToolType) &&
                    currentDevice.mode == AppleUsbDetector.DeviceMode.PWNDFU
                ) {
                    appendLogRaw("----------------------------------------", LogType.NORMAL)
                    appendLogRes(R.string.log_gaster_already_pwndfu, LogType.SUCCESS, currentDevice.pwndTag ?: "PWND")
                    return@launch
                }

                // libusb-утилиты (primepwn / a6barking / a6meowing / gaster) не видят горячее подключение после старта — ждём DFU в приложении
                if (autoRestartAttempt == 0 &&
                    needsDfuBeforeLaunch(currentToolType) &&
                    !currentDevice.isAnyDfu
                ) {
                    waitingForDfuToLaunch = true
                    enteredDfuWait = true
                    setRunningUi(true, waitingDfu = true)
                    appendLogRaw("----------------------------------------", LogType.NORMAL)
                    appendLogRes(R.string.log_gaster_wait_dfu, LogType.WARN, currentToolType.displayName)
                    return@launch
                }

                val (tmpOk, tmpReport) = RootShell.ensureTmpDir()
                diagLogger.log("ENV_TMP", tmpReport)
                if (!tmpOk && currentToolType == BinaryManager.ToolType.PALERA1N) {
                    appendLogRes(R.string.log_tmp_warn, LogType.WARN, tmpReport)
                }

                val runConfig = currentRunConfig()
                if (currentToolType == BinaryManager.ToolType.PALERA1N && runConfig.palera1nRootful) {
                    pendingRootfulRecoveryExit = true
                }
                val args = Checkra1nRunner.buildArgs(runConfig)
                appendLogRaw("----------------------------------------", LogType.NORMAL)
                appendLogRaw(
                    "[RUN] ${currentToolType.displayName} ${args.joinToString(" ")} (attempt=$autoRestartAttempt, usb=${currentDevice.mode}/${currentDevice.hexPid})",
                    LogType.INFO
                )

                val launchedFromPongo = currentDevice.mode == AppleUsbDetector.DeviceMode.PONGO &&
                    currentToolType == BinaryManager.ToolType.PALERA1N
                launchedDirectlyFromPongo = launchedFromPongo
                if (autoRestartAttempt == 0 &&
                    currentDevice.mode == AppleUsbDetector.DeviceMode.PONGO &&
                    (currentToolType == BinaryManager.ToolType.PALERA1N || currentToolType == BinaryManager.ToolType.CHECKRA1N)
                ) {
                    appendLogRes(R.string.log_pongo_direct_launch, LogType.SUCCESS, currentDevice.hexPid, currentToolType.displayName)
                } else if (autoRestartAttempt == 0 &&
                    currentToolType == BinaryManager.ToolType.PALERA1N &&
                    currentDevice.mode == AppleUsbDetector.DeviceMode.PWNDFU
                ) {
                    appendLogRes(R.string.log_palera1n_pwndfu_warn, LogType.WARN, currentDevice.pwndTag ?: "PWND")
                } else if (autoRestartAttempt == 0 &&
                    !currentDevice.isAnyDfu &&
                    currentDevice.mode != AppleUsbDetector.DeviceMode.PONGO
                ) {
                    appendLogRes(R.string.log_waiting_dfu_generic, LogType.WARN)
                }

                if (hasRoot) {
                    val powerReport = AppleUsbDetector.disableUsbAutosuspend()
                    diagLogger.log("USB_POWER", powerReport)
                }

                if (needsPrecreatedUsbNodes(currentToolType)) {
                    val (nodes, precreateReport) = AppleUsbDetector.precreateNextUsbNodes(currentDevice.devicePath)
                    activePrecreatedNodes.addAll(nodes)
                    diagLogger.log("USB_PREMKNOD", precreateReport)
                }

                if (launchedFromPongo && hasRoot) {
                    pongoReplugJob?.cancel()
                    pongoReplugJob = lifecycleScope.launch {
                        delay(650)
                        if (runner.isRunning && !reachedBootStage && currentToolType == BinaryManager.ToolType.PALERA1N) {
                            appendLogRes(R.string.log_pongo_replug, LogType.INFO, currentToolType.displayName)
                            val ok = AppleUsbDetector.triggerAppleUsbHotplug()
                            diagLogger.log("PONGO", "Synthetic uevent (remove->add) result=$ok")
                            delay(3000)
                            if (runner.isRunning && !reachedBootStage && currentToolType == BinaryManager.ToolType.PALERA1N) {
                                appendLogRes(R.string.log_pongo_replug_manual_hint, LogType.WARN)
                            }
                        }
                    }
                }

                val exitCode = runner.run(execPath, args) { line ->
                    handleToolOutputLine(line)
                }

                val finishType = if (exitCode == 0) LogType.SUCCESS else LogType.WARN
                appendLogRes(R.string.log_process_finished, finishType, exitCode)
                refreshUsbState(logChangeToUi = false, preferSysfs = true)
            } finally {
                if (!enteredDfuWait) {
                    pongoWatchdogJob?.cancel()
                    pongoStallCheckJob?.cancel()
                    checkra1nBootStallJob?.cancel()
                    palera1nPongoRetryJob?.cancel()
                    pongoReplugJob?.cancel()
                    gasterPostPatchWatchdogJob?.cancel()
                    gasterStallWatchdogJob?.cancel()
                    autoStopJob?.cancel()
                    val nodesToClean = synchronized(activePrecreatedNodes) {
                        val copy = activePrecreatedNodes.toList()
                        activePrecreatedNodes.clear()
                        copy
                    }
                    if (nodesToClean.isNotEmpty()) {
                        AppleUsbDetector.cleanupPrecreatedUsbNodes(nodesToClean)
                    }
                    if (jailbreakJob == coroutineContext[Job]) {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        setRunningUi(false)
                    }
                }
            }
        }
        jailbreakJob = job
        job.start()
    }

    private fun isA7Cpid(cpid: String?): Boolean =
        cpid.equals("8960", ignoreCase = true) || cpid.equals("8965", ignoreCase = true)

    /**
     * Отличает отладочный вывод LIBUSB_DEBUG=4 (пишется только в txt-лог) от обычных строк утилиты.
     */
    private fun isLibusbDebugLine(line: String): Boolean {
        val trimmed = line.trimStart()
        return trimmed.startsWith("[timestamp]") ||
            trimmed.contains("] libusb: ") ||
            trimmed.startsWith("libusb: debug") ||
            trimmed.startsWith("libusb: info") ||
            trimmed.startsWith("libusb: warning") ||
            trimmed.startsWith("libusb: error") ||
            (trimmed.length >= 60 && trimmed.all { it == '-' })
    }

    private fun handleToolOutputLine(line: String) {
        if (isLibusbDebugLine(line)) {
            diagLogger.log("LIBUSB", line)
            return
        }

        val lower = line.lowercase(Locale.US)

        if (runDetectedCpid == null) {
            if (lower.contains("8960")) runDetectedCpid = "8960"
            else if (lower.contains("8965")) runDetectedCpid = "8965"
        }

        // На Apple A7 (8960/8965) checkra1n останавливается на "Right before trigger" и ждёт переподключения кабеля
        if (!a7ReplugHintShown &&
            lower.contains("right before trigger") &&
            (isA7Cpid(currentDevice.cpidHex) || isA7Cpid(runDetectedCpid))
        ) {
            a7ReplugHintShown = true
            runOnUiThread {
                repeat(3) {
                    appendLogRes(R.string.log_a7_replug_now, LogType.WARN)
                }
            }
        }
        val isRealBootStage = if (currentToolType == BinaryManager.ToolType.PALERA1N) {
            lower.contains("booting kernel") ||
                lower.contains("executing pongoos command: 'bootx'") ||
                lower.contains("all done") ||
                lower.contains("booted")
        } else {
            lower.contains("booting") || lower.contains("download mode") || lower.contains("all done") ||
                lower.contains("booted")
        }
        if (isRealBootStage) {
            val wasBooted = reachedBootStage
            reachedBootStage = true
            pongoWatchdogJob?.cancel()
            palera1nPongoRetryJob?.cancel()
            if (!wasBooted && (lower.contains("booting") || lower.contains("booted"))) {
                runOnUiThread {
                    appendLogRes(R.string.log_booting, LogType.SUCCESS)
                }
            }
        }

        if (currentToolType == BinaryManager.ToolType.GASTER) {
            if (lower.contains("unplug and replug")) {
                gasterRequiresReplug = true
                gasterPostPatchWatchdogJob?.cancel()
                gasterStallWatchdogJob?.cancel()
                runOnUiThread {
                    appendLogRes(R.string.log_gaster_replug_required, LogType.WARN)
                }
            }
            if (lower.contains("found the usb handle")) {
                gasterStallWatchdogJob?.cancel()
            }
            if (lower.contains("stage:")) {
                gasterSawAnyStage = true
            }
            if (lower.contains("stage: patch")) {
                gasterReachedPatch = true
                gasterStallWatchdogJob?.cancel()
            }
            if (lower.contains("now you can boot") || lower.contains("pwnd:[")) {
                gasterCompleted = true
                gasterRequiresReplug = false
                gasterPostPatchWatchdogJob?.cancel()
                gasterStallWatchdogJob?.cancel()
            }
            if (gasterReachedPatch &&
                !gasterCompleted &&
                !gasterRequiresReplug &&
                (lower.contains("waiting for the usb handle") || lower.contains("ret: true"))
            ) {
                scheduleGasterPostPatchRestart()
            } else if (!gasterReachedPatch &&
                !gasterCompleted &&
                !gasterRequiresReplug &&
                gasterSawAnyStage &&
                currentAutoRestartAttempt < 3 &&
                lower.contains("waiting for the usb handle")
            ) {
                scheduleGasterStallRetry()
            }
        }

        if (currentToolType == BinaryManager.ToolType.CHECKRA1N) {
            if (lower.contains("all done") || lower.contains("ra1nmux: disconnected")) {
                checkra1nAllDone = true
                checkra1nBootStallJob?.cancel()
            } else if (!checkra1nAllDone && (lower.contains("booting...") || lower.contains("setting bootargs"))) {
                scheduleCheckra1nBootStallSnapshot()
            }
        }

        if (currentToolType == BinaryManager.ToolType.PALERA1N) {
            if (lower.contains("booting pongoos")) {
                schedulePongoStallCheck()
            } else if (lower.contains("found pongoos") || lower.contains("booting kernel")) {
                pongoStallCheckJob?.cancel()
                palera1nPongoRetryJob?.cancel()
                pongoReplugJob?.cancel()
            } else if (lower.contains("libusb_detach_kernel_driver") || lower.contains("libusb_error_other")) {
                schedulePalera1nPongoRecoveryRestart(line)
            }
        }

        if (lower.contains("all done") || lower.contains("ra1nmux: disconnected") ||
            (currentToolType == BinaryManager.ToolType.PALERA1N && (lower.contains("booted") || lower.contains("finished")))
        ) {
            scheduleAutoStop()
        }

        diagLogger.log(currentToolType.displayName.uppercase(Locale.US), line)

        if (lower.contains("error code:") || lower.contains("timed out") ||
            lower.contains("status_exploit_timeout") || lower.contains("libusb_error_") ||
            lower.contains("failed to re-connect") || lower.contains("failed to enter pwned dfu")
        ) {
            val now = System.currentTimeMillis()
            if (now - lastErrorSnapshotMs > 6000L) {
                lastErrorSnapshotMs = now
                lifecycleScope.launch {
                    val snap = AppleUsbDetector.collectUsbErrorSnapshot()
                    diagLogger.logBlock("DIAG_ERR", "Snapshot after: $line", snap)
                    if (!usbTimeoutHintShown &&
                        snap.contains("USBDEVFS_CONTROL failed", ignoreCase = true) &&
                        snap.contains("ret -110")
                    ) {
                        usbTimeoutHintShown = true
                        appendLogRes(R.string.log_usb_timeout_110_hint, LogType.WARN)
                    }
                }
            }
        }

        runOnUiThread {
            appendLogRaw(line, classifyToolLine(line), writeToFile = false)
        }
    }

    private fun scheduleCheckra1nBootStallSnapshot() {
        if (checkra1nBootStallJob?.isActive == true) return
        checkra1nBootStallJob = lifecycleScope.launch {
            delay(15_000)
            if (runner.isRunning && currentToolType == BinaryManager.ToolType.CHECKRA1N && !checkra1nAllDone) {
                val snap = AppleUsbDetector.collectUsbErrorSnapshot()
                diagLogger.logBlock("DIAG_BOOT_STALL", "checkra1n: no All Done after 15s", snap)
                val detected = AppleUsbDetector.detect(this@MainActivity, allowRootFallback = hasRoot, preferSysfs = true)
                diagLogger.log(
                    "USB_STATE",
                    "boot_stall: mode=${detected.mode} pid=${detected.hexPid} path=${detected.devicePath} ifaces=${detected.interfaceCount} name=${detected.productName} chip=${detected.chipName} cpid=${detected.cpidHex} pwnd=${detected.pwndTag} src=${detected.source}"
                )
            }
        }
    }

    private fun schedulePongoStallCheck() {
        pongoStallCheckJob?.cancel()
        pongoStallCheckJob = lifecycleScope.launch {
            delay(12_000)
            if (runner.isRunning && currentToolType == BinaryManager.ToolType.PALERA1N && !reachedBootStage) {
                val snap = AppleUsbDetector.collectUsbErrorSnapshot()
                diagLogger.logBlock("DIAG_PONGO_STALL", "No PongoOS after 12s", snap)
                var detected = AppleUsbDetector.detect(this@MainActivity, allowRootFallback = hasRoot, preferSysfs = true)
                if (!detected.isConnected) {
                    // Устройство могло быть в середине USB-реконнекта — перепроверяем через 1.5с
                    delay(1500)
                    detected = AppleUsbDetector.detect(this@MainActivity, allowRootFallback = hasRoot, preferSysfs = true)
                }
                currentDevice = detected
                if (detected.devicePath != null) {
                    AppleUsbDetector.rememberDevicePath(detected.devicePath)
                }
                updateUsbStatusView(detected)
                diagLogger.log(
                    "USB_STATE",
                    "mode=${detected.mode} pid=${detected.hexPid} path=${detected.devicePath} ifaces=${detected.interfaceCount} name=${detected.productName} chip=${detected.chipName} cpid=${detected.cpidHex} pwnd=${detected.pwndTag} src=${detected.source}"
                )

                when (detected.mode) {
                    AppleUsbDetector.DeviceMode.PONGO -> {
                        if (currentAutoRestartAttempt < 2) {
                            appendLogRes(R.string.log_pongo_restart, LogType.WARN, detected.hexPid, currentToolType.displayName)
                            lifecycleScope.launch {
                                runner.stop()
                                delay(400)
                                startJailbreak(autoRestartAttempt = currentAutoRestartAttempt + 1)
                            }
                        }
                    }
                    AppleUsbDetector.DeviceMode.RECOVERY -> {
                        appendLogRes(R.string.log_pongo_fallback_recovery, LogType.WARN)
                        // Останавливаем зависший palera1n, чтобы UI сразу отразил Recovery и освободил USB
                        lifecycleScope.launch {
                            runner.stop()
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun schedulePalera1nPongoRecoveryRestart(errorLine: String) {
        if (palera1nPongoRetryJob?.isActive == true || currentAutoRestartAttempt >= 2) return
        val nextAttempt = currentAutoRestartAttempt + 1
        palera1nPongoRetryJob = lifecycleScope.launch {
            diagLogger.log("PONGO", "palera1n USB error ($errorLine), scheduling PongoOS recovery restart $nextAttempt/2")
            delay(700)
            if (!runner.isRunning || reachedBootStage || currentToolType != BinaryManager.ToolType.PALERA1N) {
                return@launch
            }
            appendLogRes(R.string.log_pongo_libusb_retry, LogType.WARN, nextAttempt, 2)
            lifecycleScope.launch {
                pongoStallCheckJob?.cancel()
                runner.stop()
                // Ждём возврата PongoOS USB Device в sysfs (до 4 сек), приоритет sysfs —
                // UsbManager на части устройств (например, MediaTek MUSB) держит старый DFU PID
                var pongoFound = false
                val deadline = System.currentTimeMillis() + 4000L
                while (System.currentTimeMillis() < deadline) {
                    delay(400)
                    val detected = AppleUsbDetector.detect(
                        context = this@MainActivity,
                        allowRootFallback = hasRoot,
                        preferSysfs = true
                    )
                    currentDevice = detected
                    if (detected.devicePath != null) {
                        AppleUsbDetector.rememberDevicePath(detected.devicePath)
                    }
                    updateUsbStatusView(detected)
                    if (detected.mode == AppleUsbDetector.DeviceMode.PONGO) {
                        pongoFound = true
                        diagLogger.log(
                            "PONGO",
                            "PongoOS ready for recovery restart $nextAttempt/2: pid=${detected.hexPid} path=${detected.devicePath} src=${detected.source}"
                        )
                        break
                    }
                }
                if (pongoFound) {
                    startJailbreak(autoRestartAttempt = nextAttempt)
                } else {
                    diagLogger.log(
                        "PONGO",
                        "PongoOS not found within 4s after stop (last: mode=${currentDevice.mode} pid=${currentDevice.hexPid} path=${currentDevice.devicePath} src=${currentDevice.source})"
                    )
                }
            }
        }
    }

    private fun scheduleGasterPostPatchRestart() {
        if (gasterPostPatchWatchdogJob?.isActive == true) return
        gasterPostPatchWatchdogJob = lifecycleScope.launch {
            diagLogger.log("GASTER", "PATCH done, waiting 1500ms for post-patch USB handle...")
            delay(1500)
            if (runner.isRunning &&
                !gasterCompleted &&
                !gasterRequiresReplug &&
                currentToolType == BinaryManager.ToolType.GASTER
            ) {
                appendLogRes(R.string.log_gaster_post_patch_restart, LogType.WARN)
                lifecycleScope.launch {
                    runner.stop()
                    // Ждём возврата устройства на USB (до 5 сек) и проверяем pwnDFU через sysfs
                    val found = waitForAnyDfuDevice(maxWaitMs = 5000L)
                    if (found && currentDevice.mode == AppleUsbDetector.DeviceMode.PWNDFU) {
                        gasterCompleted = true
                        appendLogRes(
                            R.string.log_gaster_pwndfu_success,
                            LogType.SUCCESS,
                            currentDevice.pwndTag ?: "PWND"
                        )
                    } else if (found && currentDevice.mode == AppleUsbDetector.DeviceMode.DFU && currentAutoRestartAttempt < 2) {
                        startJailbreak(autoRestartAttempt = currentAutoRestartAttempt + 1)
                    }
                }
            }
        }
    }

    private fun scheduleGasterStallRetry() {
        if (gasterStallWatchdogJob?.isActive == true) return
        val nextAttempt = currentAutoRestartAttempt + 1
        gasterStallWatchdogJob = lifecycleScope.launch {
            delay(4500)
            if (runner.isRunning &&
                !gasterCompleted &&
                !gasterReachedPatch &&
                currentToolType == BinaryManager.ToolType.GASTER
            ) {
                diagLogger.log("GASTER", "Stalled on Waiting for USB handle (>4500ms), auto-retry $nextAttempt/3")
                appendLogRes(R.string.log_gaster_stall_retry, LogType.WARN, nextAttempt, 3)
                lifecycleScope.launch {
                    runner.stop()
                    val found = waitForAnyDfuDevice(maxWaitMs = 4000L)
                    if (found && currentDevice.mode == AppleUsbDetector.DeviceMode.PWNDFU) {
                        gasterCompleted = true
                        appendLogRes(
                            R.string.log_gaster_pwndfu_success,
                            LogType.SUCCESS,
                            currentDevice.pwndTag ?: "PWND"
                        )
                    } else if (found && currentDevice.mode == AppleUsbDetector.DeviceMode.DFU) {
                        startJailbreak(autoRestartAttempt = nextAttempt)
                    }
                }
            }
        }
    }

    private suspend fun waitForAnyDfuDevice(maxWaitMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            delay(300)
            refreshUsbState(logChangeToUi = false, preferSysfs = true)
            if (currentDevice.isAnyDfu) return true
        }
        return false
    }

    private fun scheduleAutoStop() {
        if (autoStopJob?.isActive == true) return
        autoStopJob = lifecycleScope.launch {
            delay(1500)
            if (runner.isRunning) {
                appendLogRes(R.string.log_autostop, LogType.SUCCESS)
                runner.stop()
            }
        }
    }

    private fun triggerAutoExitRecovery() {
        if (isAutoExitingRecovery || runner.isRunning || jailbreakJob?.isActive == true) return
        isAutoExitingRecovery = true
        setRunningUi(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val job = lifecycleScope.launch(start = CoroutineStart.LAZY) {
            var timeoutJob: Job? = null
            try {
                appendLogRaw("----------------------------------------", LogType.NORMAL)
                appendLogRes(R.string.log_rootful_recovery_auto_exit, LogType.WARN)
                diagLogger.log(
                    "RECOVERY_EXIT",
                    "Auto-running palera1n -n after rootful attempt (usb=${currentDevice.mode}/${currentDevice.hexPid})"
                )

                val (execPath, prepMsg) = binaryManager.prepareForExecution()
                if (execPath == null) {
                    diagLogger.log("RECOVERY_EXIT", "prepareForExecution failed: $prepMsg")
                    return@launch
                }

                val (tmpOk, tmpReport) = RootShell.ensureTmpDir()
                diagLogger.log("ENV_TMP", tmpReport)
                if (!tmpOk) {
                    appendLogRes(R.string.log_tmp_warn, LogType.WARN, tmpReport)
                }

                val powerReport = AppleUsbDetector.disableUsbAutosuspend()
                diagLogger.log("USB_POWER", powerReport)

                val (nodes, precreateReport) = AppleUsbDetector.precreateNextUsbNodes(currentDevice.devicePath)
                activePrecreatedNodes.addAll(nodes)
                diagLogger.log("USB_PREMKNOD", precreateReport)

                appendLogRaw("[RUN] palera1n -n (auto exit recovery)", LogType.INFO)

                // Страховочный таймаут: если palera1n -n не вышел сам за 12с, принудительно останавливаем
                timeoutJob = lifecycleScope.launch {
                    delay(12_000)
                    if (runner.isRunning && isAutoExitingRecovery) {
                        diagLogger.log("RECOVERY_EXIT", "palera1n -n timed out after 12s, stopping")
                        runner.stop()
                    }
                }

                val exitCode = runner.run(execPath, listOf("-n")) { line ->
                    handleToolOutputLine(line)
                }
                timeoutJob.cancel()

                if (exitCode == 0) {
                    appendLogRes(R.string.log_rootful_recovery_exit_ok, LogType.SUCCESS)
                } else {
                    appendLogRes(R.string.log_rootful_recovery_exit_fail, LogType.WARN, exitCode)
                }
                refreshUsbState(logChangeToUi = false, preferSysfs = true)
            } finally {
                timeoutJob?.cancel()
                isAutoExitingRecovery = false
                val nodesToClean = synchronized(activePrecreatedNodes) {
                    val copy = activePrecreatedNodes.toList()
                    activePrecreatedNodes.clear()
                    copy
                }
                if (nodesToClean.isNotEmpty()) {
                    AppleUsbDetector.cleanupPrecreatedUsbNodes(nodesToClean)
                }
                if (jailbreakJob == coroutineContext[Job]) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    setRunningUi(false)
                }
            }
        }
        jailbreakJob = job
        job.start()
    }

    private fun stopJailbreak() {
        lifecycleScope.launch {
            val wasWaitingDfu = waitingForDfuToLaunch && !runner.isRunning
            waitingForDfuToLaunch = false
            val shouldResetUsb = !wasWaitingDfu && !reachedBootStage && currentDevice.isAnyDfu
            btnStart.isEnabled = false
            btnStart.alpha = 0.45f
            if (wasWaitingDfu) {
                appendLogRes(R.string.log_dfu_wait_cancelled, LogType.WARN)
            } else {
                appendLogRes(R.string.log_stopping, LogType.WARN, currentToolType.displayName)
            }
            pongoWatchdogJob?.cancel()
            pongoStallCheckJob?.cancel()
            checkra1nBootStallJob?.cancel()
            palera1nPongoRetryJob?.cancel()
            pongoReplugJob?.cancel()
            gasterPostPatchWatchdogJob?.cancel()
            gasterStallWatchdogJob?.cancel()
            autoStopJob?.cancel()
            if (dfuTimerJob?.isActive == true) {
                stopDfuTimer(logCancel = false)
            }
            runner.stop()
            jailbreakJob?.cancel()
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (!wasWaitingDfu) {
                appendLogRes(R.string.log_stopped, LogType.WARN)
            }

            if (shouldResetUsb && hasRoot) {
                appendLogRes(R.string.log_usb_reset, LogType.INFO)
                val ok = AppleUsbDetector.resetAppleUsb()
                diagLogger.log("USB_RESET", "resetAppleUsb result=$ok")
                delay(400)
            }
            setRunningUi(false)
            refreshUsbState(logChangeToUi = true, preferSysfs = true)
        }
    }

    private fun startDfuTimer(
        autoTriggered: Boolean,
        fromNormalMode: Boolean = (currentDevice.mode == AppleUsbDetector.DeviceMode.NORMAL)
    ) {
        dfuTimerJob?.cancel()

        val holdBoth = if (isA10A11Dfu) "VOL DOWN + POWER" else "HOME + POWER"
        val holdSingle = if (isA10A11Dfu) "VOL DOWN" else "HOME"
        val step1Seconds = if (fromNormalMode) 10 else 8
        val chipLabel = if (isA10A11Dfu) "A10–A11" else "A7–A9"

        btnDfuTimer.text = getString(R.string.btn_cancel)
        dfuTimerJob = lifecycleScope.launch {
            if (!autoTriggered) {
                appendLogRes(R.string.log_dfu_timer_manual, LogType.INFO, chipLabel, step1Seconds)
            }

            tvDfuHint.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            appendLogRes(R.string.log_dfu_prep_start, LogType.INFO, holdBoth)
            for (sec in 3 downTo 1) {
                tvDfuHint.text = getString(R.string.dfu_prep_hint, holdBoth, sec)
                appendLogRes(R.string.log_dfu_prep_tick, LogType.INFO, sec)
                delay(1000)
            }

            tvDfuHint.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_amber))
            appendLogRes(R.string.log_dfu_step1_start, LogType.WARN, holdBoth, step1Seconds)
            for (sec in step1Seconds downTo 1) {
                tvDfuHint.text = getString(R.string.dfu_step1_hint, holdBoth, sec)
                appendLogRes(R.string.log_dfu_step1_tick, LogType.WARN, holdBoth, sec)
                delay(1000)
            }

            tvDfuHint.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_blue))
            appendLogRes(R.string.log_dfu_step2_start, LogType.INFO, holdSingle)
            for (sec in 10 downTo 1) {
                tvDfuHint.text = getString(R.string.dfu_step2_hint, holdSingle, sec)
                appendLogRes(R.string.log_dfu_step2_tick, LogType.INFO, holdSingle, sec)
                delay(1000)
            }

            tvDfuHint.text = getString(R.string.dfu_done_hint, holdSingle)
            tvDfuHint.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_green))
            appendLogRes(R.string.log_dfu_finish, LogType.SUCCESS, holdSingle)
            btnDfuTimer.text = getString(R.string.btn_timer)
            refreshUsbState(logChangeToUi = true)
        }
    }

    private fun stopDfuTimer(logCancel: Boolean) {
        dfuTimerJob?.cancel()
        btnDfuTimer.text = getString(R.string.btn_timer)
        resetDfuHint()
        if (logCancel) {
            appendLogRes(R.string.log_dfu_cancelled, LogType.NORMAL)
        }
    }

    private fun setRunningUi(running: Boolean, waitingDfu: Boolean = false) {
        btnStart.isEnabled = !running
        btnStart.alpha = if (running) 0.45f else 1.0f
        btnStart.text = when {
            waitingDfu -> getString(R.string.btn_waiting_dfu)
            running -> getString(R.string.btn_running)
            else -> getString(R.string.btn_start_jailbreak)
        }

        btnStop.isEnabled = running
        btnStop.alpha = if (running) 1.0f else 0.45f
    }

    private fun classifyToolLine(line: String): LogType {
        val lower = line.lowercase(Locale.US)
        return when {
            lower.contains("<!>") || lower.contains("error") || lower.contains("err:") ||
                lower.contains("failed") || lower.contains("fatal") || lower.contains("code: -") ||
                lower.contains("cannot open") || lower.contains("cannot read") ||
                lower.contains("cannot link") || lower.contains("no such file") ||
                lower.contains("text file busy") || lower.contains("permission denied") ||
                lower.contains("ret: false") || lower.contains("not supported") ||
                lower.contains("not a compatible") -> LogType.ERROR
            lower.contains("all done") || lower.contains("booting") || lower.contains("booted") ||
                lower.contains("pongo") || lower.contains("done") ||
                lower.contains("now you can boot") || lower.contains("pwnd:[") ||
                lower.contains("demote: success") ||
                lower.contains("found the usb handle") || lower.contains("ret: true") -> LogType.SUCCESS
            lower.contains("waiting") || lower.contains("trigger") ||
                lower.contains("warning") || lower.contains("dfu") ||
                lower.contains("stage:") || lower.contains("cpid:") ||
                lower.contains("unplug and replug") -> LogType.WARN
            else -> LogType.NORMAL
        }
    }

    private fun appendLogRes(@StringRes resId: Int, type: LogType, vararg args: Any, writeToFile: Boolean = true) {
        val text = if (args.isEmpty()) getString(resId) else getString(resId, *args)
        if (writeToFile) {
            diagLogger.log("UI_LOG", text)
        }
        val (entry, trimmed) = LogStore.addRes(resId, type, *args)
        appendEntryToView(entry, trimmed)
    }

    private fun appendLogRaw(message: String, type: LogType, writeToFile: Boolean = true) {
        if (writeToFile) {
            diagLogger.log("UI_LOG", message)
        }
        val (entry, trimmed) = LogStore.addRaw(message, type)
        appendEntryToView(entry, trimmed)
    }

    private fun isLogScrolledToBottom(): Boolean {
        val child = scrollLogs.getChildAt(0) ?: return true
        return (child.bottom - (scrollLogs.height + scrollLogs.scrollY)) <= 96
    }

    private fun scrollLogsToBottom() {
        scrollLogs.post {
            val child = scrollLogs.getChildAt(0) ?: return@post
            val targetY = (child.bottom - scrollLogs.height).coerceAtLeast(0)
            scrollLogs.scrollTo(0, targetY)
        }
    }

    private fun appendEntryToView(entry: LogStore.Entry, trimmed: Boolean) {
        val wasAtBottom = isLogScrolledToBottom()
        if (trimmed) {
            tvLogs.text = LogStore.render(this)
        } else {
            tvLogs.append(LogStore.renderEntry(this, entry))
        }
        if (wasAtBottom) {
            scrollLogsToBottom()
        }
    }

    private fun renderLogsToView() {
        tvLogs.text = LogStore.render(this)
        scrollLogsToBottom()
    }
}
