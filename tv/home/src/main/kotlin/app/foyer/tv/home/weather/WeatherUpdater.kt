package app.foyer.tv.home.weather

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Decides when to fetch and what may be shown. No Android, so it can be tested.
 * [now] must keep counting in deep sleep, because the coroutine timers do not.
 */
class WeatherUpdater(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val fetch: (WeatherSettings) -> CurrentWeather?,
) {
    private val _current = MutableStateFlow<CurrentWeather?>(null)
    val current: StateFlow<CurrentWeather?> = _current

    /** Guards the fields below and every write to [_current]. */
    private val lock = Any()
    private var job: Job? = null
    private var active: WeatherSettings? = null
    private var lastOk: Long? = null

    /** Ends the wait of the loop early. */
    private val nudge = Channel<Unit>(Channel.CONFLATED)

    /** Call on every config change. Starts, restarts or stops the loop. */
    fun configure(settings: WeatherSettings?) = synchronized(lock) {
        if (settings == active) return@synchronized
        active = settings
        job?.cancel()
        _current.value = null
        lastOk = null
        job = settings?.let { scope.launch { run(it) } }
    }

    /** The network came up or the TV woke up: hide an old reading now, and fetch if one is due. */
    fun refreshIfDue() {
        hideIfStale()
        nudge.trySend(Unit)
    }

    private suspend fun run(s: WeatherSettings) {
        while (true) { // ends by cancellation while waiting
            hideIfStale()
            var wait = untilRefresh()
            if (wait <= 0) {
                val reading = fetch(s)
                val context = currentCoroutineContext()
                synchronized(lock) {
                    // fetch() cannot be cancelled: a late answer must not bring back weather that was switched off.
                    if (reading != null && context.isActive) {
                        _current.value = reading
                        lastOk = now()
                    }
                }
                wait = if (reading != null) REFRESH_MS else RETRY_MS
            }
            withTimeoutOrNull(wait) { nudge.receive() }
        }
    }

    private fun untilRefresh(): Long = synchronized(lock) { lastOk?.let { it + REFRESH_MS - now() } ?: 0 }

    private fun hideIfStale() = synchronized(lock) {
        val last = lastOk
        if (last != null && now() - last > STALE_MS) _current.value = null
    }

    companion object {
        const val REFRESH_MS = 30L * 60 * 1000
        const val RETRY_MS = 5L * 60 * 1000
        /** Older than this, a reading is hidden rather than shown as if it were current. */
        const val STALE_MS = 3L * 60 * 60 * 1000
    }
}
