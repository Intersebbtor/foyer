package app.foyer.companion.ui

import app.foyer.protocol.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.foyer.companion.AppViewModel
import app.foyer.companion.Conn
import app.foyer.companion.Tab

@Composable
fun FoyerApp(vm: AppViewModel) {
    val tab by vm.tab.collectAsState()
    val pairing by vm.pairingOpen.collectAsState()
    val tvs by vm.tvs.collectAsState()
    val conn by vm.conn.collectAsState()
    val wizard by vm.wizard.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (pairing) {
            Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
                Box(Modifier.padding(pad)) { PairingScreen(vm) }
            }
            return@Surface
        }
        if (wizard.open) {
            Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
                Box(Modifier.padding(pad)) { SetupScreen(vm, wizard) }
            }
            return@Surface
        }
        val showNav = tvs.isNotEmpty()
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (showNav) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    NavItem(Tab.Remote, tr("Fernbedienung", "Remote"), Icons.Rounded.SettingsRemote, tab, vm)
                    NavItem(Tab.Files, tr("Dateien", "Files"), Icons.Rounded.FolderOpen, tab, vm)
                    NavItem(Tab.Launcher, "Launcher", Icons.Rounded.Dashboard, tab, vm)
                    NavItem(Tab.Devices, tr("Fernseher", "TV"), Icons.Rounded.Tv, tab, vm)
                }
            },
        ) { pad ->
            Column(Modifier.padding(pad).statusBarsPadding().fillMaxSize()) {
                if (showNav && tab != Tab.Devices) ConnectionBanner(conn, vm)
                Box(Modifier.weight(1f)) {
                    when (tab) {
                        Tab.Remote -> RemoteScreen(vm)
                        Tab.Files -> FilesScreen(vm)
                        Tab.Launcher -> LauncherScreen(vm)
                        Tab.Devices -> DevicesScreen(vm)
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.NavItem(target: Tab, label: String, icon: ImageVector, current: Tab, vm: AppViewModel) {
    NavigationBarItem(
        selected = current == target,
        onClick = { vm.selectTab(target) },
        icon = { Icon(icon, label) },
        label = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
            indicatorColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

@Composable
private fun ConnectionBanner(conn: Conn, vm: AppViewModel) {
    when (conn) {
        is Conn.Connecting -> BannerRow(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(tr("Verbinde mit „${conn.tv.name}“ …", "Connecting to \"${conn.tv.name}\" …"), style = MaterialTheme.typography.bodyMedium)
        }
        is Conn.Failed -> BannerRow(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer) {
            Text(conn.message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            if (conn.repair) TextButton(vm::openPairing) { Text(tr("Neu koppeln", "Pair again"), color = MaterialTheme.colorScheme.onErrorContainer) }
            else TextButton(vm::retryNow) { Text(tr("Erneut", "Retry"), color = MaterialTheme.colorScheme.onErrorContainer) }
        }
        else -> {}
    }
}

@Composable
private fun BannerRow(bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(bg).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) { androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides fg) { content() } }
}
