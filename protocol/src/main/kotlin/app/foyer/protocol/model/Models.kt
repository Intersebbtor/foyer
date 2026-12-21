package app.foyer.protocol.model

import kotlinx.serialization.Serializable

@Serializable
data class AppInfo(
    val packageName: String,
    val label: String,
    /** Has a LEANBACK_LAUNCHER activity. */
    val isTvApp: Boolean,
    val isSystem: Boolean,
    val hidden: Boolean,
    val hasBanner: Boolean,
)

@Serializable
data class ReceivedFile(
    val name: String,
    val size: Long,
    val mime: String,
    val sha256: String,
    val receivedAtEpochMs: Long,
    val isApk: Boolean,
)

@Serializable
enum class FileTarget { INBOX, WALLPAPER }

@Serializable
enum class RemoteKey {
    BACK, HOME, DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT, DPAD_CENTER,
    PLAY_PAUSE, VOLUME_UP, VOLUME_DOWN, MUTE, RECENTS, SETTINGS,
}

@Serializable
data class InputFocus(
    val editable: Boolean,
    val text: String = "",
    val hint: String = "",
    /** Android InputType flags of the focused field, 0 if unknown. */
    val inputType: Int = 0,
)

@Serializable
enum class InstallState { PENDING, SUCCESS, FAILURE }

@Serializable
data class InstallStatus(
    val name: String,
    val state: InstallState,
    val message: String = "",
    /** With FAILURE: the user said no on the TV, nothing is broken. */
    val cancelled: Boolean = false,
)

@Serializable
data class SystemInfo(
    val model: String,
    val androidVersion: String,
    val freeBytes: Long,
    val accessibilityEnabled: Boolean,
    val canInstallApks: Boolean,
)

@Serializable
data class StremioInfo(
    val installed: Boolean,
    val accountLinked: Boolean,
    val accountEmail: String? = null,
    /** German error text of the last API call, null if fine. */
    val lastError: String? = null,
)
