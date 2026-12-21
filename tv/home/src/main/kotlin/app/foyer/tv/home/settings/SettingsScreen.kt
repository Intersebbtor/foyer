package app.foyer.tv.home.settings

import app.foyer.protocol.tr

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.core.FoyerTokens
import app.foyer.tv.home.ui.FoyerTheme
import app.foyer.tv.home.ui.FoyerType
import app.foyer.tv.home.ui.LocalAccent
import app.foyer.tv.home.ui.Wallpaper
import app.foyer.tv.home.ui.dpadClickable
import app.foyer.tv.home.ui.lerpColor
import app.foyer.tv.home.ui.parseAccent
import app.foyer.tv.home.ui.rememberFocusState

enum class Section(private val titleText: () -> String, private val summaryText: () -> String) {
    ROWS({ tr("Reihen", "Rows") }, { tr("Reihenfolge, Namen, Kategorien", "Order, names, categories") }),
    BACKGROUND({ tr("Hintergrund", "Background") }, { tr("Verlauf, eigenes Foto oder wechselnde Fotos", "Gradient, your own photo or rotating photos") }),
    LOOK({ tr("Darstellung", "Appearance") }, { tr("Sprache, Layout, Kachelgröße, Farbe", "Language, layout, tile size, color") }),
    CONTENT({ tr("Inhalts-Zeilen", "Content rows") }, { tr("Vorschauen anderer Apps", "Previews from other apps") }),
    HIDDEN({ tr("Ausgeblendete Apps", "Hidden apps") }, { tr("Wieder einblenden", "Show again") }),
    HOME({ tr("Tasten", "Buttons") }, { tr("Belege die Tasten deiner Fernbedienung, wie du willst", "Remap buttons on your remote for custom behavior") }),
    PHONE({ tr("Handy", "Phone") }, { tr("Koppeln und verwalten", "Pair and manage") }),
    ABOUT({ tr("Über Foyer", "About Foyer") }, { tr("Version, Einrichtung", "Version, setup") }),
    ;

    val title: String get() = titleText()
    val summary: String get() = summaryText()
}

@Composable
fun SettingsScreen(onClose: () -> Unit) {
    val config by FoyerGraph.configStore.config.collectAsStateWithLifecycle()
    val update by FoyerGraph.selfUpdate.offer.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf(Section.ROWS) }
    var contentFocused by remember { mutableStateOf(false) }
    val navRequesters = remember { Section.entries.associateWith { FocusRequester() } }

    BackHandler {
        if (contentFocused) runCatching { navRequesters.getValue(section).requestFocus() } else onClose()
    }

    FoyerTheme(parseAccent(config.accentColor)) {
        Box(Modifier.fillMaxSize()) {
            Wallpaper(config.wallpaper, extraDim = 0.3f)
            Row(
                Modifier.fillMaxSize().padding(
                    start = FoyerTokens.OverscanHorizontal,
                    end = FoyerTokens.OverscanHorizontal,
                    top = FoyerTokens.OverscanVertical,
                    bottom = FoyerTokens.OverscanVertical,
                ),
            ) {
                Column(Modifier.width(260.dp).fillMaxHeight().keepVerticalFocusInside()) {
                    Spacer(Modifier.height(18.dp))
                    Text(tr("Einstellungen", "Settings"), style = FoyerType.Title)
                    Spacer(Modifier.height(14.dp))
                    Column(
                        Modifier.focusRestorer(navRequesters.getValue(section)),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        update?.let {
                            LinkItem(tr("Update auf ${it.version}", "Update to ${it.version}"), LocalAccent.current, FoyerGraph.selfUpdate::installNow)
                        }
                        for (s in Section.entries) {
                            NavItem(
                                section = s,
                                selected = s == section,
                                modifier = Modifier.focusRequester(navRequesters.getValue(s)),
                                onFocus = { section = s },
                            )
                        }
                        val context = rememberContext()
                        Spacer(Modifier.height(4.dp))
                        // Since Foyer replaced the Google launcher, this is the way into the system settings.
                        LinkItem(tr("Android-Einstellungen ↗", "Android settings ↗")) {
                            context.startSafely(Intent(android.provider.Settings.ACTION_SETTINGS), tr("Android-Einstellungen nicht gefunden", "Android settings not found"))
                        }
                    }
                }
                Spacer(Modifier.width(28.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(FoyerTokens.DialogCorner))
                        .background(FoyerTokens.Surface.copy(alpha = 0.9f))
                        .onFocusChanged { contentFocused = it.hasFocus }
                        // Left leads back to the open section, not to the menu entry that happens to be next to it.
                        .keepVerticalFocusInside { navRequesters.getValue(section) },
                ) {
                    AnimatedContent(
                        targetState = section,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        label = "section",
                    ) { s ->
                        Column(
                            Modifier
                                .fillMaxSize()
                                .focusRestorer()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 28.dp, vertical = 30.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SectionHeader(s)
                            when (s) {
                                Section.ROWS -> RowsSection(config)
                                Section.BACKGROUND -> BackgroundSection(config)
                                Section.LOOK -> LookSection(config)
                                Section.CONTENT -> ContentSection(config)
                                Section.HIDDEN -> HiddenSection(config)
                                Section.HOME -> HomeKeySection(config)
                                Section.PHONE -> PhoneSection()
                                Section.ABOUT -> AboutSection()
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { navRequesters.getValue(section).requestFocus() } }
}

/**
 * Up and Down stop at the first and last entry; only Left and Right change between menu and content.
 * [left] picks where Left leads; null = the nearest entry.
 */
private fun Modifier.keepVerticalFocusInside(left: () -> FocusRequester? = { null }) = this
    .focusProperties {
        onExit = {
            when (requestedFocusDirection) {
                FocusDirection.Up, FocusDirection.Down -> cancelFocusChange()
                FocusDirection.Left -> left()?.requestFocus()
                else -> Unit
            }
        }
    }
    .focusGroup()

@Composable
private fun ColumnScope.SectionHeader(s: Section) {
    Text(s.title, style = FoyerType.Title.copy(fontSize = FoyerTokens.RowTitleSize * 1.3f))
    Text(s.summary, style = FoyerType.BodyMuted)
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun NavItem(section: Section, selected: Boolean, modifier: Modifier, onFocus: () -> Unit) {
    val focus = rememberFocusState()
    val accent = LocalAccent.current
    Row(
        modifier
            .fillMaxWidth()
            .dpadClickable(focus, onClick = {}, onFocus = onFocus)
            .clip(RoundedCornerShape(12.dp))
            .background(lerpColor(Color.Transparent, FoyerTokens.SurfaceHigh, focus.value))
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(3.dp, 20.dp).clip(RoundedCornerShape(2.dp))
                .background(accent.copy(alpha = if (selected) 1f else 0f)),
        )
        Spacer(Modifier.width(14.dp))
        val color = when {
            focus.focused || selected -> FoyerTokens.Text
            else -> FoyerTokens.TextMuted
        }
        Text(section.title, style = FoyerType.Label.copy(color = color))
    }
}

/** Nav-styled entry that opens something outside Foyer instead of a section. */
@Composable
private fun LinkItem(title: String, color: Color = FoyerTokens.TextMuted, onClick: () -> Unit) {
    val focus = rememberFocusState()
    Row(
        Modifier
            .fillMaxWidth()
            .dpadClickable(focus, onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .background(lerpColor(Color.Transparent, FoyerTokens.SurfaceHigh, focus.value))
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(17.dp))
        Text(title, style = FoyerType.Label.copy(color = if (focus.focused) FoyerTokens.Text else color))
    }
}

/** Starts [intent] if something handles it, otherwise tells the user in plain words. */
fun Context.startSafely(intent: Intent, failure: String) {
    val ok = intent.resolveActivity(packageManager) != null && runCatching {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    if (!ok) Toast.makeText(this, failure, Toast.LENGTH_LONG).show()
}

@Composable
fun rememberContext(): Context = LocalContext.current
