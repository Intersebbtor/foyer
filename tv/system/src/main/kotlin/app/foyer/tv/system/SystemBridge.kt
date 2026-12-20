package app.foyer.tv.system

import app.foyer.protocol.model.InputFocus
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Process-wide link between the system-bound accessibility service and the graph implementations. */
internal object SystemBridge {
    private val _service = MutableStateFlow<FoyerAccessibilityService?>(null)
    val service: StateFlow<FoyerAccessibilityService?> = _service

    val focusEvents = MutableSharedFlow<InputFocus>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    fun attach(s: FoyerAccessibilityService) { _service.value = s }
    fun detach(s: FoyerAccessibilityService) { if (_service.value === s) _service.value = null }
}
