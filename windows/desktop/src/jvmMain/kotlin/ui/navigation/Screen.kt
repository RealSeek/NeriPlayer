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
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Desktop screens definition - adapted from Android Destinations
 */
enum class Screen(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    Home(
        route = "home",
        label = "本地",
        icon = Icons.Default.FolderOpen
    ),

    Explore(
        route = "explore",
        label = "在线",
        icon = Icons.Default.Explore
    ),

    Library(
        route = "library",
        label = "队列",
        icon = Icons.AutoMirrored.Filled.QueueMusic
    ),

    NowPlaying(
        route = "now-playing",
        label = "播放",
        icon = Icons.Default.Lyrics
    ),

    ListenTogether(
        route = "listen-together",
        label = "一起听",
        icon = Icons.Default.Headphones
    ),

    Settings(
        route = "settings",
        label = "设置",
        icon = Icons.Default.Settings
    );

    companion object {
        val mainScreens: List<Screen> = entries
    }
}
