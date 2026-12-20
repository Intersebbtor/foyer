package app.foyer.tv.system

import app.foyer.protocol.model.InputFocus
import app.foyer.protocol.model.RemoteKey
import app.foyer.tv.core.RemoteInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** [RemoteInput] backed by [FoyerAccessibilityService]. Every call is a no-op while the service is off. */
internal class RemoteInputImpl : RemoteInput {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val available: StateFlow<Boolean> =
        SystemBridge.service.map { it != null }.stateIn(scope, SharingStarted.Eagerly, SystemBridge.service.value != null)

    override val focus: SharedFlow<InputFocus> = SystemBridge.focusEvents

    private inline fun withService(block: FoyerAccessibilityService.() -> Unit) {
        SystemBridge.service.value?.block()
    }

    override fun setText(text: String) = withService { setText(text) }
    override fun submit() = withService { submit() }
    override fun key(key: RemoteKey) = withService { key(key) }
    override fun movePointer(dx: Float, dy: Float) = withService { movePointer(dx, dy) }
    override fun tap(long: Boolean) = withService { tap(long) }
    override fun scroll(dx: Float, dy: Float) = withService { scroll(dx, dy) }
}
