package com.epdclock.m3.ble

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class WeatherCity(
  val name: String,
  val lat: Double,
  val lon: Double,
)

data class WeatherSnapshot(
  val cityName: String,
  val tempC: Double,
  val apparentC: Double,
  val humidityPct: Int,
  val weatherCode: Int,
  val pm25: Double?,
  val uvIndex: Double?,
  val hourlySlots: List<Pair<String, Int>>,
)

data class CryptoTicker(
  val symbol: String,
  val priceUsd: Double,
  val changePct24h: Double,
)

data class FootballMatch(
  val league: String,
  val home: String,
  val away: String,
  val score: String,
  val statusText: String,
)

/**
 * Fetches live Weather (Open-Meteo), Crypto (Binance), and Football (ESPN)
 * snapshots for E-Ink Live Dashboard cards without requiring API keys.
 */
object LiveDashboardClient {

  val CITIES: List<WeatherCity> = listOf(
    WeatherCity("TP.HCM", 10.7769, 106.7009),
    WeatherCity("Hà Nội", 21.0285, 105.8542),
    WeatherCity("Đà Nẵng", 16.0544, 108.2022),
    WeatherCity("Đà Lạt", 11.9404, 108.4583),
    WeatherCity("Nha Trang", 12.2388, 109.1967),
    WeatherCity("Cần Thơ", 10.0452, 105.7469),
    WeatherCity("Hải Phòng", 20.8449, 106.6881),
  )

  suspend fun fetchWeather(city: WeatherCity): WeatherSnapshot = withContext(Dispatchers.IO) {
    val forecastUrl =
      "https://api.open-meteo.com/v1/forecast?latitude=${city.lat}&longitude=${city.lon}" +
        "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code" +
        "&hourly=temperature_2m&forecast_days=1&timezone=Asia%2FHo_Chi_Minh"
    val root = JSONObject(httpGet(forecastUrl))
    val current = root.getJSONObject("current")
    val hourly = root.optJSONObject("hourly")
    val slots = mutableListOf<Pair<String, Int>>()
    if (hourly != null) {
      val times = hourly.optJSONArray("time")
      val temps = hourly.optJSONArray("temperature_2m")
      if (times != null && temps != null) {
        val currentHour = current.optString("time", "").substringAfter('T', "").take(2).toIntOrNull() ?: 0
        var idx = currentHour.coerceIn(0, maxOf(0, times.length() - 1))
        while (idx < times.length() && slots.size < 4) {
          val hh = times.optString(idx).substringAfter('T', "").take(2) + "h"
          slots.add(hh to kotlin.math.round(temps.optDouble(idx)).toInt())
          idx += 3
        }
      }
    }

    var pm25: Double? = null
    var uv: Double? = null
    runCatching {
      val aqiUrl =
        "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${city.lat}&longitude=${city.lon}" +
          "&current=pm2_5,uv_index&timezone=Asia%2FHo_Chi_Minh"
      val aqi = JSONObject(httpGet(aqiUrl)).optJSONObject("current")
      if (aqi != null) {
        if (!aqi.isNull("pm2_5")) pm25 = aqi.optDouble("pm2_5")
        if (!aqi.isNull("uv_index")) uv = aqi.optDouble("uv_index")
      }
    }

    WeatherSnapshot(
      cityName = city.name,
      tempC = current.optDouble("temperature_2m"),
      apparentC = current.optDouble("apparent_temperature"),
      humidityPct = current.optInt("relative_humidity_2m"),
      weatherCode = current.optInt("weather_code"),
      pm25 = pm25,
      uvIndex = uv,
      hourlySlots = slots,
    )
  }

  suspend fun fetchCrypto(): List<CryptoTicker> = withContext(Dispatchers.IO) {
    val url = "https://api.binance.com/api/v3/ticker/24hr?symbols=%5B%22BTCUSDT%22,%22ETHUSDT%22,%22SOLUSDT%22,%22BNBUSDT%22%5D"
    val arr = JSONArray(httpGet(url))
    buildList {
      for (i in 0 until arr.length()) {
        val item = arr.getJSONObject(i)
        val rawSym = item.optString("symbol").removeSuffix("USDT")
        val price = item.optString("lastPrice").toDoubleOrNull() ?: continue
        val pct = item.optString("priceChangePercent").toDoubleOrNull() ?: 0.0
        add(CryptoTicker(rawSym, price, pct))
      }
    }
  }

  suspend fun fetchFootball(): List<FootballMatch> = withContext(Dispatchers.IO) {
    val leagues = listOf(
      "eng.1" to "EPL",
      "uefa.champions" to "C1",
    )
    val out = mutableListOf<FootballMatch>()
    for ((slug, label) in leagues) {
      runCatching {
        val json = JSONObject(httpGet("https://site.api.espn.com/apis/site/v2/sports/soccer/$slug/scoreboard"))
        val events = json.optJSONArray("events") ?: return@runCatching
        for (i in 0 until events.length()) {
          if (out.size >= 4) break
          val ev = events.getJSONObject(i)
          val comp = ev.optJSONArray("competitions")?.optJSONObject(0) ?: continue
          val competitors = comp.optJSONArray("competitors") ?: continue
          if (competitors.length() < 2) continue
          val t0 = competitors.getJSONObject(0)
          val t1 = competitors.getJSONObject(1)
          val home = t0.optJSONObject("team")?.optString("abbreviation")?.takeIf { it.isNotBlank() } ?: "HOM"
          val away = t1.optJSONObject("team")?.optString("abbreviation")?.takeIf { it.isNotBlank() } ?: "AWY"
          val s0 = t0.optString("score", "-")
          val s1 = t1.optString("score", "-")
          val stObj = comp.optJSONObject("status")?.optJSONObject("type")
          val state = stObj?.optString("state") ?: ""
          val detail = stObj?.optString("shortDetail")?.take(10) ?: ""
          val scoreStr = if (state == "pre") "vs" else "$s0-$s1"
          out.add(FootballMatch(label, home.take(4), away.take(4), scoreStr, detail))
        }
      }
    }
    out
  }

  fun weatherLabelVi(code: Int): String = when (code) {
    0 -> "Trời quang"
    1, 2 -> "Ít mây"
    3 -> "Nhiều mây"
    45, 48 -> "Sương mù"
    51, 53, 55, 61, 63, 65 -> "Có mưa"
    80, 81, 82 -> "Mưa rào"
    95, 96, 99 -> "Dông bão"
    else -> "Ổn định"
  }

  private fun httpGet(url: String): String {
    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
      requestMethod = "GET"
      connectTimeout = 10_000
      readTimeout = 12_000
      setRequestProperty("User-Agent", "EPD-Clock-M3-Android")
    }
    try {
      val code = conn.responseCode
      if (code !in 200..299) throw IOException("HTTP $code")
      return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    } finally {
      conn.disconnect()
    }
  }
}
