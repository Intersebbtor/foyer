package app.foyer.tv.channels

import app.foyer.protocol.tr

import android.content.Context
import android.content.Intent
import app.foyer.tv.core.ContentAvailability

/** Public helpers for the settings UI: explanation texts and the permission request. */
object ContentRowsInfo {
    const val PERMISSION = "android.permission.READ_TV_LISTINGS"
    const val ADB_GRANT_COMMAND = "adb shell pm grant app.foyer.tv android.permission.READ_TV_LISTINGS"

    val TEXT_NO_PERMISSION: String get() =
        tr("Foyer darf die Inhalte anderer Apps (Vorschau-Kanäle und „Weiterschauen“) noch nicht lesen. ", "Foyer may not read other apps' content (preview channels and \"continue watching\") yet. ") +
            tr("Wähle „Berechtigung anfragen“ und bestätige „Zulassen“. ", "Choose \"Request permission\" and confirm \"Allow\". ") +
            tr("Erscheint kein Dialog, öffne Einstellungen > Apps > Foyer > Berechtigungen und erlaube den Zugriff auf Fernseh-Listen. ", "If no dialog appears, open Settings > Apps > Foyer > Permissions and allow access to TV listings. ") +
            tr("Alternativ gib am Computer ein: $ADB_GRANT_COMMAND", "Or run on a computer: $ADB_GRANT_COMMAND")

    val TEXT_NOT_SUPPORTED: String get() =
        tr("Dieses Gerät stellt keine Vorschau-Kanäle bereit (kein Android-TV-Provider gefunden). ", "This device offers no preview channels (no Android TV provider found). ") +
            tr("Foyer zeigt deshalb keine Inhalts-Zeilen an.", "So Foyer shows no content rows.")

    val TEXT_EMPTY: String get() =
        tr("Zugriff ist erlaubt, aber keine App hat bisher Inhalte veröffentlicht. ", "Access is allowed, but no app has published content yet. ") +
            tr("Öffne eine Streaming-App (z. B. YouTube) und starte ein Video, dann erscheinen die Zeilen hier.", "Open a streaming app (e.g. YouTube) and start a video, then the rows appear here.")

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
