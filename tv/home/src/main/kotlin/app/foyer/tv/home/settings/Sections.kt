package app.foyer.tv.home.settings

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.HomeLayout
import app.foyer.protocol.model.TileSize
import app.foyer.protocol.model.RowConfig
import app.foyer.protocol.model.RowKind
import app.foyer.protocol.model.WallpaperKind
import app.foyer.protocol.model.KeyBindings
import app.foyer.protocol.model.KeyPress
import app.foyer.tv.core.KeyCapture
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import app.foyer.protocol.model.WallpaperConfig
import app.foyer.protocol.model.WallpaperThemes
import app.foyer.protocol.model.RedditSource
import app.foyer.tv.home.wallpaper.RedditWallpaper
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.foyer.tv.core.ContentAvailability
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.core.FoyerTokens
import app.foyer.tv.home.HomeModule
import app.foyer.tv.home.data.ConfigOps
import app.foyer.tv.home.image.ImageLoader
import app.foyer.tv.home.onboarding.OnboardingActivity
import app.foyer.tv.home.ui.AccentChoices
import app.foyer.tv.home.ui.FoyerButton
import app.foyer.tv.home.ui.FoyerDialog
import app.foyer.tv.home.ui.FoyerType
import app.foyer.tv.home.ui.GradientBackground
import app.foyer.tv.home.ui.GradientPresets
import app.foyer.tv.home.ui.LocalAccent
import app.foyer.tv.home.ui.SettingItem
import app.foyer.tv.home.ui.SliderItem
import app.foyer.tv.home.ui.Swatch
import app.foyer.tv.home.ui.ToggleItem
import app.foyer.tv.home.ui.firstFocus
import app.foyer.tv.home.ui.parseAccent
import app.foyer.tv.home.ui.wallpaperFile
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun edit(f: (LauncherConfig) -> LauncherConfig) = HomeModule.editConfig(f)

private fun kindLabel(kind: RowKind) = when (kind) {
    RowKind.FAVORITES -> "Favoriten · große Banner"
    RowKind.CATEGORY -> "Kategorie"
    RowKind.CONTENT -> "Inhalts-Zeilen anderer Apps"
    RowKind.ALL_APPS -> "Alle übrigen Apps"
    RowKind.STREMIO -> "Stremio · Weiterschauen"
}

@Composable
private fun Note(text: String) {
    Text(text, style = FoyerType.BodyMuted, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
}

@Composable
private fun Group(title: String) {
    Text(
        title.uppercase(),
        style = FoyerType.Small.copy(letterSpacing = androidx.compose.ui.unit.TextUnit(1.2f, androidx.compose.ui.unit.TextUnitType.Sp)),
        modifier = Modifier.padding(start = 18.dp, top = 18.dp, bottom = 6.dp),
    )
}

// ---- Rows ----

@Composable
fun ColumnScope.RowsSection(config: LauncherConfig) {
    var editing by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    config.rows.forEach { row ->
        val count = if (row.kind == RowKind.FAVORITES || row.kind == RowKind.CATEGORY) " · ${row.packages.size} Apps" else ""
        SettingItem(
            title = row.title,
            subtitle = kindLabel(row.kind) + count + if (!row.visible) " · ausgeblendet" else "",
            onClick = { editing = row.id },
        ) {
            Text(if (row.visible) "sichtbar" else "aus", style = FoyerType.Small)
        }
    }
    Spacer(Modifier.height(8.dp))
    SettingItem("Neue Kategorie anlegen", subtitle = "Apps per OK-Halten → „In Kategorie verschieben“ einsortieren", onClick = {
        edit { ConfigOps.createCategory(it).first }
    })

    val row = config.rows.firstOrNull { it.id == editing }
    if (row != null) RowDialog(row, config, onDismiss = { editing = null }, onRename = { editing = null; renaming = row.id })
    val toRename = config.rows.firstOrNull { it.id == renaming }
    if (toRename != null) RenameDialog(toRename, onDismiss = { renaming = null })
}

@Composable
private fun RowDialog(row: RowConfig, config: LauncherConfig, onDismiss: () -> Unit, onRename: () -> Unit) {
    val index = config.rows.indexOf(row)
    FoyerDialog(row.title, onDismiss, subtitle = kindLabel(row.kind) + " · Position ${index + 1} von ${config.rows.size}") { first ->
        SettingItem("Umbenennen", Modifier.focusRequester(first), onClick = onRename)
        // Inside a Dialog the context is a wrapper; unwrap it to reach the activity.
        val activity = androidx.compose.ui.platform.LocalContext.current.let { c ->
            generateSequence(c) { (it as? android.content.ContextWrapper)?.baseContext }
                .firstNotNullOfOrNull { it as? android.app.Activity }
        }
        SettingItem("Verschieben", subtitle = "auf dem Startbildschirm, mit ▲ ▼", enabled = row.visible, onClick = {
            app.foyer.tv.home.HomeModule.pendingRowMove.value = row.id
            onDismiss()
            activity?.finish()
        })
        ToggleItem("Auf dem Startbildschirm zeigen", row.visible, { v -> edit { ConfigOps.setRowVisible(it, row.id, v) } })
        if (row.kind == RowKind.CATEGORY) {
            SettingItem("Kategorie löschen", subtitle = "Die Apps erscheinen wieder unter „Alle Apps“", onClick = {
                edit { ConfigOps.deleteRow(it, row.id) }
                onDismiss()
            })
        }
    }
}

@Composable
private fun RenameDialog(row: RowConfig, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(row.title) }
    val accent = LocalAccent.current
    val save = {
        edit { ConfigOps.renameRow(it, row.id, text) }
        onDismiss()
    }
    FoyerDialog("Reihe umbenennen", onDismiss) { first ->
        BasicTextField(
            value = text,
            onValueChange = { text = it.take(40) },
            singleLine = true,
            textStyle = FoyerType.Label,
            cursorBrush = SolidColor(accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(first)
                .clip(RoundedCornerShape(12.dp))
                .background(FoyerTokens.SurfaceHigh)
                .padding(horizontal = 18.dp, vertical = 14.dp),
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FoyerButton("Speichern", onClick = save, primary = true)
            FoyerButton("Abbrechen", onClick = onDismiss)
        }
    }
}

/** One-line text input; [normalize] returns null for invalid input (Save then does nothing). */
@Composable
private fun TextDialog(title: String, initial: String, hint: String, maxLength: Int, normalize: (String) -> String?, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val accent = LocalAccent.current
    val valid = normalize(text)
    val save = { if (valid != null) { onSave(valid); onDismiss() } }
    FoyerDialog(title, onDismiss) { first ->
        BasicTextField(
            value = text,
            onValueChange = { text = it.take(maxLength) },
            singleLine = true,
            textStyle = FoyerType.Label,
            cursorBrush = SolidColor(accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(first)
                .clip(RoundedCornerShape(12.dp))
                .background(FoyerTokens.SurfaceHigh)
                .padding(horizontal = 18.dp, vertical = 14.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(if (text.isNotBlank() && valid == null) "Ungültig. $hint" else hint, style = FoyerType.Small)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FoyerButton("Speichern", onClick = save, primary = true)
            FoyerButton("Abbrechen", onClick = onDismiss)
        }
    }
}

private val RotateChoices = listOf(15 to "15 Min", 60 to "1 Std", 360 to "6 Std", 1440 to "Täglich")

// ---- Background ----

private fun kindTitle(kind: WallpaperKind) = when (kind) {
    WallpaperKind.GRADIENT -> "Farbverlauf"
    WallpaperKind.IMAGE -> "Eigenes Foto"
    WallpaperKind.COMMONS -> "Fotos von Wikimedia"
    WallpaperKind.REDDIT -> "Fotos von Reddit"
}

private fun kindHint(kind: WallpaperKind) = when (kind) {
    WallpaperKind.GRADIENT -> "4 Stile, ohne Internet"
    WallpaperKind.IMAGE -> "vom Handy gesendet"
    WallpaperKind.COMMONS -> "zu Themen, ohne Anmeldung"
    WallpaperKind.REDDIT -> "Subreddit und eigene Kennung"
}

private fun fallbackThemes(wp: WallpaperConfig) =
    wp.themes.filter(WallpaperThemes::isValid).ifEmpty { WallpaperThemes.DEFAULTS }

private fun rotateLabel(minutes: Int) = RotateChoices.firstOrNull { it.first == minutes }?.second ?: "$minutes Min"

private fun summary(wp: WallpaperConfig): String = when (wp.kind) {
    WallpaperKind.GRADIENT -> GradientPresets.firstOrNull { it.id == wp.gradientPreset }?.label ?: "Verlauf"
    WallpaperKind.IMAGE -> wp.imageName ?: "vom Handy gesendet"
    WallpaperKind.COMMONS -> fallbackThemes(wp).joinToString(", ") + " · Wechsel " + rotateLabel(wp.rotateMinutes)
    WallpaperKind.REDDIT -> "r/${wp.subreddit} · Wechsel ${rotateLabel(wp.rotateMinutes)}" +
        if (wp.redditClientId.isBlank()) " · Kennung fehlt" else ""
}

@Composable
fun ColumnScope.BackgroundSection(config: LauncherConfig) {
    val wp = config.wallpaper
    var picking by remember { mutableStateOf(false) }
    Group("Hintergrund")
    SettingItem(kindTitle(wp.kind), subtitle = summary(wp), onClick = { picking = true }) {
        Text("Ändern", style = FoyerType.Small)
    }
    when (wp.kind) {
        WallpaperKind.REDDIT -> {
            val status by RedditWallpaper.status.collectAsStateWithLifecycle()
            Note((status?.let { "$it. " } ?: "") + "Ohne Kennung oder wenn Reddit nicht antwortet: Wikimedia-Fotos zu ${fallbackThemes(wp).joinToString(", ")}.")
        }
        WallpaperKind.COMMONS -> Note("Themen stellst du in der Companion-App ein. Ohne Internet bleibt der Verlauf.")
        else -> Unit
    }
    if (wp.kind != WallpaperKind.GRADIENT) {
        Group(if (wp.kind == WallpaperKind.IMAGE) "Eigenes Foto" else "Fotos")
        SliderItem(
            "Abdunklung",
            wp.dim,
            { v -> edit { it.copy(wallpaper = it.wallpaper.copy(dim = v)) } },
            subtitle = "Mit ◀ ▶ einstellen",
        )
        ToggleItem(
            "Unschärfe",
            wp.blur,
            { v -> edit { it.copy(wallpaper = it.wallpaper.copy(blur = v)) } },
            subtitle = "Macht das Bild ruhiger hinter den Kacheln",
        )
    }
    if (picking) BackgroundPicker(wp, onDismiss = { picking = false })
}

/** Choose the kind of background and its settings on a draft; only "Übernehmen" changes the TV. */
@Composable
private fun BackgroundPicker(current: WallpaperConfig, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(current) }
    var dialog by remember { mutableStateOf<String?>(null) }
    val imageFile = remember(current.imageName) { wallpaperFile(current.imageName) }
    val canApply = draft.kind != WallpaperKind.IMAGE || imageFile != null
    val apply = {
        if (canApply) {
            edit {
                it.copy(
                    wallpaper = it.wallpaper.copy(
                        kind = draft.kind,
                        gradientPreset = draft.gradientPreset,
                        subreddit = draft.subreddit,
                        redditClientId = draft.redditClientId,
                        rotateMinutes = draft.rotateMinutes,
                    ),
                )
            }
            onDismiss()
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val first = remember { FocusRequester() }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .width(880.dp)
                    .clip(RoundedCornerShape(FoyerTokens.DialogCorner))
                    .background(FoyerTokens.Surface)
                    .padding(28.dp),
            ) {
                Text("Hintergrund wählen", style = FoyerType.Title.copy(fontSize = FoyerTokens.RowTitleSize * 1.2f))
                Text("Der Fernseher wechselt erst mit „Übernehmen“.", style = FoyerType.BodyMuted)
                Spacer(Modifier.height(14.dp))
                Row(Modifier.height(320.dp)) {
                    Column(Modifier.width(300.dp)) {
                        WallpaperKind.entries.forEach { k ->
                            SettingItem(
                                kindTitle(k),
                                Modifier.firstFocus(first, k == current.kind),
                                subtitle = kindHint(k),
                                onClick = { draft = draft.copy(kind = k) },
                            ) { if (draft.kind == k) Text("✓", style = FoyerType.Label) }
                        }
                    }
                    Spacer(Modifier.width(20.dp))
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        when (draft.kind) {
                            WallpaperKind.GRADIENT -> {
                                Group("Stil")
                                Row(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    GradientPresets.forEach { preset ->
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Swatch(
                                                selected = draft.gradientPreset == preset.id,
                                                onClick = { draft = draft.copy(gradientPreset = preset.id) },
                                                width = 104.dp, height = 58.dp, corner = FoyerTokens.TileCorner,
                                            ) { GradientBackground(preset, Modifier.fillMaxSize()) }
                                            Spacer(Modifier.height(8.dp))
                                            Text(preset.label, style = FoyerType.Small)
                                        }
                                    }
                                }
                                Note("Ohne Internet, ruhig hinter den Kacheln.")
                            }
                            WallpaperKind.IMAGE ->
                                if (imageFile != null) {
                                    Note("Aktuell: ${current.imageName}. Ein neues Foto sendest du in der Companion-App unter Launcher → Aussehen → Hintergrund.")
                                } else {
                                    Note("Noch kein Foto auf dem Fernseher. Sende eins in der Companion-App unter Launcher → Aussehen → Hintergrund. Bis dahin lässt sich das nicht übernehmen.")
                                }
                            WallpaperKind.COMMONS -> {
                                Note("Themen: ${fallbackThemes(draft).joinToString(", ")}. Themen änderst du in der Companion-App. Ohne Internet bleibt der Verlauf.")
                                Group("Bild wechseln alle")
                                ChoiceRow(RotateChoices, draft.rotateMinutes) { v -> draft = draft.copy(rotateMinutes = v) }
                            }
                            WallpaperKind.REDDIT -> {
                                SettingItem("Subreddit", subtitle = "r/${draft.subreddit} · Top-Bilder aller Zeiten", onClick = { dialog = "sub" })
                                SettingItem(
                                    "Reddit-App-Kennung",
                                    subtitle = if (draft.redditClientId.isBlank()) "fehlt – bis dahin Wikimedia-Fotos" else "gesetzt",
                                    onClick = { dialog = "id" },
                                )
                                Group("Bild wechseln alle")
                                ChoiceRow(RotateChoices, draft.rotateMinutes) { v -> draft = draft.copy(rotateMinutes = v) }
                                Note("Nur Querformat, keine NSFW-Beiträge. Ohne Kennung oder wenn Reddit nicht antwortet: Wikimedia-Fotos.")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    FoyerButton("Übernehmen", onClick = apply, primary = true)
                    FoyerButton("Abbrechen", onClick = onDismiss)
                    if (!canApply) Text("Erst ein Foto vom Handy senden.", style = FoyerType.Small)
                }
            }
        }
        // Let the dialog's own initial focus settle first, else that item keeps its focus look.
        LaunchedEffect(Unit) {
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            runCatching { first.requestFocus() }
        }
    }
    when (dialog) {
        "sub" -> TextDialog(
            "Subreddit", draft.subreddit, "Name ohne r/, z. B. EarthPorn", 80, RedditSource::normalizeSubreddit,
            onSave = { v -> draft = draft.copy(subreddit = v) }, onDismiss = { dialog = null },
        )
        "id" -> TextDialog(
            "Reddit-App-Kennung", draft.redditClientId, "Steht bei reddit.com/prefs/apps unter dem App-Namen. Leer = Wikimedia-Fotos.", 40,
            { if (it.isBlank()) "" else RedditSource.normalizeClientId(it) },
            onSave = { v -> draft = draft.copy(redditClientId = v) }, onDismiss = { dialog = null },
        )
    }
}

// ---- Look ----

@Composable
fun ColumnScope.LookSection(config: LauncherConfig) {
    Group("Layout")
    ChoiceRow(
        listOf(HomeLayout.MINIMAL to "Minimal", HomeLayout.CINEMA to "Kino"),
        config.layout,
    ) { v -> edit { it.copy(layout = v) } }
    Note(if (config.layout == HomeLayout.MINIMAL) "Klares Hintergrundbild, Favoriten mittig unten." else "Großes Vorschaubild oben, Reihen darunter.")
    Group("Kachelgröße")
    ChoiceRow(
        listOf(TileSize.SMALL to "Klein", TileSize.MEDIUM to "Mittel", TileSize.LARGE to "Groß"),
        config.tileSize,
    ) { v -> edit { it.copy(tileSize = v) } }
    Group("Akzentfarbe")
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AccentChoices.forEach { (hex, label) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Swatch(
                    selected = config.accentColor.equals(hex, ignoreCase = true),
                    onClick = { edit { it.copy(accentColor = hex) } },
                    centerDot = true,
                ) { Box(Modifier.fillMaxSize().background(parseAccent(hex))) }
                Spacer(Modifier.height(8.dp))
                Text(label, style = FoyerType.Small)
            }
        }
    }
    Group("Startbildschirm")
    ToggleItem("Uhrzeit anzeigen", config.showClock, { v -> edit { it.copy(showClock = v) } })
}

// ---- Content rows ----

@Composable
fun ColumnScope.ContentSection(config: LauncherConfig) {
    val source = remember { HomeModule.content }
    val availability by source.availability.collectAsStateWithLifecycle()
    val rows by source.rows.collectAsStateWithLifecycle()
    val apps by FoyerGraph.appCatalog.apps.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val status = when (availability) {
        ContentAvailability.AVAILABLE -> "Verfügbar"
        ContentAvailability.NO_PERMISSION -> "Keine Erlaubnis"
        ContentAvailability.NOT_SUPPORTED -> "Auf diesem Gerät nicht verfügbar"
        ContentAvailability.UNKNOWN -> "Wird geprüft …"
    }
    SettingItem("Status", subtitle = status, onClick = { source.refresh() }) {
        val color = if (availability == ContentAvailability.AVAILABLE) Color(0xFF7BD389) else FoyerTokens.TextMuted
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
    }
    if (availability == ContentAvailability.NO_PERMISSION) {
        Note("Foyer braucht die Erlaubnis „TV-Programme lesen“, um Vorschauen anderer Apps zu zeigen.")
        Row(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
            FoyerButton("Zugriff erlauben", primary = true, onClick = {
                context.startSafely(
                    Intent(ACTION_REQUEST_TV_LISTINGS).setPackage(context.packageName),
                    "Die Freigabe ist in dieser Version noch nicht verfügbar.",
                )
            })
        }
    }
    if (availability == ContentAvailability.NOT_SUPPORTED) {
        Note("Dieses Gerät stellt keine Vorschau-Kanäle bereit. Die Reihen bleiben ausgeblendet.")
    }
    ToggleItem(
        "Inhalts-Zeilen anzeigen",
        config.contentRows.enabled,
        { v -> edit { it.copy(contentRows = it.contentRows.copy(enabled = v)) } },
    )
    ToggleItem(
        "Vorschaubilder aus dem Internet laden",
        config.onlinePosters,
        { v -> edit { it.copy(onlinePosters = v) } },
        subtitle = "Nur HTTPS, ohne Cookies. Aus: nur bereits gespeicherte Bilder",
    )
    val packages = (rows.map { it.packageName } + config.contentRows.perApp.keys).filter { it.isNotEmpty() }.distinct()
    if (packages.isNotEmpty()) {
        Group("Pro App")
        packages.forEach { pkg ->
            val label = apps.firstOrNull { it.packageName == pkg }?.label
                ?: rows.firstOrNull { it.packageName == pkg }?.title ?: pkg
            ToggleItem(
                label,
                config.contentRows.perApp[pkg] != false,
                { v -> edit { ConfigOps.setContentShown(it, pkg, v) } },
                enabled = config.contentRows.enabled,
            )
        }
    }
}

/** Implicit action the integration wires to task D's permission request. */
const val ACTION_REQUEST_TV_LISTINGS = "app.foyer.tv.action.REQUEST_TV_LISTINGS"

// ---- Hidden apps ----

@Composable
fun ColumnScope.HiddenSection(config: LauncherConfig) {
    val apps by FoyerGraph.appCatalog.apps.collectAsStateWithLifecycle()
    val hidden = config.hiddenPackages.map { pkg -> pkg to (apps.firstOrNull { it.packageName == pkg }?.label ?: pkg) }
        .sortedBy { it.second.lowercase() }
    if (hidden.isEmpty()) {
        Note("Keine ausgeblendeten Apps. Ausblenden: auf einer App OK gedrückt halten.")
        return
    }
    hidden.forEach { (pkg, label) ->
        SettingItem(label, subtitle = "OK zum Einblenden", onClick = { edit { ConfigOps.setHidden(it, pkg, false) } })
    }
}

// ---- Home key ----

@Composable
fun ColumnScope.HomeKeySection(config: LauncherConfig) {
    val enabled by FoyerGraph.homeTakeover.serviceEnabled.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ToggleItem(
        "Home-Taste übernehmen",
        config.homeTakeover,
        { v -> edit { it.copy(homeTakeover = v) } },
        subtitle = "Drückst du Home, erscheint Foyer statt des Google-TV-Startbildschirms",
    )
    SettingItem(
        "Bedienungshilfe „Foyer“",
        subtitle = if (enabled) "Aktiv" else "Aus · OK öffnet die Einstellungen",
        onClick = {
            context.startSafely(
                FoyerGraph.homeTakeover.accessibilitySettingsIntent(),
                "Die Einstellungen für Bedienungshilfen lassen sich nicht öffnen.",
            )
        },
    ) {
        val color = if (enabled) Color(0xFF7BD389) else FoyerTokens.Error
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
    }
    Note("Ohne Bedienungshilfe funktioniert die Home-Taste nicht und das Handy kann den Fernseher nicht steuern.")
    KeyBindingsBlock(config, enabled)
}

// ---- Own keys ----

private fun keyName(code: Int) = android.view.KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")

@Composable
private fun ColumnScope.KeyBindingsBlock(config: LauncherConfig, serviceOn: Boolean) {
    val apps by FoyerGraph.appCatalog.apps.collectAsStateWithLifecycle()
    val label: (String?) -> String = { pkg -> pkg?.let { p -> apps.firstOrNull { it.packageName == p }?.label ?: p } ?: "–" }
    var capturing by remember { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf<Int?>(null) }
    Group("Eigene Tasten")
    config.keyBindings.forEach { b ->
        SettingItem(
            "Taste ${keyName(b.keyCode)}",
            subtitle = "1× ${label(b.single)} · 2× ${label(b.double)} · lang ${label(b.long)}",
            onClick = { editingKey = b.keyCode },
        )
    }
    SettingItem("Taste belegen", subtitle = "Taste drücken, dann Apps wählen", onClick = { capturing = true })
    Note(
        "Eine belegte Taste macht nur noch, was hier steht. Steuerkreuz, OK, Zurück, Home und Lautstärke bleiben frei." +
            if (serviceOn) "" else " Braucht die Bedienungshilfe „Foyer“.",
    )
    if (capturing) KeyCaptureDialog(onKey = { code -> capturing = false; editingKey = code }, onDismiss = { capturing = false })
    editingKey?.let { code -> KeyBindingDialog(config, code, label, onDismiss = { editingKey = null }) }
}

@Composable
private fun KeyCaptureDialog(onKey: (Int) -> Unit, onDismiss: () -> Unit) {
    var hint by remember { mutableStateOf("Drück jetzt die Taste auf der Fernbedienung. Zurück bricht ab.") }
    androidx.compose.runtime.DisposableEffect(Unit) {
        KeyCapture.start()
        onDispose { KeyCapture.stop() }
    }
    // Keys the system handles itself (Netflix, YouTube …) only reach the accessibility service.
    LaunchedEffect(Unit) { KeyCapture.captured.collect { onKey(it) } }
    FoyerDialog("Taste belegen", onDismiss) { first ->
        Box(
            Modifier
                .fillMaxWidth()
                .focusRequester(first)
                .focusable()
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent e.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_BACK
                    val code = e.nativeKeyEvent.keyCode
                    when {
                        code == android.view.KeyEvent.KEYCODE_BACK -> false
                        KeyBindings.canBind(code) -> { KeyCapture.report(code); true }
                        else -> { hint = "Diese Taste bleibt frei (${keyName(code)}). Nimm eine andere, Zurück bricht ab."; true }
                    }
                }
                .clip(RoundedCornerShape(12.dp))
                .background(FoyerTokens.SurfaceHigh)
                .padding(18.dp),
        ) { Text(hint, style = FoyerType.Label) }
    }
}

@Composable
private fun KeyBindingDialog(config: LauncherConfig, keyCode: Int, label: (String?) -> String, onDismiss: () -> Unit) {
    val b = KeyBindings.find(config, keyCode)
    var picking by remember { mutableStateOf<KeyPress?>(null) }
    FoyerDialog("Taste ${keyName(keyCode)}", onDismiss, subtitle = "Welche App öffnet die Taste?") { first ->
        SettingItem("Einmal drücken", Modifier.focusRequester(first), subtitle = label(b?.single), onClick = { picking = KeyPress.SINGLE })
        SettingItem("Zweimal drücken", subtitle = label(b?.double), onClick = { picking = KeyPress.DOUBLE })
        SettingItem("Lang drücken", subtitle = label(b?.long), onClick = { picking = KeyPress.LONG })
        if (b != null) {
            SettingItem("Belegung löschen", subtitle = "Die Taste macht wieder, was sie ohne Foyer macht", onClick = {
                edit { KeyBindings.remove(it, keyCode) }
                onDismiss()
            })
        }
        Spacer(Modifier.height(12.dp))
        FoyerButton("Fertig", onClick = onDismiss, primary = true)
    }
    picking?.let { press ->
        val current = when (press) { KeyPress.SINGLE -> b?.single; KeyPress.DOUBLE -> b?.double; KeyPress.LONG -> b?.long }
        AppPickerDialog(current, onPick = { pkg ->
            edit { KeyBindings.set(it, keyCode, press, pkg) }
            picking = null
        }, onDismiss = { picking = null })
    }
}

@Composable
private fun AppPickerDialog(current: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    val apps by FoyerGraph.appCatalog.apps.collectAsStateWithLifecycle()
    FoyerDialog("App wählen", onDismiss) { first ->
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
            SettingItem("Nichts", Modifier.focusRequester(first), subtitle = if (current == null) "gewählt" else null, onClick = { onPick(null) })
            apps.sortedBy { it.label.lowercase() }.forEach { app ->
                SettingItem(app.label, subtitle = if (app.packageName == current) "gewählt" else null, onClick = { onPick(app.packageName) })
            }
        }
    }
}

// ---- Phone ----

@Composable
fun ColumnScope.PhoneSection() {
    val paired by FoyerGraph.link.pairedDevices.collectAsStateWithLifecycle()
    val connected by FoyerGraph.link.connectedDevices.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var removing by remember { mutableStateOf<app.foyer.tv.core.PairedDevice?>(null) }
    SettingItem("Mit Handy koppeln", subtitle = "QR-Code mit der Handy-Kamera scannen", onClick = {
        context.startSafely(FoyerGraph.link.pairingIntent(context), "Die Kopplung ist in dieser Version noch nicht verfügbar.")
    })
    Group("Gekoppelte Geräte")
    if (paired.isEmpty()) Note("Noch kein Handy gekoppelt.")
    val dateFormat = remember { SimpleDateFormat("d. MMMM yyyy", Locale.GERMAN) }
    paired.forEach { device ->
        val online = connected.any { it.fingerprint == device.fingerprint }
        SettingItem(
            device.name,
            subtitle = (if (online) "Verbunden · " else "") + "gekoppelt am " + dateFormat.format(Date(device.pairedAtEpochMs)),
            onClick = { removing = device },
        ) { Text("Entfernen", style = FoyerType.Small) }
    }
    removing?.let { device ->
        FoyerDialog("Gerät entfernen?", onDismiss = { removing = null }, subtitle = "„${device.name}“ muss danach neu gekoppelt werden.") { first ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FoyerButton("Abbrechen", modifier = Modifier.focusRequester(first), onClick = { removing = null })
                FoyerButton("Entfernen", primary = true, onClick = {
                    HomeModule.scope.launch { FoyerGraph.link.unpair(device.fingerprint) }
                    removing = null
                })
            }
        }
    }
}

// ---- About ----

@Composable
fun ColumnScope.AboutSection() {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    SettingItem("Foyer $version", subtitle = "Werbefrei. Lokal im Heimnetz. Ohne Konto.")
    SettingItem("Einrichtung erneut zeigen", subtitle = "Bedienungshilfe und Handy-Kopplung", onClick = {
        context.startActivity(Intent(context, OnboardingActivity::class.java))
    })
}

/** Small segmented choice: one focusable chip per option, the selected one filled. */
@Composable
private fun <T> ChoiceRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(Modifier.padding(horizontal = 18.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        options.forEach { (value, label) ->
            FoyerButton(label, onClick = { onSelect(value) }, primary = value == selected)
        }
    }
}
