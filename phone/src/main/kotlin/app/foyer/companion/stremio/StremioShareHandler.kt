package app.foyer.companion.stremio

import app.foyer.protocol.tr

import app.foyer.protocol.LinkException
import app.foyer.protocol.TvSession

/** Handles "Share -> Foyer" text. Wiring into MainActivity is done in task F. */
object StremioShareHandler {
    sealed interface Result {
        data object NotStremio : Result
        data class Opened(val target: String) : Result
        data class Failed(val message: String) : Result
    }

    suspend fun handle(session: TvSession, sharedText: String?): Result {
        val target = StremioShareParser.extractTarget(sharedText) ?: return Result.NotStremio
        return try {
            session.stremioOpen(target)
            Result.Opened(target)
        } catch (e: LinkException) {
            Result.Failed(
                when (e.code.name) {
                    "not_found" -> tr("Stremio ist auf dem Fernseher nicht installiert oder kennt den Titel nicht.", "Stremio is not installed on the TV or does not know this title.")
                    "unsupported" -> tr("Dieser Fernseher unterstützt Stremio noch nicht.", "This TV does not support Stremio yet.")
                    else -> tr("Der Titel konnte nicht an den Fernseher gesendet werden.", "The title could not be sent to the TV.")
                },
            )
        } catch (e: Exception) {
            Result.Failed(tr("Der Titel konnte nicht an den Fernseher gesendet werden.", "The title could not be sent to the TV."))
        }
    }
}
