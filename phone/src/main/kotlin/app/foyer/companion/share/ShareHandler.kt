package app.foyer.companion.share

import app.foyer.companion.stremio.StremioShareParser
import app.foyer.protocol.LinkException
import app.foyer.protocol.TvSession
import app.foyer.protocol.tr

/** What "Share -> Foyer" text contains. */
sealed interface SharedTarget {
    /** IMDb or Stremio title, opens in Stremio on the TV. */
    data class Stremio(val target: String) : SharedTarget

    /** Any other web link, opens in the TV app that handles it. */
    data class Web(val url: String) : SharedTarget

    companion object {
        private val webLink = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)

        fun of(sharedText: String?): SharedTarget? {
            StremioShareParser.extractTarget(sharedText)?.let { return Stremio(it) }
            val url = webLink.find(sharedText.orEmpty())?.value?.trimEnd('.', ',', ')', ';', '!') ?: return null
            return if (url.length <= 2048) Web(url) else null
        }
    }
}

/** Sends [target] to the TV and returns the sentence to show on the phone. */
suspend fun openOnTv(session: TvSession, target: SharedTarget): String = try {
    when (target) {
        is SharedTarget.Stremio -> session.stremioOpen(target.target)
        is SharedTarget.Web -> session.openLink(target.url)
    }
    tr("Auf dem Fernseher geöffnet.", "Opened on the TV.")
} catch (e: LinkException) {
    when (e.code.name) {
        "not_found" -> when (target) {
            is SharedTarget.Stremio -> tr("Stremio ist auf dem Fernseher nicht installiert.", "Stremio is not installed on the TV.")
            is SharedTarget.Web -> tr("Keine App auf dem Fernseher öffnet diesen Link.", "No app on the TV opens this link.")
        }
        "unsupported" -> tr("Der Fernseher kann das noch nicht. Aktualisiere Foyer auf dem Fernseher.", "The TV cannot do this yet. Update Foyer on the TV.")
        else -> failed()
    }
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    failed()
}

private fun failed() = tr("Der Link kam nicht am Fernseher an.", "The link did not reach the TV.")
