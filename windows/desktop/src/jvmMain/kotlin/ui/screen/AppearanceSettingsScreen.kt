package moe.ouom.neriplayer.desktop.ui.screen

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.desktop.ui.screen/AppearanceSettingsScreen
 * 外观设置：复刻 Android 版 SettingsScreen 的主题个性化能力
 * （深色模式、动态取色、主题种子色、播放页流体背景）。
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.desktop.ui.theme.parseSeedColor
import persistence.ThemeSettings

/** 与 Android 版 ThemeDefaults.PRESET_COLORS 一致的预设主题色 */
private val PRESET_SEED_COLORS = listOf(
    "0061A4",
    "6750A4",
    "B3261E",
    "C425A8",
    "00897B",
    "388E3C",
    "FBC02D",
    "E65100"
)

@Composable
fun AppearanceSettingsScreen(
    themeSettings: ThemeSettings,
    onThemeSettingsChanged: (ThemeSettings) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "appearance-dark-mode") {
            SettingsGroupCard(title = "深色模式") {
                SettingsRadioRow(
                    title = "跟随系统",
                    subtitle = "自动匹配 Windows 深浅色",
                    selected = themeSettings.followSystemDark && !themeSettings.forceDark,
                    onClick = {
                        onThemeSettingsChanged(
                            themeSettings.copy(followSystemDark = true, forceDark = false)
                        )
                    }
                )
                SettingsRadioRow(
                    title = "浅色",
                    subtitle = "始终使用浅色主题",
                    selected = !themeSettings.followSystemDark && !themeSettings.forceDark,
                    onClick = {
                        onThemeSettingsChanged(
                            themeSettings.copy(followSystemDark = false, forceDark = false)
                        )
                    }
                )
                SettingsRadioRow(
                    title = "深色",
                    subtitle = "始终使用深色主题",
                    selected = themeSettings.forceDark,
                    onClick = {
                        onThemeSettingsChanged(
                            themeSettings.copy(forceDark = true)
                        )
                    }
                )
            }
        }

        item(key = "appearance-color") {
            SettingsGroupCard(title = "主题色") {
                SettingsSwitchRow(
                    title = "封面动态取色",
                    subtitle = "播放页主题色与背景跟随专辑封面变化",
                    checked = themeSettings.dynamicColor,
                    onCheckedChange = {
                        onThemeSettingsChanged(themeSettings.copy(dynamicColor = it))
                    }
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "种子色",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PRESET_SEED_COLORS.forEach { hex ->
                        SeedColorSwatch(
                            colorHex = hex,
                            selected = themeSettings.seedColorHex.equals(hex, ignoreCase = true),
                            onClick = {
                                onThemeSettingsChanged(themeSettings.copy(seedColorHex = hex))
                            }
                        )
                    }
                }
            }
        }

        item(key = "appearance-nowplaying") {
            SettingsGroupCard(title = "正在播放") {
                SettingsSwitchRow(
                    title = "流体动态背景",
                    subtitle = "播放页展示随封面色彩流动的 Hyper 背景",
                    checked = themeSettings.nowPlayingDynamicBackground,
                    onCheckedChange = {
                        onThemeSettingsChanged(themeSettings.copy(nowPlayingDynamicBackground = it))
                    }
                )
            }
        }
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp)
        )
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsRadioRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        RadioButton(selected = selected, onClick = onClick)
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SeedColorSwatch(
    colorHex: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val color = parseSeedColor(colorHex)
    Box(
        modifier = Modifier
            .size(36.dp)
            .background(color, CircleShape)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = CircleShape
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "已选择",
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
