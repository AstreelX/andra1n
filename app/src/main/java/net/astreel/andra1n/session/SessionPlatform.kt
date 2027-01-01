package net.astreel.andra1n.session

import android.content.Context
import net.astreel.andra1n.core.AppleUsbDetector
import net.astreel.andra1n.core.BinaryManager
import net.astreel.andra1n.core.DetectedDevice
import net.astreel.andra1n.core.DiagnosticLogger
import net.astreel.andra1n.core.LogStore
import net.astreel.andra1n.core.RootShell

/**
 * Абстракция платформенных вызовов (USB, root, подготовка бинарника, диагностический лог),
 * позволяющая тестировать ExploitSessionController на JVM без Android-устройства.
 */
interface SessionPlatform {
    val isMediaTekHost: Boolean
    fun nowMs(): Long
    fun logDiag(tag: String, message: String)
    fun logDiagBlock(tag: String, header: String, body: String)
    suspend fun isRootAvailable(): Boolean
    fun isRootLikelyLost(): Boolean = false
    fun lastRootLaunchFailureReason(): String? = null
    suspend fun ensureTmpDir(): Pair<Boolean, String>
    suspend fun prepareBinary(): Pair<String?, String>
    suspend fun detectUsb(allowRootFallback: Boolean, preferSysfs: Boolean): DetectedDevice
    fun rememberDevicePath(devicePath: String?)
    suspend fun disableUsbAutosuspend(): String
    suspend fun precreateNextUsbNodes(devicePath: String?): Pair<List<String>, String>
    suspend fun cleanupPrecreatedUsbNodes(paths: List<String>)
    suspend fun resetAppleUsb(): Boolean
    suspend fun triggerAppleUsbHotplug(): Boolean
    suspend fun collectUsbErrorSnapshot(): String
    suspend fun startUsbBinder(): Boolean
    suspend fun stopUsbBinder(): Boolean
}

class AndroidSessionPlatform(
    private val appContext: Context,
    private val binaryManager: BinaryManager = BinaryManager(appContext),
    private val diagLogger: DiagnosticLogger = LogStore.ensureLogger(appContext)
) : SessionPlatform {

    override val isMediaTekHost: Boolean get() = AppleUsbDetector.isMediaTekHost
    override fun nowMs(): Long = System.currentTimeMillis()
    override fun logDiag(tag: String, message: String) = diagLogger.log(tag, message)
    override fun logDiagBlock(tag: String, header: String, body: String) = diagLogger.logBlock(tag, header, body)
    override suspend fun isRootAvailable(): Boolean = RootShell.isRootAvailable()
    override fun isRootLikelyLost(): Boolean = RootShell.isRootLikelyLost
    override fun lastRootLaunchFailureReason(): String? = RootShell.lastLaunchFailureReason
    override suspend fun ensureTmpDir(): Pair<Boolean, String> = RootShell.ensureTmpDir()
    override suspend fun prepareBinary(): Pair<String?, String> = binaryManager.prepareForExecution()

    override suspend fun detectUsb(allowRootFallback: Boolean, preferSysfs: Boolean): DetectedDevice =
        AppleUsbDetector.detect(appContext, allowRootFallback = allowRootFallback, preferSysfs = preferSysfs)

    override fun rememberDevicePath(devicePath: String?) = AppleUsbDetector.rememberDevicePath(devicePath)
    override suspend fun disableUsbAutosuspend(): String = AppleUsbDetector.disableUsbAutosuspend()
    override suspend fun precreateNextUsbNodes(devicePath: String?): Pair<List<String>, String> =
        AppleUsbDetector.precreateNextUsbNodes(devicePath)

    override suspend fun cleanupPrecreatedUsbNodes(paths: List<String>) =
        AppleUsbDetector.cleanupPrecreatedUsbNodes(paths)

    override suspend fun resetAppleUsb(): Boolean = AppleUsbDetector.resetAppleUsb()
    override suspend fun triggerAppleUsbHotplug(): Boolean = AppleUsbDetector.triggerAppleUsbHotplug()
    override suspend fun collectUsbErrorSnapshot(): String = AppleUsbDetector.collectUsbErrorSnapshot()
    override suspend fun startUsbBinder(): Boolean = AppleUsbDetector.startUsbBinder()
    override suspend fun stopUsbBinder(): Boolean = AppleUsbDetector.stopUsbBinder()
}
