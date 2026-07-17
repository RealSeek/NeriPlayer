package moe.ouom.neriplayer.desktop.ui.component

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
 * File: moe.ouom.neriplayer.desktop.ui.component/PlaybackControlIndicator
 * Android 版 PlaybackControlIndicator 的桌面移植：播放/暂停/缓冲三态指示。
 */

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val PLAYBACK_WAITING_VISUAL_DELAY_MS = 1_000L

private enum class PlaybackControlVisualState {
    PLAY,
    PAUSE,
    WAITING
}

@Composable
fun PlaybackControlIndicator(
    isPlaying: Boolean,
    isPlaybackWaiting: Boolean,
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current,
    progressIndicatorSize: Dp = 24.dp,
    progressStrokeWidth: Dp = 2.5.dp
) {
    val delayedPlaybackWaiting = rememberDelayedPlaybackWaiting(isPlaybackWaiting)
    val visualState = when {
        delayedPlaybackWaiting -> PlaybackControlVisualState.WAITING
        isPlaying -> PlaybackControlVisualState.PAUSE
        else -> PlaybackControlVisualState.PLAY
    }

    AnimatedContent(
        targetState = visualState,
        modifier = modifier,
        label = "playback_control_indicator",
        transitionSpec = {
            (scaleIn() + fadeIn()) togetherWith (scaleOut() + fadeOut())
        }
    ) { state ->
        when (state) {
            PlaybackControlVisualState.PLAY -> Icon(
                imageVector = Icons.Outlined.PlayArrow,
                contentDescription = "播放",
                tint = color
            )

            PlaybackControlVisualState.PAUSE -> Icon(
                imageVector = Icons.Outlined.Pause,
                contentDescription = "暂停",
                tint = color
            )

            PlaybackControlVisualState.WAITING -> CircularProgressIndicator(
                modifier = Modifier.size(progressIndicatorSize),
                color = color,
                strokeWidth = progressStrokeWidth
            )
        }
    }
}

@Composable
private fun rememberDelayedPlaybackWaiting(
    isPlaybackWaiting: Boolean,
    delayMillis: Long = PLAYBACK_WAITING_VISUAL_DELAY_MS
): Boolean {
    var showWaiting by remember { mutableStateOf(false) }

    LaunchedEffect(isPlaybackWaiting, delayMillis) {
        if (!isPlaybackWaiting) {
            showWaiting = false
            return@LaunchedEffect
        }

        // 短缓冲先别闪等待圈，超过 1 秒再显示会更稳
        showWaiting = false
        delay(delayMillis)
        showWaiting = true
    }

    return showWaiting
}

fun resolvePlaybackWaiting(
    playbackRequested: Boolean,
    isPlaying: Boolean
): Boolean {
    return playbackRequested && !isPlaying
}
