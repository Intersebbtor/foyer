package app.foyer.tv.home.weather

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WeatherUpdaterTest {
    private val berlin = WeatherSettings(52.52, 13.4, false)
    private val rome = WeatherSettings(41.9, 12.5, false)
    private val sunny = CurrentWeather(20, 0, true)
    private val rainy = CurrentWeather(4, 61, true)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetches = LinkedBlockingQueue<WeatherSettings>()
    @Volatile private var clock = 0L
    @Volatile private var answer: (WeatherSettings) -> CurrentWeather? = { null }
    private val updater = WeatherUpdater(scope, { clock }) { s -> fetches.add(s); answer(s) }

    @AfterTest
    fun stop() = scope.cancel()

    private fun awaitFetch() = assertNotNull(fetches.poll(5, TimeUnit.SECONDS), "no fetch")
    private fun assertNoFetch() = assertNull(fetches.poll(300, TimeUnit.MILLISECONDS))
    private fun awaitShown(w: CurrentWeather) = runBlocking { withTimeout(5_000) { updater.current.first { it == w } } }

    @Test
    fun fetchesAgainAsSoonAsTheNetworkIsBack() {
        updater.configure(berlin)
        awaitFetch()
        assertNoFetch()
        answer = { sunny }
        updater.refreshIfDue()
        awaitShown(sunny)
    }

    @Test
    fun freshReadingIsNotFetchedAgain() {
        answer = { sunny }
        updater.configure(berlin)
        awaitShown(sunny)
        awaitFetch()
        clock += WeatherUpdater.REFRESH_MS / 2
        updater.refreshIfDue()
        assertNoFetch()
        assertEquals(sunny, updater.current.value)
    }

    @Test
    fun wakingUpHidesAnOldReadingAtOnceAndRefreshes() {
        answer = { sunny }
        updater.configure(berlin)
        awaitShown(sunny)
        val network = CountDownLatch(1)
        answer = { network.await(); rainy }
        clock += WeatherUpdater.STALE_MS + 1
        updater.refreshIfDue()
        assertNull(updater.current.value)
        network.countDown()
        awaitShown(rainy)
    }

    @Test
    fun lateAnswerAfterSwitchingOffStaysHidden() {
        val network = CountDownLatch(1)
        answer = { network.await(); sunny }
        updater.configure(berlin)
        awaitFetch()
        updater.configure(null)
        network.countDown()
        Thread.sleep(300)
        assertNull(updater.current.value)
    }

    @Test
    fun lateAnswerForTheOldPlaceIsDropped() {
        val network = CountDownLatch(1)
        answer = { if (it == berlin) { network.await(); sunny } else rainy }
        updater.configure(berlin)
        awaitFetch()
        updater.configure(rome)
        awaitShown(rainy)
        network.countDown()
        Thread.sleep(300)
        assertEquals(rainy, updater.current.value)
    }
}
