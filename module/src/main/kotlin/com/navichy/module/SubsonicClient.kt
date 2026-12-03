package com.navichy.module

import com.mochyy.mochymusic.module.HttpRequest
import com.mochyy.mochymusic.module.ModuleHost
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

internal class SubsonicClient(
    rawBaseUrl: String,
    private val username: String,
    private val password: String,
    private val host: ModuleHost,
) {
    private val baseUrl: String = sanitizeBaseUrl(rawBaseUrl)

    fun ping(): String {
        val body = call("ping")
        return body.str("version").ifBlank { API_VERSION }
    }

    fun searchSongs(query: String, count: Int = 20): List<SubsonicSong> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val body = call(
            "search3",
            mapOf(
                "query" to trimmed,
                "songCount" to count.coerceIn(1, 100).toString(),
                "artistCount" to "0",
                "albumCount" to "0",
            ),
        )
        val result3 = body["searchResult3"] as? JsonObject ?: return emptyList()
        return parseSongList(result3["song"])
    }

    fun getSong(id: String): SubsonicSong? {
        val body = call("getSong", mapOf("id" to id))
        val songObj = body["song"] as? JsonObject ?: return null
        return parseSong(songObj)
    }

    fun getLyrics(songId: String?, artist: String, title: String): String? {
        if (!songId.isNullOrBlank()) {
            val structured = runCatching { call("getLyricsBySongId", mapOf("id" to songId)) }.getOrNull()
            val list = (structured?.get("lyricsList") as? JsonObject)?.get("structuredLyrics") as? JsonArray
            if (list != null) {
                parseStructuredLyrics(list)?.let { return it }
            }
        }
        if (artist.isNotBlank() && title.isNotBlank()) {
            val std = runCatching {
                call("getLyrics", mapOf("artist" to artist, "title" to title))
            }.getOrNull()
            val content = (std?.get("lyrics") as? JsonObject)?.str("content")?.trim()
            if (!content.isNullOrEmpty()) return content
        }
        return null
    }

    fun streamUrl(songId: String, maxBitRateKbps: Int): String {
        val params = LinkedHashMap(authParams())
        params["id"] = songId
        if (maxBitRateKbps > 0) {
            params["maxBitRate"] = maxBitRateKbps.toString()
        } else {
            params["format"] = "raw"
        }
        return "$baseUrl/rest/stream.view?${encodeParams(params)}"
    }

    fun coverArtUrl(coverArtId: String, size: Int = 800): String {
        val params = LinkedHashMap(authParams())
        params["id"] = coverArtId
        params["size"] = size.coerceIn(64, 2048).toString()
        return "$baseUrl/rest/getCoverArt.view?${encodeParams(params)}"
    }

    internal fun authParams(): Map<String, String> {
        val salt = randomSalt()
        return linkedMapOf(
            "u" to username,
            "t" to md5Hex(password + salt),
            "s" to salt,
            "v" to API_VERSION,
            "c" to CLIENT_NAME,
            "f" to "json",
        )
    }

    private fun call(method: String, extra: Map<String, String> = emptyMap()): JsonObject {
        val params = LinkedHashMap(authParams())
        params.putAll(extra)
        val url = "$baseUrl/rest/$method.view?${encodeParams(params)}"
        val res = host.http(HttpRequest(url = url, headers = REQUEST_HEADERS))
        if (res.code == 401) {
            throw SubsonicException("Unauthorized (HTTP 401)", isAuthError = true)
        }
        if (res.code == 403 && res.header("x-mochy-guard") != null) {
            throw SubsonicException("Blocked by Mochy network guard (enable Local network & Tailscale for LAN/Tailscale servers)")
        }
        if (!res.ok) {
            throw SubsonicException("Server returned HTTP ${res.code}")
        }
        val root = runCatching { json.parseToJsonElement(res.text) as? JsonObject }.getOrNull()
            ?: throw SubsonicException("Invalid JSON response from server")
        val envelope = root["subsonic-response"] as? JsonObject
            ?: throw SubsonicException("Missing subsonic-response envelope")
        val status = envelope.str("status")
        if (status.isNotEmpty() && status != "ok") {
            val errObj = envelope["error"] as? JsonObject
            val code = errObj?.intOrDouble("code") ?: 0
            val msg = errObj?.str("message").orEmpty().ifBlank { "Subsonic status: $status" }
            when (code) {
                10, 40, 41, 50 -> throw SubsonicException(msg, isAuthError = true)
                else -> throw SubsonicException("Subsonic error $code: $msg")
            }
        }
        return envelope
    }

    private fun parseStructuredLyrics(list: JsonArray): String? {
        var plainFallback: String? = null
        for (element in list) {
            val item = element as? JsonObject ?: continue
            val lines = item["line"] as? JsonArray ?: continue
            if (lines.isEmpty()) continue
            val synced = (item["synced"] as? JsonPrimitive)?.booleanOrNull == true
            val offset = item.intOrDouble("offset") ?: 0
            if (synced) {
                val formatted = lines.mapNotNull { lineEl ->
                    val line = lineEl as? JsonObject ?: return@mapNotNull null
                    val startMs = line.intOrDouble("start") ?: return@mapNotNull null
                    formatLrcLine(startMs + offset, line.str("value"))
                }
                if (formatted.isNotEmpty()) return formatted.joinToString("\n")
            }
            if (plainFallback == null) {
                val plain = lines.mapNotNull { (it as? JsonObject)?.str("value") }
                if (plain.isNotEmpty()) plainFallback = plain.joinToString("\n")
            }
        }
        return plainFallback
    }

    // Older Subsonic servers serialize single-element lists as a JSON object instead of an array.
    private fun parseSongList(element: JsonElement?): List<SubsonicSong> = when (element) {
        is JsonArray -> element.mapNotNull { (it as? JsonObject)?.let(::parseSong) }
        is JsonObject -> listOfNotNull(parseSong(element))
        else -> emptyList()
    }

    private fun parseSong(o: JsonObject): SubsonicSong? {
        val id = o.str("id").takeIf { it.isNotEmpty() } ?: return null
        val title = o.str("title").takeIf { it.isNotEmpty() } ?: return null
        return SubsonicSong(
            id = id,
            title = title,
            album = o.str("album"),
            artist = o.str("artist"),
            displayArtist = o.str("displayArtist"),
            year = o.intOrDouble("year") ?: 0,
            genre = o.str("genre"),
            durationSec = o.intOrDouble("duration") ?: 0,
            bitRateKbps = o.intOrDouble("bitRate") ?: 0,
            suffix = o.str("suffix"),
            contentType = o.str("contentType"),
            coverArt = o.str("coverArt"),
            samplingRateHz = o.intOrDouble("samplingRate") ?: 0,
            bitDepth = o.intOrDouble("bitDepth") ?: 0,
            isrc = o.str("isrc"),
        )
    }

    private fun randomSalt(): String {
        val bytes = ByteArray(8)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(Locale.US, it) }
    }

    private fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(Locale.US, it) }
    }

    private fun encodeParams(params: Map<String, String>): String =
        params.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.intOrDouble(key: String): Int? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        return primitive.intOrNull ?: primitive.doubleOrNull?.toInt()
    }

    companion object {
        const val API_VERSION = "1.16.1"
        const val CLIENT_NAME = "Navichy"
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
        private val random = SecureRandom()
        private val REQUEST_HEADERS = mapOf(
            "Accept" to "application/json",
            "User-Agent" to "Navichy/1.0 (Mochy)",
        )

        fun sanitizeBaseUrl(raw: String): String {
            var trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                throw SubsonicException("Server URL is not configured")
            }
            if (!trimmed.contains("://")) {
                trimmed = "https://$trimmed"
            }
            val uri = runCatching { URI(trimmed) }.getOrNull()
                ?: throw SubsonicException("Invalid Server URL")
            val scheme = uri.scheme?.lowercase()
            if (scheme !in setOf("http", "https") || uri.host.isNullOrBlank()) {
                throw SubsonicException("Server URL must be a valid http:// or https:// address")
            }
            if (!uri.rawUserInfo.isNullOrEmpty()) {
                throw SubsonicException("Server URL must not contain embedded credentials")
            }
            if (!uri.rawQuery.isNullOrEmpty() || !uri.rawFragment.isNullOrEmpty()) {
                throw SubsonicException("Server URL must not contain query parameters or fragments")
            }
            val cleanPath = uri.rawPath.orEmpty().trimEnd('/')
            return URI(scheme, null, uri.host, uri.port, cleanPath.ifEmpty { null }, null, null)
                .toString()
                .trimEnd('/')
        }

        fun formatLrcLine(startMs: Int, text: String): String {
            val clamped = startMs.coerceAtLeast(0)
            val mins = clamped / 60_000
            val secs = (clamped % 60_000) / 1_000
            val hundredths = (clamped % 1_000) / 10
            return "[%02d:%02d.%02d] %s".format(Locale.US, mins, secs, hundredths, text)
        }
    }
}
