package app.foyer.tv.home

import app.foyer.tv.core.ContentRowsSource
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.home.data.FileLauncherConfigStore
import app.foyer.tv.home.data.PackageAppCatalog
import app.foyer.tv.home.image.HttpsPosterFetcher
import app.foyer.tv.home.image.ImageLoader
import app.foyer.tv.home.wallpaper.CommonsSettings
import app.foyer.tv.home.wallpaper.CommonsWallpaper
import app.foyer.tv.home.wallpaper.RedditSettings
import app.foyer.tv.home.wallpaper.RedditWallpaper
import app.foyer.tv.home.weather.Weather
import app.foyer.tv.home.weather.WeatherSettings
import java.io.File
import app.foyer.protocol.model.LauncherConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import app.foyer.tv.home.data.ConfigOps
import kotlinx.coroutines.flow.map

/** Registers this module's implementations in [FoyerGraph]. Called from FoyerApplication. */
object HomeModule {
    /** Set by settings ("Verschieben"); the home screen picks it up and starts row move mode. */
    val pendingRowMove = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    internal lateinit var catalog: PackageAppCatalog
        private set

    internal lateinit var prefs: HomePrefs
        private set

    /** The phone's setup wizard already did what the onboarding asks for. */
    fun skipOnboarding() { prefs.onboardingDone = true }

    fun install(graph: FoyerGraph) {
        val context = graph.appContext
        ImageLoader.init(context)
        prefs = HomePrefs(context)
        val store = FileLauncherConfigStore(File(context.filesDir, "launcher-config.json")) {
            context.packageManager.getLeanbackLaunchIntentForPackage("com.stremio.one") != null
        }
        val posterCache = File(context.cacheDir, "posters")
        ImageLoader.registerPosterFetcher("https", HttpsPosterFetcher(posterCache) { store.config.value.onlinePosters })
        graph.configStore = store
        // Switching online posters on/off retries images that failed before.
        scope.launch {
            store.config.map { it.onlinePosters }.distinctUntilChanged().drop(1).collect { ImageLoader.retryMisses() }
        }
        RedditWallpaper.init(context)
        CommonsWallpaper.init(context)
        // Network only while a photo wallpaper is selected; any other choice stops both loops.
        scope.launch {
            store.config.map { RedditSettings.from(it) }.distinctUntilChanged().collect { RedditWallpaper.configure(it) }
        }
        // Wikimedia: when chosen, or as fallback while Reddit has no app id or delivers nothing.
        scope.launch {
            kotlinx.coroutines.flow.combine(store.config, RedditWallpaper.failed) { config, redditFailed ->
                when (config.wallpaper.kind) {
                    app.foyer.protocol.model.WallpaperKind.COMMONS -> CommonsSettings.forFallback(config)
                    app.foyer.protocol.model.WallpaperKind.REDDIT ->
                        if (RedditSettings.from(config) == null || redditFailed) CommonsSettings.forFallback(config) else null
                    else -> null
                }
            }.distinctUntilChanged().collect { CommonsWallpaper.configure(it) }
        }
        Weather.init(context)
        // Weather: network only while switched on and a place is picked.
        scope.launch {
            store.config.map { WeatherSettings.from(it) }.distinctUntilChanged().collect { Weather.configure(it) }
        }
        catalog = PackageAppCatalog(context, store)
        graph.appCatalog = catalog
        graph.links = app.foyer.tv.home.data.WebLinkOpener(graph.appContext)
        if (!prefs.starterLayoutDone) {
            scope.launch {
                val apps = catalog.apps.first { it.isNotEmpty() }
                val candidates = apps.filter { a -> a.isTvApp && !a.hidden && !a.isSystem && a.packageName != context.packageName }
                store.update { ConfigOps.applyStarterLayout(it, candidates.map { a -> a.packageName }) }
                prefs.starterLayoutDone = true
            }
        }
    }

    /** App-lifetime scope for config edits, so closing a menu never cancels a pending write. */
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    internal fun editConfig(transform: (LauncherConfig) -> LauncherConfig) {
        scope.launch { FoyerGraph.configStore.update(transform) }
    }

    /** Content rows shown on the home screen. Debug builds can swap in sample data. */
    internal val content: ContentRowsSource
        get() = DebugHooks.contentOverride(FoyerGraph.appContext) ?: FoyerGraph.contentRows
}
