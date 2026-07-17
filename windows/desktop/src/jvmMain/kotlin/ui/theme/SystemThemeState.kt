package moe.ouom.neriplayer.desktop.ui.theme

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
 * File: moe.ouom.neriplayer.desktop.ui.theme/SystemThemeState
 * Windows 系统深浅色检测，对应 Android 版 SystemThemeState 的"跟随系统"能力。
 */

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val PERSONALIZE_KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize"
private const val APPS_USE_LIGHT_THEME = "AppsUseLightTheme"
private const val SYSTEM_THEME_POLL_INTERVAL_MS = 2_000L

/** 读取 Windows 深色模式注册表；非 Windows 或读取失败时返回 false（浅色） */
fun isWindowsSystemDarkTheme(): Boolean = runCatching {
    Advapi32Util.registryGetIntValue(
        WinReg.HKEY_CURRENT_USER,
        PERSONALIZE_KEY,
        APPS_USE_LIGHT_THEME
    ) == 0
}.getOrDefault(false)

/** 以 State 形式暴露系统深色模式，注册表轮询自动感知系统切换 */
@Composable
fun rememberWindowsSystemDarkTheme(): Boolean = produceWindowsSystemDarkTheme().value

@Composable
private fun produceWindowsSystemDarkTheme(): State<Boolean> =
    produceState(initialValue = isWindowsSystemDarkTheme()) {
        while (true) {
            delay(SYSTEM_THEME_POLL_INTERVAL_MS)
            val dark = withContext(Dispatchers.IO) { isWindowsSystemDarkTheme() }
            if (dark != value) value = dark
        }
    }
