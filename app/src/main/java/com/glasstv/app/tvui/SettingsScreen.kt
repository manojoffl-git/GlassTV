package com.glasstv.app.tvui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasstv.app.data.TvState

/**
 * Phase 9 Settings Screen:
 * Wallpaper, accent colour, glass strength, animation speed, widgets count,
 * lock timeout, Low effects mode, Chromecast IP, and website catalog URL.
 */
@Composable
fun SettingsScreen(
    state: TvState,
    chromecastIp: String,
    catalogUrl: String,
    clockText: String,
    modeLabel: String,
) {
    val rows = listOf(
        "Wallpaper" to state.wallpaperPreset.label,
        "Accent Colour" to state.accentPreset.label,
        "Glass Strength" to "${(state.glassStrength * 100).toInt()}%",
        "Animation Speed" to state.animationSpeed,
        "Lock Timeout" to if (state.lockTimeoutMinutes == 0) "Off" else "${state.lockTimeoutMinutes} min",
        "Low Effects Mode" to if (state.lowEffectsMode) "ON (cooler)" else "OFF (full blur)",
        "Lock Screen Widgets" to "${state.enabledWidgets.size} active",
        "Picture Mode" to modeLabel,
        "Chromecast IP" to chromecastIp.ifBlank { "Auto" },
        "Website Catalog URL" to catalogUrl.ifBlank { "Local sample catalog" },
    )

    GlassBackdrop(
        accentStart = Color(state.wallpaperPreset.colorStart),
        accentEnd = Color(state.wallpaperPreset.colorEnd),
        lowEffects = state.lowEffectsMode,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(
                    text = "Up/Down select · Left/Right change · Back Home · $clockText",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = Color(0xFFCBD5E1),
                )
            }

            LiquidGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 12.dp),
                shape = RoundedCornerShape(20.dp),
                fillAlpha = state.glassStrength,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    rows.forEachIndexed { idx, (label, value) ->
                        val focused = idx == state.settingsFocusIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (focused) Color.White.copy(alpha = 0.22f) else Color.Transparent
                                )
                                .then(
                                    if (focused) Modifier.border(1.dp, Color(state.accentPreset.hex), RoundedCornerShape(10.dp))
                                    else Modifier
                                )
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = label,
                                fontSize = 13.sp,
                                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                                color = if (focused) Color.White else Color(0xFFE2E8F0),
                            )
                            Text(
                                text = if (focused) "◀  $value  ▶" else value,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (focused) Color(state.accentPreset.hex) else Color(0xFFCBD5E1),
                            )
                        }
                    }
                }
            }

            Text(
                text = "GlassTV Phase 9 · Change Picture Mode, Chromecast IP & Catalog URL on the phone remote.",
                fontSize = 11.sp,
                color = Color(0xFF94A3B8),
            )
        }
    }
}
