package app.foyer.tv.home.ui

import app.foyer.protocol.tr

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import app.foyer.protocol.model.AppFeed
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.RowKind
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.core.FoyerTokens
import app.foyer.tv.home.data.ConfigOps
import kotlinx.coroutines.launch

private data class MenuAction(val label: String, val hint: String? = null, val run: () -> Unit)

/** Long-press menu as a side panel on the right. Runs as a dialog, so focus cannot leak to the home screen. */
@Composable
fun AppMenu(
    target: MenuTarget,
    config: LauncherConfig,
    onDismiss: () -> Unit,
    onStartMove: (rowId: String, packageName: String) -> Unit,
    onStartRowMove: (configRowId: String) -> Unit,
) {
    val context = LocalContext.current
    var categoryPicker by remember(target) { mutableStateOf(false) }
    fun edit(f: (LauncherConfig) -> LauncherConfig) = app.foyer.tv.home.HomeModule.editConfig(f)

    val (title, subtitle, actions) = when (target) {
        is MenuTarget.App -> {
            val app = target.app
            val pkg = app.packageName
            val row = target.row
            if (categoryPicker) {
                val categories = config.rows.filter { it.kind == RowKind.CATEGORY }
                val current = ConfigOps.categoryOf(config, pkg)?.id
                Triple(
                    tr("In Kategorie verschieben", "Move to category"),
                    app.label,
                    categories.map { cat ->
                        MenuAction(cat.title, if (cat.id == current) "aktuell" else null) {
                            edit { ConfigOps.moveToCategory(it, pkg, cat.id) }
                            onDismiss()
                        }
                    } + MenuAction(tr("Neue Kategorie", "New category"), tr("wird am Ende angelegt", "is created at the end")) {
                        edit { c ->
                            val (withRow, id) = ConfigOps.createCategory(c)
                            ConfigOps.moveToCategory(withRow, pkg, id)
                        }
                        onDismiss()
                    },
                )
            } else {
                val list = ArrayList<MenuAction>()
                list += MenuAction(tr("Öffnen", "Open")) { FoyerGraph.appCatalog.launch(pkg); onDismiss() }
                if (ConfigOps.isFavorite(config, pkg)) {
                    list += MenuAction(tr("Aus Favoriten entfernen", "Remove from favorites")) { edit { ConfigOps.removeFavorite(it, pkg) }; onDismiss() }
                } else {
                    list += MenuAction(tr("Zu Favoriten hinzufügen", "Add to favorites")) { edit { ConfigOps.addFavorite(it, pkg) }; onDismiss() }
                }
                list += MenuAction(tr("In Kategorie verschieben …", "Move to category …")) { categoryPicker = true }
                if (row.kind == RowKind.CATEGORY) {
                    list += MenuAction(tr("Aus „${row.title}“ entfernen", "Remove from \"${row.title}\"")) {
                        edit { ConfigOps.removeFromRow(it, row.configRowId, pkg) }; onDismiss()
                    }
                }
                if (row.reorderable && row.items.size > 1) {
                    list += MenuAction(tr("Verschieben", "Move"), tr("mit ◀ ▶", "with ◀ ▶")) { onStartMove(row.configRowId, pkg); onDismiss() }
                }
                list += MenuAction(tr("Reihe verschieben", "Move row"), tr("„${row.title}“ mit ▲ ▼", "\"${row.title}\" with ▲ ▼")) { onStartRowMove(row.configRowId); onDismiss() }
                list += MenuAction(tr("Ausblenden", "Hide"), tr("in den Einstellungen wieder einblenden", "show again in the settings")) {
                    edit { ConfigOps.setHidden(it, pkg, true) }; onDismiss()
                }
                list += MenuAction("App-Info") {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                    onDismiss()
                }
                Triple(app.label, row.title, list)
            }
        }
        is MenuTarget.Content -> {
            val item = target.item
            val list = ArrayList<MenuAction>()
            list += MenuAction(tr("Öffnen", "Open")) { openContent(item); onDismiss() }
            if (AppFeed.parse(target.row.configRowId) != null) {
                list += MenuAction(tr("Diese Zeile ausblenden", "Hide this row"), tr("in den Einstellungen wieder einblenden", "show again in the settings")) {
                    edit { ConfigOps.setRowVisible(it, target.row.configRowId, false) }; onDismiss()
                }
            } else if (item.packageName.isNotEmpty()) {
                list += MenuAction(tr("Diese Zeilen ausblenden", "Hide these rows"), tr("pro App, in den Einstellungen änderbar", "per app, can be changed in the settings")) {
                    edit { ConfigOps.setContentShown(it, item.packageName, false) }; onDismiss()
                }
            }
            val r = target.row
            list += MenuAction(
                tr("Reihe verschieben", "Move row"),
                if (AppFeed.parse(r.configRowId) == null) tr("alle App-Inhalts-Reihen zusammen, mit ▲ ▼", "all app content rows together, with ▲ ▼") else tr("„${r.title}“ mit ▲ ▼", "\"${r.title}\" with ▲ ▼"),
            ) { onStartRowMove(r.configRowId); onDismiss() }
            Triple(item.title, target.row.title, list)
        }
    }

    Dialog(
        onDismissRequest = { if (categoryPicker) categoryPicker = false else onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        MenuPanel(title, subtitle, actions, preview = target, key = categoryPicker)
    }
}

@Composable
private fun MenuPanel(title: String, subtitle: String?, actions: List<MenuAction>, preview: MenuTarget, key: Any) {
    val appear = remember { MutableTransitionState(false).apply { targetState = true } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        AnimatedVisibility(
            visibleState = appear,
            enter = fadeIn(tween(160)) + slideInHorizontally(tween(220, easing = EaseOut)) { it / 6 },
        ) {
            Column(
                Modifier
                    .fillMaxHeight()
                    .width(380.dp)
                    .background(FoyerTokens.Surface)
                    .padding(start = 32.dp, end = FoyerTokens.OverscanHorizontal, top = FoyerTokens.OverscanVertical + 12.dp),
            ) {
                when (preview) {
                    is MenuTarget.App -> Box(
                        Modifier.size(160.dp, 90.dp).clip(RoundedCornerShape(FoyerTokens.TileCorner)).background(FoyerTokens.SurfaceHigh),
                    ) { AppArtwork(preview.app, DpSize(160.dp, 90.dp)) }
                    is MenuTarget.Content -> Box(
                        Modifier.size(160.dp, 90.dp).clip(RoundedCornerShape(FoyerTokens.TileCorner)).background(FoyerTokens.SurfaceHigh),
                    ) { ContentArtwork(preview.item, DpSize(160.dp, 90.dp), showTitle = false) }
                }
                Spacer(Modifier.height(16.dp))
                Text(title, style = FoyerType.Title.copy(fontSize = FoyerTokens.RowTitleSize * 1.2f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = FoyerType.Small, maxLines = 1)
                Spacer(Modifier.height(18.dp))
                val first = remember(key) { FocusRequester() }
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    actions.forEachIndexed { i, action ->
                        MenuItem(action, if (i == 0) Modifier.focusRequester(first) else Modifier)
                    }
                }
                LaunchedEffect(key) { runCatching { first.requestFocus() } }
            }
        }
    }
}

@Composable
private fun MenuItem(action: MenuAction, modifier: Modifier) {
    val focus = rememberFocusState()
    val accent = LocalAccent.current
    Row(
        modifier
            .fillMaxWidth()
            .dpadClickable(focus, action.run)
            .clip(RoundedCornerShape(10.dp))
            .background(lerpColor(Color.Transparent, FoyerTokens.SurfaceHigh, focus.value))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 3.dp, height = 18.dp).clip(RoundedCornerShape(2.dp))
                .background(accent.copy(alpha = focus.value)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(action.label, style = FoyerType.Label.copy(color = lerpColor(FoyerTokens.TextMuted, FoyerTokens.Text, 0.5f + focus.value / 2)))
            if (action.hint != null) Text(action.hint, style = FoyerType.Small)
        }
    }
}
