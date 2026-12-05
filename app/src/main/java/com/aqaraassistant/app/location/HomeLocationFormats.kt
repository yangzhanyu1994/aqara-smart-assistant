package com.aqaraassistant.app.location

object HomeLocationFormats {

    fun cityDistrict(city: String?, district: String?): String? {
        val c = normalizePlace(city)
        val d = normalizePlace(district)
        if (c.isNullOrBlank() && d.isNullOrBlank()) return null
        if (c.isNullOrBlank()) return d
        if (d.isNullOrBlank() || d == c) return c
        if (d.startsWith(c) || c.startsWith(d)) return if (c.length >= d.length) c else d
        return "$c $d"
    }

    fun fromGeocoderAddress(
        locality: String?,
        subAdmin: String?,
        adminArea: String?,
        subLocality: String?,
    ): String? {
        val city = locality?.takeIf { it.isNotBlank() } ?: adminArea
        val district = subLocality?.takeIf { it.isNotBlank() } ?: subAdmin
        return cityDistrict(city, district)
    }

    internal fun normalizePlace(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return raw.trim()
            .removeSuffix("市")
            .removeSuffix("区")
            .removeSuffix("县")
            .trim()
            .takeIf { it.isNotBlank() }
    }
}