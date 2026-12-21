package app.foyer.tv.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A newer Foyer that lies ready on this TV. */
data class UpdateOffer(
    val version: String,
    /** The new version declares the running one as too old: no "later". */
    val required: Boolean = false,
    /** The home screen should ask now. False after "later", until the TV was switched off and on again. */
    val ask: Boolean = true,
    /** Android's own dialog is on its way or open. */
    val running: Boolean = false,
    val error: String? = null,
) {
    /** A failed install always opens the way back, so a broken update never locks anybody out. */
    val canPostpone: Boolean get() = !required || error != null

    fun later() = if (canPostpone) copy(ask = false, running = false) else this
    fun started() = copy(running = true, error = null)

    /** The user said no in Android's dialog or left it. */
    fun cancelled() = copy(running = false, ask = required)
    fun failed(message: String) = copy(running = false, ask = true, error = message)

    /** The TV was switched off: the next use may ask again. */
    fun nextUse() = copy(ask = true, running = false, error = null)
}

/** Updates of Foyer itself: sent by the phone, or fetched from GitHub if no phone is paired. */
interface SelfUpdate {
    val offer: StateFlow<UpdateOffer?>

    /** Look for updates on GitHub while no phone is paired. */
    val checksGithub: StateFlow<Boolean>
    fun setChecksGithub(on: Boolean)
    fun installNow()
    fun later()
}

object NoSelfUpdate : SelfUpdate {
    override val offer: StateFlow<UpdateOffer?> = MutableStateFlow(null)
    override val checksGithub: StateFlow<Boolean> = MutableStateFlow(false)
    override fun setChecksGithub(on: Boolean) {}
    override fun installNow() {}
    override fun later() {}
}
