package app.foyer.tv.system

import app.foyer.tv.core.FoyerGraph

/** Registers this module's implementations in [FoyerGraph]. Called from FoyerApplication. */
object SystemModule {
    fun install(graph: FoyerGraph) {
        val context = graph.appContext
        val inbox = InboxStore(context)
        graph.fileInbox = inbox
        val installer = ApkInstallerImpl(context, inbox) { graph.link.pairedDevices.value.isNotEmpty() }
        graph.apkInstaller = installer
        graph.selfUpdate = installer.selfUpdate
        graph.homeTakeover = HomeTakeoverImpl(context)
        graph.remoteInput = RemoteInputImpl()
    }
}
