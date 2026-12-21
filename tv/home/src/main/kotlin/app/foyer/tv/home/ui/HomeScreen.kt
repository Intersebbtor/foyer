package app.foyer.tv.home.ui

import app.foyer.protocol.tr

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberUpdatedState
import app.foyer.protocol.model.HomeLayout
import app.foyer.protocol.model.LauncherConfig
import app.foyer.tv.home.data.HomeItem
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.foyer.protocol.model.RowKind
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.core.FoyerTokens
import app.foyer.tv.core.ContentAvailability
import app.foyer.tv.home.HomeModule
import app.foyer.tv.home.data.AppEntry
import app.foyer.tv.home.data.ConfigOps
import app.foyer.tv.home.data.ContentEntry
import app.foyer.tv.home.data.HomeRow
import app.foyer.tv.home.data.buildHomeRows
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Layout constants of a row: title line, gap, vertical room for the focus scale. */
private val RowTitleHeight = 30.dp
private val RowTitleGap = 4.dp
private val RowPadV = 12.dp
private val RowsTopInset = 6.dp

@Composable
fun HomeScreen(state: HomeState, onOpenSettings: () -> Unit, onLaunchFailed: (String) -> Unit) {
    val config by FoyerGraph.configStore.config.collectAsStateWithLifecycle()
    val apps by FoyerGraph.appCatalog.apps.collectAsStateWithLifecycle()
    val content = remember { HomeModule.content }
    val contentRows by content.rows.collectAsStateWithLifecycle()
    val feeds by content.feeds.collectAsStateWithLifecycle()
    val availability by content.availability.collectAsStateWithLifecycle()
    val connected by FoyerGraph.link.connectedDevices.collectAsStateWithLifecycle()
    val stremioItems by FoyerGraph.stremio.continueWatching.collectAsStateWithLifecycle()
    val stremioStatus by FoyerGraph.stremio.status.collectAsStateWithLifecycle()
    val stremioPackage = stremioStatus.packageName
    val rows = remember(config, apps, contentRows, feeds, availability, stremioItems, stremioPackage) {
        val own = stremioPackage?.let { mapOf(it to stremioItems) }.orEmpty()
        buildHomeRows(config, apps, contentRows, availability == ContentAvailability.AVAILABLE, feeds, own)
    }
    val update by FoyerGraph.selfUpdate.offer.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val gearRequester = remember { FocusRequester() }

    val minimal = config.layout == HomeLayout.MINIMAL
    // Both layouts follow the configured order (PO: a content row above the favorites must stay there).
    val shown = rows
    val latestRows by rememberUpdatedState(shown)
    val gearModifier = Modifier
        .focusRequester(gearRequester)
        .focusProperties {
            val first = latestRows.firstOrNull { it.items.isNotEmpty() }
            if (first != null) down = state.rowRequester(first.id)
        }
    val connectedName = connected.firstOrNull()?.name?.let { tr("$it verbunden", "$it connected") }

    FoyerTheme(parseAccent(config.accentColor)) {
        if (minimal) {
            MinimalHome(shown, state, config, connectedName, gearModifier, onOpenSettings, onLaunchFailed)
        } else {
            CinemaHome(shown, state, config, connectedName, gearModifier, onOpenSettings, onLaunchFailed)
        }
        state.menu?.let { target ->
            AppMenu(
                target = target,
                config = config,
                onDismiss = { state.menu = null },
                onStartMove = { rowId, pkg -> state.moving = MoveTarget(rowId, pkg) },
                onStartRowMove = { rowId -> state.startRowMove(rowId, config) },
            )
        }
        update?.takeIf { it.ask && !it.running && state.menu == null && state.moving == null && state.movingRow == null }
            ?.let { UpdateDialog(it) }
    }

    // "Verschieben" in settings: focus that row and start row move mode once it is on screen.
    LaunchedEffect(state) {
        HomeModule.pendingRowMove.collect { configRowId ->
            if (configRowId == null) return@collect
            val target = snapshotFlow { latestRows.firstOrNull { it.configRowId == configRowId && it.items.isNotEmpty() } }
                .first { it != null }!!
            withFrameNanos { }
            runCatching { state.rowRequester(target.id).requestFocus() }
            state.startRowMove(configRowId, FoyerGraph.configStore.config.value)
            HomeModule.pendingRowMove.value = null
        }
    }

    // Initial focus, and Back/Home: first tile of the first row.
    LaunchedEffect(state) {
        snapshotFlow { state.resetRequests to latestRows.isNotEmpty() }
            .filter { it.second }
            .distinctUntilChanged()
            .collect {
                val first = latestRows.firstOrNull { it.items.isNotEmpty() } ?: return@collect
                state.moving = null
                state.movingRow = null
                state.rowState(first.id).scrollToItem(0)
                runCatching { state.rowRequester(first.id).requestFocus() }
                // Focus pivots its row to the top; go fully up so an empty favorites hint stays visible.
                withFrameNanos { }
                // A titled first row (not favorites) is placed by its own focus request instead.
                if (latestRows.firstOrNull()?.kind == RowKind.FAVORITES) state.verticalScroll.animateScrollTo(0)
            }
    }
    // If the focused tile disappears (hidden, moved), keep focus in the same row or the nearest one.
    LaunchedEffect(rows) {
        val rowId = state.focusedRowId ?: return@LaunchedEffect
        val key = state.focusedKey ?: return@LaunchedEffect
        val row = rows.firstOrNull { it.id == rowId }
        if (row != null && row.items.any { it.key == key }) return@LaunchedEffect
        val target = row?.takeIf { it.items.isNotEmpty() } ?: rows.firstOrNull { it.items.isNotEmpty() } ?: return@LaunchedEffect
        scope.launch {
            snapshotFlow { state.menu }.first { it == null }
            runCatching { state.rowRequester(target.id).requestFocus() }
        }
    }
}


/** The original layout with a large hero ("Kino"). */
@Composable
private fun CinemaHome(
    rows: List<HomeRow>,
    state: HomeState,
    config: LauncherConfig,
    connectedName: String?,
    gearModifier: Modifier,
    onOpenSettings: () -> Unit,
    onLaunchFailed: (String) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val heroHeight = maxHeight * 0.47f
        Wallpaper(config.wallpaper)
        HeroBackdrop(state, heroHeight + 40.dp)
        // Soft floor under the header so the clock stays readable on bright banners.
        Box(
            Modifier.fillMaxWidth().height(110.dp).drawWithContent {
                drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent)))
            },
        )
        Header(
            showClock = config.showClock,
            connectedName = connectedName,
            gearModifier = gearModifier,
            onSettings = onOpenSettings,
        )
        HeroText(state, Modifier.padding(top = heroHeight - 112.dp).height(104.dp))
        RowsList(
            rows = rows,
            state = state,
            onOpenSettings = onOpenSettings,
            onLaunchFailed = onLaunchFailed,
            modifier = Modifier.padding(top = heroHeight).fillMaxSize(),
        )
    }
}

/** Updates the hero/focus memory when a tile gains focus. Shared by both layouts. */
internal fun HomeState.onItemFocused(row: HomeRow, item: HomeItem) {
    focusedRowId = row.id
    focusedKey = item.key
    hero = when (item) {
        is AppEntry -> HeroTarget.App(item.app, row.title)
        is ContentEntry -> HeroTarget.Content(item.item, row.title)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowsList(
    rows: List<HomeRow>,
    state: HomeState,
    onOpenSettings: () -> Unit,
    onLaunchFailed: (String) -> Unit,
    modifier: Modifier,
) {
    val density = LocalDensity.current
    val verticalSpec = remember(density) {
        val pivot = with(density) { (RowsTopInset + RowTitleHeight + RowTitleGap + RowPadV).toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - pivot
        }
    }
    val horizontalSpec = remember(density) {
        val lead = with(density) { FoyerTokens.OverscanHorizontal.toPx() }
        val trail = with(density) { (FoyerTokens.OverscanHorizontal + 96.dp).toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val end = containerSize - trail
                return when {
                    offset < lead -> offset - lead
                    offset + size > end -> (offset + size - end).coerceAtMost(offset - lead)
                    else -> 0f
                }
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides verticalSpec) {
        Column(
            modifier
                .fadingEdges()
                .verticalScroll(state.verticalScroll)
                .padding(top = RowsTopInset, bottom = FoyerTokens.OverscanVertical + 140.dp),
        ) {
            if (rows.all { it.items.isEmpty() }) {
                Text(
                    tr("Apps werden geladen …", "Loading apps …"),
                    style = FoyerType.BodyMuted,
                    modifier = Modifier.padding(horizontal = FoyerTokens.OverscanHorizontal, vertical = 24.dp),
                )
            }
            val shown = remember(rows) { rows.mapTo(HashSet()) { it.configRowId } }
            rows.forEachIndexed { position, row ->
                androidx.compose.runtime.key(row.id) {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                        HomeRowView(row, state, shown, position, onLaunchFailed)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeRowView(row: HomeRow, state: HomeState, shown: Set<String>, position: Int, onLaunchFailed: (String) -> Unit) {
    val focusedRow = state.focusedRowId == row.id
    val movingThis = state.movingRow?.configRowId == row.configRowId
    val titleColor = if (movingThis) LocalAccent.current else if (focusedRow) FoyerTokens.Text else FoyerTokens.TextMuted
    Column(
        Modifier.fillMaxWidth().rowMoveKeys(row, state, shown, position)
            .then(if (movingThis) Modifier.background(LocalAccent.current.copy(alpha = 0.14f)) else Modifier),
    ) {
        Text(
            if (movingThis) row.title + "  ·  " + ROW_MOVE_HINT else row.title,
            style = FoyerType.RowTitle.copy(color = titleColor),
            modifier = Modifier
                .padding(start = FoyerTokens.OverscanHorizontal)
                .height(RowTitleHeight)
                .padding(top = 2.dp),
        )
        Spacer(Modifier.height(RowTitleGap))
        if (row.items.isEmpty()) {
            EmptyRowHint(row)
            return@Column
        }
        LazyRow(
            state = state.rowState(row.id),
            contentPadding = PaddingValues(horizontal = FoyerTokens.OverscanHorizontal, vertical = RowPadV),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(state.rowRequester(row.id))
                .focusRestorer(),
        ) {
            itemsIndexed(row.items, key = { _, item -> item.key }, contentType = { _, _ -> row.style }) { index, item ->
                val onFocus = { state.onItemFocused(row, item) }
                when (item) {
                    is AppEntry -> {
                        val moving = state.moving?.let { it.rowId == row.id && it.packageName == item.app.packageName } == true
                        AppTile(
                            app = item.app,
                            size = TileSizes.app(row.style),
                            moving = moving,
                            onClick = {
                                if (!FoyerGraph.appCatalog.launch(item.app.packageName)) onLaunchFailed(item.app.label)
                            },
                            onLongClick = { state.menu = MenuTarget.App(item.app, row) },
                            onFocus = onFocus,
                            modifier = Modifier
                                .animateItem()
                                .then(if (moving) Modifier.moveKeys(row, item.app.packageName, index, state) else Modifier),
                        )
                    }
                    is ContentEntry -> ContentTile(
                        item = item.item,
                        onClick = { openContent(item.item) },
                        onLongClick = { state.menu = MenuTarget.Content(item.item, row) },
                        onFocus = onFocus,
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyRowHint(row: HomeRow) {
    val text = when (row.kind) {
        RowKind.FAVORITES -> tr("Halte OK auf einer App gedrückt und wähle „Zu Favoriten hinzufügen“.", "Hold OK on an app and choose \"Add to favorites\".")
        else -> tr("Noch leer.", "Empty so far.")
    }
    Text(
        text,
        style = FoyerType.BodyMuted,
        modifier = Modifier.padding(start = FoyerTokens.OverscanHorizontal, top = 6.dp, bottom = 18.dp),
    )
}

internal val ROW_MOVE_HINT get() = tr("▲ ▼ verschieben · OK ablegen · Zurück abbrechen", "▲ ▼ move · OK to drop · Back to cancel")

internal fun HomeState.startRowMove(configRowId: String, config: LauncherConfig) {
    moving = null
    menu = null
    movingRow = RowMove(configRowId, config.rows.map { it.id })
}

/**
 * Row move mode on the focused row: Up/Down moves the whole row live, OK drops it, Back restores the old
 * order. Left/Right are blocked so the row stays focused. [shown] = config row ids currently on screen.
 */
@Composable
internal fun Modifier.rowMoveKeys(row: HomeRow, state: HomeState, shown: Set<String>, position: Int): Modifier {
    val move = state.movingRow?.takeIf { it.configRowId == row.configRowId } ?: return this
    val requester = remember { BringIntoViewRequester() }
    val latestShown by rememberUpdatedState(shown)
    // Follow the row after each move (its position changes, the set of rows does not).
    LaunchedEffect(position) { withFrameNanos { }; withFrameNanos { }; requester.bringIntoView() }
    return this
        .bringIntoViewRequester(requester)
        .onPreviewKeyEvent { event ->
            when (event.key) {
                Key.DirectionUp, Key.DirectionDown -> {
                    if (event.type == KeyEventType.KeyDown) {
                        val delta = if (event.key == Key.DirectionUp) -1 else 1
                        HomeModule.editConfig { ConfigOps.moveRowAmong(it, move.configRowId, delta, latestShown) }
                    }
                    true
                }
                Key.DirectionLeft, Key.DirectionRight -> true
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                    if (event.type == KeyEventType.KeyUp) state.movingRow = null
                    true
                }
                Key.Back, Key.Escape -> {
                    if (event.type == KeyEventType.KeyUp) {
                        HomeModule.editConfig { ConfigOps.restoreRowOrder(it, move.originalOrder) }
                        state.movingRow = null
                    }
                    true
                }
                else -> false
            }
        }
}

/** Move mode: Left/Right reorders, OK or Back ends it; Up/Down are blocked so focus stays put. */
@Composable
internal fun Modifier.moveKeys(row: HomeRow, pkg: String, index: Int, state: HomeState): Modifier {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(index) { requester.bringIntoView() }
    val shown = remember(row) { row.items.mapNotNullTo(HashSet()) { (it as? AppEntry)?.app?.packageName } }
    return this
        .bringIntoViewRequester(requester)
        .onPreviewKeyEvent { event ->
            when (event.key) {
                Key.DirectionLeft, Key.DirectionRight -> {
                    if (event.type == KeyEventType.KeyDown) {
                        val delta = if (event.key == Key.DirectionLeft) -1 else 1
                        HomeModule.editConfig { ConfigOps.moveInRow(it, row.configRowId, pkg, delta, shown) }
                    }
                    true
                }
                Key.DirectionUp, Key.DirectionDown -> true
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Back, Key.Escape -> {
                    if (event.type == KeyEventType.KeyUp) state.moving = null
                    true
                }
                else -> false
            }
        }
}

/** Rows fade out at the top edge (under the hero text) instead of being cut hard. */
private fun Modifier.fadingEdges() = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = 18.dp.toPx() / size.height
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, fade to Color.Black, 1f to Color.Black),
            blendMode = BlendMode.DstIn,
        )
    }

/** Opens a content item. Apps with an integration of their own get the first try. */
internal fun openContent(item: app.foyer.tv.core.ContentItem): Boolean {
    val stremio = FoyerGraph.stremio
    if (item.packageName == stremio.status.value.packageName && stremio.open(item)) return true
    return HomeModule.content.open(item)
}
