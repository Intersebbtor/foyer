package app.foyer.companion.data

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
        ErrorCode.conflict -> "Die Einstellungen am Fernseher haben sich geändert. Bitte erneut versuchen."
        ErrorCode.denied -> "Der Fernseher lehnt dieses Handy ab. Bitte neu koppeln."
        ErrorCode.busy -> "Der Fernseher ist gerade beschäftigt. Bitte gleich nochmal versuchen."
        ErrorCode.checksum -> "Die Datei kam beschädigt an (Prüfsumme falsch). Bitte erneut senden."
        ErrorCode.not_found -> "Das gibt es am Fernseher nicht mehr."
        ErrorCode.unsupported -> "Der Fernseher kennt diese Funktion nicht. Foyer TV aktualisieren?"
        ErrorCode.internal -> e.message?.takeIf { it.isNotBlank() }?.let { "Fehler am Fernseher: $it" }
            ?: "Am Fernseher ist ein Fehler aufgetreten."
    }
    is SocketTimeoutException, is ConnectException, is NoRouteToHostException, is UnknownHostException ->
        "Fernseher nicht erreichbar. Sind Handy und Fernseher im selben WLAN und ist der Fernseher an?"
    is SSLException -> "Sichere Verbindung fehlgeschlagen. Das Zertifikat des Fernsehers passt nicht. Bitte neu koppeln."
    is FileNotFoundException -> "Die Datei konnte nicht gelesen werden."
    is java.io.IOException -> "Verbindung unterbrochen. Sind Handy und Fernseher im selben WLAN?"
    else -> e.message?.takeIf { it.isNotBlank() } ?: "Unbekannter Fehler."
}

/** True if retrying the connection cannot help and the user has to pair again. */
fun needsRepairing(e: Throwable): Boolean =
    (e is LinkException && e.code == ErrorCode.denied) || e is SSLException
