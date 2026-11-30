package com.nho.upscaler.ui.home

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.provider.Settings
import android.view.WindowManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nho.upscaler.FpsOverlayService
import com.nho.upscaler.PerfLogManager
import com.nho.upscaler.PrefsManager
import com.nho.upscaler.PrivilegeMode
import com.nho.upscaler.ShizukuHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class HomeUiState(
    val isDaemonRunning: Boolean = true,
    val isShizukuReady: Boolean = false,
    val privilegeMode: PrivilegeMode = PrivilegeMode.NONE,
    val isOverlayGranted: Boolean = false,
    val isBatteryOptIgnored: Boolean = false,
    val isDarkTheme: Boolean = true,
    val currentLang: String = "VI",
    val ramUsedGb: Float = 0f,
    val ramTotalGb: Float = 0f,
    val ramUsedPct: Int = 0,
    val freeUfsGb: Int = 0,
    val memorySpecLabel: String = "RAM • Storage",
    val batteryPct: Int = 0,
    val batteryTemp: Float = 0f,
    val isCharging: Boolean = false,
    val batteryStatus: String = "BÌNH THƯỜNG",
    val socName: String = "",
    val graphicsApiLabel: String = "",
    val refreshRate: Int = 0,
    val nativeW: Int = 0,
    val nativeH: Int = 0,
    val nativeDen: Int = 0,
    val targetW: Int = 0,
    val targetH: Int = 0,
    val targetDen: Int = 0,
    val sessionCount: Int = 0
)

class HomeViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var prefsMgr: PrefsManager? = null
    private var pollingJob: Job? = null
    @Volatile private var physicalDisplayLoaded = false
    @Volatile private var hardwareSpecLoadedWithPriv = false
    @Volatile private var cachedMemorySpecLabel = ""
    @Volatile private var cachedSocName = ""
    @Volatile private var cachedGraphicsApi = "Vulkan API"
    @Volatile private var cachedBatThermalPath: String? = null
    @Volatile private var probedBatThermalZone = false

    fun init(context: Context) {
        val appCtx = context.applicationContext
        if (prefsMgr == null) {
            prefsMgr = PrefsManager(appCtx)
            val dm = appCtx.resources.displayMetrics
            _uiState.update {
                it.copy(
                    isDarkTheme = (prefsMgr?.themeMode ?: 0) != 2,
                    currentLang = if ((prefsMgr?.appLang ?: 1) == 2) "EN" else "VI",
                    nativeW = minOf(dm.widthPixels, dm.heightPixels),
                    nativeH = maxOf(dm.widthPixels, dm.heightPixels),
                    nativeDen = dm.densityDpi
                )
            }
        }
        startPolling(appCtx)
    }

    private fun startPolling(context: Context) {
        if (pollingJob?.isActive == true) return
        pollingJob = viewModelScope.launch {
            while (isActive) {
                withContext(Dispatchers.IO) {
                    updateTelemetry(context)
                }
                delay(1000)
            }
        }
    }

    private fun detectGraphicsApiLabel(context: Context): String {
        return try {
            val pm = context.packageManager
            val features = pm.systemAvailableFeatures
            val vkFeature = features.firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }
            if (vkFeature != null && vkFeature.version > 0) {
                val major = (vkFeature.version ushr 22) and 0x3FF
                val minor = (vkFeature.version ushr 12) and 0x3FF
                "Vulkan $major.$minor"
            } else {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val gl = am?.deviceConfigurationInfo?.glEsVersion ?: "3.0"
                "OpenGL ES $gl"
            }
        } catch (_: Exception) {
            "Vulkan API"
        }
    }

    private fun inferCommercialRamGb(totalMemBytes: Long): Int {
        val vivoRam = getSystemProp("sys.vivo.project.ramsize").trim().toIntOrNull()
        if (vivoRam != null && vivoRam in 2..64) return vivoRam
        val rawGb = totalMemBytes / 1_073_741_824.0
        val tiers = intArrayOf(2, 3, 4, 6, 8, 12, 16, 18, 24, 32)
        for (tier in tiers) {
            if (rawGb <= tier + 0.3) return tier
        }
        return rawGb.toInt().coerceAtLeast(1)
    }

    private fun inferCommercialStorageGb(totalDataBytes: Long): Int {
        val rawGb = totalDataBytes / 1_000_000_000.0
        val tiers = intArrayOf(32, 64, 128, 256, 512, 1024, 2048)
        for (tier in tiers) {
            if (rawGb <= tier * 1.05) return tier
        }
        return rawGb.toInt().coerceAtLeast(16)
    }

    private fun detectStorageInterface(shizukuReady: Boolean): String {
        val bootDev = (getSystemProp("ro.boot.bootdevice") + " " + getSystemProp("ro.boot.boot_devices")).lowercase(Locale.ROOT)
        if (bootDev.contains("ufs")) {
            // Try reading exact UFS spec_version if kernel/SELinux allows it on this device
            val specPaths = arrayOf(
                "/sys/devices/platform/soc/1d84000.ufshc/device_descriptor/specification_version",
                "/sys/bus/platform/drivers/ufshcd-qcom/1d84000.ufshc/device_descriptor/specification_version"
            )
            var specHex = ""
            for (p in specPaths) {
                try {
                    val f = File(p)
                    if (f.canRead()) {
                        specHex = f.readText().trim()
                        if (specHex.isNotEmpty()) break
                    }
                } catch (_: Exception) {}
            }
            if (specHex.isEmpty() && shizukuReady) {
                val out = ShizukuHelper.runCommand(
                    "for f in /sys/devices/platform/soc/*.ufshc/device_descriptor/specification_version /sys/devices/platform/*.ufshc/device_descriptor/specification_version; do [ -r \"\$f\" ] && cat \"\$f\" 2>/dev/null && break; done"
                )
                specHex = out.firstOrNull()?.trim() ?: ""
            }
            val parsedVer = parseUfsSpecVersion(specHex)
            return if (parsedVer.isNotEmpty()) "UFS $parsedVer" else "UFS"
        }
        if (bootDev.contains("mmc") || bootDev.contains("sdhci") || File("/sys/block/mmcblk0").exists()) {
            return "eMMC"
        }
        return "Flash"
    }

    private fun parseUfsSpecVersion(raw: String): String {
        if (raw.isBlank()) return ""
        val clean = raw.lowercase(Locale.ROOT).removePrefix("0x").trim()
        val v = clean.toIntOrNull(16) ?: return ""
        val major = (v shr 8) and 0xFF
        val minor = (v shr 4) and 0x0F
        if (major in 1..9) return "$major.$minor"
        return ""
    }

    private fun readSyncedBatteryTempC(stickyBatTemp: Float, shizukuReady: Boolean): Float {
        // 1. If HUD overlay is running, share its exact live battery sensor reading so both match 0.0°C diff
        if (FpsOverlayService.isServiceRunning && FpsOverlayService.liveBatteryTempC > 0f) {
            return FpsOverlayService.liveBatteryTempC
        }
        // 2. Direct sysfs read (zero overhead if allowed)
        for (p in arrayOf("/sys/class/power_supply/battery/temp", "/sys/class/power_supply/bms/temp")) {
            try {
                val f = File(p)
                if (f.canRead()) {
                    val raw = f.readText().trim().toFloatOrNull() ?: continue
                    val deg = when {
                        raw > 1000f -> raw / 1000f
                        raw > 80f -> raw / 10f
                        else -> raw
                    }
                    if (deg in 0.5f..80f) return deg
                }
            } catch (_: Exception) {}
        }
        // 3. Same Shizuku kernel battery thermal zone that HUD uses (matches HUD 100% even when HUD is off)
        if (shizukuReady) {
            if (!probedBatThermalZone) {
                probedBatThermalZone = true
                val findCmd = "for z in /sys/class/thermal/thermal_zone*; do " +
                        "[ -r \"\$z/type\" ] && [ -r \"\$z/temp\" ] || continue; " +
                        "t=\$(cat \"\$z/type\" 2>/dev/null); " +
                        "if [ \"\$t\" = \"battery\" ] || [ \"\$t\" = \"bms\" ]; then echo \"\$z/temp\"; break; fi; done"
                cachedBatThermalPath = ShizukuHelper.runCommand(findCmd).firstOrNull()?.trim()?.takeIf { it.startsWith("/") }
            }
            val path = cachedBatThermalPath
            if (!path.isNullOrEmpty()) {
                val raw = ShizukuHelper.runCommand("cat \"$path\" 2>/dev/null").firstOrNull()?.trim()?.toFloatOrNull()
                if (raw != null) {
                    val deg = when {
                        raw > 1000f -> raw / 1000f
                        raw > 80f -> raw / 10f
                        else -> raw
                    }
                    if (deg in 0.5f..80f) return deg
                }
            }
        }
        return stickyBatTemp
    }

    fun updateTelemetry(context: Context) {
        // Privilege check: Root (su) takes priority over Shizuku
        val privMode = ShizukuHelper.getPrivilegeMode()
        val privReady = privMode != PrivilegeMode.NONE
        if (privReady && !physicalDisplayLoaded) {
            physicalDisplayLoaded = true
            ShizukuHelper.fetchPhysicalDisplay { w, h, den ->
                _uiState.update { state ->
                    val factor = (prefsMgr?.targetScaleFactor ?: 115) / 100f
                    state.copy(
                        nativeW = w,
                        nativeH = h,
                        nativeDen = den,
                        targetW = (w * factor).toInt(),
                        targetH = (h * factor).toInt(),
                        targetDen = (den * factor).toInt()
                    )
                }
            }
        }

        // Permissions
        val overlayGranted = Settings.canDrawOverlays(context)
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        } else true

        // RAM Info
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mi)
        val totalRam = mi.totalMem.toFloat() / (1024 * 1024 * 1024)
        val availRam = mi.availMem.toFloat() / (1024 * 1024 * 1024)
        val usedRam = totalRam - availRam
        val ramPct = if (totalRam > 0) ((usedRam / totalRam) * 100).toInt() else 0

        // Storage (StatFs realtime)
        var freeStorageGb = 0
        var totalStorageBytes = 0L
        try {
            val stat = StatFs(Environment.getDataDirectory().path)
            freeStorageGb = ((stat.availableBlocksLong * stat.blockSizeLong) / (1024L * 1024L * 1024L)).toInt()
            totalStorageBytes = stat.totalBytes
        } catch (_: Exception) {}

        // One-time real hardware detection (re-runs once Root/Shizuku becomes active so UFS spec_version can be queried)
        if (cachedMemorySpecLabel.isEmpty() || (privReady && !hardwareSpecLoadedWithPriv)) {
            val ramTierGb = inferCommercialRamGb(mi.totalMem)
            val storageTierGb = if (totalStorageBytes > 0L) inferCommercialStorageGb(totalStorageBytes) else 0
            val storageIf = detectStorageInterface(privReady)
            cachedMemorySpecLabel = if (storageTierGb > 0) {
                "${ramTierGb}GB RAM • $storageIf (${storageTierGb}GB)"
            } else {
                "${ramTierGb}GB RAM • $storageIf"
            }
            cachedSocName = getDeviceSocName()
            cachedGraphicsApi = detectGraphicsApiLabel(context)
            if (privReady) hardwareSpecLoadedWithPriv = true
        }

        // Battery (synced with HUD's real kernel battery thermal sensor so Home & HUD match 100%)
        val batFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val batIntent = context.registerReceiver(null, batFilter)
        val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: 0
        val scale = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: 100
        val batPct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
        val tempRaw = batIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val stickyBatTemp = if (tempRaw > 0) tempRaw / 10f else 0f
        val batTemp = readSyncedBatteryTempC(stickyBatTemp, privReady)
        val status = batIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
        val batStatus = if (isCharging) "ĐANG SẠC" else if (batTemp >= 43f) "QUÁ NHIỆT" else "BÌNH THƯỜNG"

        // Display
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val rr = try {
            val d = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.display
            } else {
                @Suppress("DEPRECATION")
                wm?.defaultDisplay
            }
            d?.mode?.refreshRate?.toInt() ?: 120
        } catch (_: Exception) {
            120
        }

        // Scale Factor
        val factor = ((prefsMgr?.targetScaleFactor ?: 115) / 100f)
        val curW = _uiState.value.nativeW
        val curH = _uiState.value.nativeH
        val curDen = _uiState.value.nativeDen

        val targetW = (curW * factor).toInt()
        val targetH = (curH * factor).toInt()
        val targetDen = (curDen * factor).toInt()

        // Sessions Count
        val sessions = PerfLogManager.listSessions(context)

        _uiState.update {
            it.copy(
                isShizukuReady = privReady,
                privilegeMode = privMode,
                isOverlayGranted = overlayGranted,
                isBatteryOptIgnored = batteryIgnored,
                ramUsedGb = usedRam,
                ramTotalGb = totalRam,
                ramUsedPct = ramPct,
                freeUfsGb = freeStorageGb,
                memorySpecLabel = cachedMemorySpecLabel.ifEmpty { "RAM • Storage" },
                batteryPct = batPct,
                batteryTemp = batTemp,
                isCharging = isCharging,
                batteryStatus = batStatus,
                socName = cachedSocName.ifEmpty { getDeviceSocName() },
                graphicsApiLabel = cachedGraphicsApi,
                refreshRate = rr,
                targetW = targetW,
                targetH = targetH,
                targetDen = targetDen,
                sessionCount = sessions.size
            )
        }
    }

    fun toggleTheme() {
        val current = _uiState.value.isDarkTheme
        val next = !current
        _uiState.update { it.copy(isDarkTheme = next) }
        prefsMgr?.themeMode = if (next) 1 else 2
    }

    fun toggleLanguage() {
        val current = _uiState.value.currentLang
        val next = if (current == "VI") "EN" else "VI"
        _uiState.update { it.copy(currentLang = next) }
        prefsMgr?.appLang = if (next == "VI") 1 else 2
    }

    fun resetNativeResolution(context: Context) {
        ShizukuHelper.resetDisplay()
    }

    fun requestShizukuPermission(context: Context) {
        if (ShizukuHelper.hasSuBinary() && !ShizukuHelper.isRootAvailable()) {
            ShizukuHelper.requestRootAsync { granted ->
                if (granted) {
                    viewModelScope.launch {
                        withContext(Dispatchers.IO) { updateTelemetry(context.applicationContext) }
                        val msg = if (_uiState.value.currentLang == "VI") {
                            "Đã kích hoạt chế độ Root (SU) thành công!"
                        } else {
                            "Root (SU) mode activated!"
                        }
                        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                    }
                } else {
                    viewModelScope.launch {
                        openShizukuFallback(context)
                    }
                }
            }
            return
        }
        openShizukuFallback(context)
    }

    private fun openShizukuFallback(context: Context) {
        if (!ShizukuHelper.ensureReady(context)) {
            try {
                val launchIntent = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launchIntent)
                }
            } catch (_: Exception) {}
        }
    }

    fun requestOverlayPermission(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun requestBatteryOptimization(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                val intent = Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {}
        }
    }

    private fun getDeviceSocName(): String {
        return try {
            val hardware = Build.HARDWARE.lowercase(Locale.ROOT)
            val board = Build.BOARD.lowercase(Locale.ROOT)
            val socModelRaw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else ""
            val roSocRaw = getSystemProp("ro.soc.model")
            val roPlatform = getSystemProp("ro.board.platform").lowercase(Locale.ROOT)
            val roChip = getSystemProp("ro.chipname").lowercase(Locale.ROOT)

            val combined = "$hardware $board ${socModelRaw.lowercase(Locale.ROOT)} ${roSocRaw.lowercase(Locale.ROOT)} $roPlatform $roChip"
            val displayModel = roSocRaw.ifBlank { socModelRaw }.trim()

            val friendly = when {
                combined.contains("sm8850") || combined.contains("canoe") -> "Snapdragon 8 Elite Gen 5"
                combined.contains("sun") || combined.contains("sm8750") || combined.contains("8750") || combined.contains("elite") -> "Snapdragon 8 Elite"
                combined.contains("sm8735") -> "Snapdragon 8s Gen 4"
                combined.contains("pineapple") || combined.contains("sm8650") || combined.contains("8650") -> "Snapdragon 8 Gen 3"
                combined.contains("sm8635") || combined.contains("cliffs") -> "Snapdragon 8s Gen 3"
                combined.contains("kalama") || combined.contains("sm8550") || combined.contains("8550") -> "Snapdragon 8 Gen 2"
                combined.contains("taro") || combined.contains("sm8475") -> "Snapdragon 8+ Gen 1"
                combined.contains("sm8450") || combined.contains("8450") -> "Snapdragon 8 Gen 1"
                combined.contains("sm7675") -> "Snapdragon 7+ Gen 3"
                combined.contains("lahaina") || combined.contains("sm8350") -> "Snapdragon 888"
                combined.contains("kona") || combined.contains("sm8250") -> "Snapdragon 865"
                combined.contains("mt6991") -> "Dimensity 9400"
                combined.contains("mt6989") -> "Dimensity 9300"
                combined.contains("mt6985") -> "Dimensity 9200"
                combined.contains("mt6899") -> "Dimensity 8400"
                combined.contains("mt6897") -> "Dimensity 8300"
                displayModel.isNotEmpty() -> displayModel
                combined.contains("qcom") || combined.contains("qualcomm") -> "Qualcomm Snapdragon"
                combined.contains("mt") || combined.contains("dimensity") -> "MediaTek Dimensity"
                combined.contains("exynos") -> "Samsung Exynos"
                combined.contains("tensor") -> "Google Tensor"
                else -> "${Build.MANUFACTURER} ${Build.HARDWARE}"
            }
            if (displayModel.isNotEmpty() && !friendly.contains(displayModel, ignoreCase = true)) {
                "$friendly ($displayModel)"
            } else {
                friendly
            }
        } catch (_: Exception) {
            Build.HARDWARE
        }
    }

    private fun getSystemProp(key: String): String {
        return try {
            val c = Class.forName("android.os.SystemProperties")
            val get = c.getMethod("get", String::class.java)
            (get.invoke(c, key) as? String) ?: ""
        } catch (_: Exception) {
            ""
        }
    }
}
