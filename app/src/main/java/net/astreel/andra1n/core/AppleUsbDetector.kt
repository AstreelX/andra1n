package net.astreel.andra1n.core

import android.content.Context
import android.hardware.usb.UsbManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Определяет подключённое по OTG Apple-устройство и его текущий режим.
 * Сначала проверяет Android UsbManager (быстро и без root-вызова),
 * затем при необходимости делает fallback на /sys/bus/usb/devices через su.
 */
object AppleUsbDetector {

    const val APPLE_VID = AppleDeviceParser.APPLE_VID
    const val PID_DFU = AppleDeviceParser.PID_DFU
    const val PID_RECOVERY = AppleDeviceParser.PID_RECOVERY
    const val PID_WTF = AppleDeviceParser.PID_WTF
    const val PID_PONGO = AppleDeviceParser.PID_PONGO
    const val PID_PONGO_PALERA1N = AppleDeviceParser.PID_PONGO_PALERA1N

    @Volatile
    private var cachedSerialKey: String? = null

    @Volatile
    private var cachedSerialValue: String? = null

    // Кэшируем запрет SELinux на прямое чтение /sys/bus/usb/devices без root,
    // чтобы не плодить avc: denied в dmesg при каждом опросе USB.
    @Volatile
    private var sysfsDirectBlocked = false

    /**
     * Определяет, работает ли приложение на Android-хосте с SoC MediaTek (результат кэшируется).
     */
    val isMediaTekHost: Boolean by lazy {
        val hw = Build.HARDWARE.orEmpty().lowercase(Locale.US)
        val board = Build.BOARD.orEmpty().lowercase(Locale.US)
        val socMfr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MANUFACTURER.orEmpty().lowercase(Locale.US)
        } else {
            ""
        }
        val mtPrefixRegex = Regex("^mt\\d+")
        if (mtPrefixRegex.containsMatchIn(hw) ||
            hw.contains("mediatek") ||
            hw.contains("mtk") ||
            board.contains("mtk") ||
            board.contains("mediatek") ||
            mtPrefixRegex.containsMatchIn(board) ||
            socMfr.contains("mediatek")
        ) {
            return@lazy true
        }
        try {
            val cpuInfo = File("/proc/cpuinfo").takeIf { it.isFile && it.canRead() }
                ?.readText()
                ?.lowercase(Locale.US)
                .orEmpty()
            cpuInfo.contains("mediatek") || Regex("\\bmt\\d{4}").containsMatchIn(cpuInfo)
        } catch (_: Exception) {
            false
        }
    }

    fun clearSerialCache() {
        cachedSerialKey = null
        cachedSerialValue = null
    }

    private fun hasPwndSerial(serial: String?): Boolean = AppleDeviceParser.hasPwndSerial(serial)

    suspend fun detect(
        context: Context,
        allowRootFallback: Boolean,
        preferSysfs: Boolean = false
    ): DetectedDevice {
        if (preferSysfs) {
            clearSerialCache()
        }

        // При приоритете sysfs (после USB-реэнумерейта в PongoOS/pwnDFU кэш Android UsbManager
        // может ещё держать старый PID до физического переподключения) сначала читаем sysfs.
        if (preferSysfs) {
            val (directReadable, directDevice) = detectViaSysfsDirect()
            if (directDevice != null) {
                return enrichSerialIfNeeded(directDevice, allowRootFallback, useCache = false)
            }
            if (!directReadable && allowRootFallback) {
                val sysfsDevice = detectViaSysfs()
                if (sysfsDevice != null) return sysfsDevice
            }
        }

        // 1. Быстрая проверка через Android UsbManager (не требует root и не дёргает su)
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        val androidDevice = usbManager?.deviceList?.values?.firstOrNull { it.vendorId == APPLE_VID }
        if (androidDevice != null) {
            var serial: String? = null
            val needsSerial = androidDevice.productId == PID_DFU ||
                androidDevice.productId == PID_RECOVERY ||
                androidDevice.productId == PID_PONGO ||
                androidDevice.productId == PID_PONGO_PALERA1N
            if (needsSerial) {
                serial = try {
                    androidDevice.serialNumber
                } catch (_: SecurityException) {
                    null
                }
                val cacheKey = "${androidDevice.deviceName}|${androidDevice.productId}"
                if (serial.isNullOrBlank() && !preferSysfs && cachedSerialKey == cacheKey) {
                    serial = cachedSerialValue
                }
                if (serial.isNullOrBlank()) {
                    serial = readAppleSerialDirect()
                }
                if (serial.isNullOrBlank() && allowRootFallback) {
                    serial = readAppleSerialViaSysfs()
                }
                if (!serial.isNullOrBlank()) {
                    cachedSerialKey = cacheKey
                    cachedSerialValue = serial
                }
            }
            val mode = if (androidDevice.productId == PID_DFU && hasPwndSerial(serial)) {
                DeviceMode.PWNDFU
            } else {
                mapPidToMode(androidDevice.productId)
            }
            return DetectedDevice(
                mode = mode,
                vendorId = androidDevice.vendorId,
                productId = androidDevice.productId,
                productName = androidDevice.productName,
                devicePath = androidDevice.deviceName,
                interfaceCount = androidDevice.interfaceCount,
                source = "UsbManager",
                serialNumber = serial
            )
        }

        // 2. Fallback через sysfs: сначала пробуем прямое чтение без root, и только при
        // запрете SELinux обращаемся к RootShell (persistent su).
        val (directReadable, directDevice) = detectViaSysfsDirect()
        if (directDevice != null) {
            return enrichSerialIfNeeded(directDevice, allowRootFallback, useCache = !preferSysfs)
        }
        if (!directReadable && allowRootFallback) {
            val sysfsDevice = detectViaSysfs()
            if (sysfsDevice != null) return sysfsDevice
        }

        clearSerialCache()
        return DetectedDevice(DeviceMode.DISCONNECTED)
    }

    private suspend fun enrichSerialIfNeeded(
        device: DetectedDevice,
        allowRootFallback: Boolean,
        useCache: Boolean
    ): DetectedDevice {
        val needsSerial = device.productId == PID_DFU ||
            device.productId == PID_RECOVERY ||
            device.productId == PID_PONGO ||
            device.productId == PID_PONGO_PALERA1N
        if (!needsSerial || !device.serialNumber.isNullOrBlank()) {
            return device
        }
        val cacheKey = "${device.devicePath}|${device.productId}"
        var serial = if (useCache && cachedSerialKey == cacheKey) cachedSerialValue else null
        if (serial.isNullOrBlank() && allowRootFallback) {
            serial = readAppleSerialViaSysfs()
        }
        if (serial.isNullOrBlank()) return device
        cachedSerialKey = cacheKey
        cachedSerialValue = serial
        val mode = if (device.productId == PID_DFU && hasPwndSerial(serial)) {
            DeviceMode.PWNDFU
        } else {
            device.mode
        }
        return device.copy(mode = mode, serialNumber = serial)
    }

    private fun readSysfsFile(file: File): String? {
        return try {
            if (file.isFile && file.canRead()) {
                file.readText().trim().takeIf { it.isNotEmpty() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Пытается прочитать Apple USB-устройство напрямую из /sys/bus/usb/devices без root.
     * Возвращает пару (sysfsЧитаемБезRoot, найденноеУстройство).
     */
    private suspend fun detectViaSysfsDirect(): Pair<Boolean, DetectedDevice?> = withContext(Dispatchers.IO) {
        if (sysfsDirectBlocked) return@withContext Pair(false, null)

        val baseDir = File("/sys/bus/usb/devices")
        val dirs = try {
            baseDir.listFiles()
        } catch (_: Exception) {
            null
        }
        if (dirs == null) {
            if (baseDir.exists()) sysfsDirectBlocked = true
            return@withContext Pair(false, null)
        }

        var sawRootHub = false
        var readAnyVendor = false
        for (dir in dirs) {
            if (dir.name.startsWith("usb")) sawRootHub = true
            val vid = readSysfsFile(File(dir, "idVendor")) ?: continue
            readAnyVendor = true
            if (!vid.equals("05ac", ignoreCase = true)) continue

            val pidStr = readSysfsFile(File(dir, "idProduct")) ?: continue
            val pid = pidStr.toIntOrNull(16) ?: continue
            val name = readSysfsFile(File(dir, "product"))
            val busNum = readSysfsFile(File(dir, "busnum"))?.toIntOrNull()
            val devNum = readSysfsFile(File(dir, "devnum"))?.toIntOrNull()
            val devPath = if (busNum != null && devNum != null) {
                String.format("/dev/bus/usb/%03d/%03d", busNum, devNum)
            } else {
                null
            }
            val serial = readSysfsFile(File(dir, "serial"))
            val mode = if (pid == PID_DFU && hasPwndSerial(serial)) {
                DeviceMode.PWNDFU
            } else {
                mapPidToMode(pid)
            }
            return@withContext Pair(
                true,
                DetectedDevice(
                    mode = mode,
                    vendorId = APPLE_VID,
                    productId = pid,
                    productName = name,
                    devicePath = devPath,
                    source = "sysfs-direct",
                    serialNumber = serial
                )
            )
        }
        if (sawRootHub && !readAnyVendor) {
            sysfsDirectBlocked = true
        }
        Pair(readAnyVendor, null)
    }

    private suspend fun readAppleSerialDirect(): String? = withContext(Dispatchers.IO) {
        if (sysfsDirectBlocked) return@withContext null

        val baseDir = File("/sys/bus/usb/devices")
        val dirs = try {
            baseDir.listFiles()
        } catch (_: Exception) {
            null
        }
        if (dirs == null) {
            if (baseDir.exists()) sysfsDirectBlocked = true
            return@withContext null
        }

        var sawRootHub = false
        var readAnyVendor = false
        for (dir in dirs) {
            if (dir.name.startsWith("usb")) sawRootHub = true
            val vid = readSysfsFile(File(dir, "idVendor")) ?: continue
            readAnyVendor = true
            if (!vid.equals("05ac", ignoreCase = true)) continue
            val pid = readSysfsFile(File(dir, "idProduct"))?.lowercase() ?: continue
            if (pid == "1227" || pid == "1281" || pid == "4141" || pid == "1338") {
                val serial = readSysfsFile(File(dir, "serial"))
                if (!serial.isNullOrBlank()) return@withContext serial
            }
        }
        if (sawRootHub && !readAnyVendor) {
            sysfsDirectBlocked = true
        }
        null
    }

    /**
     * Читает USB iSerialNumber DFU/Recovery-устройства напрямую из sysfs (альтернатива lsusb).
     * Содержит CPID:XXXX (модель чипа) и в pwnDFU маркер PWND:[checkm8].
     */
    private suspend fun readAppleSerialViaSysfs(): String? = withContext(Dispatchers.IO) {
        val script = """
            for d in /sys/bus/usb/devices/*; do
              if [ -f "${'$'}d/idVendor" ] && [ -f "${'$'}d/idProduct" ]; then
                v=${'$'}(cat "${'$'}d/idVendor" 2>/dev/null)
                p=${'$'}(cat "${'$'}d/idProduct" 2>/dev/null)
                if [ "${'$'}v" = "05ac" ] || [ "${'$'}v" = "05AC" ]; then
                  if [ "${'$'}p" = "1227" ] || [ "${'$'}p" = "1281" ] || [ "${'$'}p" = "4141" ] || [ "${'$'}p" = "1338" ]; then
                    cat "${'$'}d/serial" 2>/dev/null
                    break
                  fi
                fi
              fi
            done
        """.trimIndent()
        val res = RootShell.exec(script)
        res.output.trim().takeIf { res.isSuccess && it.isNotEmpty() }
    }

    private suspend fun detectViaSysfs(): DetectedDevice? = withContext(Dispatchers.IO) {
        val script = """
            for d in /sys/bus/usb/devices/*; do
              if [ -f "${'$'}d/idVendor" ] && [ -f "${'$'}d/idProduct" ]; then
                v=${'$'}(cat "${'$'}d/idVendor" 2>/dev/null)
                if [ "${'$'}v" = "05ac" ] || [ "${'$'}v" = "05AC" ]; then
                  p=${'$'}(cat "${'$'}d/idProduct" 2>/dev/null)
                  n=${'$'}(cat "${'$'}d/product" 2>/dev/null)
                  b=${'$'}(cat "${'$'}d/busnum" 2>/dev/null)
                  dn=${'$'}(cat "${'$'}d/devnum" 2>/dev/null)
                  s=${'$'}(cat "${'$'}d/serial" 2>/dev/null)
                  echo "${'$'}v|${'$'}p|${'$'}b|${'$'}dn|${'$'}n|${'$'}s"
                  break
                fi
              fi
            done
        """.trimIndent()

        val res = RootShell.exec(script)
        if (!res.isSuccess || res.output.isBlank()) return@withContext null

        val firstLine = res.output.lineSequence().firstOrNull { it.contains("|") } ?: return@withContext null
        val parts = firstLine.split("|", limit = 6)
        if (parts.size < 4) return@withContext null

        val pid = parts[1].trim().toIntOrNull(16) ?: return@withContext null
        val busNum = parts[2].trim().toIntOrNull()
        val devNum = parts[3].trim().toIntOrNull()
        val devPath = if (busNum != null && devNum != null) {
            String.format("/dev/bus/usb/%03d/%03d", busNum, devNum)
        } else {
            null
        }
        val name = parts.getOrNull(4)?.trim()?.takeIf { it.isNotEmpty() }
        val serial = parts.getOrNull(5)?.trim()?.takeIf { it.isNotEmpty() }
        val mode = if (pid == PID_DFU && hasPwndSerial(serial)) {
            DeviceMode.PWNDFU
        } else {
            mapPidToMode(pid)
        }

        DetectedDevice(
            mode = mode,
            vendorId = APPLE_VID,
            productId = pid,
            productName = name,
            devicePath = devPath,
            source = "sysfs",
            serialNumber = serial
        )
    }

    /**
     * Собирает диагностический снимок окружения (ядро, SELinux, su, /dev/bus/usb).
     */
    suspend fun collectEnvSnapshot(): String = withContext(Dispatchers.IO) {
        val cmd = """
            echo "uname: $(uname -a 2>/dev/null)"
            echo "selinux: $(getenforce 2>/dev/null)"
            echo "su_ver: $(su -v 2>/dev/null || su -V 2>/dev/null)"
            echo "dev_bus_usb:"
            ls -laR /dev/bus/usb 2>&1
        """.trimIndent()
        RootShell.exec(cmd).output
    }

    /**
     * Дамп системных служб USB для диагностики (долгое нажатие на логотип).
     */
    suspend fun collectSystemDump(): String = withContext(Dispatchers.IO) {
        val cmd = """
            echo "date: $(date 2>/dev/null)"
            echo "dumpsys_usb:"
            dumpsys usb 2>&1 | head -n 220
            echo "usb_props:"
            getprop 2>/dev/null | grep -iE "usb|otg|dwc|xhci|musb" | head -n 60
            echo "dev_bus_usb:"
            ls -laR /dev/bus/usb 2>&1
            echo "sysfs_apple:"
            for d in /sys/bus/usb/devices/*; do
              if [ -f "${'$'}d/idVendor" ]; then
                v=$(cat "${'$'}d/idVendor" 2>/dev/null)
                if [ "${'$'}v" = "05ac" ] || [ "${'$'}v" = "05AC" ]; then
                  echo "${'$'}d vid=${'$'}v pid=$(cat "${'$'}d/idProduct" 2>/dev/null) bus=$(cat "${'$'}d/busnum" 2>/dev/null) dev=$(cat "${'$'}d/devnum" 2>/dev/null) speed=$(cat "${'$'}d/speed" 2>/dev/null) auth=$(cat "${'$'}d/authorized" 2>/dev/null) serial=$(cat "${'$'}d/serial" 2>/dev/null)"
                fi
              fi
            done
            echo "dmesg_usb_tail:"
            dmesg 2>/dev/null | grep -iE "usb|dwc|xhci|05ac|apple|dfu|hub" | grep -vE "avc:.*denied" | tail -n 40
        """.trimIndent()
        RootShell.exec(cmd).output
    }

    /**
     * Собирает снимок USB-устройств и хвост dmesg для диагностики ошибок (-76 / -31 / -26).
     */
    suspend fun collectUsbErrorSnapshot(): String = withContext(Dispatchers.IO) {
        val cmd = """
            echo "dev_bus_usb:"
            ls -laR /dev/bus/usb 2>&1
            echo "sysfs_apple:"
            for d in /sys/bus/usb/devices/*; do
              if [ -f "${'$'}d/idVendor" ]; then
                v=$(cat "${'$'}d/idVendor" 2>/dev/null)
                if [ "${'$'}v" = "05ac" ] || [ "${'$'}v" = "05AC" ]; then
                  echo "${'$'}d vid=${'$'}v pid=$(cat "${'$'}d/idProduct" 2>/dev/null) bus=$(cat "${'$'}d/busnum" 2>/dev/null) dev=$(cat "${'$'}d/devnum" 2>/dev/null) speed=$(cat "${'$'}d/speed" 2>/dev/null) auth=$(cat "${'$'}d/authorized" 2>/dev/null) serial=$(cat "${'$'}d/serial" 2>/dev/null)"
                fi
              fi
            done
            echo "dmesg_usb_tail:"
            dmesg 2>/dev/null | grep -iE "usb|dwc|xhci|05ac|apple|dfu|hub" | grep -vE "avc:.*denied" | tail -n 20
        """.trimIndent()
        RootShell.exec(cmd).output
    }

    private fun mapPidToMode(pid: Int): DeviceMode = AppleDeviceParser.mapPidToMode(pid)

    /**
     * Фоновый USB-binder (root): каждые 50 мс выставляет authorized=1 для Apple-устройств
     * и chmod 666 уже существующим узлам /dev/bus/usb/BBB/DDD (mknod не делает).
     * Нужен для стабильного reconnect после сброса в a6barking.
     */
    suspend fun startUsbBinder(): Boolean = withContext(Dispatchers.IO) {
        val script = """
p=${'$'}(cat /data/local/tmp/andra1n_ipx_binder.pid 2>/dev/null)
if [ -n "${'$'}p" ] && [ -d "/proc/${'$'}p" ] && grep -qa 'ANDRA1N_IPX_BINDER' "/proc/${'$'}p/cmdline" 2>/dev/null; then
  kill "${'$'}p" 2>/dev/null
  sleep 0.1 2>/dev/null || true
  if kill -0 "${'$'}p" 2>/dev/null; then kill -9 "${'$'}p" 2>/dev/null; fi
fi
rm -f /data/local/tmp/andra1n_ipx_binder.pid
mkdir -p /dev/bus/usb
for n in /dev/bus/usb/*/*; do
  [ -e "${'$'}n" ] || continue
  active=0
  for d in /sys/bus/usb/devices/*/; do
    [ -f "${'$'}d/busnum" ] || continue
    db=${'$'}(cat "${'$'}d/busnum" 2>/dev/null)
    dv=${'$'}(cat "${'$'}d/devnum" 2>/dev/null)
    [ -n "${'$'}db" ] || continue
    pth=/dev/bus/usb/${'$'}(printf '%03d' "${'$'}db")/${'$'}(printf '%03d' "${'$'}dv")
    [ "${'$'}pth" = "${'$'}n" ] && active=1 && break
  done
  [ "${'$'}active" = "0" ] && rm -f "${'$'}n" 2>/dev/null
done
sh -c '
end=${'$'}(( ${'$'}(date +%s 2>/dev/null || echo 0) + 1800 ))
while :; do
  for d in /sys/bus/usb/devices/*/; do
    case "${'$'}d" in *:*) continue ;; esac
    [ -f "${'$'}d/idVendor" ] || continue
    [ "${'$'}(cat "${'$'}d/idVendor" 2>/dev/null)" = "05ac" ] || continue
    if [ -f "${'$'}d/authorized" ] && [ "${'$'}(cat "${'$'}d/authorized" 2>/dev/null)" = "0" ]; then
      echo 1 > "${'$'}d/authorized" 2>/dev/null
    fi
    b=${'$'}(cat "${'$'}d/busnum" 2>/dev/null)
    v=${'$'}(cat "${'$'}d/devnum" 2>/dev/null)
    [ -n "${'$'}b" ] && [ -n "${'$'}v" ] || continue
    n=/dev/bus/usb/${'$'}(printf '%03d' "${'$'}b")/${'$'}(printf '%03d' "${'$'}v")
    [ -e "${'$'}n" ] && chmod 666 "${'$'}n" 2>/dev/null
  done
  now=${'$'}(date +%s 2>/dev/null || echo 0)
  if [ "${'$'}now" -gt 0 ] && [ "${'$'}end" -gt 0 ] && [ "${'$'}now" -ge "${'$'}end" ]; then break; fi
  sleep 0.05 2>/dev/null || sleep 1
done
' ANDRA1N_IPX_BINDER </dev/null >/dev/null 2>&1 &
pid=${'$'}!
echo "${'$'}pid" > /data/local/tmp/andra1n_ipx_binder.pid
if [ -n "${'$'}pid" ] && kill -0 "${'$'}pid" 2>/dev/null; then
  echo "IPX_BINDER_STARTED:${'$'}pid"
fi
""".trimIndent()
        val res = RootShell.exec(script)
        res.isSuccess && Regex("IPX_BINDER_STARTED:\\d+").containsMatchIn(res.output)
    }

    suspend fun stopUsbBinder(): Boolean = withContext(Dispatchers.IO) {
        val script = """
p=${'$'}(cat /data/local/tmp/andra1n_ipx_binder.pid 2>/dev/null)
if [ -n "${'$'}p" ] && [ -d "/proc/${'$'}p" ] && grep -qa 'ANDRA1N_IPX_BINDER' "/proc/${'$'}p/cmdline" 2>/dev/null; then
  kill "${'$'}p" 2>/dev/null
  sleep 0.05 2>/dev/null || true
  if kill -0 "${'$'}p" 2>/dev/null; then kill -9 "${'$'}p" 2>/dev/null; fi
fi
rm -f /data/local/tmp/andra1n_ipx_binder.pid
if [ -z "${'$'}p" ] || ! kill -0 "${'$'}p" 2>/dev/null; then
  echo "IPX_BINDER_STOPPED"
fi
""".trimIndent()
        val res = RootShell.exec(script)
        res.output.contains("IPX_BINDER_STOPPED")
    }

    private var lastKnownBusNum = 1
    private var lastKnownDevNum = 2

    fun rememberDevicePath(devicePath: String?) {
        val match = devicePath?.let { Regex("/dev/bus/usb/(\\d+)/(\\d+)").find(it) } ?: return
        val b = match.groupValues[1].toIntOrNull()
        val d = match.groupValues[2].toIntOrNull()
        if (b != null && b >= 1) lastKnownBusNum = b
        if (d != null && d >= 2) lastKnownDevNum = d
    }

    /**
     * Устраняет гонку Android ueventd vs checkra1n (error code: -76 ENOENT):
     * checkra1n получает netlink uevent и открывает /dev/bus/usb/BBB/DDD на 15-35 мс раньше,
     * чем ueventd успевает сделать mknod.
     *
     * Заранее создаёт char-узлы (major 189, minor = (bus-1)*128 + (dev-1)) для следующих
     * 6 номеров устройств на текущей шине (и dev 2..5 на случай сброса шины).
     * Возвращает список созданных путей для последующей очистки и отчёт для лога.
     */
    suspend fun precreateNextUsbNodes(currentDevicePath: String?): Pair<List<String>, String> = withContext(Dispatchers.IO) {
        rememberDevicePath(currentDevicePath)

        val busNum: Int
        val curDev: Int
        val match = currentDevicePath?.let { Regex("/dev/bus/usb/(\\d+)/(\\d+)").find(it) }
        if (match != null) {
            busNum = match.groupValues[1].toIntOrNull() ?: lastKnownBusNum
            curDev = match.groupValues[2].toIntOrNull() ?: lastKnownDevNum
        } else {
            // Если устройство сейчас отключено (например, перезаход в DFU) —
            // используем последний известный devnum, чтобы покрыть следующие номера шины
            busNum = lastKnownBusNum
            curDev = lastKnownDevNum
        }

        // Создаём сплошной диапазон 2..max(20, curDev+10), чтобы не оставалось «дыр»
        // вроде 009..012 при переподключении или сбросе USB-шины
        val upperBound = (curDev + 10).coerceIn(20, 126)
        val candidates = (2..upperBound).toList()

        val busDir = String.format("/dev/bus/usb/%03d", busNum)
        val created = mutableListOf<String>()
        val cmds = StringBuilder()
        cmds.append("if [ -d '$busDir' ]; then ")
        for (devNum in candidates) {
            val path = String.format("%s/%03d", busDir, devNum)
            val minor = (busNum - 1) * 128 + (devNum - 1)
            cmds.append("if [ ! -e '$path' ]; then mknod '$path' c 189 $minor 2>/dev/null && chmod 660 '$path' 2>/dev/null && echo 'CREATED:$path'; fi; ")
        }
        cmds.append("else echo 'NO_BUS_DIR:$busDir'; fi")

        val res = RootShell.exec(cmds.toString())
        res.output.lineSequence().forEach { line ->
            if (line.startsWith("CREATED:")) {
                created.add(line.removePrefix("CREATED:").trim())
            }
        }
        Pair(created, "bus=$busNum curDev=$curDev created=${created.size} (${created.joinToString(",")}) raw=${res.output.replace('\n', ' ')}")
    }

    /**
     * Удаляет заранее созданные узлы, если они не заняты текущими устройствами в sysfs.
     */
    suspend fun cleanupPrecreatedUsbNodes(paths: List<String>) = withContext(Dispatchers.IO) {
        if (paths.isEmpty()) return@withContext
        val script = StringBuilder()
        script.append("active=''; ")
        script.append("for d in /sys/bus/usb/devices/*; do ")
        script.append("if [ -f \"\${d}/busnum\" ] && [ -f \"\${d}/devnum\" ]; then ")
        script.append("b=\$(cat \"\${d}/busnum\" 2>/dev/null); n=\$(cat \"\${d}/devnum\" 2>/dev/null); ")
        script.append("active=\"\$active \$(printf '/dev/bus/usb/%03d/%03d' \"\$b\" \"\$n\")\"; ")
        script.append("fi; done; ")
        for (p in paths) {
            script.append("case \" \$active \" in *' $p '*) ;; *) rm -f '$p' 2>/dev/null ;; esac; ")
        }
        RootShell.exec(script.toString())
    }

    /**
     * Отключает энергосбережение (autosuspend) USB-стека и устройств на время сессии,
     * чтобы снизить риск таймаутов USBDEVFS_CONTROL (-110 ETIMEDOUT) на старых ядрах Android.
     */
    suspend fun disableUsbAutosuspend(): String = withContext(Dispatchers.IO) {
        val script = """
            if [ -w /sys/module/usbcore/parameters/autosuspend ]; then
              echo -1 > /sys/module/usbcore/parameters/autosuspend 2>/dev/null
            fi
            cnt=0
            for f in /sys/bus/usb/devices/*/power/control; do
              if [ -w "${'$'}f" ]; then
                echo on > "${'$'}f" 2>/dev/null && cnt=${'$'}((cnt+1))
              fi
            done
            cur=${'$'}(cat /sys/module/usbcore/parameters/autosuspend 2>/dev/null)
            echo "autosuspend=${'$'}cur power_on=${'$'}cnt"
        """.trimIndent()
        val res = RootShell.exec(script)
        res.output.trim().replace('\n', ' ')
    }

    /**
     * Мягкий программный сброс Apple USB-устройства через sysfs authorized (0 -> 1),
     * помогает снять зависший USB endpoint / ошибку -26 после принудительной остановки.
     */
    suspend fun resetAppleUsb(): Boolean = withContext(Dispatchers.IO) {
        val script = """
            found=0
            for d in /sys/bus/usb/devices/*; do
              if [ -f "${'$'}d/idVendor" ] && [ -f "${'$'}d/authorized" ]; then
                v=$(cat "${'$'}d/idVendor" 2>/dev/null)
                if [ "${'$'}v" = "05ac" ] || [ "${'$'}v" = "05AC" ]; then
                  echo 0 > "${'$'}d/authorized" 2>/dev/null
                  sleep 0.3
                  echo 1 > "${'$'}d/authorized" 2>/dev/null
                  found=1
                fi
              fi
            done
            echo "RESET:${'$'}found"
        """.trimIndent()
        val res = RootShell.exec(script)
        res.output.contains("RESET:1")
    }

    /**
     * Генерирует ядерные netlink uevent remove -> add для Apple USB-устройства.
     * В отличие от authorized 0->1, это доставляет libusb настоящее событие DEVICE_ARRIVED
     * (например, чтобы palera1n подхватил уже загруженный PongoOS 0x4141 без перетыкания кабеля).
     */
    suspend fun triggerAppleUsbHotplug(): Boolean = withContext(Dispatchers.IO) {
        val script = """
            found=0
            for d in /sys/bus/usb/devices/*; do
              if [ -f "${'$'}d/idVendor" ] && [ -f "${'$'}d/uevent" ]; then
                v=$(cat "${'$'}d/idVendor" 2>/dev/null)
                if [ "${'$'}v" = "05ac" ] || [ "${'$'}v" = "05AC" ]; then
                  echo remove > "${'$'}d/uevent" 2>/dev/null
                  sleep 0.15
                  echo add > "${'$'}d/uevent" 2>/dev/null
                  found=1
                fi
              fi
            done
            echo "HOTPLUG:${'$'}found"
        """.trimIndent()
        val res = RootShell.exec(script)
        res.output.contains("HOTPLUG:1")
    }
}
