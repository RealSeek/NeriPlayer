package moe.ouom.neriplayer.desktop.ui.navigation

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
 */

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 桌面端导航目的地。图标与文案跟随 Android 版 NeriBottomBar；
 * 正在播放页不再是导航项，而是与 Android 一致的全屏覆盖层。
 */
enum class Screen(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    Home(
        route = "home",
        label = "首页",
        icon = Icons.Outlined.Home
    ),

    Explore(
        route = "explore",
        label = "探索",
        icon = Icons.Outlined.Search
    ),

    Library(
        route = "library",
        label = "媒体库",
        icon = Icons.Outlined.LibraryMusic
    ),

    Queue(
        route = "queue",
        label = "队列",
        icon = Icons.AutoMirrored.Outlined.QueueMusic
    ),

    ListenTogether(
        route = "listen-together",
        label = "一起听",
        icon = Icons.Outlined.Headphones
    ),

    Settings(
        route = "settings",
        label = "设置",
        icon = Icons.Outlined.Settings
    );

    companion object {
        val mainScreens: List<Screen> = entries
    }
}
