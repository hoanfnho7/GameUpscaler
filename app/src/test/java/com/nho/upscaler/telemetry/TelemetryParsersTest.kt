package com.nho.upscaler.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryParsersTest {

    @Test
    fun normalizeTempC_handlesMilliDeciAndDirectCelsius() {
        assertEquals(36.5f, TelemetryParsers.normalizeTempC(36500f), 0.01f)
        assertEquals(35.2f, TelemetryParsers.normalizeTempC(352f, isBatteryNode = true), 0.01f)
        assertEquals(18.5f, TelemetryParsers.normalizeTempC(18.5f, isBatteryNode = true), 0.01f)
        assertEquals(62.4f, TelemetryParsers.normalizeTempC(62.4f), 0.01f)
    }

    @Test
    fun normalizeGpuFreqMhz_normalizesHzKhzAndMhz() {
        assertEquals(1100, TelemetryParsers.normalizeGpuFreqMhz(1_100_000_000L))
        assertEquals(903, TelemetryParsers.normalizeGpuFreqMhz(903_000L))
        assertEquals(680, TelemetryParsers.normalizeGpuFreqMhz(680L))
        assertEquals(0, TelemetryParsers.normalizeGpuFreqMhz(0L))
        assertEquals(0, TelemetryParsers.normalizeGpuFreqMhz(10L))
        assertEquals(0, TelemetryParsers.normalizeGpuFreqMhz(5000L))
    }

    @Test
    fun parseThermalServiceDump_prefersLiveHalOverCachedAndIgnoresThresholds() {
        val dump = listOf(
            "Cached temperatures:",
            "  Temperature{mValue=99.0, mType=0, mName=cpu-0-0, mStatus=0}",
            "Current temperatures from HAL:",
            "  Temperature{mValue=54.2, mType=0, mName=cpu-0-0, mStatus=0}",
            "  Temperature{mValue=48.5, mType=1, mName=gpuss-0, mStatus=0}",
            "  Temperature{mValue=36.1, mType=2, mName=battery, mStatus=0}",
            "Temperature static thresholds:",
            "  Temperature{mValue=115.0, mType=0, mName=cpu-0-0, mStatus=0}"
        )

        val parsed = TelemetryParsers.parseThermalServiceDump(dump)
        assertEquals(3, parsed.size)
        assertEquals(Triple("cpu-0-0", 54.2f, 0), parsed[0])
        assertEquals(Triple("gpuss-0", 48.5f, 1), parsed[1])
        assertEquals(Triple("battery", 36.1f, 2), parsed[2])
    }

    @Test
    fun classifyThermalReadings_filtersNoisyZonesAndRoutesCategories() {
        val readings = listOf(
            Triple("cpu-0-0-step", 95.0f, -1),
            Triple("socd-bcl", 88.0f, -1),
            Triple("cpu-prime-max", 91.0f, -1),
            Triple("cpu-gold-0", 61.5f, -1),
            Triple("gpuss-0", 58.0f, -1),
            Triple("ddr-therm", 47.0f, -1),
            Triple("cam-flash-therm", 44.0f, -1),
            Triple("cam-ois-therm", 42.5f, -1),
            Triple("skin-msm-therm", 39.2f, -1),
            Triple("battery", 35.4f, -1)
        )

        val snap = TelemetryParsers.classifyThermalReadings(readings)
        assertTrue(snap.hasChipTemp)
        assertEquals(61.5f, snap.cpuMax, 0.01f)
        assertEquals(58.0f, snap.gpuMax, 0.01f)
        assertEquals(61.5f, snap.socMax, 0.01f)
        assertEquals(47.0f, snap.ddrMax, 0.01f)
        assertEquals(42.5f, snap.camMax, 0.01f)
        assertEquals(39.2f, snap.skinMax, 0.01f)
        assertEquals(35.4f, snap.batSysfsZone, 0.01f)
    }

    @Test
    fun cpuStatAndLoad_computesAccuratePercentage() {
        val t0 = TelemetryParsers.parseCpuStatLine("cpu  100 20 80 800 0 0 0 0 0 0")
        val t1 = TelemetryParsers.parseCpuStatLine("cpu  160 30 110 900 0 0 0 0 0 0")
        assertNotNull(t0)
        assertNotNull(t1)
        assertNull(TelemetryParsers.parseCpuStatLine("intr 12345"))

        // dTotal = 1200 - 1000 = 200, dIdle = 900 - 800 = 100 => 50% busy
        val load = TelemetryParsers.computeCpuLoadPct(t0!!.first, t0.second, t1!!.first, t1.second)
        assertEquals(50, load)
        assertEquals(-1, TelemetryParsers.computeCpuLoadPct(-1L, 0L, t1.first, t1.second))
    }

    @Test
    fun extractForegroundPackage_parsesActivityManagerDump() {
        val line = "FG_ACT=topResumedActivity=ActivityRecord{a1b2c3 u0 com.kurogame.wutheringwaves.global/com.epicgames.ue4.GameActivity t42}"
        assertEquals("com.kurogame.wutheringwaves.global", TelemetryParsers.extractForegroundPackage(line))
        assertEquals("", TelemetryParsers.extractForegroundPackage("FG_ACT="))
    }

    @Test
    fun formatAppRam_formatsMbAndGb() {
        assertEquals("--MB", TelemetryParsers.formatAppRam(0L, concise = false))
        assertEquals("--M", TelemetryParsers.formatAppRam(0L, concise = true))
        assertEquals("512MB", TelemetryParsers.formatAppRam(512L * 1024L, concise = false))
        assertEquals("512M", TelemetryParsers.formatAppRam(512L * 1024L, concise = true))
        assertEquals("2.50G", TelemetryParsers.formatAppRam((2.5 * 1048576.0).toLong(), concise = false))
        assertEquals("2.5G", TelemetryParsers.formatAppRam((2.5 * 1048576.0).toLong(), concise = true))
    }

    @Test
    fun fpsStatsTracker_computesLayerFpsJankAndIgnoresOverlay() {
        val tracker = FpsStatsTracker()
        assertTrue(tracker.isIgnoredLayer("com.nho.upscaler/HudOverlay#0"))
        assertFalse(tracker.isIgnoredLayer("SurfaceView[com.miHoYo.GenshinImpact/UnityPlayerActivity]#0"))

        val dumpT0 = """
            statsEnabled = 1
            totalFrames = 1000
            jankyFrames = 10
            layerName = com.nho.upscaler/HudOverlay#0
            totalFrames = 500
            jankyFrames = 0
            layerName = SurfaceView[com.miHoYo.GenshinImpact/UnityPlayerActivity]#0
            totalFrames = 100
            jankyFrames = 2
        """.trimIndent()

        val dumpT1 = """
            statsEnabled = 1
            totalFrames = 1060
            jankyFrames = 13
            layerName = com.nho.upscaler/HudOverlay#0
            totalFrames = 620
            jankyFrames = 0
            layerName = SurfaceView[com.miHoYo.GenshinImpact/UnityPlayerActivity]#0
            totalFrames = 160
            jankyFrames = 5
        """.trimIndent()

        val first = tracker.updateSample("com.miHoYo.GenshinImpact", dumpT0, drmFpsFallback = 0f, nowNs = 1_000_000_000L)
        assertEquals(-1f, first.fps, 0.01f)

        val second = tracker.updateSample("com.miHoYo.GenshinImpact", dumpT1, drmFpsFallback = 0f, nowNs = 2_000_000_000L)
        assertEquals(60.0f, second.fps, 0.1f)
        assertEquals(16.66f, second.frameTimeMs, 0.2f)
        assertEquals(3, second.jankDelta)
    }

    @Test
    fun fpsStatsTracker_usesDrmFallbackWhenTimestatsIdle() {
        val tracker = FpsStatsTracker()
        val idleDump = """
            statsEnabled = 1
            totalFrames = 100
            jankyFrames = 0
        """.trimIndent()

        tracker.updateSample("", idleDump, drmFpsFallback = 0f, nowNs = 1_000_000_000L)
        val res = tracker.updateSample("", idleDump, drmFpsFallback = 120.0f, nowNs = 2_000_000_000L)
        assertEquals(120.0f, res.fps, 0.1f)
        assertEquals(8.33f, res.frameTimeMs, 0.1f)
    }
}
