package com.aqaraassistant.app.location

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object AmapRegeocodeClient {

    fun regeocodeCityDistrict(apiKey: String, longitude: Double, latitude: Double): String? {
        if (apiKey.isBlank()) return null
        val loc = "${"%.6f".format(longitude)},${"%.6f".format(latitude)}"
        val query = "key=${enc(apiKey)}&location=${enc(loc)}&extensions=base&output=json"
        val conn = (URL("https://restapi.amap.com/v3/geocode/regeo?$query").openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            requestMethod = "GET"
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            val body = conn.inputStream.bufferedReader().readText()
            parse(body)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(json: String): String? {
        val root = Json.parseToJsonElement(json) as? JsonObject ?: return null
        if ((root["status"] as? JsonPrimitive)?.content != "1") return null
        val regeocode = root["regeocode"] as? JsonObject ?: return null
        val component = regeocode["addressComponent"] as? JsonObject ?: return null
        val city = (component["city"] as? JsonPrimitive)?.content
        val district = (component["district"] as? JsonPrimitive)?.content
        return HomeLocationFormats.cityDistrict(
            city?.takeIf { it.isNotBlank() && it != "[]" },
            district?.takeIf { it.isNotBlank() },
        )
    }

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8.name())
}