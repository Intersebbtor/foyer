package app.foyer.protocol.model

import app.foyer.protocol.tr

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Single source of truth for the launcher layout. Lives on the TV, the phone edits a copy.
 * [revision] increases with every stored change; config.set must carry the base revision.
 */
@Serializable
data class LauncherConfig(
    val revision: Long = 0,
    val rows: List<RowConfig> = defaultRows(),
    val hiddenPackages: Set<String> = emptySet(),
    val wallpaper: WallpaperConfig = WallpaperConfig(),
    val accentColor: String = "#F2A65A",
    val showClock: Boolean = true,
    val contentRows: ContentRowsConfig = ContentRowsConfig(),
    val homeTakeover: Boolean = true,
    /** Home screen layout; MINIMAL = centered favorites over the wallpaper (docs/MVP.md §3.1a). */
    val layout: HomeLayout = HomeLayout.MINIMAL,
    val tileSize: TileSize = TileSize.MEDIUM,
    /** Load content/Stremio posters over HTTPS (docs/MVP.md §1.1 exception). */
    val onlinePosters: Boolean = true,
    /** Remote keys that open apps (single, double, long press). Handled by Foyer's accessibility service. */
    val keyBindings: List<KeyBinding> = emptyList(),
    /** TV UI language. The phone app has its own setting. */
    val language: app.foyer.protocol.AppLanguage = app.foyer.protocol.AppLanguage.SYSTEM,
    /** Current weather next to the clock, from Open-Meteo. Off by default: it goes online. */
    val weather: WeatherConfig = WeatherConfig(),
) {
    /** Foyer 1.0 had a special row for Stremio; now it is a feed row like for any other app, or gone without Stremio. */
    fun migrated(stremioInstalled: Boolean = true): LauncherConfig {
        if (rows.none { it.kind == RowKind.STREMIO }) return this
        val id = AppFeed.rowId("com.stremio.one", AppFeed.CONTINUE)
        if (!stremioInstalled) return copy(rows = rows.filterNot { it.kind == RowKind.STREMIO })
        return copy(rows = rows.map { if (it.kind == RowKind.STREMIO) it.copy(id = id, kind = RowKind.CONTENT) else it }.distinctBy { it.id })
    }

    companion object {
        fun defaultRows() = listOf(
            RowConfig(id = "favorites", title = tr("Favoriten", "Favorites"), kind = RowKind.FAVORITES),
            RowConfig(id = "all", title = tr("Alle Apps", "All apps"), kind = RowKind.ALL_APPS),
            RowConfig(id = "content", title = tr("Weiterschauen", "Continue watching"), kind = RowKind.CONTENT),
        )
    }
}

@Serializable
enum class RowKind {
    /** Hand-picked apps, large banners. */
    FAVORITES,
    /** User-defined category with an ordered package list. */
    CATEGORY,
    /**
     * Titles from other apps. With an [AppFeed.rowId] as id: exactly that feed of that app.
     * With any other id: the shared rows of all apps that have no row of their own.
     */
    CONTENT,
    /** Every launchable app not hidden and not placed elsewhere. */
    ALL_APPS,
    /** Only in configs from Foyer 1.0. The TV turns it into a normal feed row, see [LauncherConfig.migrated]. */
    STREMIO,
}

@Serializable
data class RowConfig(
    val id: String,
    val title: String,
    val kind: RowKind,
    /** Ordered packages for FAVORITES and CATEGORY. Ignored for CONTENT and ALL_APPS. */
    val packages: List<String> = emptyList(),
    val visible: Boolean = true,
)

@Serializable(with = WallpaperKindSerializer::class)
enum class WallpaperKind {
    GRADIENT,
    IMAGE,
    /** Rotating landscape photos from Wikimedia Commons (docs/MVP.md §1.1 exception). No account needed. */
    COMMONS,
    /** Top images (all time) of one subreddit, shown in order. Falls back to COMMONS without a working app id. */
    REDDIT,
}

/** Tolerant: any unknown value maps to GRADIENT. Never throws. */
object WallpaperKindSerializer : KSerializer<WallpaperKind> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("WallpaperKind", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: WallpaperKind) = encoder.encodeString(value.name)
    override fun deserialize(decoder: Decoder): WallpaperKind = when (val v = decoder.decodeString()) {
        else -> WallpaperKind.entries.firstOrNull { it.name == v } ?: WallpaperKind.GRADIENT
    }
}

@Serializable
data class WallpaperConfig(
    val kind: WallpaperKind = WallpaperKind.GRADIENT,
    /** Preset id for GRADIENT, e.g. "dusk", "ember", "ocean", "graphite". */
    val gradientPreset: String = "dusk",
    /** File name inside the TV's wallpaper folder for IMAGE. */
    val imageName: String? = null,
    /** 0.0 = no dimming, 1.0 = black. */
    val dim: Float = 0.35f,
    val blur: Boolean = false,
    /** Search terms for COMMONS (free text), also used when REDDIT falls back. Each must pass [WallpaperThemes.isValid]. */
    val themes: List<String> = WallpaperThemes.DEFAULTS,
    /** Subreddit name without "r/" for REDDIT. Must pass [RedditSource.isValidSubreddit]. */
    val subreddit: String = RedditSource.DEFAULT_SUBREDDIT,
    /** Reddit app id ("installed app" client id). Empty = unauthenticated requests, which Reddit often blocks. */
    val redditClientId: String = "",
    /** Minutes between photo changes for COMMONS and REDDIT. */
    val rotateMinutes: Int = 60,
)

/** Rules for wallpaper theme terms, shared by phone and TV. */
object WallpaperThemes {
    val DEFAULTS get() = listOf(tr("Landschaft", "Landscape"), tr("Berge", "Mountains"), tr("Nordlicht", "Northern lights"))
    const val MAX_COUNT = 10
    const val MIN_LENGTH = 1
    const val MAX_LENGTH = 60

    /** 1-60 chars, letters/digits/space/hyphen only (no control chars, no search operators like ":" or quotes). */
    fun isValid(term: String): Boolean =
        term.length in MIN_LENGTH..MAX_LENGTH && term.trim() == term && term.any { it.isLetterOrDigit() } &&
            term.all { it.isLetterOrDigit() || it == ' ' || it == '-' }

    /** Trims and collapses whitespace; null if the result is not valid. */
    fun normalize(input: String): String? =
        input.trim().replace(Regex("\\s+"), " ").takeIf(::isValid)
}

/** Input rules for the Reddit wallpaper, shared by phone and TV. */
object RedditSource {
    const val DEFAULT_SUBREDDIT = "EarthPorn"
    private val SUBREDDIT = Regex("^[A-Za-z0-9][A-Za-z0-9_]{1,20}$")
    private val CLIENT_ID = Regex("^[A-Za-z0-9_-]{10,40}$")

    fun isValidSubreddit(name: String): Boolean = SUBREDDIT.matches(name)
    fun isValidClientId(id: String): Boolean = CLIENT_ID.matches(id)

    /** Accepts "EarthPorn", "r/EarthPorn", "/r/EarthPorn/" or a reddit.com link; null if no valid name results. */
    fun normalizeSubreddit(input: String): String? {
        var s = input.trim()
        s = s.substringAfter("reddit.com", s)
        s = s.trim('/').removePrefix("r/").substringBefore('/').substringBefore('?').trim()
        return s.takeIf(::isValidSubreddit)
    }

    fun normalizeClientId(input: String): String? = input.trim().takeIf(::isValidClientId)
}

/** Weather in the header. Shown only while [enabled] and a place is picked. */
@Serializable
data class WeatherConfig(
    val enabled: Boolean = false,
    /** Display name of the picked place, e.g. "Berlin, Germany". */
    val place: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val fahrenheit: Boolean = false,
) {
    val hasPlace: Boolean get() = latitude != null && longitude != null &&
        latitude in -90.0..90.0 && longitude in -180.0..180.0
}

@Serializable
data class ContentRowsConfig(
    val enabled: Boolean = true,
    /** Package name -> shown. Missing key means shown. */
    val perApp: Map<String, Boolean> = emptyMap(),
)

@Serializable
enum class HomeLayout {
    /** Wallpaper + centered favorites row, other rows below (Projectivy-like). */
    MINIMAL,
    /** Hero area with large backdrop + stacked rows. */
    CINEMA,
}

@Serializable
enum class TileSize { SMALL, MEDIUM, LARGE }

/** What one remote key does. Null = nothing for that press. A bound key is taken over completely. */
@Serializable
data class KeyBinding(
    val keyCode: Int,
    val single: String? = null,
    val double: String? = null,
    val long: String? = null,
) {
    val isEmpty: Boolean get() = single == null && double == null && long == null
}

enum class KeyPress { SINGLE, DOUBLE, LONG }

object KeyBindings {
    /** Keys Foyer never takes over: D-pad, OK, Back, Home, volume, power. */
    val RESERVED: Set<Int> = setOf(3, 4, 19, 20, 21, 22, 23, 24, 25, 26, 66, 164, 160)

    fun canBind(keyCode: Int): Boolean = keyCode > 0 && keyCode !in RESERVED

    fun find(config: LauncherConfig, keyCode: Int): KeyBinding? = config.keyBindings.firstOrNull { it.keyCode == keyCode }

    /** Sets or clears the app for one press of one key; drops bindings that end up empty. */
    fun set(config: LauncherConfig, keyCode: Int, press: KeyPress, packageName: String?): LauncherConfig {
        if (!canBind(keyCode)) return config
        val old = find(config, keyCode) ?: KeyBinding(keyCode)
        val new = when (press) {
            KeyPress.SINGLE -> old.copy(single = packageName)
            KeyPress.DOUBLE -> old.copy(double = packageName)
            KeyPress.LONG -> old.copy(long = packageName)
        }
        val others = config.keyBindings.filter { it.keyCode != keyCode }
        return config.copy(keyBindings = if (new.isEmpty) others else others + new)
    }

    fun remove(config: LauncherConfig, keyCode: Int): LauncherConfig =
        config.copy(keyBindings = config.keyBindings.filter { it.keyCode != keyCode })
}
