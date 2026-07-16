package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import persistence.SyncProviderType
import persistence.SyncSettings
import sync.LibrarySyncOutcome

@Composable
fun SyncSettingsScreen(
    settings: SyncSettings?,
    defaultDeviceId: String,
    onSave: suspend (SyncSettings) -> Unit,
    onSync: suspend (SyncSettings) -> Result<LibrarySyncOutcome>,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var draft by remember(settings, defaultDeviceId) {
        mutableStateOf(settings ?: SyncSettings(deviceId = defaultDeviceId))
    }
    var isSyncing by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp)) {
        Text("同步设置", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "设备 ID：${draft.deviceId.take(12)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(16.dp))

        TabRow(selectedTabIndex = if (draft.provider == SyncProviderType.GITHUB) 0 else 1) {
            Tab(
                selected = draft.provider == SyncProviderType.GITHUB,
                onClick = { draft = draft.copy(provider = SyncProviderType.GITHUB) },
                text = { Text("GitHub") }
            )
            Tab(
                selected = draft.provider == SyncProviderType.WEBDAV,
                onClick = { draft = draft.copy(provider = SyncProviderType.WEBDAV) },
                text = { Text("WebDAV") }
            )
        }
        Spacer(Modifier.size(16.dp))

        if (draft.provider == SyncProviderType.GITHUB) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = draft.githubOwner,
                    onValueChange = { draft = draft.copy(githubOwner = it) },
                    label = { Text("Owner") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = draft.githubRepository,
                    onValueChange = { draft = draft.copy(githubRepository = it) },
                    label = { Text("Repository") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = draft.githubBranch,
                    onValueChange = { draft = draft.copy(githubBranch = it) },
                    label = { Text("Branch") },
                    singleLine = true,
                    modifier = Modifier.weight(0.35f)
                )
                OutlinedTextField(
                    value = draft.githubPath,
                    onValueChange = { draft = draft.copy(githubPath = it) },
                    label = { Text("远端文件路径") },
                    singleLine = true,
                    modifier = Modifier.weight(0.65f)
                )
            }
            OutlinedTextField(
                value = draft.githubToken,
                onValueChange = { draft = draft.copy(githubToken = it) },
                label = { Text("Personal Access Token") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            OutlinedTextField(
                value = draft.webDavServerUrl,
                onValueChange = { draft = draft.copy(webDavServerUrl = it) },
                label = { Text("服务器地址") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = draft.webDavPath,
                onValueChange = { draft = draft.copy(webDavPath = it) },
                label = { Text("远端文件路径") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = draft.webDavUsername,
                    onValueChange = { draft = draft.copy(webDavUsername = it) },
                    label = { Text("用户名") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = draft.webDavPassword,
                    onValueChange = { draft = draft.copy(webDavPassword = it) },
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(Modifier.size(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { scope.launch { onSave(draft); statusMessage = "配置已保存" } }) {
                Icon(Icons.Default.Save, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("保存配置")
            }
            Button(
                enabled = !isSyncing,
                onClick = {
                    scope.launch {
                        isSyncing = true
                        statusMessage = null
                        onSave(draft)
                        onSync(draft)
                            .onSuccess { outcome ->
                                statusIsError = false
                                statusMessage = "同步完成：歌曲 ${outcome.songs.size}，歌单 ${outcome.playlistCount}，历史 ${outcome.historyCount}，墓碑 ${outcome.tombstoneCount}"
                            }
                            .onFailure {
                                statusIsError = true
                                statusMessage = it.message ?: "同步失败"
                            }
                        isSyncing = false
                    }
                }
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.CloudSync, contentDescription = null)
                }
                Spacer(Modifier.size(8.dp))
                Text("立即同步")
            }
        }
        statusMessage?.let {
            Text(
                it,
                modifier = Modifier.padding(top = 12.dp),
                color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
        }
    }
}
