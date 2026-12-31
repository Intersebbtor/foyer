package app.foyer.tv.home.settings

import app.foyer.protocol.tr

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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.foyer.protocol.model.AppFeed
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.isFeedRow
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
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
import app.foyer.tv.core.AppFeeds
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

private fun kindLabel(row: RowConfig) = if (row.isFeedRow) tr("Titel einer App", "Titles from one app") else when (row.kind) {
    RowKind.FAVORITES -> tr("Favoriten · große Banner", "Favorites · large banners")
    RowKind.CATEGORY -> tr("Kategorie", "Category")
    RowKind.CONTENT -> tr("Inhalts-Zeilen anderer Apps", "Content rows from other apps")
    RowKind.ALL_APPS -> tr("Alle übrigen Apps", "All other apps")
    RowKind.STREMIO -> "Stremio"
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
    var pickingFeed by remember { mutableStateOf(false) }
    val published by HomeModule.content.feeds.collectAsStateWithLifecycle()
    val feedRows = remember(published) { AppFeeds.of(published) }
    config.rows.forEach { row ->
        val count = if (row.kind == RowKind.FAVORITES || row.kind == RowKind.CATEGORY) tr(" · ${row.packages.size} Apps", " · ${row.packages.size} apps") else ""
        SettingItem(
            title = row.title,
            subtitle = kindLabel(row) + count + (if (!row.visible) tr(" · ausgeblendet", " · hidden") else "") +
                if (row.isFeedRow && AppFeed.parse(row.id)?.let { (pkg, key) -> AppFeeds.find(feedRows, pkg, key) } == null) tr(" · gerade leer", " · empty right now") else "",
            onClick = { editing = row.id },
        ) {
            Text(if (row.visible) tr("sichtbar", "visible") else tr("aus", "off"), style = FoyerType.Small)
        }
    }
    Spacer(Modifier.height(8.dp))
    SettingItem(tr("Neue Kategorie anlegen", "Create new category"), subtitle = tr("Apps per OK-Halten → „In Kategorie verschieben“ einsortieren", "Sort apps in by holding OK → \"Move to category\""), onClick = {
        edit { ConfigOps.createCategory(it).first }
    })
    SettingItem(
        tr("Zeile einer App anlegen", "Create a row for one app"),
        subtitle = tr("Weiterschauen, Merkliste oder Empfehlungen, z. B. aus Video- und Musik-Apps", "Continue watching, watchlist or recommendations, e.g. from video and music apps"),
        onClick = { pickingFeed = true },
    )
    if (pickingFeed) FeedDialog(config, onDismiss = { pickingFeed = false })

    val row = config.rows.firstOrNull { it.id == editing }
    if (row != null) RowDialog(row, config, onDismiss = { editing = null }, onRename = { editing = null; renaming = row.id })
    val toRename = config.rows.firstOrNull { it.id == renaming }
    if (toRename != null) RenameDialog(toRename, onDismiss = { renaming = null })
}

@Composable
private fun RowDialog(row: RowConfig, config: LauncherConfig, onDismiss: () -> Unit, onRename: () -> Unit) {
    val index = config.rows.indexOf(row)
    FoyerDialog(row.title, onDismiss, subtitle = kindLabel(row) + tr(" · Position ${index + 1} von ${config.rows.size}", " · position ${index + 1} of ${config.rows.size}")) { first ->
        SettingItem(tr("Umbenennen", "Rename"), Modifier.focusRequester(first), onClick = onRename)
        // Inside a Dialog the context is a wrapper; unwrap it to reach the activity.
        val activity = androidx.compose.ui.platform.LocalContext.current.let { c ->
            generateSequence(c) { (it as? android.content.ContextWrapper)?.baseContext }
                .firstNotNullOfOrNull { it as? android.app.Activity }
        }
        SettingItem(tr("Verschieben", "Move"), subtitle = tr("auf dem Startbildschirm, mit ▲ ▼", "on the home screen, with ▲ ▼"), enabled = row.visible, onClick = {
            app.foyer.tv.home.HomeModule.pendingRowMove.value = row.id
            onDismiss()
            activity?.finish()
        })
        ToggleItem(tr("Auf dem Startbildschirm zeigen", "Show on the home screen"), row.visible, { v -> edit { ConfigOps.setRowVisible(it, row.id, v) } })
        if (row.isFeedRow) {
            SettingItem(tr("Zeile löschen", "Delete row"), subtitle = tr("Die Titel erscheinen wieder bei den Zeilen aller Apps", "The titles appear among the rows of all apps again"), onClick = {
                edit { ConfigOps.deleteRow(it, row.id) }
                onDismiss()
            })
        }
        if (row.kind == RowKind.CATEGORY) {
            SettingItem(tr("Kategorie löschen", "Delete category"), subtitle = tr("Die Apps erscheinen wieder unter „Alle Apps“", "The apps appear under \"All apps\" again"), onClick = {
                edit { ConfigOps.deleteRow(it, row.id) }
                onDismiss()
            })
        }
    }
}

/** Every list of titles any app offers. Picking one gives it a row of its own. */
@Composable
private fun FeedDialog(config: LauncherConfig, onDismiss: () -> Unit) {
    val open = remember { AppFeeds.current(source = HomeModule.content).filter { f -> config.rows.none { it.id == f.rowId && it.visible } } }
    FoyerDialog(
        tr("Zeile einer App", "Row for one app"), onDismiss,
        subtitle = tr("Hier steht, was deine Apps gerade anbieten. Fehlt eine App, öffne sie einmal.", "What your apps offer right now. If an app is missing, open it once."),
    ) { first ->
        if (open.isEmpty()) {
            Note(tr("Gerade bietet keine weitere App etwas an.", "No other app offers anything right now."))
            FoyerButton(tr("Schließen", "Close"), onClick = onDismiss, modifier = Modifier.focusRequester(first))
        }
        Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
            open.forEachIndexed { i, feed ->
                SettingItem(feed.rowTitle, Modifier.firstFocus(first, i == 0), subtitle = tr("${feed.count} Titel", if (feed.count == 1) "1 title" else "${feed.count} titles"), onClick = {
                    edit { ConfigOps.addFeedRow(it, feed) }
                    onDismiss()
                })
            }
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
    FoyerDialog(tr("Reihe umbenennen", "Rename row"), onDismiss) { first ->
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
            FoyerButton(tr("Speichern", "Save"), onClick = save, primary = true)
            FoyerButton(tr("Abbrechen", "Cancel"), onClick = onDismiss)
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
        Text(if (text.isNotBlank() && valid == null) tr("Ungültig. $hint", "Invalid. $hint") else hint, style = FoyerType.Small)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FoyerButton(tr("Speichern", "Save"), onClick = save, primary = true)
            FoyerButton(tr("Abbrechen", "Cancel"), onClick = onDismiss)
        }
    }
}

private val RotateChoices get() = listOf(15 to tr("15 Min", "15 min"), 60 to tr("1 Std", "1 h"), 360 to tr("6 Std", "6 h"), 1440 to tr("Täglich", "Daily"))

// ---- Background ----

private fun kindTitle(kind: WallpaperKind) = when (kind) {
    WallpaperKind.GRADIENT -> tr("Farbverlauf", "Gradient")
    WallpaperKind.IMAGE -> tr("Eigenes Foto", "Your own photo")
    WallpaperKind.COMMONS -> tr("Fotos von Wikimedia", "Photos from Wikimedia")
    WallpaperKind.REDDIT -> tr("Fotos von Reddit", "Photos from Reddit")
}

private fun kindHint(kind: WallpaperKind) = when (kind) {
    WallpaperKind.GRADIENT -> tr("4 Stile, ohne Internet", "4 styles, no internet")
    WallpaperKind.IMAGE -> tr("vom Handy gesendet", "sent from the phone")
    WallpaperKind.COMMONS -> tr("zu Themen, ohne Anmeldung", "by theme, no sign-in")
    WallpaperKind.REDDIT -> tr("Subreddit und eigene Kennung", "subreddit and your own ID")
}

private fun fallbackThemes(wp: WallpaperConfig) =
    wp.themes.filter(WallpaperThemes::isValid).ifEmpty { WallpaperThemes.DEFAULTS }

private fun rotateLabel(minutes: Int) = RotateChoices.firstOrNull { it.first == minutes }?.second ?: tr("$minutes Min", "$minutes min")

private fun summary(wp: WallpaperConfig): String = when (wp.kind) {
    WallpaperKind.GRADIENT -> GradientPresets.firstOrNull { it.id == wp.gradientPreset }?.label ?: tr("Verlauf", "Gradient")
    WallpaperKind.IMAGE -> wp.imageName ?: tr("vom Handy gesendet", "sent from the phone")
    WallpaperKind.COMMONS -> fallbackThemes(wp).joinToString(", ") + tr(" · Wechsel ", " · every ") + rotateLabel(wp.rotateMinutes)
    WallpaperKind.REDDIT -> tr("r/${wp.subreddit} · Wechsel ${rotateLabel(wp.rotateMinutes)}", "r/${wp.subreddit} · every ${rotateLabel(wp.rotateMinutes)}") +
        if (wp.redditClientId.isBlank()) tr(" · Kennung fehlt", " · ID missing") else ""
}

@Composable
fun ColumnScope.BackgroundSection(config: LauncherConfig) {
    val wp = config.wallpaper
    var picking by remember { mutableStateOf(false) }
    Group(tr("Hintergrund", "Background"))
    SettingItem(kindTitle(wp.kind), subtitle = summary(wp), onClick = { picking = true }) {
        Text(tr("Ändern", "Change"), style = FoyerType.Small)
    }
    when (wp.kind) {
        WallpaperKind.REDDIT -> {
            val status by RedditWallpaper.status.collectAsStateWithLifecycle()
            Note((status?.let { "$it. " } ?: "") + tr("Ohne Kennung oder wenn Reddit nicht antwortet: Wikimedia-Fotos zu ", "Without an ID, or when Reddit does not answer: Wikimedia photos of ") + fallbackThemes(wp).joinToString(", ") + ".")
        }
        WallpaperKind.COMMONS -> Note(tr("Themen stellst du in der Companion-App ein. Ohne Internet bleibt der Verlauf.", "You set themes in the companion app. Without internet, the gradient stays."))
        else -> Unit
    }
    if (wp.kind != WallpaperKind.GRADIENT) {
        Group(if (wp.kind == WallpaperKind.IMAGE) tr("Eigenes Foto", "Your own photo") else tr("Fotos", "Photos"))
        SliderItem(
            tr("Abdunklung", "Dimming"),
            wp.dim,
            { v -> edit { it.copy(wallpaper = it.wallpaper.copy(dim = v)) } },
            subtitle = tr("Mit ◀ ▶ einstellen", "Adjust with ◀ ▶"),
        )
        ToggleItem(
            tr("Unschärfe", "Blur"),
            wp.blur,
            { v -> edit { it.copy(wallpaper = it.wallpaper.copy(blur = v)) } },
            subtitle = tr("Macht das Bild ruhiger hinter den Kacheln", "Makes the picture calmer behind the tiles"),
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
                Text(tr("Hintergrund wählen", "Choose background"), style = FoyerType.Title.copy(fontSize = FoyerTokens.RowTitleSize * 1.2f))
                Text(tr("Der Fernseher wechselt erst mit „Übernehmen“.", "The TV only changes when you tap \"Apply\"."), style = FoyerType.BodyMuted)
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
                                Group(tr("Stil", "Style"))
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
                                Note(tr("Ohne Internet, ruhig hinter den Kacheln.", "No internet, calm behind the tiles."))
                            }
                            WallpaperKind.IMAGE ->
                                if (imageFile != null) {
                                    Note(tr("Aktuell: ${current.imageName}. Ein neues Foto sendest du in der Companion-App unter Launcher → Aussehen → Hintergrund.", "Current: ${current.imageName}. Send a new photo in the companion app under Launcher → Look → Background."))
                                } else {
                                    Note(tr("Noch kein Foto auf dem Fernseher. Sende eins in der Companion-App unter Launcher → Aussehen → Hintergrund. Bis dahin lässt sich das nicht übernehmen.", "No photo on the TV yet. Send one in the companion app under Launcher → Look → Background. Until then this cannot be applied."))
                                }
                            WallpaperKind.COMMONS -> {
                                Note(tr("Themen: ", "Themes: ") + fallbackThemes(draft).joinToString(", ") + tr(". Themen änderst du in der Companion-App. Ohne Internet bleibt der Verlauf.", ". You change themes in the companion app. Without internet, the gradient stays."))
                                Group(tr("Bild wechseln alle", "Change picture every"))
                                ChoiceRow(RotateChoices, draft.rotateMinutes) { v -> draft = draft.copy(rotateMinutes = v) }
                            }
                            WallpaperKind.REDDIT -> {
                                SettingItem("Subreddit", subtitle = tr("r/${draft.subreddit} · Top-Bilder aller Zeiten", "r/${draft.subreddit} · top images of all time"), onClick = { dialog = "sub" })
                                SettingItem(
                                    tr("Reddit-App-Kennung", "Reddit app ID"),
                                    subtitle = if (draft.redditClientId.isBlank()) tr("fehlt – bis dahin Wikimedia-Fotos", "missing – Wikimedia photos until then") else "gesetzt",
                                    onClick = { dialog = "id" },
                                )
                                Group(tr("Bild wechseln alle", "Change picture every"))
                                ChoiceRow(RotateChoices, draft.rotateMinutes) { v -> draft = draft.copy(rotateMinutes = v) }
                                Note(tr("Nur Querformat, keine NSFW-Beiträge. Ohne Kennung oder wenn Reddit nicht antwortet: Wikimedia-Fotos.", "Landscape only, no NSFW posts. Without an ID, or when Reddit does not answer: Wikimedia photos."))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    FoyerButton(tr("Übernehmen", "Apply"), onClick = apply, primary = true)
                    FoyerButton(tr("Abbrechen", "Cancel"), onClick = onDismiss)
                    if (!canApply) Text(tr("Erst ein Foto vom Handy senden.", "Send a photo from the phone first."), style = FoyerType.Small)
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
            "Subreddit", draft.subreddit, tr("Name ohne r/, z. B. EarthPorn", "Name without r/, e.g. EarthPorn"), 80, RedditSource::normalizeSubreddit,
            onSave = { v -> draft = draft.copy(subreddit = v) }, onDismiss = { dialog = null },
        )
        "id" -> TextDialog(
            tr("Reddit-App-Kennung", "Reddit app ID"), draft.redditClientId, tr("Woher du sie bekommst, steht in der Anleitung auf GitHub. Leer = Wikimedia-Fotos.", "The guide on GitHub shows how to get it. Empty = Wikimedia photos."), 40,
            { if (it.isBlank()) "" else RedditSource.normalizeClientId(it) },
            onSave = { v -> draft = draft.copy(redditClientId = v) }, onDismiss = { dialog = null },
        )
    }
}

// ---- Look ----

@Composable
fun ColumnScope.LookSection(config: LauncherConfig) {
    Group(tr("Sprache", "Language"))
    ChoiceRow(
        listOf(app.foyer.protocol.AppLanguage.SYSTEM to tr("Wie Gerät", "Like device"), app.foyer.protocol.AppLanguage.DE to "Deutsch", app.foyer.protocol.AppLanguage.EN to "English"),
        config.language,
    ) { v -> edit { it.copy(language = v) } }
    Group("Layout")
    ChoiceRow(
        listOf(HomeLayout.MINIMAL to "Minimal", HomeLayout.CINEMA to tr("Kino", "Cinema")),
        config.layout,
    ) { v -> edit { it.copy(layout = v) } }
    Note(if (config.layout == HomeLayout.MINIMAL) tr("Klares Hintergrundbild, Favoriten mittig unten.", "Clear wallpaper, favorites centered at the bottom.") else tr("Großes Vorschaubild oben, Reihen darunter.", "Large preview at the top, rows below."))
    Group(tr("Kachelgröße", "Tile size"))
    ChoiceRow(
        listOf(TileSize.SMALL to tr("Klein", "Small"), TileSize.MEDIUM to tr("Mittel", "Medium"), TileSize.LARGE to tr("Groß", "Large")),
        config.tileSize,
    ) { v -> edit { it.copy(tileSize = v) } }
    Group(tr("Akzentfarbe", "Accent color"))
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
    Group(tr("Startbildschirm", "Home screen"))
    ToggleItem(tr("Uhrzeit anzeigen", "Show time"), config.showClock, { v -> edit { it.copy(showClock = v) } })
    WeatherBlock(config)
}

// ---- Weather ----

@Composable
private fun ColumnScope.WeatherBlock(config: LauncherConfig) {
    val w = config.weather
    var picking by remember { mutableStateOf(false) }
    ToggleItem(
        tr("Wetter anzeigen", "Show weather"),
        w.enabled,
        { v ->
            edit { it.copy(weather = it.weather.copy(enabled = v)) }
            if (v && !w.hasPlace) picking = true
        },
        subtitle = tr("Neben der Uhr, von Open-Meteo. Kein Konto nötig", "Next to the clock, from Open-Meteo. No account needed"),
    )
    if (w.enabled) {
        SettingItem(
            tr("Ort", "Place"),
            subtitle = if (w.hasPlace) w.place else tr("Noch kein Ort gewählt", "No place picked yet"),
            onClick = { picking = true },
        )
        ChoiceRow(listOf(false to "°C", true to "°F"), w.fahrenheit) { v -> edit { it.copy(weather = it.weather.copy(fahrenheit = v)) } }
    }
    if (picking) PlaceDialog(onDismiss = { picking = false })
}

/** Type a place, search, pick one hit. The query goes to Open-Meteo's geocoding only on "Search". */
@Composable
private fun PlaceDialog(onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<app.foyer.tv.home.weather.WeatherPlace>?>(null) }
    var searching by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val accent = LocalAccent.current
    FoyerDialog(tr("Ort für das Wetter", "Place for the weather"), onDismiss, subtitle = tr("Stadt oder Ort, dann Suchen", "City or town, then Search")) { first ->
        // Read inside the dialog: it has its own window, and with it its own keyboard control.
        val keyboard = LocalSoftwareKeyboardController.current
        val firstHit = remember { FocusRequester() }
        var searches by remember { mutableStateOf(0) }
        val search = {
            if (text.isNotBlank() && !searching) {
                searching = true
                keyboard?.hide() // it would cover the results
                scope.launch {
                    results = app.foyer.tv.home.weather.Weather.searchPlaces(text, if (app.foyer.protocol.I18n.german.value) "de" else "en")
                    searching = false
                    searches++
                }
            }
        }
        // After each search: on to the first hit, or back to the text to fix it.
        LaunchedEffect(searches) {
            val found = results ?: return@LaunchedEffect
            runCatching { (if (found.isEmpty()) first else firstHit).requestFocus() }
            keyboard?.hide() // focusing the text field opens it again
        }
        BasicTextField(
            value = text,
            onValueChange = { text = it.take(app.foyer.tv.home.weather.WeatherParser.MAX_QUERY_LENGTH) },
            singleLine = true,
            textStyle = FoyerType.Label,
            cursorBrush = SolidColor(accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }, onDone = { search() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(first)
                // OK on the remote brings the keyboard back after a search closed it.
                .onPreviewKeyEvent { e ->
                    if (e.key != Key.DirectionCenter) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyUp) keyboard?.show()
                    true
                }
                .clip(RoundedCornerShape(12.dp))
                .background(FoyerTokens.SurfaceHigh)
                .padding(horizontal = 18.dp, vertical = 14.dp),
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FoyerButton(if (searching) tr("Suche …", "Searching …") else tr("Suchen", "Search"), onClick = search, primary = true)
            FoyerButton(tr("Abbrechen", "Cancel"), onClick = onDismiss)
        }
        val found = results
        if (found != null) {
            Spacer(Modifier.height(8.dp))
            if (found.isEmpty()) Note(tr("Nichts gefunden. Anders schreiben oder offline?", "Nothing found. Try another spelling, or are you offline?"))
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                found.forEachIndexed { i, place ->
                    SettingItem(place.label, Modifier.firstFocus(firstHit, i == 0), onClick = {
                        edit {
                            it.copy(weather = it.weather.copy(enabled = true, place = place.label, latitude = place.latitude, longitude = place.longitude))
                        }
                        onDismiss()
                    })
                }
            }
        }
    }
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
        ContentAvailability.AVAILABLE -> tr("Verfügbar", "Available")
        ContentAvailability.NO_PERMISSION -> tr("Keine Erlaubnis", "No permission")
        ContentAvailability.NOT_SUPPORTED -> tr("Auf diesem Gerät nicht verfügbar", "Not available on this device")
        ContentAvailability.UNKNOWN -> tr("Wird geprüft …", "Checking …")
    }
    SettingItem("Status", subtitle = status, onClick = { source.refresh() }) {
        val color = if (availability == ContentAvailability.AVAILABLE) Color(0xFF7BD389) else FoyerTokens.TextMuted
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
    }
    if (availability == ContentAvailability.NO_PERMISSION) {
        Note(tr("Foyer braucht die Erlaubnis „TV-Programme lesen“, um Vorschauen anderer Apps zu zeigen.", "Foyer needs the \"read TV listings\" permission to show other apps' previews."))
        Row(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
            FoyerButton(tr("Zugriff erlauben", "Allow access"), primary = true, onClick = {
                context.startSafely(
                    Intent(ACTION_REQUEST_TV_LISTINGS).setPackage(context.packageName),
                    tr("Die Freigabe ist in dieser Version noch nicht verfügbar.", "This permission is not available in this version yet."),
                )
            })
        }
    }
    if (availability == ContentAvailability.NOT_SUPPORTED) {
        Note(tr("Dieses Gerät stellt keine Vorschau-Kanäle bereit. Die Reihen bleiben ausgeblendet.", "This device offers no preview channels. The rows stay hidden."))
    }
    ToggleItem(
        tr("Inhalts-Zeilen anzeigen", "Show content rows"),
        config.contentRows.enabled,
        { v -> edit { it.copy(contentRows = it.contentRows.copy(enabled = v)) } },
    )
    ToggleItem(
        tr("Vorschaubilder aus dem Internet laden", "Load preview images from the internet"),
        config.onlinePosters,
        { v -> edit { it.copy(onlinePosters = v) } },
        subtitle = tr("Nur HTTPS, ohne Cookies. Aus: nur bereits gespeicherte Bilder", "HTTPS only, no cookies. Off: only images already saved"),
    )
    val packages = (rows.map { it.packageName } + config.contentRows.perApp.keys).filter { it.isNotEmpty() }.distinct()
    if (packages.isNotEmpty()) {
        Group(tr("Pro App", "Per app"))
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
        Note(tr("Keine ausgeblendeten Apps. Ausblenden: auf einer App OK gedrückt halten.", "No hidden apps. To hide one: hold OK on an app."))
        return
    }
    hidden.forEach { (pkg, label) ->
        SettingItem(label, subtitle = tr("OK zum Einblenden", "OK to show"), onClick = { edit { ConfigOps.setHidden(it, pkg, false) } })
    }
}

// ---- Home key ----

@Composable
fun ColumnScope.HomeKeySection(config: LauncherConfig) {
    val enabled by FoyerGraph.homeTakeover.serviceEnabled.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ToggleItem(
        tr("Home-Taste übernehmen", "Take over the Home button"),
        config.homeTakeover,
        { v -> edit { it.copy(homeTakeover = v) } },
        subtitle = tr("Drückst du Home, erscheint Foyer statt des Google-TV-Startbildschirms", "Pressing Home shows Foyer instead of the Google TV home screen"),
    )
    SettingItem(
        tr("Bedienungshilfe „Foyer“", "Accessibility service \"Foyer\""),
        subtitle = if (enabled) tr("Aktiv", "On") else tr("Aus · OK öffnet die Einstellungen", "Off · OK opens the settings"),
        onClick = {
            context.startSafely(
                FoyerGraph.homeTakeover.accessibilitySettingsIntent(),
                tr("Die Einstellungen für Bedienungshilfen lassen sich nicht öffnen.", "The accessibility settings cannot be opened."),
            )
        },
    ) {
        val color = if (enabled) Color(0xFF7BD389) else FoyerTokens.Error
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
    }
    Note(tr("Ohne Bedienungshilfe funktionieren Home-Taste und eigene Tasten nicht und das Handy kann den Fernseher nicht steuern.", "Without the accessibility service, the Home button and your own buttons do not work and the phone cannot control the TV."))
    KeyBindingsBlock(config, enabled)
}

// ---- Own buttons ----

/** "Music button", or "Button 12" for keys Android only numbers. */
private fun keyName(code: Int): String {
    val name = android.view.KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").removePrefix("BUTTON_")
        .replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    return tr("Taste $name", if (name.first().isDigit()) "Button $name" else "$name button")
}

@Composable
private fun ColumnScope.KeyBindingsBlock(config: LauncherConfig, serviceOn: Boolean) {
    val apps by FoyerGraph.appCatalog.apps.collectAsStateWithLifecycle()
    val label: (String?) -> String = { pkg -> pkg?.let { p -> apps.firstOrNull { it.packageName == p }?.label ?: p } ?: "–" }
    var capturing by remember { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf<Int?>(null) }
    Group(tr("Eigene Tasten", "Own buttons"))
    config.keyBindings.forEach { b ->
        SettingItem(
            keyName(b.keyCode),
            subtitle = tr("1× ${label(b.single)} · 2× ${label(b.double)} · lang ${label(b.long)}", "1× ${label(b.single)} · 2× ${label(b.double)} · long ${label(b.long)}"),
            onClick = { editingKey = b.keyCode },
        )
    }
    SettingItem(tr("Taste belegen", "Assign a button"), subtitle = tr("Taste drücken, dann Apps wählen", "Press a button, then choose apps"), onClick = { capturing = true })
    Note(
        tr("Eine belegte Taste macht nur noch, was hier steht. Steuerkreuz, OK, Zurück, Home und Lautstärke bleiben frei.", "An assigned button only does what is set here. D-pad, OK, Back, Home and volume stay untouched.") +
            if (serviceOn) "" else tr(" Braucht die Bedienungshilfe „Foyer“.", " Needs the accessibility service \"Foyer\"."),
    )
    if (capturing) KeyCaptureDialog(onKey = { code -> capturing = false; editingKey = code }, onDismiss = { capturing = false })
    editingKey?.let { code -> KeyBindingDialog(config, code, label, onDismiss = { editingKey = null }) }
}

@Composable
private fun KeyCaptureDialog(onKey: (Int) -> Unit, onDismiss: () -> Unit) {
    var hint by remember { mutableStateOf(tr("Drück jetzt die Taste auf der Fernbedienung. Zurück bricht ab.", "Press the button on the remote now. Back cancels.")) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        KeyCapture.start()
        onDispose { KeyCapture.stop() }
    }
    // Keys the system handles itself (Netflix, YouTube …) only reach the accessibility service.
    LaunchedEffect(Unit) { KeyCapture.captured.collect { onKey(it) } }
    FoyerDialog(tr("Taste belegen", "Assign a button"), onDismiss) { first ->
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
                        else -> { hint = tr("Diese Taste bleibt frei (${keyName(code)}). Nimm eine andere, Zurück bricht ab.", "This button stays untouched (${keyName(code)}). Pick another one, Back cancels."); true }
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
    FoyerDialog(keyName(keyCode), onDismiss, subtitle = tr("Welche App öffnet die Taste?", "Which app does the button open?")) { first ->
        SettingItem(tr("Einmal drücken", "Press once"), Modifier.focusRequester(first), subtitle = label(b?.single), onClick = { picking = KeyPress.SINGLE })
        SettingItem(tr("Zweimal drücken", "Press twice"), subtitle = label(b?.double), onClick = { picking = KeyPress.DOUBLE })
        SettingItem(tr("Lang drücken", "Long press"), subtitle = label(b?.long), onClick = { picking = KeyPress.LONG })
        if (b != null) {
            SettingItem(tr("Belegung löschen", "Remove assignment"), subtitle = tr("Die Taste macht wieder, was sie ohne Foyer macht", "The button does again what it does without Foyer"), onClick = {
                edit { KeyBindings.remove(it, keyCode) }
                onDismiss()
            })
        }
        Spacer(Modifier.height(12.dp))
        FoyerButton(tr("Fertig", "Done"), onClick = onDismiss, primary = true)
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
    FoyerDialog(tr("App wählen", "Choose app"), onDismiss) { first ->
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
            SettingItem(tr("Nichts", "Nothing"), Modifier.focusRequester(first), subtitle = if (current == null) tr("gewählt", "selected") else null, onClick = { onPick(null) })
            apps.sortedBy { it.label.lowercase() }.forEach { app ->
                SettingItem(app.label, subtitle = if (app.packageName == current) tr("gewählt", "selected") else null, onClick = { onPick(app.packageName) })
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
    SettingItem(tr("Mit Handy koppeln", "Pair with phone"), subtitle = tr("QR-Code mit der Handy-Kamera scannen", "Scan the QR code with your phone camera"), onClick = {
        context.startSafely(FoyerGraph.link.pairingIntent(context), tr("Die Kopplung ist in dieser Version noch nicht verfügbar.", "Pairing is not available in this version yet."))
    })
    Group(tr("Gekoppelte Geräte", "Paired devices"))
    if (paired.isEmpty()) Note(tr("Noch kein Handy gekoppelt. Die App gibt es für Android. Foyer funktioniert auch ganz ohne Handy.", "No phone paired yet. The app is for Android. Foyer also works without any phone."))
    val dateFormat = SimpleDateFormat(tr("d. MMMM yyyy", "MMMM d, yyyy"), app.foyer.protocol.I18n.locale)
    paired.forEach { device ->
        val online = connected.any { it.fingerprint == device.fingerprint }
        SettingItem(
            device.name,
            subtitle = (if (online) tr("Verbunden · ", "Connected · ") else "") + tr("gekoppelt am ", "paired on ") + dateFormat.format(Date(device.pairedAtEpochMs)),
            onClick = { removing = device },
        ) { Text(tr("Entfernen", "Remove"), style = FoyerType.Small) }
    }
    removing?.let { device ->
        FoyerDialog(tr("Gerät entfernen?", "Remove device?"), onDismiss = { removing = null }, subtitle = tr("„${device.name}“ muss danach neu gekoppelt werden.", "\"${device.name}\" will need to pair again.")) { first ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FoyerButton(tr("Abbrechen", "Cancel"), modifier = Modifier.focusRequester(first), onClick = { removing = null })
                FoyerButton(tr("Entfernen", "Remove"), primary = true, onClick = {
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
    SettingItem("Foyer $version", subtitle = tr("Werbefrei. Lokal im Heimnetz. Ohne Konto.", "Ad-free. Local in your home network. No account."))
    val paired by FoyerGraph.link.pairedDevices.collectAsStateWithLifecycle()
    val checksGithub by FoyerGraph.selfUpdate.checksGithub.collectAsStateWithLifecycle()
    if (paired.isEmpty()) {
        ToggleItem(
            tr("Updates selbst finden", "Find updates by itself"), checksGithub, FoyerGraph.selfUpdate::setChecksGithub,
            subtitle = tr("Fragt einmal am Tag bei GitHub nach. Mit gekoppeltem Handy schickt das Handy die Updates.", "Asks GitHub once a day. With a paired phone, the phone sends the updates."),
        )
    }
    SettingItem(tr("Einrichtung erneut zeigen", "Show setup again"), subtitle = tr("Bedienungshilfe und Handy-Kopplung", "Accessibility service and phone pairing"), onClick = {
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
