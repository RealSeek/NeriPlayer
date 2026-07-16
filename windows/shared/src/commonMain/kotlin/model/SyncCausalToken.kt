package model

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

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class SyncCausalToken(
    @ProtoNumber(1) val deviceId: String,
    @ProtoNumber(2) val counter: Long
) {
    init {
        require(deviceId.isNotBlank()) { "SyncCausalToken.deviceId must not be blank" }
        require(counter > 0L) { "SyncCausalToken.counter must be positive" }
    }

    companion object {
        val DETERMINISTIC_COMPARATOR: Comparator<SyncCausalToken> =
            compareBy<SyncCausalToken>(SyncCausalToken::deviceId)
                .thenBy(SyncCausalToken::counter)
    }
}

fun Iterable<SyncCausalToken>?.normalizedSyncCausalTokens(): List<SyncCausalToken> {
    return this
        ?.distinct()
        ?.sortedWith(SyncCausalToken.DETERMINISTIC_COMPARATOR)
        .orEmpty()
}
