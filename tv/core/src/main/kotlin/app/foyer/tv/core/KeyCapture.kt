package app.foyer.tv.core

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Learning a key in the settings. While [active], Foyer's accessibility service takes the next bindable key
 * before the system does (so Netflix & co. do not open) and reports it on [captured].
 */
object KeyCapture {
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active
    private val _captured = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val captured: SharedFlow<Int> = _captured

    fun start() { _active.value = true }
    fun stop() { _active.value = false }
    fun report(keyCode: Int) { _captured.tryEmit(keyCode) }
}
