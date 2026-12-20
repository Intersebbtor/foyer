package app.foyer.tv.system

import app.foyer.tv.core.FoyerGraph

/** Registers this module's implementations in [FoyerGraph]. Called from FoyerApplication. */
object SystemModule {
    fun install(graph: FoyerGraph) {
        val context = graph.appContext
        val inbox = InboxStore(context)
        graph.fileInbox = inbox
        graph.apkInstaller = ApkInstallerImpl(context, inbox)
        graph.homeTakeover = HomeTakeoverImpl(context)
        graph.remoteInput = RemoteInputImpl()
    }
}
