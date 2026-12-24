package com.ryderdavid.pilauncher.tiles

import dev.omalauncher.widgets.lang.Builtins
import dev.omalauncher.widgets.lang.Compiler
import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.SourceKind
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.TRUE
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.num
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.OffsetDateTime
import java.time.ZoneId

/** The sky from real answers about the middle of Denver, cut short. */
class SkyTest {
    private fun file(name: String) = File("src/test/resources/noaa/$name.json").readText()
    private operator fun Value?.get(name: String): Value = Builtins.member(this ?: Null, name)
    private operator fun Value.get(i: Int): Value = Builtins.index(this, Num(i.toDouble()))
    private val first = Json.parse(file("hourly"))["properties"]["periods"][0]
    private val now = OffsetDateTime.parse(first["startTime"].toString()).toEpochSecond() + 1500.0
    private val links = Noaa.links(file("point"), true)!!
    private val open get() = Sky.of(Json.parse(file("openmeteo")), now, true)
    private fun noaa(at: Double = now, observed: String? = file("observed"), daily: String? = file("daily"), rest: Map<String, Value>? = open, alerts: String? = """{"features": []}""") = Noaa.of(file("hourly"), daily, file("grid"), observed, alerts, links.zone, rest, at, true)

    @Test fun `NOAA goes first and the rest fills in`() {
        val sky = Obj(noaa()!!)
        assertEquals("NOAA", sky["from"].toString())
        val seen = Json.parse(file("observed"))["properties"]
        assertEquals("the station's own thermometer", seen["temperature"]["value"].num()!! * 9 / 5 + 32, sky["now"]["temp"].num()!!, .01)
        assertEquals(seen["stationName"], sky["now"]["station"])
        assertTrue("only Open-Meteo has the sun's strength", sky["now"]["uv"] != Null)
        assertEquals(first["temperature"], sky["hours"][0]["temp"])
        assertEquals(first["shortForecast"], sky["hours"][0]["words"])
        assertTrue("cloud comes from the grid", sky["hours"][0]["cloud"] != Null)
        val day = sky["days"][0]
        assertEquals("the sun and NOAA's forecast are about the same day", listOf(true, true, true), listOf("sunrise", "words", "details").map { day[it] != Null })
        assertEquals("midnight there", 0, java.time.Instant.ofEpochSecond(day["at"].num()!!.toLong()).atZone(ZoneId.of("America/Denver")).hour)
        assertTrue(sky["moon"]["name"] != Null)
        assertEquals("no warnings is not the same as not knowing", listOf(Lst(emptyList()), Null), listOf(sky["alerts"], Obj(noaa(alerts = null)!!)["alerts"]))
        val times = (sky["hours"] as Lst).items.map { it["at"].num()!! }
        assertEquals("every hour once, in order", times.distinct().sorted(), times)
    }

    @Test fun `without Open-Meteo or a station`() {
        val alone = Obj(noaa(rest = null, observed = null)!!)
        assertEquals(first["temperature"], alone["now"]["temp"])
        assertEquals("what nobody told is unknown", Null, alone["days"][0]["sunrise"])
        val late = Obj(noaa(at = now + 5 * 3600)!!)
        assertEquals("an observation from hours ago is not now", Null, late["now"]["station"])
        assertNull("nothing left of an old forecast", noaa(at = now + 90 * 3600))
        assertEquals("days without the daily forecast", (open!!.getValue("days") as Lst).items, (Obj(noaa(daily = "")!!)["days"] as Lst).items)
    }

    @Test fun `warnings`() {
        val one = Obj(noaa(alerts = """{"features": [{"properties": {"event": "Winter Storm Warning", "severity": "Severe", "headline": "Until noon", "onset": "2026-12-23T18:00:00-07:00", "ends": "2026-12-24T12:00:00-07:00", "description": "Heavy snow."}}]}""")!!)["alerts"][0]
        assertEquals(listOf("Winter Storm Warning", "severe", "Heavy snow."), listOf("name", "severity", "words").map { one[it].toString() })
        assertEquals(OffsetDateTime.parse("2026-12-24T12:00:00-07:00").toEpochSecond().toDouble(), one["until"].num()!!, .0)
    }

    @Test fun `when it is really dark`() {
        // NOAA's own times for the middle of Denver on 22 December 2026.
        fun at(time: String) = OffsetDateTime.parse(time).toEpochSecond().toDouble()
        fun day(sunrise: Double, sunset: Double, lat: Double) = Obj(Sky.withDark(mapOf("days" to Lst(listOf(Obj(mapOf("sunrise" to Num(sunrise), "sunset" to Num(sunset)))))), lat))["days"][0]
        val denver = day(at("2026-12-22T07:17:58-07:00"), at("2026-12-22T16:39:21-07:00"), 39.74)
        assertEquals(at("2026-12-22T18:16:28-07:00"), denver["dark"].num()!!, 90.0)
        assertEquals(at("2026-12-22T05:40:51-07:00"), denver["light"].num()!!, 90.0)
        assertEquals("never dark in a northern summer", Null, day(at("2026-06-21T04:43:00+01:00"), at("2026-06-21T21:21:00+01:00"), 55.0)["dark"])
        assertEquals("unknown stays unknown", Null, Obj(Sky.withDark(mapOf("days" to Lst(listOf(Obj(mapOf("high" to Num(3.0)))))), 39.74))["days"][0]["dark"])
    }

    @Test fun `addresses`() {
        assertEquals("NOAA refuses zeros at the end", "https://api.weather.gov/points/39.7,-105", Noaa.pointAddress(39.7, -105.0))
        assertEquals("https://api.weather.gov/stations/${Json.parse(file("stations"))["features"][0]["properties"]["stationIdentifier"]}/observations/latest", Noaa.stationAddress(file("stations")))
        assertTrue(listOf(39.74 to -104.99, 61.2 to -149.9, 21.3 to -157.9, 18.4 to -66.1, 13.5 to 144.8).all { (lat, lon) -> Noaa.mayCover(lat, lon) })
        assertFalse(listOf(52.5 to 13.4, -33.9 to 151.2, 35.7 to 139.7).any { (lat, lon) -> Noaa.mayCover(lat, lon) })
        assertNull(Noaa.links("""{"status": 404}""", true)); assertNull(Noaa.links("", true))
    }

    @Test fun `words and pictures`() {
        assertEquals(listOf("clear", "clear", "cloud", "cloud", "cloud", "storm", "snow", "rain", "fog", "snow"), listOf("Sunny", "Mostly Clear", "Partly Cloudy", "Mostly Cloudy", "Partly Sunny", "Chance Showers And Thunderstorms", "Slight Chance Light Snow", "Rain Showers Likely", "Patchy Fog", "Chance Freezing Rain").map(Noaa::kind))
        assertNull(Sky.words(4)); assertNull(Sky.of(Str("oops"), now, true)); assertNotNull(open)
    }

    @Test fun `the sky tile shows either`() {
        for (sky in listOf(noaa()!!, open!!)) {
            val tile = Tile(Compiler.compile(File("../app/src/main/assets/tiles/sky.tile").readText()))
            tile.put(tile.program.sources.first { it.kind == SourceKind.CLOCK }, Obj(mapOf("time" to Num(now))))
            tile.put(tile.program.sources.first { it.kind == SourceKind.SKY }, Obj(mapOf("allowed" to TRUE, "there" to TRUE, "at" to Num(now)) + sky))
            val says = tile.work(Place(340.0, 300.0, "large", emptyMap())).says!!
            assertTrue(says, Regex(".+, -?\\d+ degrees, high -?\\d+, low -?\\d+").matches(says))
        }
    }
}
