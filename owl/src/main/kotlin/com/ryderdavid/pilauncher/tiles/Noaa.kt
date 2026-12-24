package com.ryderdavid.pilauncher.tiles

import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Null
import dev.omalauncher.widgets.lang.Num
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import dev.omalauncher.widgets.lang.Value
import dev.omalauncher.widgets.lang.bool
import dev.omalauncher.widgets.lang.num
import dev.omalauncher.widgets.lang.textOrNull
import java.time.Duration
import java.time.OffsetDateTime
import java.time.ZoneId

/** The sky from NOAA's National Weather Service, which the owner prefers in the United States. It answers in the shape of [Sky]. */
object Noaa {
    /** Where one place's answers are. */
    class Links(val hourly: String, val daily: String, val grid: String, val stations: String, val zone: ZoneId)

    /** Roughly the states and territories, so nobody else's place is sent there. NOAA itself says for sure. */
    fun mayCover(lat: Double, lon: Double): Boolean = lat in 13.0..72.0 && (lon in -180.0..-64.0 || lon >= 144.0) || lat in -15.0..-10.0 && lon in -173.0..-168.0

    fun pointAddress(lat: Double, lon: Double) = "https://api.weather.gov/points/" + at(lat, lon)
    fun alertsAddress(lat: Double, lon: Double) = "https://api.weather.gov/alerts/active?point=" + at(lat, lon)
    /** NOAA refuses zeros at the end. */
    private fun at(vararg n: Double) = n.joinToString(",") { java.math.BigDecimal("%.2f".format(java.util.Locale.ROOT, it)).stripTrailingZeros().toPlainString() }

    fun links(point: String, american: Boolean): Links? {
        val p = props(point) ?: return null
        val units = if (american) "?units=us" else "?units=si"
        return Links(p.text("forecastHourly")?.plus(units) ?: return null, p.text("forecast")?.plus(units) ?: return null, p.text("forecastGridData") ?: return null, p.text("observationStations")?.plus("?limit=1") ?: return null, runCatching { ZoneId.of(p.text("timeZone")) }.getOrNull() ?: return null)
    }
    /** The nearest station's last observation. */
    fun stationAddress(stations: String): String? = (((parse(stations)?.fields?.get("features") as? Lst)?.items?.firstOrNull() as? Obj)?.fields?.get("properties") as? Obj)?.text("stationIdentifier")?.let { "https://api.weather.gov/stations/$it/observations/latest" }

    /**
     * Null when the forecast can't be read. [rest] is the same sky from Open-Meteo, or null: it fills what NOAA doesn't tell, such as the sun
     * and moon of the week. [now] is in seconds.
     */
    fun of(hourly: String?, daily: String?, grid: String?, observed: String?, alerts: String?, zone: ZoneId, rest: Map<String, Value>?, now: Double, american: Boolean): Map<String, Value>? {
        val units = Units(american)
        val cells = props(grid)
        val hours = periods(hourly).mapNotNull { hour(it, cells, units) }.filter { it.fields.getValue("at").num()!! > now - 3600 }
        if (hours.isEmpty()) return null
        val this_ = hours.first().fields
        val seen = props(observed)?.takeIf { now - (seconds(it.text("timestamp")) ?: 0.0) < 2 * 3600 }?.let { observation(it, units) }.orEmpty()
        val current = this_ - "at" - "chance" - "rain" + seen.filterValues { it != Null }
        val others = rest?.get("now") as? Obj
        return mapOf(
            "from" to Str("NOAA"), "units" to units.names,
            "now" to over(others, current), "hours" to Lst(join(rest?.get("hours"), hours)), "days" to Lst(join(rest?.get("days"), days(periods(daily), zone).filter { it.fields.getValue("at").num()!! > now - 86_400 })),
            "moon" to (rest?.get("moon") ?: Null), "alerts" to alertsOf(alerts),
        )
    }

    private fun hour(p: Obj, grid: Obj?, u: Units): Obj? {
        val at = seconds(p.text("startTime")) ?: return null
        fun cell(name: String) = grid?.let { cellAt(it, name, at) }
        val words = p.text("shortForecast")
        return Obj(mapOf(
            "at" to Num(at), "temp" to n(p.number("temperature")), "feels" to n(cell("apparentTemperature")?.let(u::temp)), "humidity" to n(p.amount("relativeHumidity")), "dew" to n(p.amount("dewpoint")?.let(u::temp)),
            "chance" to n(p.amount("probabilityOfPrecipitation")), "cloud" to n(cell("skyCover")), "wind" to n(p.text("windSpeed")?.let(::most)), "gusts" to n(cell("windGust")?.let(u::speed)), "windFrom" to n(cell("windDirection")),
            "night" to ((p.fields["isDaytime"])?.num()?.let { bool(it == 0.0) } ?: Null), "words" to s(words), "kind" to s(words?.let(::kind)),
        ))
    }

    private fun observation(p: Obj, u: Units): Map<String, Value> {
        val words = p.text("textDescription")?.takeIf { it.isNotBlank() }
        return mapOf(
            "temp" to n(p.amount("temperature")?.let(u::temp)), "feels" to n((p.amount("windChill") ?: p.amount("heatIndex") ?: p.amount("temperature"))?.let(u::temp)), "humidity" to n(p.amount("relativeHumidity")), "dew" to n(p.amount("dewpoint")?.let(u::temp)),
            "wind" to n(p.amount("windSpeed")?.let(u::speed)), "gusts" to n(p.amount("windGust")?.let(u::speed)), "windFrom" to n(p.amount("windDirection")), "visibility" to n(p.amount("visibility")?.let(u::distance)),
            "pressure" to n((p.amount("seaLevelPressure") ?: p.amount("barometricPressure"))?.div(100)), "words" to s(words), "kind" to s(words?.let(::kind)), "station" to s(p.text("stationName")),
        )
    }

    /** NOAA tells days and nights apart. A day's low is that of the night after it. */
    private fun days(periods: List<Obj>, zone: ZoneId): List<Obj> = periods.groupBy { p -> p.text("startTime")?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(zone) }.getOrNull() }?.let { if (it.hour < 6) it.toLocalDate().minusDays(1) else it.toLocalDate() } }.mapNotNull { (date, parts) ->
        if (date == null) return@mapNotNull null
        val day = parts.firstOrNull { it.fields["isDaytime"]?.truthy == true }; val night = parts.firstOrNull { it.fields["isDaytime"]?.truthy == false }
        val words = (day ?: night)?.text("shortForecast")
        Obj(mapOf("at" to Num(date.atStartOfDay(zone).toEpochSecond().toDouble()), "high" to n(day?.number("temperature")), "low" to n(night?.number("temperature")), "chance" to n(parts.mapNotNull { it.amount("probabilityOfPrecipitation") }.maxOrNull()), "words" to s(words), "kind" to s(words?.let(::kind)), "tonight" to s(night?.text("shortForecast")), "details" to s((day ?: night)?.text("detailedForecast"))))
    }

    /** Null when nobody could be asked. Empty when there are none. */
    private fun alertsOf(text: String?): Value {
        val all = (parse(text)?.fields?.get("features") as? Lst)?.items ?: return Null
        return Lst(all.mapNotNull { (it as? Obj)?.fields?.get("properties") as? Obj }.map { p -> Obj(mapOf("name" to s(p.text("event")), "severity" to s(p.text("severity")?.lowercase()), "headline" to s(p.text("headline")), "from" to n(seconds(p.text("onset") ?: p.text("effective"))), "until" to n(seconds(p.text("ends") ?: p.text("expires"))), "words" to s(p.text("description")))) })
    }

    /** Which of the six pictures of [Sky.words] these words belong to. */
    fun kind(words: String): String {
        fun says(vararg any: String) = any.any { words.contains(it, true) }
        return when {
            says("thunder", "tornado", "t-storm") -> "storm"; says("snow", "flurr", "blizzard", "sleet", "ice", "wintry", "freezing") -> "snow"; says("rain", "shower", "drizzle") -> "rain"
            says("fog", "haze", "mist", "smoke", "dust") -> "fog"; says("mostly sunny", "mostly clear") -> "clear"; says("cloud", "overcast", "partly") -> "cloud"; else -> "clear"
        }
    }

    // ---- Putting two answers together ----

    private fun over(under: Obj?, top: Map<String, Value>): Obj = Obj(under?.fields.orEmpty() + top.filter { (name, v) -> v != Null || under?.fields?.get(name) == null })
    /** One row for each time, NOAA's words over the other's. A time only the other knows is added at the end, never in between. */
    private fun join(under: Value?, top: List<Obj>): List<Value> {
        val rest = (under as? Lst)?.items.orEmpty().filterIsInstance<Obj>().associateBy { it.fields["at"]?.num() }
        val last = top.lastOrNull()?.fields?.get("at")?.num() ?: Double.NEGATIVE_INFINITY
        return top.map { over(rest[it.fields["at"]?.num()], it.fields) } + rest.values.filter { (it.fields["at"]?.num() ?: 0.0) > last }
    }

    // ---- Reading what NOAA writes ----

    private class Units(val american: Boolean) {
        val names = Sky.units(american)
        fun temp(c: Double) = if (american) c * 9 / 5 + 32 else c
        fun speed(kmh: Double) = if (american) kmh / 1.609344 else kmh
        fun distance(m: Double) = if (american) m / .3048 else m
    }
    private fun parse(text: String?): Obj? = text?.takeIf { it.isNotBlank() }?.let { runCatching { Json.parse(it) }.getOrNull() } as? Obj
    private fun props(text: String?): Obj? = parse(text)?.fields?.get("properties") as? Obj
    private fun periods(text: String?): List<Obj> = (props(text)?.fields?.get("periods") as? Lst)?.items.orEmpty().filterIsInstance<Obj>()
    private fun Obj.text(name: String): String? = fields[name].textOrNull()
    private fun Obj.number(name: String): Double? = (fields[name] as? Num)?.v
    /** An amount comes with its unit: { unitCode, value }. */
    private fun Obj.amount(name: String): Double? = (fields[name] as? Obj)?.number("value")
    private fun seconds(time: String?): Double? = time?.let { runCatching { OffsetDateTime.parse(it).toEpochSecond().toDouble() }.getOrNull() }
    /** "5 to 12 mph" is up to 12. */
    private fun most(speed: String): Double? = Regex("\\d+").findAll(speed).mapNotNull { it.value.toDoubleOrNull() }.maxOrNull()
    private fun n(v: Double?): Value = v?.takeIf { it.isFinite() }?.let(::Num) ?: Null
    private fun s(v: String?): Value = v?.let(::Str) ?: Null
    /** The grid holds stretches of time such as 2026-12-23T12:00:00+00:00/PT3H, each with one value. */
    private fun cellAt(grid: Obj, name: String, at: Double): Double? = ((grid.fields[name] as? Obj)?.fields?.get("values") as? Lst)?.items?.firstNotNullOfOrNull { one ->
        val cell = one as? Obj ?: return@firstNotNullOfOrNull null
        val (from, long) = cell.text("validTime")?.split('/')?.takeIf { it.size == 2 } ?: return@firstNotNullOfOrNull null
        val start = seconds(from) ?: return@firstNotNullOfOrNull null
        if (at >= start && at < start + (runCatching { Duration.parse(long).seconds }.getOrNull() ?: 0)) cell.number("value") else null
    }
}
