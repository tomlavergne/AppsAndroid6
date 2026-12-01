package fr.spotmarine.data

import java.net.URLEncoder
import java.util.Locale

data class WeatherModel(val id: String, val label: String, val detail: String)

object Api {
    private const val FORECAST = "https://api.open-meteo.com/v1/forecast"
    private const val MARINE = "https://marine-api.open-meteo.com/v1/marine"
    private const val GEO = "https://geocoding-api.open-meteo.com/v1/search"

    val MODELS = listOf(
        WeatherModel("ecmwf_ifs", "ECMWF 9 km", "Centre européen · 5 jours"),
        WeatherModel("meteofrance_arome_france_hd", "AROME 1,5 km", "Météo-France haute résolution · ~2 jours"),
        WeatherModel("gfs_seamless", "GFS 22 km", "NOAA · 5 jours"),
    )
    const val BEST = "best_match"

    private const val HOURLY_WX = "wind_speed_10m,wind_gusts_10m,wind_direction_10m,temperature_2m," +
        "apparent_temperature,pressure_msl,weather_code,precipitation,uv_index,is_day"
    private const val CURRENT_WX = "wind_speed_10m,wind_gusts_10m,wind_direction_10m,temperature_2m," +
        "apparent_temperature,pressure_msl,weather_code,is_day"

    private fun f(v: Double) = String.format(Locale.US, "%.4f", v)

    fun forecast(spot: Spot, model: String) = "$FORECAST?latitude=${f(spot.lat)}&longitude=${f(spot.lon)}" +
        "&current=$CURRENT_WX&hourly=$HOURLY_WX&models=$model" +
        "&wind_speed_unit=kn&timeformat=unixtime&timezone=auto&past_days=1&forecast_days=5"

    fun marine(spot: Spot): String {
        val (la, lo) = spot.offshore()
        return "$MARINE?latitude=${f(la)}&longitude=${f(lo)}" +
            "&current=wave_height,wave_period,wave_direction,sea_surface_temperature,sea_level_height_msl" +
            "&hourly=wave_height,wave_period,wave_direction,sea_surface_temperature,sea_level_height_msl" +
            "&timeformat=unixtime&timezone=auto&past_days=7&forecast_days=8&cell_selection=sea"
    }

    /** Résumé « temps réel » de plusieurs spots en une requête. */
    fun summaryWind(spots: List<Spot>) = "$FORECAST?latitude=${spots.joinToString(",") { f(it.lat) }}" +
        "&longitude=${spots.joinToString(",") { f(it.lon) }}" +
        "&current=wind_speed_10m,wind_gusts_10m,wind_direction_10m&wind_speed_unit=kn&timeformat=unixtime"

    fun summaryMarine(spots: List<Spot>): String {
        val pts = spots.map { it.offshore() }
        return "$MARINE?latitude=${pts.joinToString(",") { f(it.first) }}" +
            "&longitude=${pts.joinToString(",") { f(it.second) }}" +
            "&current=wave_height,wave_period,sea_level_height_msl&hourly=sea_level_height_msl" +
            "&forecast_hours=3&timeformat=unixtime&cell_selection=sea"
    }

    fun gridWind(lats: List<Double>, lons: List<Double>) = "$FORECAST?latitude=${lats.joinToString(",") { f(it) }}" +
        "&longitude=${lons.joinToString(",") { f(it) }}" +
        "&hourly=wind_speed_10m,wind_direction_10m,temperature_2m,precipitation" +
        "&forecast_hours=51&temporal_resolution=hourly_3&wind_speed_unit=kn&timeformat=unixtime"

    fun gridMarine(lats: List<Double>, lons: List<Double>) = "$MARINE?latitude=${lats.joinToString(",") { f(it) }}" +
        "&longitude=${lons.joinToString(",") { f(it) }}" +
        "&hourly=wave_height,wave_direction,sea_surface_temperature" +
        "&forecast_hours=51&temporal_resolution=hourly_3&timeformat=unixtime&cell_selection=sea"

    fun geocode(query: String) = "$GEO?name=${URLEncoder.encode(query, "UTF-8")}&count=10&language=fr&format=json"
}
