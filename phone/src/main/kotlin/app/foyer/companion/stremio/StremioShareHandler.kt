package app.foyer.companion.stremio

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
                    "not_found" -> "Stremio ist auf dem Fernseher nicht installiert oder kennt den Titel nicht."
                    "unsupported" -> "Dieser Fernseher unterstützt Stremio noch nicht."
                    else -> "Der Titel konnte nicht an den Fernseher gesendet werden."
                },
            )
        } catch (e: Exception) {
            Result.Failed("Der Titel konnte nicht an den Fernseher gesendet werden.")
        }
    }
}
