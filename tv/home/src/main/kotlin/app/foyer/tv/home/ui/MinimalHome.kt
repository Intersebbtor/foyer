package app.foyer.tv.home.ui

import app.foyer.protocol.tr

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.RowKind
import app.foyer.protocol.model.TileSize
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.core.FoyerTokens
import app.foyer.tv.home.data.AppEntry
import app.foyer.tv.home.data.ContentEntry
import app.foyer.tv.home.data.HomeRow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Focused pills grow by this factor; neighbours make room (layout size, not a visual scale). */
private const val PILL_GROW = 1.2f
private val PillCorner = 14.dp
private val PillGap = 18.dp
private val PillShape = RoundedCornerShape(PillCorner)
private val RowTitleBlock = 26.dp
private const val ANCHOR = 0.72f

fun pillSize(size: TileSize): DpSize = when (size) {
    TileSize.SMALL -> DpSize(108.dp, 60.75.dp)
    TileSize.MEDIUM -> DpSize(132.dp, 74.25.dp)
    TileSize.LARGE -> DpSize(164.dp, 92.25.dp)
}

private val ShadowText = Shadow(Color.Black.copy(alpha = 0.55f), blurRadius = 10f)

/**
 * Layout "Minimal" (MVP §3.1a): clear full-bleed wallpaper, tiny header top-right, the favorites row
 * centered at ~72 % height. Rows below slide up to that anchor when focused.
 */
@Composable
fun MinimalHome(
    rows: List<HomeRow>,
    state: HomeState,
    config: LauncherConfig,
    connectedName: String?,
    gearModifier: Modifier,
    onOpenSettings: () -> Unit,
    onLaunchFailed: (String) -> Unit,
) {
    var headerBounds by remember { mutableStateOf(Rect.Zero) }
    var headerCovered by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Keep the photo clear: only a fraction of the configured dim.
        Wallpaper(config.wallpaper.copy(dim = config.wallpaper.dim * 0.4f))
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.5f).background(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f))),
            ),
        )
        MinimalRows(rows, state, pillSize(config.tileSize), maxHeight.value, { headerBounds }, { headerCovered = it }, onLaunchFailed)
        MinimalHeader(
            showClock = config.showClock,
            connectedName = connectedName,
            gearModifier = gearModifier,
            onSettings = onOpenSettings,
            covered = headerCovered,
            onBounds = { headerBounds = it },
            modifier = Modifier.align(Alignment.TopEnd),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MinimalRows(
    rows: List<HomeRow>,
    state: HomeState,
    base: DpSize,
    screenHeightDp: Float,
    headerBounds: () -> Rect,
    /** True while a tile lies under gear and clock. */
    onHeaderCovered: (Boolean) -> Unit,
    onLaunchFailed: (String) -> Unit,
) {
    val density = LocalDensity.current
    val anchorDp = screenHeightDp * ANCHOR
    val rowHeight = base.height * PILL_GROW + 16.dp
    // Rows decide the height, not tiles: the request of the focused tile only picks the nearest row
    // position (tile rects varied by a few px per tile, so every left/right step moved the screen, PO: "hüpft").
    val rowHeights = remember { mutableStateMapOf<String, Int>() }
    val titlePx = with(density) { RowTitleBlock.roundToPx() }
    val latestRows by rememberUpdatedState(rows)
    val verticalSpec = remember(density, anchorDp) {
        val anchorPx = with(density) { anchorDp.dp.toPx() }
        val rowGlide = RowGlideSpec(maxAccelPx = with(density) { ROW_GLIDE_MAX_ACCEL_DP.dp.toPx() })
        object : BringIntoViewSpec {
            @Suppress("OVERRIDE_DEPRECATION")
            override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> = rowGlide

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val raw = offset + size / 2f - anchorPx
                val current = state.verticalScroll.value.toFloat()
                val wanted = current + raw
                // Scroll position of row i: all rows above plus its own title (first row: anchor at scroll 0).
                var best = Float.NaN
                var top = 0
                latestRows.forEachIndexed { i, row ->
                    val h = rowHeights[row.id] ?: return raw
                    val pos = (top + if (showsTitle(i, row, state)) titlePx else 0).toFloat()
                    if (best.isNaN() || kotlin.math.abs(pos - wanted) < kotlin.math.abs(best - wanted)) best = pos
                    top += h
                }
                return if (best.isNaN()) raw else best - current
            }
        }
    }
    val horizontalSpec = remember(density) {
        val lead = with(density) { (FoyerTokens.OverscanHorizontal + 24.dp).toPx() }
        val sideGlide = RowGlideSpec(maxAccelPx = with(density) { ROW_GLIDE_MAX_ACCEL_DP.dp.toPx() })
        object : BringIntoViewSpec {
            // Same soft glide as the rows: the default spring starts with a snap (PO: rows "hüpfen").
            @Suppress("OVERRIDE_DEPRECATION")
            override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> = sideGlide

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val end = containerSize - lead
                return when {
                    offset < lead -> offset - lead
                    offset + size > end -> offset + size - end
                    else -> 0f
                }
            }
        }
    }
    // At scroll 0 the first row (favorites, no title) sits on the anchor.
    val topPad = anchorDp.dp - rowHeight / 2
    LaunchedEffect(density, topPad, base) {
        val topPadPx = with(density) { topPad.toPx() }
        val tilePx = with(density) { base.height.toPx() }
        val insetPx = with(density) { ((rowHeight - base.height) / 2).toPx() }
        val gapPx = with(density) { 8.dp.toPx() }
        snapshotFlow {
            val header = headerBounds()
            var top = topPadPx - state.verticalScroll.value
            latestRows.withIndex().any { (i, row) ->
                val tileTop = top + (if (showsTitle(i, row, state)) titlePx else 0) + insetPx
                top += rowHeights[row.id] ?: 0
                if (row.items.isEmpty() || tileTop > header.bottom + gapPx || tileTop + tilePx < header.top - gapPx) return@any false
                val info = state.rowState(row.id).layoutInfo
                val last = info.visibleItemsInfo.lastOrNull() ?: return@any false
                last.offset + last.size - info.viewportStartOffset > header.left - gapPx
            }
        }.collect { onHeaderCovered(it) }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides verticalSpec) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(state.verticalScroll)
                .padding(top = topPad, bottom = (screenHeightDp * 0.5f).dp),
        ) {
            if (rows.all { it.items.isEmpty() }) {
                Text(
                    tr("Apps werden geladen …", "Loading apps …"),
                    style = FoyerType.BodyMuted.copy(shadow = ShadowText),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val shown = remember(rows) { rows.mapTo(HashSet()) { it.configRowId } }
            rows.forEachIndexed { index, row ->
                key(row.id) {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                        PillRow(
                            modifier = Modifier.onSizeChanged { rowHeights[row.id] = it.height }.rowMoveKeys(row, state, shown, index),
                            row = row,
                            // In move mode the first row shows its title too, so the hint is visible.
                            showTitle = showsTitle(index, row, state),
                            state = state,
                            base = base,
                            rowHeight = rowHeight,
                            onLaunchFailed = onLaunchFailed,
                        )
                    }
                }
            }
        }
    }
}

private fun showsTitle(index: Int, row: HomeRow, state: HomeState) =
    index > 0 || row.kind != RowKind.FAVORITES || state.movingRow?.configRowId == row.configRowId

/** Spring rate of the row glide: stiffness 2500, critically damped (no overshoot). */
private const val ROW_GLIDE_OMEGA = 50f
/** Limit for speeding up (not for braking), so a row change starts soft instead of snapping. */
private const val ROW_GLIDE_MAX_ACCEL_DP = 50_000f

/**
 * Vertical row glide for bring-into-view. Compose restarts this spec on every frame from the current
 * offset and velocity (frame delta as play time). A tween therefore never finishes (only
 * `easing(16 ms / duration)` per frame: the slow catch-up the PO saw). This spec is memoryless instead:
 * a critically damped spring whose push towards the target is capped. One row (about 260 px)
 * is 90 % done after about 100 ms and settled after about 190 ms. Repeated presses only move the
 * target; speed carries over, so bursts and key repeat do not queue up.
 */
private class RowGlideSpec(private val maxAccelPx: Float) : androidx.compose.animation.core.FloatAnimationSpec {
    private var cacheKey = LongArray(0)
    private var cacheValue = 0f
    private var cacheVelocity = 0f

    override fun getValueFromNanos(playTimeNanos: Long, initialValue: Float, targetValue: Float, initialVelocity: Float): Float {
        simulate(playTimeNanos, initialValue, targetValue, initialVelocity)
        return cacheValue
    }

    override fun getVelocityFromNanos(playTimeNanos: Long, initialValue: Float, targetValue: Float, initialVelocity: Float): Float {
        simulate(playTimeNanos, initialValue, targetValue, initialVelocity)
        return cacheVelocity
    }

    override fun getDurationNanos(initialValue: Float, targetValue: Float, initialVelocity: Float): Long {
        var x = initialValue - targetValue
        var v = initialVelocity
        var ms = 0L
        while (ms < MAX_MS && !settled(x, v)) {
            val a = accel(x, v)
            v += a * STEP_S
            x += v * STEP_S
            ms++
        }
        return ms * 1_000_000L
    }

    private fun simulate(playTimeNanos: Long, initialValue: Float, targetValue: Float, initialVelocity: Float) {
        val key = longArrayOf(
            playTimeNanos, initialValue.toRawBits().toLong(), targetValue.toRawBits().toLong(), initialVelocity.toRawBits().toLong(),
        )
        if (key.contentEquals(cacheKey)) return
        cacheKey = key
        // Offset to the target, 1 ms semi-implicit Euler steps (stable at this stiffness).
        var x = initialValue - targetValue
        var v = initialVelocity
        val steps = (playTimeNanos / 1_000_000L).coerceIn(0L, MAX_MS)
        var i = 0L
        while (i < steps && !settled(x, v)) {
            val a = accel(x, v)
            v += a * STEP_S
            x += v * STEP_S
            i++
        }
        if (settled(x, v)) {
            x = 0f
            v = 0f
        }
        cacheValue = targetValue + x
        cacheVelocity = v
    }

    private fun accel(x: Float, v: Float): Float {
        val a = -ROW_GLIDE_OMEGA * ROW_GLIDE_OMEGA * x - 2f * ROW_GLIDE_OMEGA * v
        // a and x with opposite signs: pushing towards the target. Cap only that; braking stays free.
        return if (a * x < 0f && kotlin.math.abs(a) > maxAccelPx) kotlin.math.sign(a) * maxAccelPx else a
    }

    private fun settled(x: Float, v: Float) = kotlin.math.abs(x) < 0.5f && kotlin.math.abs(v) < 30f

    private companion object {
        const val STEP_S = 0.001f
        const val MAX_MS = 2_000L
    }
}

@Composable
private fun PillRow(
    modifier: Modifier,
    row: HomeRow,
    showTitle: Boolean,
    state: HomeState,
    base: DpSize,
    rowHeight: androidx.compose.ui.unit.Dp,
    onLaunchFailed: (String) -> Unit,
) {
    val focusedHere = state.focusedRowId == row.id
    val movingThis = state.movingRow?.configRowId == row.configRowId
    val accent = LocalAccent.current
    Column(
        modifier.fillMaxWidth().then(
            if (movingThis) Modifier.background(accent.copy(alpha = 0.16f), RoundedCornerShape(18.dp)) else Modifier,
        ),
    ) {
        if (showTitle) {
            val focusedTitle = if (focusedHere) when (val h = state.hero) {
                is HeroTarget.App -> h.app.label
                is HeroTarget.Content -> h.item.title
                null -> null
            } else null
            Text(
                if (movingThis) row.title + "  ·  " + ROW_MOVE_HINT else listOfNotNull(row.title, focusedTitle).joinToString("  ·  "),
                style = FoyerType.Small.copy(
                    fontSize = 14.sp,
                    color = if (movingThis) accent else if (focusedHere) FoyerTokens.Text else FoyerTokens.Text.copy(alpha = 0.7f),
                    shadow = ShadowText,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().height(RowTitleBlock).padding(top = 6.dp),
            )
        }
        if (row.items.isEmpty()) {
            Text(
                if (row.kind == RowKind.FAVORITES) tr("Halte OK auf einer App gedrückt und wähle „Zu Favoriten hinzufügen“.", "Hold OK on an app and choose \"Add to favorites\".") else tr("Noch leer.", "Empty so far."),
                style = FoyerType.BodyMuted.copy(color = FoyerTokens.Text.copy(alpha = 0.8f), shadow = ShadowText),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().height(rowHeight).padding(top = rowHeight / 2 - 12.dp),
            )
            return@Column
        }
        LazyRow(
            state = state.rowState(row.id),
            contentPadding = PaddingValues(horizontal = FoyerTokens.OverscanHorizontal),
            horizontalArrangement = Arrangement.spacedBy(PillGap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(rowHeight)
                .focusRequester(state.rowRequester(row.id))
                .focusRestorer(),
        ) {
            itemsIndexed(row.items, key = { _, item -> item.key }) { index, item ->
                val onFocus = { state.onItemFocused(row, item) }
                when (item) {
                    is AppEntry -> {
                        val moving = state.moving?.let { it.rowId == row.id && it.packageName == item.app.packageName } == true
                        PillTile(
                            base = base,
                            moving = moving,
                            onClick = {
                                if (!FoyerGraph.appCatalog.launch(item.app.packageName)) onLaunchFailed(item.app.label)
                            },
                            onLongClick = { state.menu = MenuTarget.App(item.app, row) },
                            onFocus = onFocus,
                            modifier = Modifier
                                .animateItem()
                                .then(if (moving) Modifier.moveKeys(row, item.app.packageName, index, state) else Modifier),
                        ) {
                            AppArtwork(item.app, base, loadSize = base * PILL_GROW)
                        }
                    }
                    is ContentEntry -> {
                        val a = item.item.aspectRatio.takeIf { it.isFinite() && it > 0f }?.coerceIn(0.5f, 2.2f) ?: (16f / 9f)
                        val size = DpSize(base.height * a, base.height)
                        val wide = if (a < 1.2f) base.height * (16f / 9f) else null
                        PillTile(
                            base = size,
                            moving = false,
                            onClick = { openContent(item.item) },
                            onLongClick = { state.menu = MenuTarget.Content(item.item, row) },
                            onFocus = onFocus,
                            modifier = Modifier.animateItem(),
                            wideWidth = wide,
                        ) { focus ->
                            if (wide != null) {
                                WidePosterArtwork(item.item, DpSize(wide, base.height) * PILL_GROW, focus)
                            } else {
                                ContentArtwork(item.item, size * PILL_GROW, showTitle = size.width >= 120.dp)
                            }
                            item.item.progress?.let { p ->
                                Box(
                                    Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp)
                                        .background(Color.Black.copy(alpha = 0.45f)),
                                ) {
                                    Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).height(3.dp).background(LocalAccent.current))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Banner "pill". Grows to 1.2x on focus as a drawn scale, so rows never re-flow. Soft drop shadow plus a faint accent glow.
 */
@Composable
private fun PillTile(
    base: DpSize,
    moving: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
    wideWidth: androidx.compose.ui.unit.Dp? = null,
    content: @Composable BoxScope.(focus: () -> Float) -> Unit,
) {
    val focus = rememberFocusState()
    val accent = LocalAccent.current
    val paints = remember { PillPaints() }
    Box(
        modifier
            // Fixed layout size, growth only drawn: neighbours and centered rows stay put
            // (layout growth made rows shift sideways on every move, PO: "hüpft").
            .layout { measurable, _ ->
                // Posters widen to 16:9 on focus (SteamOS style); the row makes room, height stays.
                val narrow = base.width.toPx()
                val w = (if (wideWidth == null) narrow else narrow + (wideWidth.toPx() - narrow) * focus.value).roundToInt()
                val h = base.height.toPx().roundToInt()
                val p = measurable.measure(Constraints.fixed(w, h))
                layout(w, h) { p.place(0, 0) }
            }
            .zIndex(focus.value)
            .graphicsLayer {
                val s = 1f + (PILL_GROW - 1f) * focus.value
                scaleX = s
                scaleY = s
            }
            .dpadClickable(focus, onClick, onLongClick, onFocus)
            .drawBehind {
                val p = focus.value
                if (p <= 0f) return@drawBehind
                val r = PillCorner.toPx()
                paints.ensure(18.dp.toPx())
                paints.shadow.color = Color.Black.copy(alpha = 0.55f * p).toArgb()
                paints.glow.color = accent.copy(alpha = 0.28f * p).toArgb()
                drawIntoCanvas {
                    val c = it.nativeCanvas
                    c.drawRoundRect(0f, 8.dp.toPx(), size.width, size.height + 10.dp.toPx(), r, r, paints.shadow)
                    c.drawRoundRect(0f, 0f, size.width, size.height, r, r, paints.glow)
                }
            }
            .clip(PillShape)
            .background(FoyerTokens.SurfaceHigh)
            .drawWithRestDim(focus, moving),
    ) {
        content { focus.value }
        if (moving) {
            Box(Modifier.matchParentSize()) {
                Text("‹", style = FoyerType.Label.copy(color = Color.White, shadow = ShadowText), modifier = Modifier.align(Alignment.CenterStart).padding(start = 6.dp))
                Text("›", style = FoyerType.Label.copy(color = Color.White, shadow = ShadowText), modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp))
            }
        }
    }
}

/**
 * Portrait poster that becomes a wide card on focus: the backdrop (if the source has one) fades in,
 * otherwise a dimmed poster fills the card with the sharp poster and the title next to it.
 */
@Composable
private fun BoxScope.WidePosterArtwork(item: app.foyer.tv.core.ContentItem, wideSize: DpSize, focus: () -> Float) {
    val wasFocused by remember { androidx.compose.runtime.derivedStateOf { focus() > 0f } }
    val widePx = with(LocalDensity.current) { wideSize.width.roundToPx() }
    val backdrop = item.backdropUri?.takeIf { wasFocused && app.foyer.tv.home.image.ImageLoader.canLoadPoster(it) }
        ?.let { app.foyer.tv.home.image.rememberImage(app.foyer.tv.home.image.ImageRequest.Poster(it, widePx)) }
    // Narrow state: the plain poster.
    ContentArtwork(item, DpSize(wideSize.height * 0.7f, wideSize.height), showTitle = false)
    if (!wasFocused) return
    Box(Modifier.matchParentSize().graphicsLayer { alpha = focus() }) {
        if (backdrop != null) {
            androidx.compose.foundation.Image(backdrop.bitmap, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))))
        } else {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)))
            androidx.compose.foundation.layout.Row(Modifier.matchParentSize()) {
                Box(Modifier.fillMaxHeight().aspectRatio(0.68f)) {
                    ContentArtwork(item, DpSize(wideSize.height * 0.68f, wideSize.height), showTitle = false)
                }
            }
        }
        Text(
            item.title,
            style = FoyerType.Small.copy(color = Color.White, fontSize = 13.sp, shadow = ShadowText),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(if (backdrop != null) Alignment.BottomStart else Alignment.CenterEnd)
                .padding(start = if (backdrop != null) 10.dp else wideSize.height * 0.68f + 10.dp, end = 10.dp, bottom = 8.dp)
                .then(if (backdrop != null) Modifier else Modifier.fillMaxWidth()),
        )
    }
}

private class PillPaints {
    val shadow = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    val glow = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private var radius = -1f
    fun ensure(r: Float) {
        if (r == radius) return
        radius = r
        shadow.maskFilter = BlurMaskFilter(r, BlurMaskFilter.Blur.NORMAL)
        glow.maskFilter = BlurMaskFilter(r * 0.8f, BlurMaskFilter.Blur.OUTER)
    }
}

/** Unfocused pills sit a touch darker so the focused one reads as lit; in move mode it stays lit. */
private fun Modifier.drawWithRestDim(focus: FocusState, moving: Boolean) = drawWithContent {
    drawContent()
    val a = if (moving) 0f else 0.12f * (1f - focus.value)
    if (a > 0f) drawRect(Color.Black.copy(alpha = a))
}

private val ClockFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN)

/** Tiny, semi-transparent header in the top-right corner: status, gear, clock. Makes way while tiles pass under it. */
@Composable
private fun MinimalHeader(
    showClock: Boolean,
    connectedName: String?,
    gearModifier: Modifier,
    onSettings: () -> Unit,
    covered: Boolean,
    onBounds: (Rect) -> Unit,
    modifier: Modifier,
) {
    val focus = rememberFocusState()
    val visibility by animateFloatAsState(if (covered && !focus.focused) 0f else 1f, tween(FoyerTokens.FOCUS_ANIM_MS), label = "header")
    Row(
        modifier.padding(top = FoyerTokens.OverscanVertical, end = FoyerTokens.OverscanHorizontal)
            .onGloballyPositioned { onBounds(it.boundsInRoot()) }
            .graphicsLayer { alpha = visibility },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (connectedName != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF7BD389)))
        }
        val accent = LocalAccent.current
        Box(
            gearModifier
                .size(34.dp)
                .dpadClickable(focus, onSettings)
                .focusVisual(focus, accent, corner = 17.dp, scale = 1.15f, glow = false)
                .clip(CircleShape)
                .background(lerpColor(Color.Transparent, Color.Black.copy(alpha = 0.45f), focus.value)),
            contentAlignment = Alignment.Center,
        ) {
            GearIcon(Color.White.copy(alpha = 0.75f + 0.25f * focus.value), Modifier.size(18.dp))
        }
        WeatherLabel(FoyerType.Label.copy(fontSize = 20.sp, color = Color.White.copy(alpha = 0.85f), shadow = ShadowText), symbolSize = 18.sp)
        if (showClock) {
            val now = rememberNow()
            Text(
                ClockFormat.format(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())),
                style = FoyerType.Label.copy(fontSize = 22.sp, color = Color.White.copy(alpha = 0.85f), shadow = ShadowText),
            )
        }
    }
}
