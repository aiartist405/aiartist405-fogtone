package com.fogtone.launcher

import android.content.SharedPreferences
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt

/**
 * Current weather from Open-Meteo (free, no account or key). The place is a town name you set;
 * it is turned into a location once and remembered. Results are cached for 30 minutes.
 */
object Weather {
    class Now(
        val code: Int,
        val temp: Double,
        val isDay: Boolean,
        val cloud: Int,
        val wind: Double,
        val place: String,
        val time: Long
    ) {
        val kind: String get() = kindOf(code)
        val label: String get() = labelOf(code)
        val tempText: String get() = "${temp.roundToInt()}°"
    }

    fun kindOf(code: Int): String = when (code) {
        0 -> "clear"
        1, 2 -> "partly"
        3 -> "cloudy"
        45, 48 -> "fog"
        51, 53, 55, 56, 57 -> "drizzle"
        61, 63, 65, 66, 67, 80, 81, 82 -> "rain"
        71, 73, 75, 77, 85, 86 -> "snow"
        95, 96, 99 -> "storm"
        else -> "cloudy"
    }

    fun labelOf(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mostly clear"
        2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"
        56, 57 -> "Freezing drizzle"
        61 -> "Light rain"
        63 -> "Rain"
        65 -> "Heavy rain"
        66, 67 -> "Freezing rain"
        71 -> "Light snow"
        73 -> "Snow"
        75 -> "Heavy snow"
        77 -> "Snow grains"
        80, 81 -> "Showers"
        82 -> "Heavy showers"
        85, 86 -> "Snow showers"
        95 -> "Thunderstorm"
        96, 99 -> "Thunder and hail"
        else -> "Cloudy"
    }

    fun cached(p: SharedPreferences): Now? {
        val j = p.getString("wx_json", null) ?: return null
        return try {
            val o = JSONObject(j)
            Now(o.getInt("code"), o.getDouble("temp"), o.getBoolean("day"), o.optInt("cloud"), o.optDouble("wind"), o.optString("place"), o.getLong("time"))
        } catch (e: Exception) {
            null
        }
    }

    fun isStale(p: SharedPreferences, maxAgeMs: Long = 30 * 60_000L): Boolean {
        val c = cached(p) ?: return true
        val place = Look.s(p, "lock_place")
        return System.currentTimeMillis() - c.time > maxAgeMs || !c.place.equals(place, true)
    }

    /** Fetches on the calling thread (call from a background thread). */
    fun fetch(p: SharedPreferences): Now? {
        val place = Look.s(p, "lock_place").trim()
        if (place.isEmpty()) return null
        return try {
            var lat = p.getString("wx_lat", null)
            var lon = p.getString("wx_lon", null)
            if (lat == null || lon == null || !place.equals(p.getString("wx_geo_place", ""), true)) {
                val g = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&format=json&name=" + URLEncoder.encode(place, "UTF-8")))
                val r = g.optJSONArray("results")?.optJSONObject(0) ?: return null
                lat = r.getDouble("latitude").toString()
                lon = r.getDouble("longitude").toString()
                p.edit().putString("wx_lat", lat).putString("wx_lon", lon).putString("wx_geo_place", place).apply()
            }
            val f = JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&timezone=auto&current=temperature_2m,weather_code,is_day,cloud_cover,wind_speed_10m"))
            val c = f.getJSONObject("current")
            val now = Now(c.getInt("weather_code"), c.getDouble("temperature_2m"), c.optInt("is_day", 1) == 1, c.optInt("cloud_cover"), c.optDouble("wind_speed_10m"), place, System.currentTimeMillis())
            p.edit().putString("wx_json", JSONObject()
                .put("code", now.code).put("temp", now.temp).put("day", now.isDay).put("cloud", now.cloud)
                .put("wind", now.wind).put("place", now.place).put("time", now.time).toString()).apply()
            now
        } catch (e: Exception) {
            null
        }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        c.setRequestProperty("User-Agent", "Fogtone")
        return c.inputStream.bufferedReader().use { it.readText() }
    }
}
