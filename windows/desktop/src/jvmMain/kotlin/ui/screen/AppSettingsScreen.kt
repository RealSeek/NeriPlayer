package moe.ouom.neriplayer.desktop.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import persistence.AudioSettings
import persistence.ListenTogetherSettings
import persistence.SyncSettings
import persistence.ThemeSettings
import sync.LibrarySyncOutcome

@Composable
fun AppSettingsScreen(
    themeSettings: ThemeSettings,
    onThemeSettingsChanged: (ThemeSettings) -> Unit,
    audioSettings: AudioSettings,
    onAudioSettingsChanged: (AudioSettings) -> Unit,
    syncSettings: SyncSettings?,
    defaultDeviceId: String,
    onSaveSync: suspend (SyncSettings) -> Unit,
    onSync: suspend (SyncSettings) -> Result<LibrarySyncOutcome>,
    listenTogetherSettings: ListenTogetherSettings,
    listenTogetherSessionActive: Boolean,
    onListenTogetherSettingsChanged: (ListenTogetherSettings) -> Unit,
    onResetListenTogetherIdentity: () -> Unit,
    onTestListenTogetherServer: suspend (String) -> Result<Unit>,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableStateOf(0) }
    Column(modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("外观") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("音频") })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("同步") })
            Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("一起听") })
        }
        when (selectedTab) {
            0 -> AppearanceSettingsScreen(themeSettings, onThemeSettingsChanged, Modifier.weight(1f))
            1 -> AudioSettingsScreen(audioSettings, onAudioSettingsChanged, Modifier.weight(1f))
            2 -> SyncSettingsScreen(syncSettings, defaultDeviceId, onSaveSync, onSync, Modifier.weight(1f))
            else -> ListenTogetherSettingsScreen(
                settings = listenTogetherSettings,
                sessionActive = listenTogetherSessionActive,
                onSettingsChanged = onListenTogetherSettingsChanged,
                onResetIdentity = onResetListenTogetherIdentity,
                onTestServer = onTestListenTogetherServer,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
