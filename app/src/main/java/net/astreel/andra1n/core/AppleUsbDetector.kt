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

    const val APPLE_VID = 0x05AC
    const val PID_DFU = 0x1227
    const val PID_RECOVERY = 0x1281
    const val PID_WTF = 0x1222
    const val PID_PONGO = 0x1338
    const val PID_PONGO_PALERA1N = 0x4141

    enum class DeviceMode(val title: String) {
        DISCONNECTED("Устройство не подключено"),
        DFU("DFU Mode"),
        PWNDFU("pwnDFU Mode"),
        RECOVERY("Recovery Mode"),
        NORMAL("Normal Mode (iOS)"),
        PONGO("PongoOS / Checkra1n"),
        WTF("WTF Mode")
    }

    data class DetectedDevice(
        val mode: DeviceMode,
        val vendorId: Int = 0,
        val productId: Int = 0,
        val productName: String? = null,
        val devicePath: String? = null,
        val interfaceCount: Int = 0,
        val source: String = "",
        val serialNumber: String? = null
    ) {
        val isConnected: Boolean get() = mode != DeviceMode.DISCONNECTED
        val isAnyDfu: Boolean get() = mode == DeviceMode.DFU || mode == DeviceMode.PWNDFU
        val hexPid: String get() = String.format("0x%04X", productId)
        val pwndTag: String?
            get() = serialNumber?.let { Regex("PWND:\\[[^\\]]+\\]", RegexOption.IGNORE_CASE).find(it)?.value }
        val cpidHex: String?
            get() = serialNumber?.let {
                Regex("CPID:([0-9A-Fa-f]{4})", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)?.uppercase()
            }
        val chipName: String?
            get() = when (cpidHex) {
                "8720" -> "S5L8720"
                "8920" -> "S5L8920"
                "8922" -> "S5L8922"
                "8930" -> "A4"
                "8940", "8942" -> "A5"
                "8945" -> "A5X"
                "8950" -> "A6"
                "8955" -> "A6X"
                "8960", "8965" -> "A7"
                "7000" -> "A8"
                "7001" -> "A8X"
                "8000", "8003" -> "A9"
                "8001" -> "A9X"
                "8010" -> "A10"
                "8011" -> "A10X"
                "8015" -> "A11"
                else -> null
            }
        /**
         * true — A10/A11 (кнопки VolDown + Power), false — S5L8720–A9 (Home + Power), null — чип неизвестен.
         */
        val isA10A11Chip: Boolean?
            get() = when (cpidHex) {
                "8010", "8011", "8015" -> true
                "8720", "8920", "8922", "8930", "8940", "8942", "8945",
                "8950", "8955", "8960", "8965", "7000", "7001", "8000", "8001", "8003" -> false
                else -> null
            }
    }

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

    private fun hasPwndSerial(serial: String?): Boolean {
        return serial != null && serial.contains("PWND:[", ignoreCase = true)
    }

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

    private fun mapPidToMode(pid: Int): DeviceMode = when (pid) {
        PID_DFU -> DeviceMode.DFU
        PID_RECOVERY -> DeviceMode.RECOVERY
        PID_PONGO, PID_PONGO_PALERA1N -> DeviceMode.PONGO
        PID_WTF -> DeviceMode.WTF
        else -> DeviceMode.NORMAL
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
    private var lastKnownBusNum = 1
    private var lastKnownDevNum = 2

    fun rememberDevicePath(devicePath: String?) {
        val match = devicePath?.let { Regex("/dev/bus/usb/(\\d+)/(\\d+)").find(it) } ?: return
        val b = match.groupValues[1].toIntOrNull()
        val d = match.groupValues[2].toIntOrNull()
        if (b != null && b >= 1) lastKnownBusNum = b
        if (d != null && d >= 2) lastKnownDevNum = d
    }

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
