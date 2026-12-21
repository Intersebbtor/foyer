package app.foyer.protocol

import app.foyer.protocol.model.AppFeed
import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.FileTarget
import app.foyer.protocol.model.InputFocus
import app.foyer.protocol.model.InstallStatus
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.ReceivedFile
import app.foyer.protocol.model.RemoteKey
import app.foyer.protocol.model.StremioInfo
import app.foyer.protocol.model.SystemInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Wire envelope, see docs/PROTOCOL.md §4. Body is decoded by [type]. */
@Serializable
data class Envelope(val id: Long, val type: String, val body: JsonElement = JsonObject(emptyMap()))

/** Message type names. Responses use the names listed in PROTOCOL.md. */
object MessageType {
    const val HELLO = "hello"
    const val HELLO_OK = "hello.ok"
    const val PAIR_REQUEST = "pair.request"
    const val PAIR_OK = "pair.ok"
    const val PING = "ping"
    const val PING_OK = "ping.ok"
    const val OK = "ok"
    const val ERROR = "error"
    const val CONFIG_GET = "config.get"
    const val CONFIG_SET = "config.set"
    const val CONFIG_OK = "config.ok"
    const val APPS_LIST = "apps.list"
    const val APPS_OK = "apps.ok"
    const val APPS_ICON = "apps.icon"
    const val APPS_ICON_OK = "apps.icon.ok"
    const val APPS_LAUNCH = "apps.launch"
    const val INPUT_TEXT = "input.text"
    const val INPUT_KEY = "input.key"
    const val INPUT_POINTER = "input.pointer"
    const val INPUT_TAP = "input.tap"
    const val INPUT_SCROLL = "input.scroll"
    const val FILE_OFFER = "file.offer"
    const val FILE_ACCEPT = "file.accept"
    const val FILE_DONE = "file.done"
    const val FILE_STORED = "file.stored"
    const val FILE_LIST = "file.list"
    const val FILE_LIST_OK = "file.list.ok"
    const val FILE_DELETE = "file.delete"
    const val FILE_INSTALL = "file.install"
    const val FILE_OPEN = "file.open"
    const val SYSTEM_INFO = "system.info"
    const val SYSTEM_INFO_OK = "system.info.ok"
    const val STREMIO_STATUS = "stremio.status"
    const val STREMIO_STATUS_OK = "stremio.status.ok"
    const val STREMIO_LOGIN = "stremio.login"
    const val STREMIO_LOGOUT = "stremio.logout"
    const val STREMIO_OPEN = "stremio.open"
    const val CONTENT_FEEDS = "content.feeds"
    const val CONTENT_FEEDS_OK = "content.feeds.ok"
    const val EVENT_INPUT_FOCUS = "event.input.focus"
    const val EVENT_CONFIG_CHANGED = "event.config.changed"
    const val EVENT_INSTALL_STATUS = "event.install.status"
}

@Serializable enum class ErrorCode { unsupported, conflict, not_found, checksum, denied, busy, internal }

@Serializable data class ErrorBody(val code: ErrorCode, val message: String = "")

@Serializable data class HelloBody(val protocolVersion: Int, val deviceName: String, val appVersion: String)
@Serializable data class HelloOkBody(val protocolVersion: Int, val tvName: String, val appVersion: String, val capabilities: List<String>)
@Serializable enum class PairMethod { qr, code }
@Serializable data class PairRequestBody(val deviceName: String, val method: PairMethod, val proof: String)
@Serializable data class PairOkBody(val tvName: String)
@Serializable data class ConfigBody(val config: LauncherConfig)
@Serializable data class AppsBody(val apps: List<AppInfo>)
@Serializable enum class ImageKind { banner, icon }
@Serializable data class AppsIconBody(val packageName: String, val kind: ImageKind)
@Serializable data class TransferBody(val transferId: Int, val size: Long)
@Serializable data class PackageBody(val packageName: String)
@Serializable enum class TextAction { set, submit }
@Serializable data class InputTextBody(val text: String, val action: TextAction)
@Serializable data class InputKeyBody(val key: RemoteKey)
@Serializable data class InputPointerBody(val dx: Float, val dy: Float)
@Serializable data class InputTapBody(val long: Boolean = false)
@Serializable data class FileOfferBody(val name: String, val size: Long, val mime: String, val sha256: String, val target: FileTarget)
@Serializable data class FileAcceptBody(val transferId: Int)
@Serializable data class FileDoneBody(val transferId: Int)
@Serializable data class FileStoredBody(val file: ReceivedFile)
@Serializable data class FileListBody(val files: List<ReceivedFile>)
@Serializable data class FileNameBody(val name: String)
/** [whenVisible]: do not cover what is playing, ask once Foyer is on screen. TVs before 1.1 ignore it. */
@Serializable data class FileInstallBody(val name: String, val whenVisible: Boolean = false)
@Serializable data class ContentFeedsBody(val feeds: List<AppFeed>)
@Serializable data class SystemInfoBody(val info: SystemInfo)
@Serializable data class ConfigChangedBody(val revision: Long)
@Serializable data class InputFocusBody(val focus: InputFocus)
@Serializable data class InstallStatusBody(val status: InstallStatus)
@Serializable data class StremioStatusBody(val info: StremioInfo)
@Serializable data class StremioLoginBody(val email: String, val password: String)
@Serializable data class StremioOpenBody(val target: String)
