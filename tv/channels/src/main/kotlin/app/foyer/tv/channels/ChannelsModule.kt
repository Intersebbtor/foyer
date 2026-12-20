package app.foyer.tv.channels

import app.foyer.tv.core.FoyerGraph

/** Registers this module's implementations in [FoyerGraph]. Called from FoyerApplication. */
object ChannelsModule {
    fun install(graph: FoyerGraph) {
        graph.contentRows = TvContentRowsSource(graph.appContext).also { it.start() }
    }
}
