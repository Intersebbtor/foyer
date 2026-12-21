package app.foyer.tv.core

import android.content.Context

/**
 * Tiny service registry. :tv:app calls each module's install() in Application.onCreate.
 * Every slot starts with a stub so the app runs before all tasks are done.
 */
object FoyerGraph {
    lateinit var appContext: Context
        private set

    var configStore: LauncherConfigStore = Stubs.ConfigStore
    var appCatalog: AppCatalog = Stubs.Catalog
    var homeTakeover: HomeTakeover = Stubs.Takeover
    var remoteInput: RemoteInput = Stubs.Input
    var fileInbox: FileInbox = Stubs.Inbox
    var apkInstaller: ApkInstaller = Stubs.Installer
    var selfUpdate: SelfUpdate = NoSelfUpdate
    var contentRows: ContentRowsSource = Stubs.Content
    var link: LinkService = Stubs.Link
    var stremio: StremioService = Stubs.Stremio
    var links: LinkOpener = Stubs.Links

    fun init(context: Context) {
        appContext = context.applicationContext
    }
}
