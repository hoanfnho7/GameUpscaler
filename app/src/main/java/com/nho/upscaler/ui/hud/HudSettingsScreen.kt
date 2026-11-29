package com.nho.upscaler.ui.hud

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddModerator
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nho.upscaler.ui.theme.TechAmber
import com.nho.upscaler.ui.theme.TechBlue
import com.nho.upscaler.ui.theme.TechEmerald
import com.nho.upscaler.ui.theme.TechRed
import com.nho.upscaler.ui.theme.VoltLime
import java.util.Locale

@Composable
fun HudSettingsScreen(
    viewModel: HudSettingsViewModel,
    lang: String = "VI"
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.init(context)
    }

    val accentColors = listOf(
        VoltLime,
        Color(0xFFFFFFFF),
        TechBlue,
        Color(0xFFFACC15)
    )
    val currentAccent = accentColors.getOrElse(uiState.colorAccentIdx) { VoltLime }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (lang == "VI") "HUD OVERLAY & THÔNG SỐ PHẦN CỨNG" else "HUD OVERLAY & HARDWARE TELEMETRY",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (lang == "VI") "Cài đặt Thanh đo Nổi" else "HUD Settings",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (lang == "VI")
                            "Tùy biến hiển thị thông số hiệu năng phần cứng thời gian thực khi chơi game."
                        else
                            "Customize real-time performance overlay when playing games.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Live Preview Canvas
            item {
                LiveHudPreviewCanvas(
                    uiState = uiState,
                    accentColor = currentAccent,
                    lang = lang
                )
            }

            // Hero Toggle CTA Button
            item {
                Button(
                    onClick = { viewModel.toggleActualHud(context) },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (uiState.isHudActive) TechRed else MaterialTheme.colorScheme.primary,
                        contentColor = if (uiState.isHudActive) Color.White else MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Icon(
                        imageVector = if (uiState.isHudActive) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (uiState.isHudActive) {
                            if (lang == "VI") "DỪNG THANH ĐO NỔI (STOP HUD)" else "STOP FLOATING HUD"
                        } else {
                            if (lang == "VI") "BẬT THANH ĐO NỔI NGAY (TEST HUD)" else "START FLOATING HUD"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Appearance Controls Panel
            item {
                HudAppearanceCard(
                    uiState = uiState,
                    accentColors = accentColors,
                    lang = lang,
                    onLayoutChange = { viewModel.setLayoutPreset(it, context) },
                    onScaleChange = { viewModel.setScale(it, context) },
                    onHideLabelsChange = { viewModel.setHideLabels(it, context) },
                    onOpacityChange = { viewModel.setOpacity(it, context) },
                    onColorChange = { viewModel.setColorAccent(it, context) },
                    onPollingRateChange = { viewModel.setPollingRate(it, context) }
                )
            }

            // Thermal Guard Protection Card (Scene Sensor Rules)
            item {
                ThermalGuardCard(
                    enabled = uiState.thermalGuardEnabled,
                    tempLimit = uiState.thermalGuardTempLimit,
                    batMin = uiState.thermalGuardBatMin,
                    autoReset = uiState.thermalGuardAutoReset,
                    dualCellBattery = uiState.dualCellBattery,
                    lang = lang,
                    onToggleEnabled = { viewModel.setThermalGuardEnabled(it, context) },
                    onSelectTempLimit = { viewModel.setThermalGuardTempLimit(it, context) },
                    onSelectBatMin = { viewModel.setThermalGuardBatMin(it, context) },
                    onToggleAutoReset = { viewModel.setThermalGuardAutoReset(it, context) },
                    onToggleDualCell = { viewModel.setDualCellBattery(it, context) }
                )
            }

            // 14 Telemetry Metrics Toggles
            item {
                HudMetricsListCard(
                    metricsMap = uiState.metricsMap,
                    lang = lang,
                    onToggleMetric = { viewModel.toggleMetric(it, context) }
                )
            }

            // 3 System Utilities Row
            item {
                HudUtilityActionsRow(
                    lang = lang,
                    onResetCoords = { viewModel.resetHudCoordinates(context) },
                    onInspectSensors = { viewModel.openThermalDialog(context) },
                    onAddQsTile = { viewModel.openQsTileDialog() }
                )
            }
        }
    }

    // Thermal Sensors Dialog (Real-time polling)
    if (uiState.isThermalDialogOpen) {
        ThermalSensorsDialog(
            sensors = uiState.thermalSensors,
            lang = lang,
            onDismiss = { viewModel.closeThermalDialog() }
        )
    }

    // Quick Settings Tile Guide Dialog
    if (uiState.isQsTileDialogOpen) {
        QsTileGuideDialog(
            lang = lang,
            onDismiss = { viewModel.closeQsTileDialog() }
        )
    }
}

private data class PreviewMetric(
    val vLabel: String,
    val hLabel: String,
    val isSuffix: Boolean = false,
    val fullVal: String,
    val conciseVal: String,
    val color: Color,
    val prominent: Boolean = false
)

@Composable
private fun LiveHudPreviewCanvas(
    uiState: HudSettingsUiState,
    accentColor: Color,
    lang: String
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (lang == "VI") "KHUNG MÔ PHỎNG THỜI GIAN THỰC" else "REAL-TIME SIMULATION PREVIEW",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Simulated Game Screen - Flexibly expands to fit preview content
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 110.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF0F172A),
                                Color(0xFF1E1B4B),
                                Color(0xFF0C0E11)
                            )
                        )
                    )
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                val bgAlpha = (uiState.bgOpacity / 100f).coerceIn(0f, 1f)
                val pillBg = if (bgAlpha <= 0.02f) Color.Transparent else Color(0xFF0C0E11).copy(alpha = bgAlpha)
                val isVertical = uiState.layoutPreset == HudLayoutPreset.VERTICAL
                val isConcise = uiState.hideLabels
                val cornerRadius = if (isVertical) 14.dp else 12.dp
                val pillBorder = when {
                    bgAlpha <= 0.02f -> Color.Transparent
                    isVertical && !isConcise -> Color(0x2EFFFFFF)
                    else -> accentColor.copy(alpha = 0.45f)
                }

                val mutedLabel = Color(0xFF94A3B8)
                val cyanColor = Color(0xFF22D3EE)
                val slate300 = Color(0xFFCBD5E1)
                val sepColor = if (isConcise) Color(0xFF64748B) else Color(0xFF475569)
                val separator = if (isConcise) "·" else "|"

                val previewMetrics = mutableListOf<PreviewMetric>()
                if (uiState.metricsMap["m_fps"] != false) {
                    previewMetrics.add(PreviewMetric("FPS", "FPS", isSuffix = true, fullVal = "59.8", conciseVal = "59.8", color = accentColor, prominent = true))
                }
                if (uiState.metricsMap["m_frametime"] == true) {
                    previewMetrics.add(PreviewMetric("FT", "", fullVal = "16.7ms", conciseVal = "16.7ms", color = slate300))
                }
                if (isConcise && !isVertical) {
                    if (uiState.metricsMap["m_watt"] != false) previewMetrics.add(PreviewMetric("PWR", "", fullVal = if (uiState.dualCellBattery) "9.6W" else "4.8W", conciseVal = if (uiState.dualCellBattery) "9.6W" else "4.8W", color = TechAmber))
                    if (uiState.metricsMap["m_cpu_load"] == true) previewMetrics.add(PreviewMetric("CPU%", "CPU", fullVal = "42%", conciseVal = "42%", color = TechBlue))
                    if (uiState.metricsMap["m_gpu"] != false) previewMetrics.add(PreviewMetric("GPU", "GPU", fullVal = "65%", conciseVal = "65%", color = cyanColor))
                    if (uiState.metricsMap["m_gpu_freq"] == true) previewMetrics.add(PreviewMetric("GCLK", "GPU", fullVal = "680MHz", conciseVal = "680M", color = cyanColor))
                    if (uiState.metricsMap["m_vram"] == true) previewMetrics.add(PreviewMetric("VRM", "VRAM", fullVal = "650MB", conciseVal = "650M", color = slate300))
                    if (uiState.metricsMap["m_bat_temp"] != false) previewMetrics.add(PreviewMetric("PIN", "Pin", fullVal = "36.2°C", conciseVal = "36°", color = TechEmerald))
                    if (uiState.metricsMap["m_soc_temp"] != false) previewMetrics.add(PreviewMetric("SOC", "SoC", fullVal = "41.5°C", conciseVal = "42°", color = accentColor))
                    if (uiState.metricsMap["m_app_ram"] == true) previewMetrics.add(PreviewMetric("APP", "App", fullVal = "720MB", conciseVal = "720M", color = Color(0xFFDDD6FE)))
                    if (uiState.metricsMap["m_ram"] != false) previewMetrics.add(PreviewMetric("RAM", "RAM", fullVal = "6.8/12G", conciseVal = "6.8G", color = Color.White))
                } else {
                    if (uiState.metricsMap["m_bat_temp"] != false) previewMetrics.add(PreviewMetric("PIN", "Pin", fullVal = "36.2°C", conciseVal = "36°", color = TechEmerald))
                    if (uiState.metricsMap["m_soc_temp"] != false) previewMetrics.add(PreviewMetric("SOC", "SoC", fullVal = "41.5°C", conciseVal = "42°", color = accentColor))
                    if (uiState.metricsMap["m_watt"] != false) previewMetrics.add(PreviewMetric("PWR", "", fullVal = if (uiState.dualCellBattery) "9.6W" else "4.8W", conciseVal = if (uiState.dualCellBattery) "9.6W" else "4.8W", color = TechAmber))
                    if (uiState.metricsMap["m_cpu_load"] == true) previewMetrics.add(PreviewMetric("CPU%", "CPU", fullVal = "42%", conciseVal = "42%", color = TechBlue))
                    if (uiState.metricsMap["m_gpu"] != false) previewMetrics.add(PreviewMetric("GPU", "GPU", fullVal = "65%", conciseVal = "65%", color = cyanColor))
                    if (uiState.metricsMap["m_gpu_freq"] == true) previewMetrics.add(PreviewMetric("GCLK", "GPU", fullVal = "680MHz", conciseVal = "680M", color = cyanColor))
                    if (uiState.metricsMap["m_vram"] == true) previewMetrics.add(PreviewMetric("VRM", "VRAM", fullVal = "650MB", conciseVal = "650M", color = slate300))
                    if (uiState.metricsMap["m_app_ram"] == true) previewMetrics.add(PreviewMetric("APP", "App", fullVal = "720MB", conciseVal = "720M", color = Color(0xFFDDD6FE)))
                    if (uiState.metricsMap["m_ram"] != false) previewMetrics.add(PreviewMetric("RAM", "RAM", fullVal = "6.8/12G", conciseVal = "6.8G", color = Color.White))
                }
                if (previewMetrics.isEmpty()) {
                    previewMetrics.add(PreviewMetric("FPS", "FPS", isSuffix = true, fullVal = "59.8", conciseVal = "59.8", color = accentColor, prominent = true))
                }

                Box(
                    modifier = Modifier
                        .graphicsLayer(
                            scaleX = uiState.scaleLevel.coerceIn(0.3f, 1.5f),
                            scaleY = uiState.scaleLevel.coerceIn(0.3f, 1.5f)
                        )
                        .clip(RoundedCornerShape(cornerRadius))
                        .background(pillBg)
                        .border(1.dp, pillBorder, RoundedCornerShape(cornerRadius))
                        .padding(
                            horizontal = if (isVertical && isConcise) 10.dp else 12.dp,
                            vertical = if (isVertical) 10.dp else 7.dp
                        )
                ) {
                    if (!isVertical) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            val perRow = if (isConcise) 4 else 3
                            previewMetrics.chunked(perRow).forEach { rowItems ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    rowItems.forEachIndexed { i, item ->
                                        if (i > 0) {
                                            Text(
                                                text = separator,
                                                fontSize = 11.sp,
                                                color = sepColor,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        if (isConcise) {
                                            Text(
                                                text = item.conciseVal,
                                                fontSize = if (item.prominent) 13.sp else 11.sp,
                                                color = item.color,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        } else if (item.isSuffix) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Text(
                                                    text = item.fullVal,
                                                    fontSize = 13.sp,
                                                    color = item.color,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.ExtraBold
                                                )
                                                Text(
                                                    text = item.hLabel,
                                                    fontSize = 9.sp,
                                                    color = mutedLabel,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            }
                                        } else if (item.hLabel.isNotEmpty()) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Text(
                                                    text = item.hLabel,
                                                    fontSize = 10.sp,
                                                    color = mutedLabel,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                                Text(
                                                    text = item.fullVal,
                                                    fontSize = 11.sp,
                                                    color = item.color,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        } else {
                                            Text(
                                                text = item.fullVal,
                                                fontSize = 11.sp,
                                                color = item.color,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else if (isConcise) {
                        // Variant 2B: Narrow Centered Vertical Column
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.width(56.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(accentColor)
                            )
                            Spacer(modifier = Modifier.height(1.dp))
                            previewMetrics.forEachIndexed { idx, item ->
                                Text(
                                    text = item.conciseVal,
                                    fontSize = if (idx == 0 && item.prominent) 13.sp else 11.sp,
                                    color = item.color,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = if (idx == 0 && item.prominent) FontWeight.Black else FontWeight.Bold
                                )
                                if (idx == 0 && previewMetrics.size > 1) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(1.dp)
                                            .background(Color(0x1FFFFFFF))
                                    )
                                }
                            }
                        }
                    } else {
                        // Variant 2A: Labeled Vertical Card — Fixed 36dp label width + 10dp gap + tight aligned values
                        Column(
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(accentColor)
                                )
                                Text(
                                    text = "HUD",
                                    fontSize = 9.sp,
                                    color = mutedLabel,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "••",
                                    fontSize = 9.sp,
                                    color = Color(0xFF64748B),
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .width(92.dp)
                                    .height(1.dp)
                                    .background(Color(0x1FFFFFFF))
                            )
                            previewMetrics.forEach { item ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = item.vLabel,
                                        modifier = Modifier.width(36.dp),
                                        fontSize = 10.sp,
                                        color = mutedLabel,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = item.fullVal,
                                        fontSize = if (item.prominent) 13.sp else 11.sp,
                                        color = item.color,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = if (item.prominent) FontWeight.Black else FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HudAppearanceCard(
    uiState: HudSettingsUiState,
    accentColors: List<Color>,
    lang: String,
    onLayoutChange: (HudLayoutPreset) -> Unit,
    onScaleChange: (Float) -> Unit,
    onHideLabelsChange: (Boolean) -> Unit,
    onOpacityChange: (Int) -> Unit,
    onColorChange: (Int) -> Unit,
    onPollingRateChange: (PollingRatePreset) -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = if (lang == "VI") "TÙY CHỈNH GIAO DIỆN THANH ĐO" else "HUD APPEARANCE SETTINGS",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Layout Presets (2 options)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (lang == "VI") "Kiểu bố cục hiển thị" else "Layout Mode",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Option 1: Horizontal
                    val isHoriz = uiState.layoutPreset == HudLayoutPreset.HORIZONTAL
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isHoriz) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (isHoriz) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onLayoutChange(HudLayoutPreset.HORIZONTAL) }
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ViewStream,
                                contentDescription = null,
                                tint = if (isHoriz) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = if (lang == "VI") "Thanh ngang" else "Horizontal",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isHoriz) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Option 2: Vertical
                    val isVert = uiState.layoutPreset == HudLayoutPreset.VERTICAL
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isVert) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (isVert) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onLayoutChange(HudLayoutPreset.VERTICAL) }
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Dashboard,
                                contentDescription = null,
                                tint = if (isVert) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = if (lang == "VI") "Dạng dọc" else "Vertical",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isVert) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Slider: Kích thước HUD (0.4x - 1.5x)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (lang == "VI") "Kích thước thanh đo" else "Scale Factor",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp
                    )
                    Text(
                        text = String.format(Locale.US, "%.1fx (%d%%)", uiState.scaleLevel, (uiState.scaleLevel * 100).toInt()),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = uiState.scaleLevel.coerceIn(0.3f, 1.5f),
                    onValueChange = onScaleChange,
                    valueRange = 0.3f..1.5f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("0.4x", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("0.7x", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("1.0x", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("1.5x", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Switch: Chế độ siêu gọn (Chỉ hiện thông số, bỏ nhãn)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .clickable { onHideLabelsChange(!uiState.hideLabels) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = if (lang == "VI") "Chế độ siêu gọn (Ẩn nhãn chữ)" else "Ultra-compact (Hide labels)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = if (lang == "VI") "Rút gọn: 120.0 · 5.4W · 85% · 36° · 4.2G" else "Compact: 120.0 · 5.4W · 85% · 36° · 4.2G",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.hideLabels,
                    onCheckedChange = onHideLabelsChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            }

            // Slider: Độ mờ nền (0% - 100%)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (lang == "VI") "Độ mờ nền (Opacity)" else "Background Opacity",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "${uiState.bgOpacity}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = uiState.bgOpacity.toFloat(),
                    onValueChange = { onOpacityChange(it.toInt()) },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(if (lang == "VI") "0% (Trong suốt)" else "0% (Transparent)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (lang == "VI") "85% (Chuẩn)" else "85% (Standard)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (lang == "VI") "100% (Đen mờ)" else "100% (Solid)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Accent Color Selection
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        Text(
                            text = if (lang == "VI") "Màu chữ chủ đạo" else "Accent Color",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 15.sp
                        )
                        Text(
                            text = if (lang == "VI") "Tự chuyển đỏ khi Pin ≥ 43°C hoặc SoC ≥ 85°C" else "Turns red if Bat ≥ 43°C or SoC ≥ 85°C",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        accentColors.forEachIndexed { idx, color ->
                            val isSelected = uiState.colorAccentIdx == idx
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(color)
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color(0x44888888),
                                        shape = CircleShape
                                    )
                                    .clickable { onColorChange(idx) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF171E00))
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Polling Rate Presets
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (lang == "VI") "Tốc độ quét cảm biến" else "Telemetry Polling Rate",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PollingRatePreset.values().forEach { preset ->
                        val isSel = uiState.pollingRate == preset
                        val pLabel = when (preset) {
                            PollingRatePreset.AUTO -> if (lang == "VI") "Tự động" else "Auto"
                            PollingRatePreset.FAST -> "150ms"
                            PollingRatePreset.BALANCED -> "300ms"
                            PollingRatePreset.BATTERY_SAVER -> if (lang == "VI") "1s (Tiết kiệm)" else "1s (Saver)"
                        }
                        Surface(
                            shape = CircleShape,
                            color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(
                                1.dp,
                                if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .clickable { onPollingRateChange(preset) }
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = pLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThermalGuardCard(
    enabled: Boolean,
    tempLimit: Int,
    batMin: Int,
    autoReset: Boolean,
    dualCellBattery: Boolean,
    lang: String,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectTempLimit: (Int) -> Unit,
    onSelectBatMin: (Int) -> Unit,
    onToggleAutoReset: (Boolean) -> Unit,
    onToggleDualCell: (Boolean) -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, if (enabled) TechAmber.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (enabled) TechAmber.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.AddModerator,
                            contentDescription = null,
                            tint = if (enabled) TechAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (lang == "VI") "Thermal Guard (Bảo vệ Nhiệt & Pin)" else "Thermal Guard (Temp & Battery Rules)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (lang == "VI") "Cảnh báo nóng máy / pin yếu & tự bảo vệ khi chơi game" else "Alert on overheating / low battery & auto-protect",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF1F1600),
                        checkedTrackColor = TechAmber,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            }

            if (enabled) {
                // Battery Temp Limit Chips
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (lang == "VI") "Ngưỡng nhiệt độ Pin cảnh báo" else "Battery Temperature Limit",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${tempLimit}°C",
                            style = MaterialTheme.typography.labelSmall,
                            color = TechRed,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(42, 43, 44, 45, 46).forEach { deg ->
                            val isSel = tempLimit == deg
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSel) TechRed else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectTempLimit(deg) }
                            ) {
                                Box(modifier = Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "${deg}°",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSel) Color.White else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Low Battery Threshold Chips
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (lang == "VI") "Ngưỡng Pin yếu (khi không sạc)" else "Low Battery Threshold (unplugged)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${batMin}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = TechAmber,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(10, 15, 20, 25).forEach { pct ->
                            val isSel = batMin == pct
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSel) TechAmber else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectBatMin(pct) }
                            ) {
                                Box(modifier = Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "${pct}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSel) Color(0xFF1F1600) else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Auto-reset SSAA switch
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = if (lang == "VI") "Tự động hạ SSAA về gốc" else "Auto-Reset SSAA to Native",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (lang == "VI") "Tự chạy wm reset khi chạm ngưỡng nóng / pin yếu" else "Automatically resets resolution on trigger",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoReset,
                        onCheckedChange = onToggleAutoReset,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = TechRed,
                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            uncheckedTrackColor = MaterialTheme.colorScheme.surface
                        )
                    )
                }
            }

            // Dual-Cell Battery (2S Fast-Charge Wattage Calibration) — always accessible
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = if (lang == "VI") "Pin 2 Cell (Nhân đôi công suất 2x)" else "Dual-Cell Battery (2x Watts)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (lang == "VI")
                            "Bật nếu máy sạc siêu nhanh (iQOO/OnePlus/Realme) bị đo hụt 1 nửa Watt"
                        else
                            "Enable if 2S fast-charge phone reports half real wattage",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = dualCellBattery,
                    onCheckedChange = onToggleDualCell,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF1F1600),
                        checkedTrackColor = TechAmber,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        }
    }
}

@Composable
private fun HudMetricsListCard(
    metricsMap: Map<String, Boolean>,
    lang: String,
    onToggleMetric: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val enabledCount = metricsMap.count { it.value }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (lang == "VI") "CÁC THÔNG SỐ HIỂN THỊ TRÊN THANH ĐO" else "DISPLAYED TELEMETRY METRICS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (lang == "VI") "$enabledCount/17 Kích hoạt" else "$enabledCount/17 Enabled",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }

            // 17 Items
            val metricsList = if (lang == "VI") {
                listOf(
                    MetricItemDef("m_fps", "Tốc độ khung hình (FPS)", "Hiển thị real-time FPS đo chính xác 0.1", Icons.Default.Speed),
                    MetricItemDef("m_frametime", "Thời gian khung hình (ms)", "Frame-time mượt hóa 8 mẫu gần nhất (16.7ms)", Icons.Default.Speed),
                    MetricItemDef("m_watt", "Công suất điện (Watt)", "Điện năng tiêu thụ phần cứng tức thời (W)", Icons.Default.BatteryChargingFull),
                    MetricItemDef("m_cpu_load", "Mức tải CPU (%)", "Tổng phần trăm tải các nhân CPU (/proc/stat)", Icons.Default.DeveloperBoard),
                    MetricItemDef("m_gpu", "Mức tải GPU (%)", "Tỷ lệ chiếm dụng nhân đồ họa GPU", Icons.Default.DeveloperBoard),
                    MetricItemDef("m_gpu_freq", "Xung nhịp GPU (MHz)", "Tần số xung nhịp nhân đồ họa Adreno / Mali", Icons.Default.Speed),
                    MetricItemDef("m_vram", "Bộ nhớ đồ họa VRAM (MB)", "Dung lượng VRAM buffer đang dùng", Icons.Default.Memory),
                    MetricItemDef("m_cpu_freq", "Xung nhịp CPU (GHz)", "Tần số xung nhịp cụm nhân CPU", Icons.Default.Speed),
                    MetricItemDef("m_bat_temp", "Nhiệt độ Pin (°C)", "Cảm biến nhiệt độ cell pin & mạch sạc", Icons.Default.Thermostat),
                    MetricItemDef("m_soc_temp", "Nhiệt độ đỉnh SoC (°C)", "Điểm nóng cao nhất trên die vi xử lý", Icons.Default.Thermostat),
                    MetricItemDef("m_cpu_temp", "Nhiệt độ lõi CPU (°C)", "Cảm biến nhiệt độ nhân CPU Prime/Gold", Icons.Default.Thermostat),
                    MetricItemDef("m_gpu_temp", "Nhiệt độ lõi GPU (°C)", "Cảm biến nhiệt vùng bóng bán dẫn đồ họa", Icons.Default.Thermostat),
                    MetricItemDef("m_ddr_temp", "Nhiệt độ RAM DDR (°C)", "Cảm biến nhiệt độ chip nhớ RAM DDR", Icons.Default.Memory),
                    MetricItemDef("m_cam_temp", "Nhiệt độ cụm Camera (°C)", "Nhiệt tản lan sang khu vực mô-đun camera", Icons.Default.CameraAlt),
                    MetricItemDef("m_skin_temp", "Nhiệt độ vỏ / bo mạch (°C)", "Nhiệt độ khung viền/mặt lưng tiếp xúc tay", Icons.Default.PhoneAndroid),
                    MetricItemDef("m_ram", "RAM Hệ thống (GB)", "Tổng dung lượng RAM đang dùng trên toàn máy", Icons.Default.Memory),
                    MetricItemDef("m_app_ram", "RAM App / Game (MB/GB)", "Mức RAM (VmRSS) riêng của app/game đang mở", Icons.Default.Memory)
                )
            } else {
                listOf(
                    MetricItemDef("m_fps", "Frame Rate (FPS)", "Real-time 0.1 precise frame rate", Icons.Default.Speed),
                    MetricItemDef("m_frametime", "Frame-Time (ms)", "8-frame rolling average frame pacing (ms)", Icons.Default.Speed),
                    MetricItemDef("m_watt", "Power Consumption (Watt)", "Instant hardware electrical draw (W)", Icons.Default.BatteryChargingFull),
                    MetricItemDef("m_cpu_load", "CPU Utilization (%)", "Total CPU core load percentage (/proc/stat)", Icons.Default.DeveloperBoard),
                    MetricItemDef("m_gpu", "GPU Utilization (%)", "GPU graphics core utilization percentage", Icons.Default.DeveloperBoard),
                    MetricItemDef("m_gpu_freq", "GPU Frequency (MHz)", "Real-time Adreno / Mali GPU clock speed", Icons.Default.Speed),
                    MetricItemDef("m_vram", "GPU VRAM Buffer (MB)", "Current allocated VRAM memory", Icons.Default.Memory),
                    MetricItemDef("m_cpu_freq", "CPU Frequency (GHz)", "CPU core cluster clock speed", Icons.Default.Speed),
                    MetricItemDef("m_bat_temp", "Battery Temp (°C)", "Battery cell and charging circuit temp", Icons.Default.Thermostat),
                    MetricItemDef("m_soc_temp", "SoC Peak Temp (°C)", "Hottest die sensor on SoC processor", Icons.Default.Thermostat),
                    MetricItemDef("m_cpu_temp", "CPU Core Temp (°C)", "Prime/Performance CPU cluster temperature", Icons.Default.Thermostat),
                    MetricItemDef("m_gpu_temp", "GPU Core Temp (°C)", "Graphics hardware silicon temperature", Icons.Default.Thermostat),
                    MetricItemDef("m_ddr_temp", "RAM DDR Temp (°C)", "DDR RAM memory IC temperature", Icons.Default.Memory),
                    MetricItemDef("m_cam_temp", "Camera Cluster Temp (°C)", "Thermal dissipation near camera sensor", Icons.Default.CameraAlt),
                    MetricItemDef("m_skin_temp", "Chassis / Skin Temp (°C)", "Outer body and grip touch temperature", Icons.Default.PhoneAndroid),
                    MetricItemDef("m_ram", "System RAM (GB)", "Total system-wide active RAM usage", Icons.Default.Memory),
                    MetricItemDef("m_app_ram", "App / Game RAM (MB/GB)", "Active foreground app/game memory (VmRSS)", Icons.Default.Memory)
                )
            }

            metricsList.forEach { item ->
                val isChecked = metricsMap[item.key] ?: false
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = null,
                                tint = if (isChecked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }

                    Switch(
                        checked = isChecked,
                        onCheckedChange = { onToggleMetric(item.key) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = MaterialTheme.colorScheme.primary,
                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            uncheckedTrackColor = MaterialTheme.colorScheme.surface
                        )
                    )
                }
            }
        }
    }
}

private data class MetricItemDef(
    val key: String,
    val title: String,
    val desc: String,
    val icon: ImageVector
)

@Composable
private fun HudUtilityActionsRow(
    lang: String,
    onResetCoords: () -> Unit,
    onInspectSensors: () -> Unit,
    onAddQsTile: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Tile 1: Quick Settings
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .clickable { onAddQsTile() }
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AddModerator,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = if (lang == "VI") "Phím tắt QS" else "QS Tile",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Tile 2: Reset position
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .clickable { onResetCoords() }
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.RestartAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = if (lang == "VI") "Reset Vị Trí" else "Reset Pos",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Tile 3: Inspect thermal zones
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .clickable { onInspectSensors() }
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Thermostat,
                    contentDescription = null,
                    tint = TechRed,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = if (lang == "VI") "Soi Cảm Biến" else "Thermal Zones",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun ThermalSensorsDialog(
    sensors: List<Pair<String, Float>>,
    lang: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (lang == "VI") "CẢM BIẾN NHIỆT ZONE" else "THERMAL ZONE SENSORS",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (lang == "VI") "Đang đo thời gian thực (1s/lần)..." else "Real-time reading (1s/tick)...",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        text = {
            if (sensors.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(150.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (lang == "VI") "Đang quét cảm biến phần cứng..." else "Scanning hardware sensors...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(sensors) { (name, temp) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f°C", temp),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (temp >= 43f) TechRed else MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
            ) {
                Text(if (lang == "VI") "Đóng" else "Close", fontWeight = FontWeight.Bold)
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp)
    )
}

@Composable
private fun QsTileGuideDialog(
    lang: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (lang == "VI") "THÊM QUICK SETTINGS TILE" else "ADD QUICK SETTINGS TILE",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (lang == "VI")
                        "Để bật/tắt nhanh HUD trực tiếp từ thanh thông báo mà không cần mở app:"
                    else
                        "To quickly toggle the floating HUD directly from the notification shade:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (lang == "VI")
                        "1. Vuốt thanh thông báo Android xuống 2 lần.\n2. Bấm vào nút Chỉnh sửa / Cây bút.\n3. Kéo ô 'HUD Game' vào bảng phím tắt nhanh.\n4. Xong! Bấm ô này bất cứ lúc nào để bật/tắt HUD nổi."
                    else
                        "1. Swipe down Android notification shade twice.\n2. Tap the Edit / Pencil button.\n3. Drag 'Game HUD' into quick settings panel.\n4. Done! Tap this tile anytime to toggle overlay.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
            ) {
                Text(if (lang == "VI") "Đã hiểu" else "Got it", fontWeight = FontWeight.Bold)
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp)
    )
}
