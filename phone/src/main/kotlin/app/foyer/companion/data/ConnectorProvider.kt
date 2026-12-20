package app.foyer.companion.data

import app.foyer.protocol.tr

import android.content.Context
import app.foyer.protocol.client.FoyerTvConnector
import app.foyer.protocol.TvConnector
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * The single place that decides which [TvConnector] the app uses.
 * Task F: replace [create] with the real implementation from :protocol, e.g.
 * `return RealTvConnector(context.noBackupFilesDir)`, and set [isFake] to false.
 */
object ConnectorProvider {
    /** True while the fake is wired in. Shows demo helpers in the UI. */
    const val isFake = false

    fun create(context: Context): TvConnector = FoyerTvConnector(context.noBackupFilesDir)

    /** Extra TVs to list during discovery (demo TV for the fake). Empty with the real connector. */
    fun extraDiscovered(): Flow<List<DiscoveredTv>> = if (isFake) flow {
        kotlinx.coroutines.delay(1500)
        emit(listOf(DiscoveredTv(tr("Wohnzimmer (Demo)", "Living room (demo)"), "10.0.2.2", 47555, "FAKEFAKEFAKEFAKE")))
    } else flow { emit(emptyList()) }
}
