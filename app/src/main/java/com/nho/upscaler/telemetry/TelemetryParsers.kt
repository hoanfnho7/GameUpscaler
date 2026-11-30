package com.nho.upscaler.telemetry

import java.util.Locale

data class ThermalSnapshot(
    val cpuMax: Float = 0f,
    val gpuMax: Float = 0f,
    val socMax: Float = 0f,
    val ddrMax: Float = 0f,
    val camMax: Float = 0f,
    val skinMax: Float = 0f,
    val batSysfsZone: Float = 0f,
    val batHalZone: Float = 0f
) {
    val hasChipTemp: Boolean get() = cpuMax > 0f || gpuMax > 0f
}

object TelemetryParsers {
    private val WS_REGEX = Regex("\\s+")
    private val HAL_TEMP_REGEX = Regex("mValue=([-0-9.]+),\\s*mType=(\\d+),\\s*mName=([^,}]+)")
    private val HAL_TEMP_FALLBACK_REGEX = Regex("mValue=([-0-9.]+),\\s*mType=(\\d+)")

    fun normalizeTempC(raw: Float, isBatteryNode: Boolean = false): Float {
        return when {
            raw > 1000f -> raw / 1000f
            isBatteryNode && raw > 80f -> raw / 10f
            raw > 150f -> raw / 10f
            else -> raw
        }
    }

    fun normalizeGpuFreqMhz(rawVal: Long): Int {
        if (rawVal <= 0L) return 0
        val mhz = when {
            rawVal >= 1_000_000L -> (rawVal / 1_000_000L).toInt()
            rawVal >= 10_000L -> (rawVal / 1_000L).toInt()
            else -> rawVal.toInt()
        }
        return if (mhz in 50..3500) mhz else 0
    }

    fun isExcludedThermalZone(lowerName: String): Boolean {
        return lowerName.contains("step") ||
                lowerName.contains("bcl") ||
                lowerName.contains("trip") ||
                lowerName.contains("limit") ||
                lowerName.contains("socd") ||
                lowerName.contains("virtual") ||
                lowerName.contains("thresh") ||
                lowerName.contains("adc") ||
                lowerName.contains("cap") ||
                lowerName.contains("modem") ||
                lowerName.contains("wlan") ||
                lowerName.contains("wifi") ||
                lowerName.contains("usb") ||
                lowerName.contains("flash") ||
                lowerName.contains("chg") ||
                lowerName.contains("charger") ||
                lowerName.contains("pa-therm") ||
                lowerName.contains("pa_therm") ||
                lowerName.contains("qfe") ||
                lowerName.contains("wcd") ||
                lowerName.contains("haptic") ||
                lowerName.contains("-max") ||
                lowerName.contains("_max")
    }

    /**
     * Parses `dumpsys thermalservice` output.
     * Strictly prefers the live "Current temperatures from HAL" section over stale "Cached temperatures".
     */
    fun parseThermalServiceDump(lines: List<String>): List<Triple<String, Float, Int>> {
        val currentHal = ArrayList<Triple<String, Float, Int>>(16)
        val cachedHal = ArrayList<Triple<String, Float, Int>>(16)
        // section: 0 = other, 1 = Cached temperatures, 2 = Current temperatures from HAL
        var section = 0

        for (rawLine in lines) {
            val l = rawLine.trim()
            if (l.isEmpty()) continue
            when {
                l.startsWith("Current temperatures from HAL") -> {
                    section = 2
                    continue
                }
                l.startsWith("Cached temperatures") -> {
                    section = 1
                    continue
                }
                l.startsWith("Current cooling devices") ||
                        l.startsWith("Temperature static thresholds") ||
                        l.startsWith("ThermalEventListeners") ||
                        l.startsWith("ThermalStatusListeners") -> {
                    section = 0
                    continue
                }
            }
            if (section == 0 || !l.contains("Temperature{")) continue

            val tv: Float
            val tp: Int
            var name = ""
            val mFull = HAL_TEMP_REGEX.find(l)
            if (mFull != null) {
                tv = mFull.groupValues[1].toFloatOrNull() ?: 0f
                tp = mFull.groupValues[2].toIntOrNull() ?: -1
                name = mFull.groupValues[3].trim()
            } else {
                val mFallback = HAL_TEMP_FALLBACK_REGEX.find(l) ?: continue
                tv = mFallback.groupValues[1].toFloatOrNull() ?: 0f
                tp = mFallback.groupValues[2].toIntOrNull() ?: -1
            }

            if (tv in 0.5f..120f) {
                val item = Triple(name, tv, tp)
                if (section == 2) currentHal.add(item) else cachedHal.add(item)
            }
        }
        return if (currentHal.isNotEmpty()) currentHal else cachedHal
    }

    fun classifyThermalReadings(readings: List<Triple<String, Float, Int>>): ThermalSnapshot {
        var cpuMax = 0f
        var gpuMax = 0f
        var ddrMax = 0f
        var camMax = 0f
        var skinMax = 0f
        var batSysfsZone = 0f
        var batHalZone = 0f

        for ((rawName, deg, halType) in readings) {
            if (deg !in 0.5f..120f) continue
            val n = rawName.lowercase(Locale.US)

            val isBattery = (halType == 2) ||
                    n == "battery" || n == "bms" || n == "batt" ||
                    n.contains("batt_therm") || n.contains("battery_therm") ||
                    n.contains("bat_therm") || n.contains("battery-therm")
            if (isBattery) {
                if (deg in 0.5f..80f) {
                    if (halType == -1 && batSysfsZone <= 0f) batSysfsZone = deg
                    else if (halType == 2 && batHalZone <= 0f) batHalZone = deg
                }
                continue
            }

            if (n.isNotEmpty() && isExcludedThermalZone(n)) continue

            when {
                halType == 1 || n.contains("gpu") || n.contains("kgsl") || n.contains("mali") || n.contains("adreno") -> {
                    if (deg > gpuMax) gpuMax = deg
                }
                n.contains("ddr") || n.contains("llcc") || n.contains("dram") || n.contains("lpddr") || n.contains("mem-therm") || n.contains("mem_therm") -> {
                    if (deg > ddrMax) ddrMax = deg
                }
                n.contains("cam") || n.contains("ois") || n.contains("actuator") || n.contains("tof") || n.contains("isp") -> {
                    if (deg > camMax) camMax = deg
                }
                halType == 3 || n.contains("skin") || n.contains("quiet") || n.contains("xo-therm") || n.contains("xo_therm") ||
                        n.contains("sys-therm") || n.contains("sys_therm") || n.contains("board") ||
                        n.contains("msm-therm") || n.contains("msm_therm") || n.contains("shell") ||
                        n.contains("sub-therm") || n.contains("main-therm") || n.contains("vivo") ||
                        n.contains("back-therm") || n.contains("front-therm") || n.contains("frame") -> {
                    if (deg > skinMax) skinMax = deg
                }
                halType == 0 || n.contains("cpu") || n.contains("soc") || n.contains("apc") || n.contains("tsens") ||
                        n.contains("core") || n.contains("cluster") || n.contains("silver") || n.contains("gold") ||
                        n.contains("prime") || n.contains("titanium") || n.contains("kryo") || n.contains("oryon") -> {
                    if (deg > cpuMax) cpuMax = deg
                }
            }
        }

        return ThermalSnapshot(
            cpuMax = cpuMax,
            gpuMax = gpuMax,
            socMax = maxOf(cpuMax, gpuMax),
            ddrMax = ddrMax,
            camMax = camMax,
            skinMax = skinMax,
            batSysfsZone = batSysfsZone,
            batHalZone = batHalZone
        )
    }

    /** Parses the first line of `/proc/stat` into `(totalJiffies, idleJiffies)`. */
    fun parseCpuStatLine(rawStat: String): Pair<Long, Long>? {
        val parts = rawStat.trim().split(WS_REGEX)
        if (parts.size < 8 || parts[0] != "cpu") return null
        var total = 0L
        for (i in 1..7) total += parts[i].toLongOrNull() ?: 0L
        val idle = (parts[4].toLongOrNull() ?: 0L) + (parts[5].toLongOrNull() ?: 0L)
        return total to idle
    }

    fun computeCpuLoadPct(prevTotal: Long, prevIdle: Long, curTotal: Long, curIdle: Long): Int {
        if (prevTotal < 0L || curTotal <= prevTotal) return -1
        val dTotal = curTotal - prevTotal
        val dIdle = (curIdle - prevIdle).coerceAtLeast(0L)
        return (((dTotal - dIdle) * 100L) / dTotal).toInt().coerceIn(0, 100)
    }

    fun extractForegroundPackage(fgActLine: String): String {
        val payload = fgActLine.removePrefix("FG_ACT=")
        val slashIdx = payload.indexOf('/')
        if (slashIdx <= 0) return ""
        return payload.substring(0, slashIdx).substringAfterLast(' ').trim()
    }

    fun formatAppRam(kb: Long, concise: Boolean): String {
        return if (concise) {
            when {
                kb >= 1_048_576L -> String.format(Locale.US, "%.1fG", kb / 1048576.0)
                kb > 0L -> "${kb / 1024L}M"
                else -> "--M"
            }
        } else {
            when {
                kb >= 1_048_576L -> String.format(Locale.US, "%.2fG", kb / 1048576.0)
                kb > 0L -> "${kb / 1024L}MB"
                else -> "--MB"
            }
        }
    }
}
