package com.aqaraassistant.app.update

import java.net.HttpURLConnection
import java.net.URL

/** Manual redirect following for [HttpURLConnection] when cross-host hops are required (e.g. GitHub Releases). */
object UpdateHttpRedirect {
    const val MAX_REDIRECTS = 8
    const val CONNECT_TIMEOUT_MS = 20_000
    const val READ_TIMEOUT_MS = 300_000

    private val redirectCodes = setOf(
        HttpURLConnection.HTTP_MOVED_PERM,
        HttpURLConnection.HTTP_MOVED_TEMP,
        HttpURLConnection.HTTP_SEE_OTHER,
        HttpURLConnection.HTTP_MULT_CHOICE,
        307,
        308,
    )

    fun resolveNextUrl(currentUrl: String, statusCode: Int, locationHeader: String?): String? {
        if (statusCode !in redirectCodes) return null
        val location = locationHeader?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return URL(URL(currentUrl), location).toExternalForm()
    }

    /**
     * Opens a GET connection; follows redirects (including cross-origin) until a non-redirect response.
     * Caller must [HttpURLConnection.disconnect] when finished.
     */
    fun openGetFollowingRedirects(startUrl: String): HttpURLConnection {
        var currentUrl = startUrl
        var redirects = 0
        while (true) {
            val connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                requestMethod = "GET"
            }
            val code = connection.responseCode
            if (code !in redirectCodes) return connection
            val next = resolveNextUrl(currentUrl, code, connection.getHeaderField("Location"))
            connection.disconnect()
            if (next == null || ++redirects > MAX_REDIRECTS) {
                throw java.io.IOException("Redirect loop or missing Location (from $currentUrl)")
            }
            currentUrl = next
        }
    }
}