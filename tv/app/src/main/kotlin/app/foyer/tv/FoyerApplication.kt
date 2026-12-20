package app.foyer.tv

import android.app.Application
import app.foyer.protocol.I18n
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import app.foyer.tv.channels.ChannelsModule
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.home.HomeModule
import app.foyer.tv.link.LinkModule
import app.foyer.tv.stremio.StremioModule
import app.foyer.tv.system.SystemModule

class FoyerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        FoyerGraph.init(this)
        // Order matters: link depends on the others being registered.
        HomeModule.install(FoyerGraph)
        SystemModule.install(FoyerGraph)
        ChannelsModule.install(FoyerGraph)
        StremioModule.install(FoyerGraph)
        LinkModule.install(FoyerGraph)
        MainScope().launch {
            FoyerGraph.configStore.config.map { it.language }.distinctUntilChanged().collect(I18n::apply)
        }
    }
}
