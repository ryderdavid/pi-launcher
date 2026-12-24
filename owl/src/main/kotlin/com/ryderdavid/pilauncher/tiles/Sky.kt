package com.ryderdavid.pilauncher.tiles

import dev.omalauncher.widgets.lang.FALSE
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.TRUE
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool
import dev.omalauncher.widgets.lang.num
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/** The sky as `pi.sky` gives it, here from Open-Meteo's answer. In the United States [Noaa] goes first. What isn't known is null, never zero. */
object Sky {
    private val NOW = mapOf("temp" to "temperature_2m", "feels" to "apparent_temperature", "humidity" to "relative_humidity_2m", "dew" to "dew_point_2m", "rain" to "precipitation", "cloud" to "cloud_cover", "pressure" to "pressure_msl", "wind" to "wind_speed_10m", "gusts" to "wind_gusts_10m", "windFrom" to "wind_direction_10m", "visibility" to "visibility", "uv" to "uv_index")
    private val HOUR = mapOf("at" to "time", "temp" to "temperature_2m", "chance" to "precipitation_probability", "rain" to "precipitation", "cloud" to "cloud_cover", "dew" to "dew_point_2m", "wind" to "wind_speed_10m", "visibility" to "visibility")
    private val DAY = mapOf("at" to "time", "high" to "temperature_2m_max", "low" to "temperature_2m_min", "rain" to "precipitation_sum", "chance" to "precipitation_probability_max", "uv" to "uv_index_max", "sunrise" to "sunrise", "sunset" to "sunset", "moonrise" to "moonrise", "moonset" to "moonset")

    /** Without a key, so it works for anyone and with the Mac off. */
    fun address(lat: Double, lon: Double, american: Boolean): String = "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f".format(java.util.Locale.ROOT, lat, lon) + "&timeformat=unixtime&timezone=auto&forecast_days=7" +
        (if (american) "&temperature_unit=fahrenheit&wind_speed_unit=mph&precipitation_unit=inch" else "") + "&current=${NOW.values.joinToString(",")},weather_code,is_day&hourly=${HOUR.values.drop(1).joinToString(",")},weather_code,is_day&daily=${DAY.values.drop(1).joinToString(",")},weather_code,moon_phase"

    /** Null when it isn't an answer about the sky. What is over by [now], in seconds, is left out. */
    fun of(answer: Value, now: Double, american: Boolean): Map<String, Value>? {
        val said = answer as? Obj ?: return null
        val current = said.fields["current"] as? Obj ?: return null
        val hours = rows(said.fields["hourly"], HOUR) { sky(it("weather_code")) + ("night" to night(it("is_day"))) }.filter { ((it as Obj).fields["at"]?.num() ?: 0.0) > now - 3600 }
        val days = rows(said.fields["daily"], DAY) { sky(it("weather_code")) }.filter { ((it as Obj).fields["at"]?.num() ?: 0.0) > now - 86_400 }
        return mapOf(
            "from" to Str("Open-Meteo"), "units" to units(american), "now" to Obj(NOW.mapValues { current.fields[it.value] ?: Null } + sky(current.fields["weather_code"] ?: Null) + ("night" to night(current.fields["is_day"] ?: Null))),
            "hours" to Lst(hours), "days" to Lst(days), "moon" to moon(((said.fields["daily"] as? Obj)?.fields?.get("moon_phase") as? Lst)?.items?.firstOrNull()?.num()),
            // Only NOAA has warnings.
            "alerts" to Null,
        )
    }

    internal fun units(american: Boolean) = Obj(if (american) mapOf("temp" to Str("°F"), "wind" to Str("mph"), "rain" to Str("in"), "distance" to Str("ft")) else mapOf("temp" to Str("°C"), "wind" to Str("km/h"), "rain" to Str("mm"), "distance" to Str("m")))

    /** Open-Meteo sends a list for each field. A tile wants one thing for each hour. */
    private fun rows(from: Value?, names: Map<String, String>, more: ((String) -> Value) -> Map<String, Value>): List<Value> {
        val lists = (from as? Obj)?.fields.orEmpty().mapValues { (it.value as? Lst)?.items.orEmpty() }
        return (0 until (lists["time"]?.size ?: 0)).map { i ->
            fun get(name: String): Value = lists[name]?.getOrNull(i) ?: Null
            Obj(names.mapValues { get(it.value) } + more { get(it) })
        }
    }
    private fun night(day: Value): Value = day.num()?.let { bool(it == 0.0) } ?: Null
    private fun sky(code: Value): Map<String, Value> = (code.num()?.toInt()?.let(::words)).let { mapOf("words" to (it?.first?.let(::Str) ?: Null), "kind" to (it?.second?.let(::Str) ?: Null)) }

    /**
     * Adds to each day when it is really dark: `dark` in the evening and `light` in the morning, with the sun 18 degrees down. Null when that
     * isn't known, or when it never gets that dark. Worked out from the sunset and sunrise there are, so it is right to a minute or two.
     */
    fun withDark(sky: Map<String, Value>, lat: Double): Map<String, Value> = sky + ("days" to Lst((sky["days"] as? Lst)?.items.orEmpty().map { day ->
        val fields = (day as? Obj)?.fields ?: return@map day
        val sunset = fields["sunset"]?.num(); val sunrise = fields["sunrise"]?.num()
        val gap = (sunset ?: sunrise)?.let { twilight(it, lat) }
        Obj(fields + mapOf("dark" to (if (gap != null && sunset != null) Num(sunset + gap) else Null), "light" to (if (gap != null && sunrise != null) Num(sunrise - gap) else Null)))
    }))
    /** Seconds between the sun at the horizon and 18 degrees under it. */
    private fun twilight(at: Double, lat: Double): Double? {
        val n = at / 86_400 - 10_957.5
        val g = Math.toRadians(357.528 + .9856003 * n)
        val long = Math.toRadians(280.46 + .9856474 * n + 1.915 * kotlin.math.sin(g) + .02 * kotlin.math.sin(2 * g))
        val tilt = kotlin.math.asin(kotlin.math.sin(Math.toRadians(23.439)) * kotlin.math.sin(long)); val here = Math.toRadians(lat)
        fun turn(height: Double): Double? = ((kotlin.math.sin(Math.toRadians(height)) - kotlin.math.sin(here) * kotlin.math.sin(tilt)) / (cos(here) * cos(tilt))).takeIf { it in -1.0..1.0 }?.let { Math.toDegrees(kotlin.math.acos(it)) }
        return (turn(-18.0) ?: return null) .minus(turn(-.833) ?: return null) * 240
    }

    /** The weather by its number from the World Meteorological Organization, and which of six pictures it belongs to. */
    fun words(code: Int): Pair<String, String>? = when (code) {
        0 -> "Clear" to "clear"; 1 -> "Mostly clear" to "clear"; 2 -> "Some cloud" to "cloud"; 3 -> "Cloudy" to "cloud"; 45, 48 -> "Fog" to "fog"
        51, 53, 55 -> "Drizzle" to "rain"; 56, 57 -> "Freezing drizzle" to "rain"; 61 -> "Light rain" to "rain"; 63 -> "Rain" to "rain"; 65 -> "Heavy rain" to "rain"; 66, 67 -> "Freezing rain" to "rain"
        71 -> "Light snow" to "snow"; 73, 77 -> "Snow" to "snow"; 75 -> "Heavy snow" to "snow"; 80, 81 -> "Showers" to "rain"; 82 -> "Heavy showers" to "rain"; 85, 86 -> "Snow showers" to "snow"
        95 -> "Thunderstorm" to "storm"; 96, 99 -> "Thunder and hail" to "storm"; else -> null
    }

    /** [phase] goes from 0 at new moon over 0.5 at full moon to 1. */
    private fun moon(phase: Double?): Value = if (phase == null) Null else Obj(mapOf(
        "phase" to Num(phase), "lit" to Num(((1 - cos(2 * PI * phase)) * 50).roundToInt().toDouble()), "growing" to if (phase < .5) TRUE else FALSE,
        "name" to Str(listOf("New moon", "Waxing crescent", "First quarter", "Waxing gibbous", "Full moon", "Waning gibbous", "Last quarter", "Waning crescent")[(phase * 8).roundToInt() % 8]),
    ))
}
