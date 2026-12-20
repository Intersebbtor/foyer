package app.foyer.tv.channels

import android.content.Context
import android.content.Intent
import app.foyer.tv.core.ContentAvailability

/** Public helpers for the settings UI: explanation texts and the permission request. */
object ContentRowsInfo {
    const val PERMISSION = "android.permission.READ_TV_LISTINGS"
    const val ADB_GRANT_COMMAND = "adb shell pm grant app.foyer.tv android.permission.READ_TV_LISTINGS"

    const val TEXT_NO_PERMISSION =
        "Foyer darf die Inhalte anderer Apps (Vorschau-Kanäle und „Weiterschauen“) noch nicht lesen. " +
            "Wähle „Berechtigung anfragen“ und bestätige „Zulassen“. " +
            "Erscheint kein Dialog, öffne Einstellungen > Apps > Foyer > Berechtigungen und erlaube den Zugriff auf Fernseh-Listen. " +
            "Alternativ gib am Computer ein: $ADB_GRANT_COMMAND"

    const val TEXT_NOT_SUPPORTED =
        "Dieses Gerät stellt keine Vorschau-Kanäle bereit (kein Android-TV-Provider gefunden). " +
            "Foyer zeigt deshalb keine Inhalts-Zeilen an."

    const val TEXT_EMPTY =
        "Zugriff ist erlaubt, aber keine App hat bisher Inhalte veröffentlicht. " +
            "Öffne eine Streaming-App (z. B. YouTube) und starte ein Video, dann erscheinen die Zeilen hier."

    /** German explanation for the settings screen, or null if nothing needs explaining. */
    fun explanation(availability: ContentAvailability): String? = when (availability) {
        ContentAvailability.NO_PERMISSION -> TEXT_NO_PERMISSION
        ContentAvailability.NOT_SUPPORTED -> TEXT_NOT_SUPPORTED
        ContentAvailability.UNKNOWN, ContentAvailability.AVAILABLE -> null
    }

    fun isGranted(context: Context): Boolean =
        context.checkSelfPermission(PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Intent that shows the system permission dialog. Start it from any context. */
    fun requestPermissionIntent(context: Context): Intent =
        Intent(context, RequestListingsPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
