package app.foyer.companion.setup

import app.foyer.protocol.Versions
import java.io.File
import java.io.IOException

enum class SetupStep { CONNECT, INSTALL, PERMISSIONS, START, PAIR }

/** Why a setup step failed, for a plain explanation in the UI. */
class SetupException(val kind: Kind, detail: String = "") : IOException(detail) {
    enum class Kind { NOT_A_TV, TOO_OLD, OTHER_SIGNATURE, NO_SPACE, INSTALL_FAILED, NO_PAIRING }
}

/** Installs and configures Foyer on a TV over an open [adb] connection. Blocking. */
class TvInstaller(private val adb: AdbConnection) {

    /** Foyer needs an Android TV with Android 11 or newer. */
    fun checkDevice() {
        val features = adb.exec("pm list features")
        if (features.isNotBlank() && "android.software.leanback" !in features) throw SetupException(SetupException.Kind.NOT_A_TV)
        val sdk = adb.exec("getprop ro.build.version.sdk").trim().toIntOrNull()
        if (sdk != null && sdk < MIN_SDK) throw SetupException(SetupException.Kind.TOO_OLD, "sdk $sdk")
    }

    /** Version of Foyer on the TV, null if not installed. */
    fun installedVersion(): String? = parseVersionName(adb.exec("dumpsys package $PACKAGE"))

    /** Installs [apk] unless the TV already runs that version or a newer one. Existing settings stay. */
    fun install(apk: File, version: String, onProgress: (Float) -> Unit) {
        val installed = installedVersion()
        if (installed != null && !Versions.isNewer(version, installed)) return onProgress(1f)
        val size = apk.length()
        val result = apk.inputStream().use { input ->
            adb.exec("cmd package install -r -S $size", input, INSTALL_TIMEOUT_MS) { onProgress(it.toFloat() / size) }
        }
        if (!result.contains("Success")) throw SetupException(classifyInstallError(result), result.trim().take(300))
    }

    /**
     * What the user would otherwise switch on by hand on the TV. Other accessibility services stay on.
     * A refused permission does not stop the setup: Foyer asks for it later on the TV.
     */
    fun grantPermissions() {
        adb.exec("pm grant $PACKAGE android.permission.READ_TV_LISTINGS")
        adb.exec("cmd appops set $PACKAGE REQUEST_INSTALL_PACKAGES allow")
        val services = withService(adb.exec("settings get secure enabled_accessibility_services"))
        adb.exec("settings put secure enabled_accessibility_services '$services'")
        adb.exec("settings put secure accessibility_enabled 1")
    }

    fun start() {
        adb.exec("am broadcast --include-stopped-packages -n $RECEIVER -a $PACKAGE.setup.PREPARE")
        adb.exec("am start -n $PACKAGE/.home.HomeActivity")
    }

    /** Asks Foyer on the TV for a pairing link that only this phone can use. */
    fun pairingLink(phoneFingerprint: String): String {
        val reply = adb.exec("am broadcast --include-stopped-packages -n $RECEIVER -a $PACKAGE.setup.PAIR --es phone '$phoneFingerprint'")
        return parsePairingLink(reply) ?: throw SetupException(SetupException.Kind.NO_PAIRING, reply.trim().take(200))
    }

    companion object {
        const val PACKAGE = "app.foyer.tv"
        private const val MIN_SDK = 30
        private const val RECEIVER = "$PACKAGE/.SetupReceiver"
        private const val SERVICE = "$PACKAGE/$PACKAGE.system.FoyerAccessibilityService"
        private const val INSTALL_TIMEOUT_MS = 180_000

        internal fun parseVersionName(dump: String): String? =
            Regex("versionName=(\\S+)").find(dump)?.groupValues?.get(1)

        internal fun parsePairingLink(reply: String): String? =
            Regex("data=\"(foyer://pair\\?[^\"]+)\"").find(reply)?.groupValues?.get(1)

        /** Adds Foyer's service to the TV's list; both spellings of the component count as present. */
        internal fun withService(current: String): String {
            val list = current.trim().takeUnless { it == "null" }.orEmpty().split(':')
                .filter { SERVICE_NAME.matches(it) }
            val short = SERVICE.replace("/$PACKAGE.", "/.")
            return (list.filterNot { it == SERVICE || it == short } + SERVICE).joinToString(":")
        }

        /** Only well-formed component names go back into a shell command. */
        private val SERVICE_NAME = Regex("[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+")

        internal fun classifyInstallError(output: String): SetupException.Kind = when {
            "UPDATE_INCOMPATIBLE" in output || "SHARED_USER_INCOMPATIBLE" in output -> SetupException.Kind.OTHER_SIGNATURE
            "INSUFFICIENT_STORAGE" in output || "not enough space" in output -> SetupException.Kind.NO_SPACE
            "OLDER_SDK" in output -> SetupException.Kind.TOO_OLD
            else -> SetupException.Kind.INSTALL_FAILED
        }
    }
}
