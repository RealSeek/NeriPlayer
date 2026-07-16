package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import listentogether.DEFAULT_LISTEN_TOGETHER_BASE_URL
import listentogether.DesktopListenTogetherController
import listentogether.ListenTogetherConnectionState
import listentogether.ListenTogetherInvite
import listentogether.ListenTogetherRoomSettings
import listentogether.ListenTogetherRoomStatuses
import listentogether.ListenTogetherSessionManager
import listentogether.buildListenTogetherInvite
import listentogether.normalizeListenTogetherRoomId
import listentogether.parseListenTogetherInvite
import listentogether.resolveListenTogetherBaseUrl
import listentogether.sanitizeListenTogetherNickname
import listentogether.validateListenTogetherRoomId
import persistence.ListenTogetherSettings
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection

@Composable
fun ListenTogetherScreen(
    sessionManager: ListenTogetherSessionManager,
    controller: DesktopListenTogetherController,
    settings: ListenTogetherSettings,
    onSettingsChanged: (ListenTogetherSettings) -> Unit,
    pendingInvite: ListenTogetherInvite?,
    onInviteConsumed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val session by sessionManager.sessionStateFlow.collectAsState()
    val room by sessionManager.roomStateFlow.collectAsState()
    val scope = rememberCoroutineScope()
    var nickname by remember { mutableStateOf(settings.nickname) }
    var roomId by remember { mutableStateOf("") }
    var serverUrl by remember { mutableStateOf(settings.workerBaseUrl) }
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var inviteToConfirm by remember { mutableStateOf<ListenTogetherInvite?>(null) }

    LaunchedEffect(settings) {
        nickname = settings.nickname
        serverUrl = settings.workerBaseUrl
    }
    LaunchedEffect(pendingInvite) {
        if (pendingInvite != null) inviteToConfirm = pendingInvite
    }

    fun persistInputs(): ListenTogetherSettings {
        val normalized = settings.copy(
            workerBaseUrl = resolveListenTogetherBaseUrl(serverUrl),
            nickname = sanitizeListenTogetherNickname(nickname) ?: settings.nickname
        )
        onSettingsChanged(normalized)
        return normalized
    }

    fun join(invite: ListenTogetherInvite? = null) {
        if (busy) return
        val targetRoom = invite?.roomId ?: normalizeListenTogetherRoomId(roomId)
        val targetServer = invite?.baseUrl ?: serverUrl
        busy = true
        statusMessage = null
        scope.launch {
            runCatching {
                val persisted = persistInputs().copy(workerBaseUrl = resolveListenTogetherBaseUrl(targetServer))
                onSettingsChanged(persisted)
                withContext(Dispatchers.IO) {
                    sessionManager.joinRoom(
                        baseUrl = persisted.workerBaseUrl,
                        roomId = targetRoom,
                        userUuid = persisted.userUuid,
                        nickname = persisted.nickname
                    )
                }
                sessionManager.connectWebSocket()
                controller.applyCurrentRoomState()
            }.onSuccess {
                roomId = targetRoom
                statusMessage = "已加入房间 $targetRoom"
            }.onFailure {
                statusMessage = it.message ?: "加入房间失败"
            }
            busy = false
        }
    }

    inviteToConfirm?.let { invite ->
        AlertDialog(
            onDismissRequest = {
                inviteToConfirm = null
                onInviteConsumed()
            },
            icon = { Icon(Icons.Default.Headphones, contentDescription = null) },
            title = { Text("一起听邀请") },
            text = {
                Text("${invite.inviter ?: "一位好友"} 邀请你加入房间 ${invite.roomId}")
            },
            confirmButton = {
                Button(onClick = {
                    inviteToConfirm = null
                    onInviteConsumed()
                    join(invite)
                }) { Text("加入房间") }
            },
            dismissButton = {
                TextButton(onClick = {
                    inviteToConfirm = null
                    onInviteConsumed()
                }) { Text("取消") }
            }
        )
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= 900.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Headphones, contentDescription = null, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("一起听", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            room?.let { "房间 ${it.roomId}" } ?: "创建房间或输入房间号加入",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                ConnectionStatusBand(session.connectionState, room?.roomStatus, session.roomNotice, session.lastError)
            }

            if (room == null) {
                item {
                    if (wide) {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            JoinConfiguration(
                                nickname = nickname,
                                onNicknameChanged = { nickname = it.take(24) },
                                roomId = roomId,
                                onRoomIdChanged = { roomId = normalizeListenTogetherRoomId(it) },
                                serverUrl = serverUrl,
                                onServerUrlChanged = { serverUrl = it },
                                modifier = Modifier.weight(1f)
                            )
                            RoomActions(
                                busy = busy,
                                canCreate = sanitizeListenTogetherNickname(nickname) != null,
                                canJoin = validateListenTogetherRoomId(roomId) && sanitizeListenTogetherNickname(nickname) != null,
                                onCreate = {
                                    busy = true
                                    statusMessage = null
                                    scope.launch {
                                        runCatching {
                                            val persisted = persistInputs()
                                            val roomSettings = persisted.toRoomSettings()
                                            val initialSnapshot = controller.createInitialSnapshot(roomSettings)
                                            withContext(Dispatchers.IO) {
                                                sessionManager.createRoom(
                                                    persisted.workerBaseUrl,
                                                    persisted.userUuid,
                                                    persisted.nickname,
                                                    initialSnapshot
                                                )
                                            }
                                            sessionManager.connectWebSocket()
                                        }.onSuccess {
                                            statusMessage = "房间创建成功"
                                        }.onFailure {
                                            statusMessage = it.message ?: "创建房间失败"
                                        }
                                        busy = false
                                    }
                                },
                                onJoin = { join() },
                                onPasteInvite = {
                                    val pasted = readClipboardText()?.let(::parseListenTogetherInvite)
                                    if (pasted == null) statusMessage = "剪贴板中没有可识别的一起听邀请"
                                    else inviteToConfirm = pasted
                                },
                                modifier = Modifier.weight(0.72f)
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            JoinConfiguration(
                                nickname,
                                { nickname = it.take(24) },
                                roomId,
                                { roomId = normalizeListenTogetherRoomId(it) },
                                serverUrl,
                                { serverUrl = it }
                            )
                            RoomActions(
                                busy,
                                sanitizeListenTogetherNickname(nickname) != null,
                                validateListenTogetherRoomId(roomId) && sanitizeListenTogetherNickname(nickname) != null,
                                onCreate = {
                                    busy = true
                                    scope.launch {
                                        runCatching {
                                            val persisted = persistInputs()
                                            val snapshot = controller.createInitialSnapshot(persisted.toRoomSettings())
                                            withContext(Dispatchers.IO) {
                                                sessionManager.createRoom(
                                                    persisted.workerBaseUrl,
                                                    persisted.userUuid,
                                                    persisted.nickname,
                                                    snapshot
                                                )
                                            }
                                            sessionManager.connectWebSocket()
                                        }.onSuccess { statusMessage = "房间创建成功" }
                                            .onFailure { statusMessage = it.message ?: "创建房间失败" }
                                        busy = false
                                    }
                                },
                                onJoin = { join() },
                                onPasteInvite = {
                                    val pasted = readClipboardText()?.let(::parseListenTogetherInvite)
                                    if (pasted == null) statusMessage = "剪贴板中没有可识别的一起听邀请"
                                    else inviteToConfirm = pasted
                                }
                            )
                        }
                    }
                }
            } else {
                item {
                    ActiveRoomActions(
                        roomId = room!!.roomId,
                        nickname = session.nickname.orEmpty(),
                        baseUrl = session.baseUrl.orEmpty(),
                        isController = sessionManager.isController(),
                        busy = busy,
                        compact = !wide,
                        onCopyInvite = {
                            val invite = buildListenTogetherInvite(
                                room!!.roomId,
                                session.nickname.orEmpty(),
                                session.baseUrl.orEmpty()
                            )
                            statusMessage = if (copyText(invite)) "邀请链接已复制" else "无法访问系统剪贴板"
                        },
                        onRefresh = {
                            busy = true
                            scope.launch {
                                runCatching { withContext(Dispatchers.IO) { sessionManager.refreshRoomState() } }
                                    .onSuccess { controller.applyCurrentRoomState(); statusMessage = "房间状态已刷新" }
                                    .onFailure { statusMessage = it.message ?: "刷新失败" }
                                busy = false
                            }
                        },
                        onReconnect = {
                            sessionManager.disconnectWebSocket()
                            sessionManager.connectWebSocket()
                        },
                        onLeave = {
                            sessionManager.leaveRoom()
                            statusMessage = "已离开房间"
                        }
                    )
                }

                item {
                    RoomSettingsSection(
                        settings = room!!.settings,
                        editable = sessionManager.isController(),
                        onSettingsChanged = { next ->
                            onSettingsChanged(settings.copy(
                                allowMemberControl = next.allowMemberControl,
                                autoPauseOnMemberChange = next.autoPauseOnMemberChange,
                                shareAudioLinks = next.shareAudioLinks
                            ))
                            sessionManager.updateRoomSettings(next)
                        }
                    )
                }

                item {
                    if (wide) {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            MemberSection(room!!.members, Modifier.weight(0.7f))
                            QueueSection(room!!.queue, room!!.currentIndex, Modifier.weight(1.3f))
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            MemberSection(room!!.members)
                            QueueSection(room!!.queue, room!!.currentIndex)
                        }
                    }
                }

                item {
                    ConnectionTools(
                        wsUrl = session.wsUrl,
                        compact = !wide,
                        onPing = {
                            statusMessage = if (sessionManager.sendPing()) "Ping 已发送" else "WebSocket 尚未连接"
                        },
                        onDisconnect = sessionManager::disconnectWebSocket,
                        onReconnect = sessionManager::connectWebSocket
                    )
                }
            }

            statusMessage?.let { message ->
                item {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
                        Text(message, modifier = Modifier.fillMaxWidth().padding(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun ListenTogetherSettingsScreen(
    settings: ListenTogetherSettings,
    sessionActive: Boolean,
    onSettingsChanged: (ListenTogetherSettings) -> Unit,
    onResetIdentity: () -> Unit,
    onTestServer: suspend (String) -> Result<Unit>,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var serverUrl by remember(settings.workerBaseUrl) { mutableStateOf(settings.workerBaseUrl) }
    var nickname by remember(settings.nickname) { mutableStateOf(settings.nickname) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Text("一起听设置", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        }
        item {
            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = { Text("服务器地址") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            OutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it.take(24) },
                label = { Text("昵称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = {
                    val next = settings.copy(
                        workerBaseUrl = resolveListenTogetherBaseUrl(serverUrl),
                        nickname = sanitizeListenTogetherNickname(nickname) ?: settings.nickname
                    )
                    onSettingsChanged(next)
                    result = "设置已保存"
                }) { Text("保存") }
                OutlinedButton(enabled = !testing, onClick = {
                    testing = true
                    scope.launch {
                        onTestServer(serverUrl)
                            .onSuccess { result = "服务器可用" }
                            .onFailure { result = it.message ?: "服务器不可用" }
                        testing = false
                    }
                }) {
                    if (testing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.NetworkCheck, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("测试")
                }
                TextButton(onClick = {
                    serverUrl = DEFAULT_LISTEN_TOGETHER_BASE_URL
                    onSettingsChanged(settings.copy(workerBaseUrl = DEFAULT_LISTEN_TOGETHER_BASE_URL))
                }) { Text("恢复默认") }
            }
        }
        item { HorizontalDivider() }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text("唯一身份标识符", fontWeight = FontWeight.Medium)
                    Text(
                        settings.userUuid,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(enabled = !sessionActive, onClick = onResetIdentity) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("重置身份")
                }
            }
        }
        result?.let { item { Text(it, color = MaterialTheme.colorScheme.primary) } }
    }
}

@Composable
private fun JoinConfiguration(
    nickname: String,
    onNicknameChanged: (String) -> Unit,
    roomId: String,
    onRoomIdChanged: (String) -> Unit,
    serverUrl: String,
    onServerUrlChanged: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("连接信息", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = nickname,
            onValueChange = onNicknameChanged,
            label = { Text("昵称") },
            singleLine = true,
            supportingText = { Text("中文、英文字母或数字，最多 24 个字符") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = roomId,
            onValueChange = onRoomIdChanged,
            label = { Text("房间号") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = serverUrl,
            onValueChange = onServerUrlChanged,
            label = { Text("一起听服务器") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun RoomActions(
    busy: Boolean,
    canCreate: Boolean,
    canJoin: Boolean,
    onCreate: () -> Unit,
    onJoin: () -> Unit,
    onPasteInvite: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("房间操作", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Button(enabled = canCreate && !busy, onClick = onCreate, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("创建并连接")
        }
        FilledTonalButton(enabled = canJoin && !busy, onClick = onJoin, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.PersonAdd, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("加入并连接")
        }
        OutlinedButton(enabled = !busy, onClick = onPasteInvite, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Link, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("从剪贴板读取邀请")
        }
        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("正在连接")
            }
        }
    }
}

@Composable
private fun ConnectionStatusBand(
    connection: ListenTogetherConnectionState,
    roomStatus: String?,
    notice: String?,
    error: String?
) {
    val connected = connection == ListenTogetherConnectionState.CONNECTED
    val color = when {
        error != null -> MaterialTheme.colorScheme.errorContainer
        roomStatus == ListenTogetherRoomStatuses.CONTROLLER_OFFLINE -> MaterialTheme.colorScheme.tertiaryContainer
        connected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Surface(color = color, shape = MaterialTheme.shapes.small) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(if (connected) Icons.Default.Wifi else Icons.Default.WifiOff, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text(
                error ?: notice ?: when (connection) {
                    ListenTogetherConnectionState.CONNECTED -> "实时连接正常"
                    ListenTogetherConnectionState.CONNECTING -> "正在建立实时连接"
                    ListenTogetherConnectionState.DISCONNECTED -> "尚未连接房间"
                }
            )
        }
    }
}

@Composable
private fun ActiveRoomActions(
    roomId: String,
    nickname: String,
    baseUrl: String,
    isController: Boolean,
    busy: Boolean,
    compact: Boolean,
    onCopyInvite: () -> Unit,
    onRefresh: () -> Unit,
    onReconnect: () -> Unit,
    onLeave: () -> Unit
) {
    val actions: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (isController) ToolIcon(Icons.Default.ContentCopy, "复制邀请", onCopyInvite)
            ToolIcon(Icons.Default.Refresh, "刷新房间", onRefresh, !busy)
            ToolIcon(Icons.Default.SettingsEthernet, "重新连接", onReconnect)
            ToolIcon(Icons.Default.Logout, "离开房间", onLeave)
        }
    }
    if (compact) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ActiveRoomDetails(roomId, nickname, baseUrl, isController, Modifier.fillMaxWidth())
            actions()
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ActiveRoomDetails(roomId, nickname, baseUrl, isController, Modifier.weight(1f))
            actions()
        }
    }
}

@Composable
private fun ActiveRoomDetails(
    roomId: String,
    nickname: String,
    baseUrl: String,
    isController: Boolean,
    modifier: Modifier
) {
    Column(modifier) {
        Text(roomId, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "$nickname · ${if (isController) "房主" else "听众"} · $baseUrl",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RoomSettingsSection(
    settings: ListenTogetherRoomSettings,
    editable: Boolean,
    onSettingsChanged: (ListenTogetherRoomSettings) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("房间设置", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        SettingSwitch("允许听众控制播放", settings.allowMemberControl, editable) {
            onSettingsChanged(settings.copy(allowMemberControl = it))
        }
        SettingSwitch("成员进出时自动暂停", settings.autoPauseOnMemberChange, editable) {
            onSettingsChanged(settings.copy(autoPauseOnMemberChange = it))
        }
        SettingSwitch("共享房主解析的音频直链", settings.shareAudioLinks, editable) {
            onSettingsChanged(settings.copy(shareAudioLinks = it))
        }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label)
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun MemberSection(members: List<listentogether.ListenTogetherMember>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("成员 (${members.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        members.forEach { member ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(member.nickname.ifBlank { member.userUuid })
                Text(
                    if (member.role == "controller") "房主" else "听众",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun QueueSection(
    queue: List<listentogether.ListenTogetherTrack>,
    currentIndex: Int,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("房间队列 (${queue.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (queue.isEmpty()) {
            Text("队列为空", color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        val visibleIndices = if (currentIndex in 12 until queue.size) {
            (0 until 10).toList() + currentIndex
        } else {
            queue.indices.take(12)
        }
        visibleIndices.distinct().forEach { index ->
            val track = queue[index]
            Row(
                Modifier.fillMaxWidth().padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (index == currentIndex) "正在播放" else (index + 1).toString(),
                    modifier = Modifier.width(72.dp),
                    color = if (index == currentIndex) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(Modifier.weight(1f)) {
                    Text(track.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        track.artist,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (queue.size > visibleIndices.distinct().size) {
            Text("其余 ${queue.size - visibleIndices.distinct().size} 首", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ConnectionTools(
    wsUrl: String?,
    compact: Boolean,
    onPing: () -> Unit,
    onDisconnect: () -> Unit,
    onReconnect: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("连接工具", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (compact) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPing, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.NetworkCheck, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Ping")
            }
            OutlinedButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth()) { Text("断开 WebSocket") }
            OutlinedButton(onClick = onReconnect, modifier = Modifier.fillMaxWidth()) { Text("重新连接") }
        } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onPing) {
                Icon(Icons.Default.NetworkCheck, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Ping")
            }
            OutlinedButton(onClick = onDisconnect) { Text("断开 WebSocket") }
            OutlinedButton(onClick = onReconnect) { Text("重新连接") }
        }
        if (!wsUrl.isNullOrBlank()) {
            TextButton(onClick = { copyText(wsUrl) }) {
                Icon(Icons.Default.ContentCopy, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("复制 WebSocket 地址")
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun ToolIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    TooltipBox(
        positionProvider = androidx.compose.material3.TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState()
    ) {
        IconButton(enabled = enabled, onClick = onClick) {
            Icon(icon, contentDescription = label)
        }
    }
}

private fun ListenTogetherSettings.toRoomSettings() = ListenTogetherRoomSettings(
    allowMemberControl = allowMemberControl,
    autoPauseOnMemberChange = autoPauseOnMemberChange,
    shareAudioLinks = shareAudioLinks
)

private fun copyText(text: String): Boolean = runCatching {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        true
    }.getOrDefault(false)

private fun readClipboardText(): String? = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard
        .takeIf { it.isDataFlavorAvailable(DataFlavor.stringFlavor) }
        ?.getData(DataFlavor.stringFlavor) as? String
}.getOrNull()
