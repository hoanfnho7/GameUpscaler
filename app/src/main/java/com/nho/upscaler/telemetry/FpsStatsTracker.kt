package com.nho.upscaler.telemetry

import kotlin.math.abs

data class FpsTickResult(
    val fps: Float,
    val frameTimeMs: Float,
    val jankDelta: Int
)

/**
 * Stateful SurfaceFlinger `--timestats` + DRM fallback FPS and rolling frame-time calculator.
 * Decoupled from Android Service APIs so it can be unit-tested cleanly on the JVM.
 */
class FpsStatsTracker {
    private var prevLayerFrames = HashMap<String, Long>(16)
    private var prevLayerJanks = HashMap<String, Long>(16)
    private var prevGlobalFrames = -1L
    private var prevGlobalJanks = -1L
    private var lastSampleNs = 0L
    private var emptyFpsTicks = 0
    private var hasValidFpsSample = false
    private var lastDrmFps = -1f
    private val frameTimeWindow = ArrayDeque<Float>(10)

    @Volatile
    var lastFps: Float = -1f
        private set

    @Volatile
    var lastFrameTimeMs: Float = -1f
        private set

    @Volatile
    var frozenDrmTicks: Int = 0
        private set

    @Volatile
    var initializedStatsForPkg: String? = null

    fun isIgnoredLayer(layer: String): Boolean {
        return layer.contains("com.nho.upscaler") ||
                layer.contains("gamecube") ||
                layer.contains("Wallpaper") ||
                layer.contains("StatusBar") ||
                layer.contains("NavigationBar") ||
                layer.contains("NotificationShade") ||
                layer.contains("ScreenDecor") ||
                layer.contains("Splash") ||
                layer.contains("Taskbar")
    }

    fun clearCache() {
        prevLayerFrames.clear()
        prevLayerJanks.clear()
    }

    fun updateSample(
        pkg: String,
        dump: String,
        drmFpsFallback: Float,
        nowNs: Long = System.nanoTime()
    ): FpsTickResult {
        var jankDeltaOut = 0
        var nextFps = if (hasValidFpsSample && lastFps >= 0f) lastFps else -1f

        if (dump.isNotEmpty()) {
            var statsEnabled = true
            var globalFrames = -1L
            var globalJanks = -1L
            var currentLayer = ""
            val currentLayerMap = HashMap<String, Long>(12)
            val currentJankMap = HashMap<String, Long>(12)

            var start = 0
            val len = dump.length
            while (start < len) {
                val end = dump.indexOf('\n', start).let { if (it < 0) len else it }
                val line = dump.substring(start, end).trim()
                start = end + 1

                if (line.startsWith("statsEnabled = 0")) {
                    statsEnabled = false
                } else if (line.startsWith("layerName =")) {
                    currentLayer = line.substring(11).trim()
                } else if (line.startsWith("totalFrames =")) {
                    val frames = line.substring(13).trim().toLongOrNull() ?: -1L
                    if (frames >= 0L) {
                        if (currentLayer.isEmpty()) {
                            if (globalFrames < 0L) globalFrames = frames
                        } else if (!isIgnoredLayer(currentLayer)) {
                            if (pkg.isEmpty() || currentLayer.contains(pkg)) {
                                val existing = currentLayerMap[currentLayer] ?: -1L
                                if (frames > existing) currentLayerMap[currentLayer] = frames
                            }
                        }
                    }
                } else if (line.startsWith("jankyFrames =")) {
                    val janks = line.substring(13).trim().toLongOrNull() ?: -1L
                    if (janks >= 0L) {
                        if (currentLayer.isEmpty()) {
                            if (globalJanks < 0L) globalJanks = janks
                        } else if (!isIgnoredLayer(currentLayer)) {
                            if (pkg.isEmpty() || currentLayer.contains(pkg)) {
                                val existing = currentJankMap[currentLayer] ?: -1L
                                if (janks > existing) currentJankMap[currentLayer] = janks
                            }
                        }
                    }
                }
            }

            if (!statsEnabled) initializedStatsForPkg = null

            if (lastSampleNs > 0L) {
                val dtSec = (nowNs - lastSampleNs) / 1_000_000_000.0
                if (dtSec >= 0.12) {
                    var maxLayerDelta = 0L
                    var maxLayerName = ""
                    for ((layer, frames) in currentLayerMap) {
                        val prev = prevLayerFrames[layer]
                        if (prev != null && frames >= prev) {
                            val delta = frames - prev
                            if (delta > maxLayerDelta) {
                                maxLayerDelta = delta
                                maxLayerName = layer
                            }
                        }
                    }

                    val layerJankDelta = if (maxLayerName.isNotEmpty()) {
                        val curJ = currentJankMap[maxLayerName] ?: -1L
                        val prevJ = prevLayerJanks[maxLayerName] ?: -1L
                        if (curJ >= 0L && prevJ >= 0L && curJ > prevJ) (curJ - prevJ) else 0L
                    } else 0L

                    val globalJankDelta = if (prevGlobalJanks >= 0L && globalJanks > prevGlobalJanks) {
                        globalJanks - prevGlobalJanks
                    } else 0L

                    val globalDelta = if (prevGlobalFrames >= 0L && globalFrames >= prevGlobalFrames) {
                        globalFrames - prevGlobalFrames
                    } else 0L

                    prevLayerFrames = currentLayerMap
                    prevLayerJanks = currentJankMap
                    prevGlobalFrames = globalFrames
                    prevGlobalJanks = globalJanks
                    lastSampleNs = nowNs

                    val bestJankDelta = if (maxLayerName.isNotEmpty() && layerJankDelta > 0L) layerJankDelta else globalJankDelta
                    if (bestJankDelta > 0L) {
                        jankDeltaOut = bestJankDelta.toInt()
                    }

                    val bestDelta = if (pkg.isNotEmpty() && maxLayerDelta > 0L) maxLayerDelta else maxOf(maxLayerDelta, globalDelta)

                    if (bestDelta > 0L) {
                        emptyFpsTicks = 0
                        frozenDrmTicks = 0
                        hasValidFpsSample = true
                        nextFps = (bestDelta / dtSec).toFloat().coerceIn(1f, 240f)
                    } else {
                        emptyFpsTicks++
                        if (emptyFpsTicks >= 6) initializedStatsForPkg = null

                        var usedDrm = false
                        if (drmFpsFallback > 1f) {
                            if (abs(drmFpsFallback - lastDrmFps) < 0.01f) {
                                frozenDrmTicks++
                            } else {
                                frozenDrmTicks = 0
                            }
                            lastDrmFps = drmFpsFallback
                            if (frozenDrmTicks < 4) {
                                hasValidFpsSample = true
                                nextFps = drmFpsFallback.coerceIn(1f, 240f)
                                usedDrm = true
                            }
                        }

                        if (!usedDrm && hasValidFpsSample) {
                            nextFps = if (emptyFpsTicks <= 2 && lastFps > 0f) lastFps else 0f
                        }
                    }
                } else if (lastFps >= 0f) {
                    nextFps = lastFps
                }
            } else {
                prevLayerFrames = currentLayerMap
                prevLayerJanks = currentJankMap
                prevGlobalFrames = globalFrames
                prevGlobalJanks = globalJanks
                lastSampleNs = nowNs
            }
        }

        lastFps = nextFps
        if (nextFps > 1f) {
            val instFt = (1000f / nextFps).coerceIn(4f, 500f)
            if (frameTimeWindow.size >= 8) frameTimeWindow.removeFirst()
            frameTimeWindow.addLast(instFt)
            lastFrameTimeMs = frameTimeWindow.average().toFloat()
        } else if (nextFps <= 0f) {
            frameTimeWindow.clear()
            lastFrameTimeMs = -1f
        }

        return FpsTickResult(lastFps, lastFrameTimeMs, jankDeltaOut)
    }
}
