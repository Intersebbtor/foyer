package app.foyer.companion.data

import app.foyer.protocol.tr

import app.foyer.protocol.ErrorCode
import app.foyer.protocol.LinkException
import java.io.FileNotFoundException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Turns any failure into a plain German sentence for the user. */
fun describeError(e: Throwable): String = when (e) {
    is LinkException -> when (e.code) {
        ErrorCode.conflict -> tr("Die Einstellungen am Fernseher haben sich geändert. Bitte erneut versuchen.", "The settings on the TV have changed. Please try again.")
        ErrorCode.denied -> tr("Der Fernseher lehnt dieses Handy ab. Bitte neu koppeln.", "The TV rejects this phone. Please pair again.")
        ErrorCode.busy -> tr("Der Fernseher ist gerade beschäftigt. Bitte gleich nochmal versuchen.", "The TV is busy right now. Please try again in a moment.")
        ErrorCode.checksum -> tr("Die Datei kam beschädigt an (Prüfsumme falsch). Bitte erneut senden.", "The file arrived damaged (wrong checksum). Please send it again.")
        ErrorCode.not_found -> tr("Das gibt es am Fernseher nicht mehr.", "This no longer exists on the TV.")
        ErrorCode.unsupported -> tr("Der Fernseher kennt diese Funktion nicht. Foyer TV aktualisieren?", "The TV does not know this feature. Update Foyer TV?")
        ErrorCode.internal -> e.message?.takeIf { it.isNotBlank() }?.let { tr("Fehler am Fernseher: $it", "Error on the TV: $it") }
            ?: tr("Am Fernseher ist ein Fehler aufgetreten.", "An error occurred on the TV.")
    }
    is SocketTimeoutException, is ConnectException, is NoRouteToHostException, is UnknownHostException ->
        tr("Fernseher nicht erreichbar. Sind Handy und Fernseher im selben WLAN und ist der Fernseher an?", "TV not reachable. Are phone and TV on the same Wi-Fi, and is the TV on?")
    is SSLException -> tr("Sichere Verbindung fehlgeschlagen. Das Zertifikat des Fernsehers passt nicht. Bitte neu koppeln.", "Secure connection failed. The TV's certificate does not match. Please pair again.")
    is FileNotFoundException -> tr("Die Datei konnte nicht gelesen werden.", "The file could not be read.")
    is java.io.IOException -> tr("Verbindung unterbrochen. Sind Handy und Fernseher im selben WLAN?", "Connection lost. Are phone and TV on the same Wi-Fi?")
    else -> e.message?.takeIf { it.isNotBlank() } ?: tr("Unbekannter Fehler.", "Unknown error.")
}

/** True if retrying the connection cannot help and the user has to pair again. */
fun needsRepairing(e: Throwable): Boolean =
    (e is LinkException && e.code == ErrorCode.denied) || e is SSLException
