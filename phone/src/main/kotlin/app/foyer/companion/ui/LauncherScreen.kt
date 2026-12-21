package app.foyer.companion.ui

import app.foyer.protocol.tr

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.InputChip
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.foyer.companion.AppViewModel
import app.foyer.companion.Conn
import app.foyer.companion.config.ConfigEditor
import app.foyer.protocol.model.AppFeed
import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.isFeedRow
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.RowConfig
import app.foyer.protocol.model.RowKind
import app.foyer.protocol.model.RedditSource
import app.foyer.protocol.model.WallpaperThemes
import app.foyer.companion.config.ThemeSuggestions
import app.foyer.protocol.model.WallpaperKind
import app.foyer.protocol.model.HomeLayout
import app.foyer.protocol.model.TileSize
import kotlinx.coroutines.delay

@Composable
fun LauncherScreen(vm: AppViewModel) {
    val config by vm.config.collectAsState()
    val apps by vm.apps.collectAsState()
    val conn by vm.conn.collectAsState()
    var section by remember { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Launcher")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            listOf(tr("Reihen & Apps", "Rows & apps"), tr("Aussehen", "Look")).forEachIndexed { i, label ->
                SegmentedButton(section == i, { section = i }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
            }
        }
        Spacer(Modifier.height(8.dp))
        val cfg = config
        when {
            cfg == null && conn is Conn.Connected -> BusyBox(tr("Lade Einstellungen vom Fernseher …", "Loading settings from the TV …"))
            cfg == null -> Column(Modifier.padding(16.dp)) {
                ErrorCard(tr("Nicht mit dem Fernseher verbunden. Die Launcher-Einstellungen erscheinen, sobald die Verbindung steht.", "Not connected to the TV. The launcher settings appear once the connection is up."))
            }
            section == 0 -> RowsEditor(vm, cfg, apps)
            else -> AppearanceEditor(vm, cfg, apps)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Drag and drop
// ---------------------------------------------------------------------------------------------

private const val HIDDEN_SECTION = "hidden"

private sealed interface DropTarget {
    data class InRow(val rowId: String, val index: Int) : DropTarget
    data object Hide : DropTarget
}

/** Plain holder for drag state. Positions are in window ("root") coordinates. */
private class DragState {
    var packageName by mutableStateOf<String?>(null)
    var label by mutableStateOf("")
    var pointer by mutableStateOf(Offset.Zero)
    /** Bumped while auto-scrolling so indicators recompute although the finger stands still. */
    var tick by mutableIntStateOf(0)

    val rowCoords = HashMap<String, LayoutCoordinates>()
    val tileCoords = HashMap<String, LayoutCoordinates>()
    var rowKinds: Map<String, RowKind> = emptyMap()
    var rowPackages: Map<String, List<String>> = emptyMap()
    var hideZone: LayoutCoordinates? = null

    val active get() = packageName != null

    private fun rect(c: LayoutCoordinates?): Rect? = c?.takeIf { it.isAttached }?.boundsInRoot()

    fun tileRect(rowId: String, pkg: String) = rect(tileCoords["$rowId|$pkg"])

    fun target(): DropTarget? {
        val dragged = packageName ?: return null
        val p = pointer
        if (rect(hideZone)?.contains(p) == true) return DropTarget.Hide
        val rowId = rowCoords.entries.firstOrNull { (id, c) ->
            id != HIDDEN_SECTION && rowKinds[id].let { it == RowKind.FAVORITES || it == RowKind.CATEGORY || it == RowKind.ALL_APPS } && rect(c)?.contains(p) == true
        }?.key ?: return null
        if (rowKinds[rowId] == RowKind.ALL_APPS) return DropTarget.InRow(rowId, 0)
        val others = rowPackages[rowId].orEmpty().filter { it != dragged }
        val index = others.count { pkg ->
            val r = tileRect(rowId, pkg) ?: return@count false
            p.y > r.bottom || (p.y >= r.top && p.x > r.center.x)
        }
        return DropTarget.InRow(rowId, index)
    }

    /** Thin vertical bar showing where the app would land. */
    fun indicator(): Rect? {
        val t = target() as? DropTarget.InRow ?: return null
        val dragged = packageName ?: return null
        if (rowKinds[t.rowId] == RowKind.ALL_APPS) return null
        val others = rowPackages[t.rowId].orEmpty().filter { it != dragged }
        if (others.isEmpty()) return null
        return if (t.index < others.size) {
            tileRect(t.rowId, others[t.index])?.let { Rect(it.left - 6f, it.top, it.left - 3f, it.top + 56f * 2.6f) }
        } else {
            tileRect(t.rowId, others.last())?.let { Rect(it.right + 3f, it.top, it.right + 6f, it.top + 56f * 2.6f) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Rows editor
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun RowsEditor(vm: AppViewModel, config: LauncherConfig, apps: List<AppInfo>) {
    val drag = remember { DragState() }
    val scroll = rememberScrollState()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var viewport by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var sheetApp by remember { mutableStateOf<AppInfo?>(null) }
    var renameRow by remember { mutableStateOf<RowConfig?>(null) }
    var addingRow by remember { mutableStateOf(false) }
    var addingFeed by remember { mutableStateOf(false) }
    var deleteRow by remember { mutableStateOf<RowConfig?>(null) }

    val rowApps = config.rows.associate { it.id to ConfigEditor.appsOfRow(config, it, apps) }
    val hidden = ConfigEditor.hiddenApps(config, apps)
    drag.rowKinds = config.rows.associate { it.id to it.kind } + (HIDDEN_SECTION to RowKind.ALL_APPS)
    drag.rowPackages = rowApps.mapValues { (_, list) -> list.map { it.packageName } } + (HIDDEN_SECTION to hidden.map { it.packageName })

    fun finishDrag() {
        val pkg = drag.packageName ?: return
        val target = drag.target()
        drag.packageName = null
        when (target) {
            is DropTarget.InRow -> vm.editConfig { ConfigEditor.placeApp(it, pkg, target.rowId, target.index) }
            DropTarget.Hide -> vm.editConfig { ConfigEditor.hideApp(it, pkg) }
            null -> {}
        }
    }

    // Auto-scroll while the finger rests near the top or bottom edge.
    LaunchedEffect(drag.active) {
        while (drag.active) {
            val v = viewport?.takeIf { it.isAttached }?.boundsInRoot()
            if (v != null) {
                val edge = with(density) { 90.dp.toPx() }
                val y = drag.pointer.y
                val step = when {
                    y < v.top + edge -> -with(density) { 10.dp.toPx() }
                    y > v.bottom - edge -> with(density) { 10.dp.toPx() }
                    else -> 0f
                }
                if (step != 0f) scroll.scrollBy(step)
                drag.tick++
            }
            delay(16)
        }
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { viewport = it }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll, enabled = !drag.active).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                tr("Halte eine App gedrückt und ziehe sie in eine Reihe. Tippen öffnet weitere Aktionen.", "Long-press an app and drag it into a row. Tap for more actions."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            val target = if (drag.active) drag.target() else null
            config.rows.forEachIndexed { i, row ->
                RowCard(
                    row = row, apps = rowApps[row.id].orEmpty(), drag = drag, vm = vm,
                    highlighted = (target as? DropTarget.InRow)?.rowId == row.id,
                    canMoveUp = i > 0, canMoveDown = i < config.rows.lastIndex,
                    onRename = { renameRow = row },
                    onDelete = { deleteRow = row },
                    onTapApp = { sheetApp = it },
                    onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                    onDragEnd = ::finishDrag,
                )
            }
            OutlinedButton({ addingRow = true }, Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text(tr("Reihe hinzufügen", "Add row"))
            }
            OutlinedButton({ addingFeed = true }, Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text(tr("Zeile einer App hinzufügen", "Add row for one app"))
            }

            if (hidden.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                SectionLabel(tr("Ausgeblendete Apps (${hidden.size})", "Hidden apps (${hidden.size})"))
                Card(
                    Modifier.fillMaxWidth().onGloballyPositioned { drag.rowCoords[HIDDEN_SECTION] = it },
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    FlowRow(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        hidden.forEach { app ->
                            DraggableTile(app, HIDDEN_SECTION, drag, vm, dimmed = true, onTap = { sheetApp = app },
                                onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }, onDragEnd = ::finishDrag)
                        }
                    }
                }
            }
            Spacer(Modifier.height(120.dp))
        }

        // Overlays while dragging
        AnimatedVisibility(drag.active, Modifier.align(Alignment.BottomCenter)) {
            val over = drag.tick >= 0 && drag.target() == DropTarget.Hide
            Surface(
                Modifier.fillMaxWidth().padding(16.dp).height(64.dp).onGloballyPositioned { drag.hideZone = it },
                shape = RoundedCornerShape(20.dp),
                color = if (over) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                border = BorderStroke(if (over) 2.dp else 1.dp, if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline),
            ) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Icon(Icons.Rounded.VisibilityOff, null)
                    Spacer(Modifier.width(10.dp))
                    Text(tr("Hierher ziehen zum Ausblenden", "Drag here to hide"), fontWeight = FontWeight.Medium)
                }
            }
        }
        if (drag.active) {
            val origin = viewport?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
            drag.tick // read to recompute with auto-scroll
            drag.indicator()?.let { r ->
                Box(
                    Modifier
                        .offset { IntOffset((r.left - origin.x).toInt(), (r.top - origin.y).toInt()) }
                        .size(with(density) { 3.dp }, with(density) { (r.height / density.density).dp })
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
                )
            }
            val lift = with(density) { 56.dp.toPx() }
            val half = with(density) { 34.dp.toPx() }
            Box(
                Modifier
                    .offset { IntOffset((drag.pointer.x - origin.x - half).toInt(), (drag.pointer.y - origin.y - lift - half).toInt()) }
                    .scale(1.12f)
                    .shadow(12.dp, RoundedCornerShape(14.dp)),
            ) {
                val label = drag.label
                val pkg = drag.packageName.orEmpty()
                AppTile(AppInfo(pkg, label, true, false, false, true), null, showLabel = false, size = 56.dp)
            }
        }
    }

    sheetApp?.let { app -> AppSheet(vm, config, app) { sheetApp = null } }

    if (addingFeed) FeedSheet(vm, config) { addingFeed = false }
    if (addingRow) TitleDialog(tr("Neue Reihe", "New row"), "", tr("Anlegen", "Create"), { addingRow = false }) { title ->
        addingRow = false; vm.editConfig { ConfigEditor.addCategory(it, title) }
    }
    renameRow?.let { row ->
        TitleDialog(tr("Reihe umbenennen", "Rename row"), row.title, tr("Speichern", "Save"), { renameRow = null }) { title ->
            renameRow = null; vm.editConfig { ConfigEditor.renameRow(it, row.id, title) }
        }
    }
    deleteRow?.let { row ->
        AlertDialog(
            onDismissRequest = { deleteRow = null },
            title = { Text(tr("Reihe „${row.title}“ löschen?", "Delete row \"${row.title}\"?")) },
            text = { Text(if (row.isFeedRow) tr("Die Titel erscheinen wieder bei den Zeilen aller Apps.", "The titles appear among the rows of all apps again.") else tr("Die Apps bleiben erhalten und erscheinen wieder unter „Alle Apps“.", "The apps stay and appear under \"All apps\" again.")) },
            confirmButton = { TextButton({ deleteRow = null; vm.editConfig { ConfigEditor.deleteRow(it, row.id) } }) { Text(tr("Löschen", "Delete"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ deleteRow = null }) { Text(tr("Abbrechen", "Cancel")) } },
        )
    }
}

/** Every list of titles any app on the TV offers. Picking one gives it a row of its own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedSheet(vm: AppViewModel, config: LauncherConfig, onDismiss: () -> Unit) {
    val feeds by androidx.compose.runtime.produceState<Result<List<AppFeed>>?>(null) { value = vm.contentFeeds() }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(tr("Zeile einer App", "Row for one app"), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge)
            Text(
                tr("Das bieten deine Apps am Fernseher gerade an. Fehlt eine App, öffne sie dort einmal.", "What your apps on the TV offer right now. If an app is missing, open it there once."),
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val open = feeds?.getOrNull()?.filter { f -> config.rows.none { it.id == f.rowId && it.visible } }
            when {
                feeds == null -> BusyBox(tr("Lade …", "Loading …"))
                open == null -> Text(tr("Das kann erst Foyer 1.1 am Fernseher. Aktualisiere ihn unter „Fernseher“.", "This needs Foyer 1.1 on the TV. Update it under \"TV\"."), Modifier.padding(20.dp))
                open.isEmpty() -> Text(tr("Gerade bietet keine weitere App etwas an.", "No other app offers anything right now."), Modifier.padding(20.dp))
                else -> open.forEach { feed -> SheetAction(feed.rowTitle) { vm.editConfig { ConfigEditor.addFeedRow(it, feed) }; onDismiss() } }
            }
        }
    }
}

@Composable
private fun TitleDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it.take(ConfigEditor.MAX_TITLE_LENGTH) }, singleLine = true, label = { Text("Name") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
        },
        confirmButton = { TextButton({ onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text(tr("Abbrechen", "Cancel")) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RowCard(
    row: RowConfig, apps: List<AppInfo>, drag: DragState, vm: AppViewModel, highlighted: Boolean,
    canMoveUp: Boolean, canMoveDown: Boolean,
    onRename: () -> Unit, onDelete: () -> Unit, onTapApp: (AppInfo) -> Unit,
    onDragStarted: () -> Unit, onDragEnd: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val shape = MaterialTheme.shapes.large
    Card(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { drag.rowCoords[row.id] = it }
            .then(if (highlighted) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).alpha(if (row.visible) 1f else 0.5f)) {
                    Text(row.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        when (row.kind) {
                            RowKind.FAVORITES -> tr("Große Kacheln ganz oben", "Large tiles at the top")
                            RowKind.CATEGORY -> tr("Eigene Reihe", "Your own row")
                            RowKind.ALL_APPS -> tr("Alle übrigen Apps", "All other apps")
                            else -> if (row.isFeedRow) tr("Titel einer App", "Titles from one app") else tr("Inhalte anderer Apps", "Content from other apps")
                        } + if (row.visible) "" else tr(" · ausgeblendet", " · hidden"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, tr("Reihe bearbeiten", "Edit row")) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(tr("Umbenennen", "Rename")) }, onClick = { menu = false; onRename() })
                        if (canMoveUp) DropdownMenuItem(text = { Text(tr("Nach oben", "Move up")) }, onClick = { menu = false; vm.editConfig { ConfigEditor.moveRow(it, row.id, -1) } })
                        if (canMoveDown) DropdownMenuItem(text = { Text(tr("Nach unten", "Move down")) }, onClick = { menu = false; vm.editConfig { ConfigEditor.moveRow(it, row.id, 1) } })
                        DropdownMenuItem(
                            text = { Text(if (row.visible) tr("Am Fernseher ausblenden", "Hide on the TV") else tr("Am Fernseher einblenden", "Show on the TV")) },
                            leadingIcon = { Icon(if (row.visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, null) },
                            onClick = { menu = false; vm.editConfig { ConfigEditor.setRowVisible(it, row.id, !row.visible) } },
                        )
                        if (row.kind == RowKind.CATEGORY || row.isFeedRow) {
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text(tr("Löschen", "Delete"), color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onDelete() })
                        }
                    }
                }
            }
            Box(Modifier.padding(end = 12.dp).alpha(if (row.visible) 1f else 0.5f)) {
                when {
                    row.isFeedRow -> Text(
                        tr("Zeigt, was diese App dem Fernseher anbietet. Ohne Angebot bleibt die Zeile unsichtbar.", "Shows what this app offers to the TV. With nothing on offer, the row stays invisible."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    !(row.kind == RowKind.FAVORITES || row.kind == RowKind.CATEGORY || row.kind == RowKind.ALL_APPS) -> Text(
                        tr("Zeigt „Weiterschauen“ und Empfehlungen aller Apps ohne eigene Zeile. Pro App einstellbar unter „Aussehen“.", "Shows \"continue watching\" and recommendations from all apps without a row of their own. Per app under \"Look\"."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    apps.isEmpty() -> Text(
                        if (row.kind == RowKind.ALL_APPS) tr("Alle Apps sind bereits in Reihen einsortiert.", "All apps are already in rows.") else tr("Leer. Ziehe Apps hierher.", "Empty. Drag apps here."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                    else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        apps.forEach { app ->
                            DraggableTile(app, row.id, drag, vm, onTap = { onTapApp(app) }, onDragStarted = onDragStarted, onDragEnd = onDragEnd)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DraggableTile(
    app: AppInfo, rowId: String, drag: DragState, vm: AppViewModel,
    dimmed: Boolean = false, onTap: () -> Unit, onDragStarted: () -> Unit, onDragEnd: () -> Unit,
) {
    val key = "$rowId|${app.packageName}"
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    DisposableEffect(key) { onDispose { drag.tileCoords.remove(key) } }
    val beingDragged = drag.packageName == app.packageName
    Box(
        Modifier
            .alpha(if (beingDragged) 0.25f else 1f)
            .onGloballyPositioned { coords = it; drag.tileCoords[key] = it }
            .pointerInput(app.packageName) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset ->
                        val c = coords ?: return@detectDragGesturesAfterLongPress
                        drag.packageName = app.packageName
                        drag.label = app.label
                        drag.pointer = c.localToRoot(offset)
                        onDragStarted()
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        coords?.takeIf { it.isAttached }?.let { drag.pointer = it.localToRoot(change.position) }
                    },
                    onDragEnd = onDragEnd,
                    onDragCancel = { drag.packageName = null },
                )
            }
            .clickable(onClick = onTap),
    ) {
        LoadedAppTile(app, vm::appIcon, dimmed = dimmed)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppSheet(vm: AppViewModel, config: LauncherConfig, app: AppInfo, onDismiss: () -> Unit) {
    val hidden = app.packageName in config.hiddenPackages
    val placedIn = config.rows.firstOrNull { app.packageName in it.packages }
    val targets = config.rows.filter { (it.kind == RowKind.FAVORITES || it.kind == RowKind.CATEGORY) && it.id != placedIn?.id }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                LoadedAppTile(app, vm::appIcon)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(app.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SheetAction(tr("Auf dem Fernseher starten", "Open on the TV")) { vm.launchApp(app.packageName); onDismiss() }
            targets.forEach { row ->
                SheetAction(tr("In „${row.title}“ verschieben", "Move to \"${row.title}\"")) {
                    vm.editConfig { ConfigEditor.placeApp(it, app.packageName, row.id, Int.MAX_VALUE) }; onDismiss()
                }
            }
            if (placedIn != null) SheetAction(tr("Aus „${placedIn.title}“ entfernen", "Remove from \"${placedIn.title}\"")) {
                vm.editConfig { ConfigEditor.placeApp(it, app.packageName, config.rows.first { r -> r.kind == RowKind.ALL_APPS }.id, 0) }; onDismiss()
            }
            if (hidden) SheetAction(tr("Wieder einblenden", "Show again")) { vm.editConfig { ConfigEditor.unhideApp(it, app.packageName) }; onDismiss() }
            else SheetAction(tr("Ausblenden", "Hide"), danger = true) { vm.editConfig { ConfigEditor.hideApp(it, app.packageName) }; onDismiss() }
        }
    }
}

@Composable
private fun SheetAction(text: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(
        text,
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.bodyLarge,
    )
}

// ---------------------------------------------------------------------------------------------
// Appearance
// ---------------------------------------------------------------------------------------------

private data class Preset(val id: String, val label: String, val colors: List<Color>)

private val presets = listOf(
    Preset("dusk", tr("Dämmerung", "Twilight"), listOf(Color(0xFF1E1B4B), Color(0xFF7A3F6B), Color(0xFFE58F5E))),
    Preset("ember", tr("Glut", "Ember"), listOf(Color(0xFF140807), Color(0xFF7A2A12), Color(0xFFE8742A))),
    Preset("ocean", tr("Ozean", "Ocean"), listOf(Color(0xFF04131F), Color(0xFF0B3C5D), Color(0xFF2A9DA8))),
    Preset("graphite", tr("Graphit", "Graphite"), listOf(Color(0xFF111214), Color(0xFF2B2E33), Color(0xFF50555C))),
)

private val accents = listOf("#F2A65A", "#EF6F5E", "#E879A6", "#9D8CFF", "#5AA9F2", "#5ED3A8")

private fun parseColor(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(FoyerColors.Accent)

private val rotateChoices get() = listOf(15 to tr("15 Min", "15 min"), 60 to tr("1 Std", "1 h"), 360 to tr("6 Std", "6 h"), 1440 to tr("Täglich", "Daily"))

/** Draft edit callback: the picker passes changes to its draft, never straight to the TV. */
private typealias DraftEdit = ((LauncherConfig) -> LauncherConfig) -> Unit

/** Theme chips, free text field, searchable suggestion list and rotation interval for the Wikimedia photo wallpaper. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommonsEditor(config: LauncherConfig, edit: DraftEdit) {
    var input by remember { mutableStateOf("") }
    val wp = config.wallpaper
    val normalized = WallpaperThemes.normalize(input)
    val full = wp.themes.size >= WallpaperThemes.MAX_COUNT
    val canAdd = normalized != null && !full && wp.themes.none { it.equals(normalized, ignoreCase = true) }
    fun add() {
        if (canAdd) { edit { ConfigEditor.addTheme(it, input) }; input = "" }
    }
    val suggestions = ThemeSuggestions.filter(input, exclude = wp.themes)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Themen (${wp.themes.size}/${WallpaperThemes.MAX_COUNT})", "Themes (${wp.themes.size}/${WallpaperThemes.MAX_COUNT})"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            wp.themes.forEach { theme ->
                InputChip(
                    selected = false,
                    onClick = { edit { ConfigEditor.removeTheme(it, theme) } },
                    label = { Text(theme) },
                    trailingIcon = { Icon(Icons.Rounded.Close, tr("Entfernen", "Remove"), Modifier.size(18.dp)) },
                )
            }
        }
        if (wp.themes.isEmpty()) {
            Text(tr("Ohne eigenes Thema nimmt der Fernseher Landschaft, Berge und Nordlicht.", "Without your own themes, the TV uses landscape, mountains and northern lights."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                input, { input = it.take(WallpaperThemes.MAX_LENGTH) }, Modifier.weight(1f), singleLine = true, label = { Text(tr("Thema hinzufügen, z. B. Nebel Wald", "Add a theme, e.g. foggy forest")) },
                isError = input.isNotBlank() && normalized == null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { add() }),
            )
            OutlinedButton({ add() }, enabled = canAdd) { Text(tr("Hinzufügen", "Add")) }
        }
        if (full) Text(tr("Maximal ${WallpaperThemes.MAX_COUNT} Themen. Entferne eins, um ein neues zu wählen.", "At most ${WallpaperThemes.MAX_COUNT} themes. Remove one to pick a new one."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
        Text(tr("Vorschläge", "Suggestions"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
        Box(Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
            if (suggestions.isEmpty()) {
                Text(tr("Kein Vorschlag passt. Mit „Hinzufügen“ suchst du nach deinem Begriff.", "No suggestion matches. \"Add\" searches for your own term."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(4.dp))
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    suggestions.forEach { s ->
                        SuggestionChip(onClick = { if (!full) { edit { ConfigEditor.addTheme(it, s) }; input = "" } }, label = { Text(s) }, enabled = !full)
                    }
                }
            }
        }
        RotateChoices(config, edit)
        Text(tr("Der Fernseher lädt die Fotos selbst von Wikimedia Commons. Ohne Internet bleibt der Verlauf.", "The TV loads the photos from Wikimedia Commons itself. Without internet, the gradient stays."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RotateChoices(config: LauncherConfig, edit: DraftEdit) {
    Text(tr("Foto wechseln alle", "Change photo every"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        rotateChoices.forEach { (minutes, label) ->
            FilterChip(config.wallpaper.rotateMinutes == minutes, { edit { ConfigEditor.setRotateMinutes(it, minutes) } }, { Text(label) })
        }
    }
}

/** Subreddit, Reddit app id and rotation interval for the Reddit photo wallpaper. Valid input goes to the draft right away. */
@Composable
private fun RedditEditor(config: LauncherConfig, edit: DraftEdit) {
    val wp = config.wallpaper
    var sub by remember { mutableStateOf(wp.subreddit) }
    var clientId by remember { mutableStateOf(wp.redditClientId) }
    val subValid = RedditSource.normalizeSubreddit(sub) != null
    val idValid = clientId.isBlank() || RedditSource.normalizeClientId(clientId) != null
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            sub, { v -> sub = v.take(80); edit { ConfigEditor.setSubreddit(it, sub) } }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(tr("Subreddit, z. B. EarthPorn", "Subreddit, e.g. EarthPorn")) },
            isError = sub.isNotBlank() && !subValid,
            supportingText = { Text(if (sub.isNotBlank() && !subValid) tr("Ungültiger Name", "Invalid name") else tr("Top-Bilder aller Zeiten, der Reihe nach", "Top images of all time, in order")) },
        )
        OutlinedTextField(
            clientId, { v -> clientId = v.take(40); if (idValid || clientId.isBlank()) edit { ConfigEditor.setRedditClientId(it, clientId) } }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(tr("Reddit-App-Kennung", "Reddit app ID")) },
            isError = !idValid,
            supportingText = { Text(if (!idValid) tr("Ungültige Kennung", "Invalid ID") else tr("Woher du sie bekommst, steht in der Anleitung auf GitHub. Leer = Wikimedia-Fotos.", "The guide on GitHub shows how to get it. Empty = Wikimedia photos.")) },
        )
        RotateChoices(config, edit)
        Text(tr("Nur Querformat, keine NSFW-Beiträge. Ohne Kennung oder wenn Reddit nicht antwortet, zeigt der Fernseher Wikimedia-Fotos zu deinen Themen.", "Landscape only, no NSFW posts. Without an ID, or when Reddit does not answer, the TV shows Wikimedia photos for your themes."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

private fun kindTitle(kind: WallpaperKind) = when (kind) {
    WallpaperKind.GRADIENT -> tr("Farbverlauf", "Gradient")
    WallpaperKind.IMAGE -> tr("Eigenes Foto", "Your own photo")
    WallpaperKind.COMMONS -> tr("Fotos von Wikimedia", "Photos from Wikimedia")
    WallpaperKind.REDDIT -> tr("Fotos von Reddit", "Photos from Reddit")
}

private fun kindHint(kind: WallpaperKind) = when (kind) {
    WallpaperKind.GRADIENT -> tr("4 Stile, ohne Internet", "4 styles, no internet")
    WallpaperKind.IMAGE -> tr("ein Foto von diesem Handy", "a photo from this phone")
    WallpaperKind.COMMONS -> tr("wechselnde Fotos zu Themen, ohne Anmeldung", "rotating photos by theme, no sign-in")
    WallpaperKind.REDDIT -> tr("Top-Bilder eines Subreddits, eigene Kennung", "top images of a subreddit, your own ID")
}

private fun rotateLabel(minutes: Int) = rotateChoices.firstOrNull { it.first == minutes }?.second ?: tr("$minutes Min", "$minutes min")

private fun wallpaperSummary(wp: app.foyer.protocol.model.WallpaperConfig): String = when (wp.kind) {
    WallpaperKind.GRADIENT -> presets.firstOrNull { it.id == wp.gradientPreset }?.label ?: tr("Verlauf", "Gradient")
    WallpaperKind.IMAGE -> wp.imageName ?: tr("vom Handy gesendet", "sent from the phone")
    WallpaperKind.COMMONS -> wp.themes.ifEmpty { WallpaperThemes.DEFAULTS }.joinToString(", ") + tr(" · Wechsel ", " · every ") + rotateLabel(wp.rotateMinutes)
    WallpaperKind.REDDIT -> tr("r/${wp.subreddit} · Wechsel ${rotateLabel(wp.rotateMinutes)}", "r/${wp.subreddit} · every ${rotateLabel(wp.rotateMinutes)}") + if (wp.redditClientId.isBlank()) tr(" · Kennung fehlt", " · ID missing") else ""
}

/** Current background as one tappable card; the choice itself happens in [WallpaperPicker]. */
@Composable
private fun WallpaperSummaryCard(config: LauncherConfig, onClick: () -> Unit) {
    val wp = config.wallpaper
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val colors = presets.firstOrNull { it.id == wp.gradientPreset }?.colors ?: presets[0].colors
            Box(
                Modifier.size(width = 64.dp, height = 40.dp)
                    .background(if (wp.kind == WallpaperKind.GRADIENT) Brush.verticalGradient(colors) else Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surfaceVariant)), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) { if (wp.kind != WallpaperKind.GRADIENT) Text(tr("Foto", "Photo"), style = MaterialTheme.typography.labelSmall) }
            Column(Modifier.weight(1f)) {
                Text(kindTitle(wp.kind), style = MaterialTheme.typography.bodyLarge)
                Text(wallpaperSummary(wp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
            Text(tr("Ändern", "Change"), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
        }
    }
}

/** Full-screen choice of the background kind and its settings on a draft; only "Übernehmen" changes the TV. */
@Composable
private fun WallpaperPicker(vm: AppViewModel, config: LauncherConfig, onPickPhoto: () -> Unit, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(config) }
    val edit: DraftEdit = { f -> draft = f(draft) }
    val kind = draft.wallpaper.kind
    val canApply = kind != WallpaperKind.IMAGE || config.wallpaper.imageName != null
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)) {
                    Text(tr("Hintergrund wählen", "Choose background"), style = MaterialTheme.typography.titleLarge)
                    Text(tr("Der Fernseher wechselt erst mit „Übernehmen“.", "The TV only changes when you tap \"Apply\"."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    WallpaperKind.entries.forEach { k ->
                        val selected = kind == k
                        Row(
                            Modifier.fillMaxWidth()
                                .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                .clickable { edit { c -> c.copy(wallpaper = c.wallpaper.copy(kind = k)) } }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.RadioButton(selected, { edit { c -> c.copy(wallpaper = c.wallpaper.copy(kind = k)) } })
                            Column {
                                Text(kindTitle(k), style = MaterialTheme.typography.bodyLarge)
                                Text(kindHint(k), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    when (kind) {
                        WallpaperKind.GRADIENT -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            presets.forEach { p ->
                                val selected = draft.wallpaper.gradientPreset == p.id
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        Modifier.fillMaxWidth().height(64.dp)
                                            .background(Brush.verticalGradient(p.colors), RoundedCornerShape(14.dp))
                                            .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                            .clickable { edit { ConfigEditor.setWallpaperPreset(it, p.id) } },
                                        contentAlignment = Alignment.Center,
                                    ) { if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White) }
                                    Text(p.label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        WallpaperKind.IMAGE -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                config.wallpaper.imageName?.let { tr("Auf dem Fernseher: $it", "On the TV: $it") } ?: tr("Noch kein Foto auf dem Fernseher.", "No photo on the TV yet."),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            OutlinedButton(onPickPhoto, Modifier.fillMaxWidth()) { Text(if (config.wallpaper.imageName == null) tr("Foto wählen", "Choose photo") else tr("Anderes Foto wählen", "Choose another photo")) }
                            Text(tr("Das Foto geht sofort an den Fernseher.", "The photo is sent to the TV right away."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        WallpaperKind.COMMONS -> CommonsEditor(draft, edit)
                        WallpaperKind.REDDIT -> RedditEditor(draft, edit)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onDismiss, Modifier.weight(1f)) { Text(tr("Abbrechen", "Cancel")) }
                    androidx.compose.material3.Button(
                        { vm.editConfig { ConfigEditor.applyWallpaperChoice(it, draft.wallpaper) }; onDismiss() },
                        Modifier.weight(1f), enabled = canApply,
                    ) { Text(tr("Übernehmen", "Apply")) }
                }
            }
        }
    }
}

@Composable
private fun AppearanceEditor(vm: AppViewModel, config: LauncherConfig, apps: List<AppInfo>) {
    val accent = parseColor(config.accentColor)
    var showPerApp by remember { mutableStateOf(false) }
    val pickWallpaper = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
    ) { uri -> if (uri != null) vm.upload(listOf(uri), app.foyer.protocol.model.FileTarget.WALLPAPER) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TvPreview(config, accent)

        SectionLabel(tr("Hintergrund", "Background"))
        var picking by remember { mutableStateOf(false) }
        WallpaperSummaryCard(config) { picking = true }
        if (picking) {
            WallpaperPicker(
                vm, config,
                onPickPhoto = {
                    pickWallpaper.launch(
                        androidx.activity.result.PickVisualMediaRequest(
                            androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly,
                        ),
                    )
                },
                onDismiss = { picking = false },
            )
        }

        Spacer(Modifier.height(4.dp))
        SectionLabel(tr("Akzentfarbe", "Accent color"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            accents.forEach { hex ->
                val selected = hex.equals(config.accentColor, ignoreCase = true)
                Box(
                    Modifier.size(46.dp).background(parseColor(hex), CircleShape)
                        .border(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        .clickable { vm.editConfig { ConfigEditor.setAccent(it, hex) } },
                    contentAlignment = Alignment.Center,
                ) { if (selected) Icon(Icons.Rounded.Check, null, tint = Color(0xFF1A1A1A)) }
            }
        }

        Spacer(Modifier.height(4.dp))
        SectionLabel(tr("Startbildschirm", "Home screen"))
        Text("Layout", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 4.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val layouts = listOf(HomeLayout.MINIMAL to "Minimal", HomeLayout.CINEMA to tr("Kino", "Cinema"))
            layouts.forEachIndexed { i, (value, label) ->
                SegmentedButton(config.layout == value, { vm.editConfig { it.copy(layout = value) } }, SegmentedButtonDefaults.itemShape(i, layouts.size)) { Text(label) }
            }
        }
        Text(tr("Kachelgröße", "Tile size"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 4.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val sizes = listOf(TileSize.SMALL to tr("Klein", "Small"), TileSize.MEDIUM to tr("Mittel", "Medium"), TileSize.LARGE to tr("Groß", "Large"))
            sizes.forEachIndexed { i, (value, label) ->
                SegmentedButton(config.tileSize == value, { vm.editConfig { it.copy(tileSize = value) } }, SegmentedButtonDefaults.itemShape(i, sizes.size)) { Text(label) }
            }
        }

        Spacer(Modifier.height(4.dp))
        SectionLabel(tr("Anzeige", "Display"))
        Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            SwitchRow(tr("Uhr anzeigen", "Show clock"), tr("Uhrzeit und Datum oben links", "Time and date at the top left"), config.showClock) { v -> vm.editConfig { ConfigEditor.setClock(it, v) } }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow(tr("Inhalts-Zeilen", "Content rows"), tr("Weiterschauen und Empfehlungen anderer Apps", "Continue watching and recommendations from other apps"), config.contentRows.enabled) { v ->
                vm.editConfig { ConfigEditor.setContentRowsEnabled(it, v) }
            }
            if (config.contentRows.enabled) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    if (showPerApp) tr("Pro App: ausblenden", "Per app: hide") else tr("Pro App festlegen …", "Set per app …"),
                    Modifier.fillMaxWidth().clickable { showPerApp = !showPerApp }.padding(16.dp),
                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium,
                )
                if (showPerApp) {
                    apps.filter { it.isTvApp && !it.isSystem }.sortedBy { it.label.lowercase() }.forEach { app ->
                        SwitchRow(app.label, null, ConfigEditor.isContentRowShown(config, app.packageName)) { v ->
                            vm.editConfig { ConfigEditor.setContentRowForApp(it, app.packageName, v) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}

/** Tiny mock of the TV home screen so changes are visible right here. */
@Composable
private fun TvPreview(config: LauncherConfig, accent: Color) {
    val colors = presets.firstOrNull { it.id == config.wallpaper.gradientPreset }?.colors ?: presets[0].colors
    val image = config.wallpaper.kind != WallpaperKind.GRADIENT
    Box(
        Modifier.fillMaxWidth().height(150.dp).background(Brush.verticalGradient(if (image) listOf(Color(0xFF2B2E33), Color(0xFF111214)) else colors), RoundedCornerShape(16.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = config.wallpaper.dim)))
        if (config.showClock) Text("20:15", Modifier.padding(12.dp), color = Color.White, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
        if (image) Text(if (config.wallpaper.kind == WallpaperKind.REDDIT) tr("Fotos (Reddit)", "Photos (Reddit)") else if (config.wallpaper.kind == WallpaperKind.COMMONS) tr("Fotos (Wikimedia)", "Photos (Wikimedia)") else tr("Eigenes Bild", "Own picture"), Modifier.align(Alignment.TopEnd).padding(12.dp), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
        Row(Modifier.align(Alignment.BottomStart).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(4) { i ->
                Box(
                    Modifier.size(width = 60.dp, height = 34.dp)
                        .background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                        .then(if (i == 0) Modifier.border(2.dp, accent, RoundedCornerShape(6.dp)) else Modifier),
                )
            }
        }
    }
}
