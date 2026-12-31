package app.foyer.tv.home.weather

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WeatherParserTest {
    @Test
    fun parsesCurrentReading() {
        val body = """{"latitude":52.52,"current":{"time":"2026-12-21T10:00","interval":900,"temperature_2m":4.6,"weather_code":3,"is_day":1}}"""
        assertEquals(CurrentWeather(5, 3, true), WeatherParser.parseCurrent(body))
    }

    @Test
    fun nightAndNegative() {
        val body = """{"current":{"temperature_2m":-2.4,"weather_code":0,"is_day":0}}"""
        val w = WeatherParser.parseCurrent(body)!!
        assertEquals(-2, w.temperature)
        assertFalse(w.isDay)
        assertEquals("🌙", WeatherParser.symbol(w.code, w.isDay))
    }

    @Test
    fun rejectsBrokenInput() {
        assertNull(WeatherParser.parseCurrent("not json"))
        assertNull(WeatherParser.parseCurrent("""{"current":{"weather_code":3}}"""))
        assertNull(WeatherParser.parseCurrent("""{"error":true,"reason":"bad"}"""))
    }

    @Test
    fun parsesPlaces() {
        val body = """{"results":[
            {"name":"Berlin","latitude":52.52,"longitude":13.41,"country":"Germany","admin1":"Land Berlin"},
            {"name":"Berlin","latitude":44.47,"longitude":-71.18,"country":"United States","admin1":"New Hampshire"},
            {"name":"Broken","latitude":999,"longitude":0}
        ]}"""
        val places = WeatherParser.parsePlaces(body)
        assertEquals(2, places.size)
        assertEquals("Berlin, New Hampshire, United States", places[1].label)
        assertTrue(WeatherParser.parsePlaces("""{"generationtime_ms":0.1}""").isEmpty())
    }

    @Test
    fun urlsStayOnAllowedHosts() {
        val forecast = WeatherParser.forecastUrl(52.5212, 13.4049, fahrenheit = true)
        assertTrue(forecast.contains("latitude=52.52&longitude=13.40"))
        assertTrue(forecast.endsWith("temperature_unit=fahrenheit"))
        assertTrue(WeatherParser.isAllowedUrl(forecast))
        assertTrue(WeatherParser.isAllowedUrl(WeatherParser.searchUrl("São Paulo", "en")!!))
        assertNull(WeatherParser.searchUrl("   ", "en"))
        assertFalse(WeatherParser.isAllowedUrl("http://api.open-meteo.com/v1/forecast"))
        assertFalse(WeatherParser.isAllowedUrl("https://evil.example/api.open-meteo.com"))
    }
}
