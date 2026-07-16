package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import persistence.AudioSettings
import player.AudioEffects

@Composable
fun AudioSettingsScreen(
    settings: AudioSettings,
    onSettingsChanged: (AudioSettings) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("音频设置", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        }
        item {
            SettingHeader("播放速度", "${"%.2f".format(settings.speed)} 倍")
            Slider(
                value = settings.speed,
                onValueChange = { onSettingsChanged(settings.copy(speed = it)) },
                valueRange = 0.5f..2f,
                steps = 5,
                modifier = Modifier.fillMaxWidth()
            )
        }
        item { HorizontalDivider() }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("均衡器", style = MaterialTheme.typography.titleMedium)
                    Text("支持预设与 10 段自定义增益", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = settings.equalizerEnabled,
                    onCheckedChange = { onSettingsChanged(settings.copy(equalizerEnabled = it)) }
                )
            }
        }
        if (settings.equalizerEnabled) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AudioEffects.PRESETS, key = { it.name }) { preset ->
                        AssistChip(
                            onClick = { onSettingsChanged(settings.copy(equalizerBands = preset.bands)) },
                            label = { Text(presetDisplayName(preset.name)) }
                        )
                    }
                }
            }
            items(EQUALIZER_FREQUENCIES.indices.toList()) { index ->
                val bands = normalizedBands(settings.equalizerBands)
                SettingHeader(EQUALIZER_FREQUENCIES[index], "${"%+.1f".format(bands[index])} dB")
                Slider(
                    value = bands[index],
                    onValueChange = { value ->
                        onSettingsChanged(settings.copy(equalizerBands = bands.toMutableList().apply { this[index] = value }))
                    },
                    valueRange = -20f..20f,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        item { HorizontalDivider() }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("WASAPI 独占模式", style = MaterialTheme.typography.titleMedium)
                    Text("切换后需重启应用生效", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = settings.wasapiExclusive,
                    onCheckedChange = { onSettingsChanged(settings.copy(wasapiExclusive = it)) }
                )
            }
        }
        item {
            Text(
                "当前 libVLC 不支持独立音调和连续左右声道平衡，因此这两项不会显示无效控件。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            Button(
                onClick = {
                    onSettingsChanged(
                        settings.copy(speed = 1f, equalizerEnabled = false, equalizerBands = List(10) { 0f })
                    )
                }
            ) {
                Icon(Icons.Default.RestartAlt, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("重置音效")
            }
        }
    }
}

@Composable
private fun SettingHeader(title: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(value, color = MaterialTheme.colorScheme.primary)
    }
}

private fun normalizedBands(bands: List<Float>): List<Float> =
    bands.take(10).let { it + List((10 - it.size).coerceAtLeast(0)) { 0f } }

private fun presetDisplayName(name: String): String = when (name) {
    "Flat" -> "平直"
    "Acoustic" -> "原声"
    "Bass Boost" -> "低音增强"
    "Bass Reducer" -> "低音削弱"
    "Classical" -> "古典"
    "Dance" -> "舞曲"
    "Rock" -> "摇滚"
    "Vocal Boost" -> "人声增强"
    "Treble Boost" -> "高音增强"
    "Treble Reducer" -> "高音削弱"
    else -> name
}

private val EQUALIZER_FREQUENCIES = listOf("60 Hz", "170 Hz", "310 Hz", "600 Hz", "1 kHz", "3 kHz", "6 kHz", "12 kHz", "14 kHz", "16 kHz")
