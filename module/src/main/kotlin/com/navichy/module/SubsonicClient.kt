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
    private val useLegacyAuth: Boolean = false,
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

    fun searchArtists(query: String, count: Int = 5): List<SubsonicArtist> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val body = call(
            "search3",
            mapOf(
                "query" to trimmed,
                "artistCount" to count.coerceIn(1, 20).toString(),
                "albumCount" to "0",
                "songCount" to "0",
            ),
        )
        val result3 = body["searchResult3"] as? JsonObject ?: return emptyList()
        return elementList(result3["artist"]).mapNotNull(::parseArtist)
    }

    fun getArtistInfo2(artistId: String): String? {
        val trimmed = artistId.trim()
        if (trimmed.isEmpty()) return null
        val body = runCatching { call("getArtistInfo2", mapOf("id" to trimmed)) }.getOrNull() ?: return null
        val info = body["artistInfo2"] as? JsonObject ?: return null
        return listOf("largeImageUrl", "mediumImageUrl", "smallImageUrl")
            .asSequence()
            .map { info.str(it).trim() }
            .firstOrNull { isValidRemoteImageUrl(it) }
    }

    fun getAlbumInfo(albumId: String): SubsonicAlbumInfo? {
        val trimmed = albumId.trim()
        if (trimmed.isEmpty()) return null
        val albumInfo = runCatching { call("getAlbumInfo2", mapOf("id" to trimmed)) }.getOrNull()
        val notes = (albumInfo?.get("albumInfo") as? JsonObject)?.str("notes")?.trim().orEmpty()
        val albumBody = runCatching { call("getAlbum", mapOf("id" to trimmed)) }.getOrNull()
        val albumObj = albumBody?.get("album") as? JsonObject
        val label = albumObj?.let(::parseRecordLabel).orEmpty()
        if (notes.isEmpty() && label.isEmpty()) return null
        return SubsonicAlbumInfo(notes = notes, recordLabel = label)
    }

    fun getLyrics(songId: String?, artist: String, title: String): String? {
        if (!songId.isNullOrBlank()) {
            val structured = runCatching { call("getLyricsBySongId", mapOf("id" to songId)) }.getOrNull()
            val list = elementList((structured?.get("lyricsList") as? JsonObject)?.get("structuredLyrics"))
            if (list.isNotEmpty()) {
                parseStructuredLyrics(list)?.let { return it }
            }
        }
        if (artist.isNotBlank() && title.isNotBlank()) {
            val std = runCatching {
                call("getLyrics", mapOf("artist" to artist, "title" to title))
            }.getOrNull()
            val lyricsObj = std?.get("lyrics") as? JsonObject
            val content = lyricsObj?.str("value")?.trim()?.ifEmpty { null }
                ?: lyricsObj?.str("content")?.trim()?.ifEmpty { null }
            if (content != null) return content
        }
        return null
    }

    fun streamUrl(songId: String, maxBitRateKbps: Int, format: String? = null): String {
        val params = LinkedHashMap(authParams())
        params["id"] = songId
        when {
            format == "flac" -> params["format"] = "flac"
            maxBitRateKbps > 0 -> {
                params["maxBitRate"] = maxBitRateKbps.toString()
                params["format"] = format ?: "mp3"
                params["estimateContentLength"] = "true"
            }
            else -> params["format"] = "raw"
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
        val base = linkedMapOf(
            "u" to username,
            "v" to API_VERSION,
            "c" to CLIENT_NAME,
            "f" to "json",
        )
        if (useLegacyAuth) {
            base["p"] = "enc:" + hexEncode(password.toByteArray(Charsets.UTF_8))
        } else {
            val salt = randomSalt()
            base["t"] = md5Hex(password + salt)
            base["s"] = salt
        }
        return base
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

    private fun parseStructuredLyrics(list: List<JsonObject>): String? {
        var plainFallback: String? = null
        for (item in list) {
            val lines = elementList(item["line"])
            if (lines.isEmpty()) continue
            val synced = (item["synced"] as? JsonPrimitive)?.booleanOrNull == true
            val offset = item.intOrDouble("offset") ?: 0
            if (synced) {
                val formatted = lines.mapNotNull { line ->
                    val startMs = line.intOrDouble("start") ?: return@mapNotNull null
                    formatLrcLine(startMs + offset, line.str("value"))
                }
                if (formatted.isNotEmpty()) return formatted.joinToString("\n")
            }
            if (plainFallback == null) {
                val plain = lines.map { it.str("value") }.filter { it.isNotEmpty() }
                if (plain.isNotEmpty()) plainFallback = plain.joinToString("\n")
            }
        }
        return plainFallback
    }

    // Older Subsonic servers serialize single-element lists as a JSON object instead of an array.
    private fun elementList(element: JsonElement?): List<JsonObject> = when (element) {
        is JsonArray -> element.filterIsInstance<JsonObject>()
        is JsonObject -> listOf(element)
        else -> emptyList()
    }

    private fun parseSongList(element: JsonElement?): List<SubsonicSong> =
        elementList(element).mapNotNull(::parseSong)

    private fun parseArtist(o: JsonObject): SubsonicArtist? {
        val id = o.str("id").takeIf { it.isNotEmpty() } ?: return null
        val name = o.str("name").takeIf { it.isNotEmpty() } ?: return null
        return SubsonicArtist(
            id = id,
            name = name,
            coverArt = o.str("coverArt"),
            artistImageUrl = o.str("artistImageUrl").takeIf(::isValidRemoteImageUrl).orEmpty(),
        )
    }

    private fun parseSong(o: JsonObject): SubsonicSong? {
        val id = o.str("id").takeIf { it.isNotEmpty() } ?: return null
        val title = o.str("title").takeIf { it.isNotEmpty() } ?: return null
        val legacyGenre = o.str("genre")
        val genres = parseGenres(o["genres"], legacyGenre)
        val (writers, producers) = parseContributors(o)
        return SubsonicSong(
            id = id,
            title = title,
            album = o.str("album"),
            albumId = o.str("albumId"),
            artist = o.str("artist"),
            artistId = o.str("artistId"),
            displayArtist = o.str("displayArtist"),
            year = o.intOrDouble("year") ?: 0,
            genre = legacyGenre,
            genres = genres,
            durationSec = o.intOrDouble("duration") ?: 0,
            bitRateKbps = o.intOrDouble("bitRate") ?: 0,
            suffix = o.str("suffix"),
            contentType = o.str("contentType"),
            coverArt = o.str("coverArt"),
            samplingRateHz = o.intOrDouble("samplingRate") ?: 0,
            bitDepth = o.intOrDouble("bitDepth") ?: 0,
            isrc = parseIsrc(o["isrc"]),
            writers = writers,
            producers = producers,
            recordLabel = parseRecordLabel(o),
        )
    }

    private fun parseIsrc(element: JsonElement?): String = when (element) {
        is JsonPrimitive -> element.contentOrNull?.trim().orEmpty()
        is JsonArray -> element.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
        else -> ""
    }

    private fun parseGenres(element: JsonElement?, legacyGenre: String): List<String> {
        val result = LinkedHashSet<String>()
        when (element) {
            is JsonArray -> element.forEach { entry ->
                when (entry) {
                    is JsonObject -> entry.str("name").trim().takeIf { it.isNotEmpty() }?.let(result::add)
                    is JsonPrimitive -> entry.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let(result::add)
                    else -> Unit
                }
            }
            is JsonObject -> element.str("name").trim().takeIf { it.isNotEmpty() }?.let(result::add)
            else -> Unit
        }
        legacyGenre.trim().takeIf { it.isNotEmpty() }?.let(result::add)
        return result.toList()
    }

    private fun parseContributors(o: JsonObject): Pair<List<String>, List<String>> {
        val writers = LinkedHashSet<String>()
        val producers = LinkedHashSet<String>()
        for (contributor in elementList(o["contributors"])) {
            val role = contributor.str("role").trim().lowercase()
            val name = ((contributor["artist"] as? JsonObject)?.str("name") ?: contributor.str("name")).trim()
            if (name.isEmpty()) continue
            when {
                role in WRITER_ROLES -> writers += name
                role in PRODUCER_ROLES -> producers += name
            }
        }
        val displayComposer = o.str("displayComposer").trim()
        if (writers.isEmpty() && displayComposer.isNotEmpty()) {
            displayComposer.split(',', ';')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach(writers::add)
        }
        return writers.toList() to producers.toList()
    }

    private fun parseRecordLabel(o: JsonObject): String {
        for (entry in elementList(o["recordLabels"])) {
            val name = entry.str("name").trim()
            if (name.isNotEmpty()) return name
        }
        return o.str("label").trim()
    }

    private fun randomSalt(): String {
        val bytes = ByteArray(8)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(Locale.US, it) }
    }

    private fun md5Hex(input: String): String =
        hexEncode(MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8)))

    private fun hexEncode(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(Locale.US, it) }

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
        private const val LASTFM_PLACEHOLDER_HASH = "2a96cbd8b46e442fc41c2b86b821562f"
        private val IPV4_LITERAL = Regex("""^\d{1,3}(?:\.\d{1,3}){3}$""")
        private val WRITER_ROLES = setOf("composer", "lyricist", "writer", "songwriter", "author")
        private val PRODUCER_ROLES = setOf("producer", "co-producer", "executive producer")
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
        private val random = SecureRandom()
        private val REQUEST_HEADERS = mapOf(
            "Accept" to "application/json",
            "User-Agent" to "Navichy/1.0 (Mochy)",
        )

        fun sanitizeBaseUrl(raw: String): String {
            var trimmed = raw.trim { it.isWhitespace() || it == '\u200B' || it == '\uFEFF' || it == '\u00A0' }
            if (trimmed.isEmpty()) {
                throw SubsonicException("Server URL is not configured")
            }
            if ("#/" in trimmed) {
                trimmed = trimmed.substringBefore("#/")
            }
            if (!trimmed.contains("://")) {
                trimmed = "${inferDefaultScheme(trimmed)}://$trimmed"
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
            var cleanPath = uri.rawPath.orEmpty().trimEnd('/')
            while (cleanPath.endsWith("/app", ignoreCase = true) || cleanPath.endsWith("/rest", ignoreCase = true)) {
                cleanPath = when {
                    cleanPath.endsWith("/app", ignoreCase = true) -> cleanPath.dropLast(4).trimEnd('/')
                    else -> cleanPath.dropLast(5).trimEnd('/')
                }
            }
            return URI(scheme, null, uri.host, uri.port, cleanPath.ifEmpty { null }, null, null)
                .toString()
                .trimEnd('/')
        }

        private fun inferDefaultScheme(rawWithoutScheme: String): String {
            val probe = runCatching { URI("http://$rawWithoutScheme") }.getOrNull() ?: return "https"
            val host = probe.host?.lowercase()?.trim('[', ']') ?: return "https"
            val port = probe.port
            if (port == 443) return "https"
            if (port == 4533) return "http"
            val isIpLiteral = IPV4_LITERAL.matches(host) || ':' in host
            val isLocalDomain = host == "localhost" ||
                host.endsWith(".localhost") ||
                host.endsWith(".local") ||
                host.endsWith(".lan") ||
                host.endsWith(".home") ||
                host.endsWith(".home.arpa") ||
                host.endsWith(".internal")
            return if (isIpLiteral || isLocalDomain) "http" else "https"
        }

        internal fun isValidRemoteImageUrl(url: String): Boolean =
            (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) &&
                LASTFM_PLACEHOLDER_HASH !in url

        fun formatLrcLine(startMs: Int, text: String): String {
            val clamped = startMs.coerceAtLeast(0)
            val mins = clamped / 60_000
            val secs = (clamped % 60_000) / 1_000
            val hundredths = (clamped % 1_000) / 10
            return "[%02d:%02d.%02d] %s".format(Locale.US, mins, secs, hundredths, text)
        }
    }
}
