package com.navichy.module

import com.mochyy.mochymusic.module.AccountState
import com.mochyy.mochymusic.module.DiagnosticStep
import com.mochyy.mochymusic.module.FieldKind
import com.mochyy.mochymusic.module.LyricsModule
import com.mochyy.mochymusic.module.MODULE_API_VERSION
import com.mochyy.mochymusic.module.MatchedTrack
import com.mochyy.mochymusic.module.MetadataModule
import com.mochyy.mochymusic.module.ModuleChoice
import com.mochyy.mochymusic.module.ModuleFeature
import com.mochyy.mochymusic.module.ModuleField
import com.mochyy.mochymusic.module.ModuleFields
import com.mochyy.mochymusic.module.ModuleHost
import com.mochyy.mochymusic.module.ModuleInfo
import com.mochyy.mochymusic.module.NO_ACCOUNT_LABEL
import com.mochyy.mochymusic.module.ResolveResult
import com.mochyy.mochymusic.module.SourceModule
import com.mochyy.mochymusic.module.SourceStream
import com.mochyy.mochymusic.module.StreamFormat
import com.mochyy.mochymusic.module.StreamOption
import com.mochyy.mochymusic.module.TrackMatcher
import com.mochyy.mochymusic.module.TrackMetadata
import com.mochyy.mochymusic.module.TrackQuery
import java.text.Normalizer
import java.util.Collections

open class NavidromeModule : SourceModule, LyricsModule, MetadataModule, ModuleFields {

    override val info = ModuleInfo(
        id = ID,
        name = "Navichy",
        version = VERSION,
        description = "Stream directly from your Navidrome or Subsonic server.",
        apiVersion = MODULE_API_VERSION,
        sourceUrl = "https://github.com/1ofx9/navichy",
        author = "1ofx9",
    )

    override val adds: Set<ModuleFeature> = setOf(
        ModuleFeature.AudioSource,
        ModuleFeature.Lyrics,
        ModuleFeature.Metadata,
    )

    override val fields: List<ModuleField> = listOf(
        ModuleField(
            id = FIELD_SERVER_URL,
            label = "Server URL",
            kind = FieldKind.Text,
            hint = "https://music.example.com or http://100.x.x.x:4533",
            description = "Navidrome / Subsonic server address",
        ),
        ModuleField(
            id = FIELD_USERNAME,
            label = "Username",
            kind = FieldKind.Text,
            hint = "admin",
            description = "Navidrome username",
        ),
        ModuleField(
            id = FIELD_PASSWORD,
            label = "Password",
            kind = FieldKind.Text,
            hint = "password",
            description = "Navidrome password",
        ),
        ModuleField(
            id = FIELD_AUTH_MODE,
            label = "Auth mode",
            kind = FieldKind.Select,
            default = AUTH_TOKEN,
            options = listOf(
                StreamOption(AUTH_TOKEN, "Token (MD5 + salt)", "Recommended for Navidrome and Subsonic 1.13+"),
                StreamOption(AUTH_LEGACY, "Legacy (hex password)", "Fallback for older Subsonic proxies or LDAP setups"),
            ),
            description = "Subsonic authentication method",
        ),
    )

    override val choices: List<ModuleChoice> = listOf(
        ModuleChoice(
            id = CHOICE_QUALITY,
            label = "Stream",
            options = listOf(
                StreamOption(OPTION_HIRES, "Hi-Res / Source", "Original file stream (24-bit FLAC, ALAC, etc.)"),
                StreamOption(OPTION_LOSSLESS, "Lossless", "Direct stream without transcoding"),
                StreamOption(OPTION_FLAC, "FLAC (Server Transcode)", "Server-side lossless FLAC stream"),
                StreamOption(OPTION_HIGH, "High (320 kbps)", "Transcoded 320 kbps MP3"),
                StreamOption(OPTION_OPUS, "Opus (192 kbps)", "High-efficiency 192 kbps Opus stream"),
                StreamOption(OPTION_LOW, "Low (128 kbps)", "Transcoded 128 kbps MP3"),
            ),
        ),
    )

    @Volatile
    private var host: ModuleHost? = null

    @Volatile
    private var serverUrl: String = ""

    @Volatile
    private var username: String = ""

    @Volatile
    private var password: String = ""

    @Volatile
    private var authMode: String = AUTH_TOKEN

    @Volatile
    private var cachedClient: SubsonicClient? = null

    private val clientLock = Any()
    private val songPool = boundedCache<SubsonicSong>()
    private val matches = boundedCache<SubsonicSong>()
    private val misses = boundedCache<Long>()
    private val artistImages = boundedCache<String>()
    private val albumInfos = boundedCache<SubsonicAlbumInfo>()

    override fun attach(host: ModuleHost) {
        synchronized(clientLock) {
            this.host = host
            cachedClient = null
            // Mochy's SandboxBridge replays attach() without onFields() after an idle sandbox restart,
            // so restore previously mirrored field values when this instance starts unconfigured.
            if (serverUrl.isBlank() && username.isBlank()) {
                val savedUrl = host.storage.get(KEY_CFG_URL).orEmpty().trim()
                val savedUser = host.storage.get(KEY_CFG_USER).orEmpty().trim()
                val savedPass = host.storage.get(KEY_CFG_PASS).orEmpty()
                val savedAuth = host.storage.get(KEY_CFG_AUTH).orEmpty().trim().lowercase()
                    .takeIf { it == AUTH_TOKEN || it == AUTH_LEGACY } ?: AUTH_TOKEN
                if (savedUrl.isNotEmpty() || savedUser.isNotEmpty() || savedPass.isNotEmpty()) {
                    serverUrl = savedUrl
                    username = savedUser
                    password = savedPass
                    authMode = savedAuth
                }
            }
        }
    }

    override fun onFields(values: Map<String, String>) {
        val nextUrl = values[FIELD_SERVER_URL].orEmpty().trim()
        val nextUser = values[FIELD_USERNAME].orEmpty().trim()
        val nextPass = values[FIELD_PASSWORD].orEmpty()
        val nextAuth = values[FIELD_AUTH_MODE].orEmpty().trim().lowercase()
            .takeIf { it == AUTH_TOKEN || it == AUTH_LEGACY } ?: AUTH_TOKEN

        val changed: Boolean
        synchronized(clientLock) {
            changed = nextUrl != serverUrl || nextUser != username || nextPass != password || nextAuth != authMode
            serverUrl = nextUrl
            username = nextUser
            password = nextPass
            authMode = nextAuth
            if (changed) {
                cachedClient = null
            }
        }

        host?.storage?.let { storage ->
            storage.set(KEY_CFG_URL, nextUrl.ifEmpty { null })
            storage.set(KEY_CFG_USER, nextUser.ifEmpty { null })
            storage.set(KEY_CFG_PASS, nextPass.ifEmpty { null })
            storage.set(KEY_CFG_AUTH, nextAuth)
        }

        if (changed) {
            clearCaches()
            host?.storage?.set(KEY_UNREACHABLE, null)
        }
    }

    override fun accountState(): AccountState {
        val reason = host?.storage?.get(KEY_UNREACHABLE)
        if (reason != null) {
            val markedAt = host?.storage?.get(KEY_UNREACHABLE_AT)?.toLongOrNull() ?: 0L
            if (System.currentTimeMillis() - markedAt < UNREACHABLE_RETRY_MS) {
                return AccountState.Expired(reason)
            }
        }
        // Return SignedIn before configuration so Mochy keeps the module toggle enabled.
        return if (serverUrl.isNotBlank() && username.isNotBlank()) {
            AccountState.SignedIn("Configured · $username")
        } else {
            AccountState.SignedIn(NO_ACCOUNT_LABEL)
        }
    }

    override suspend fun verifyAccount(): AccountState {
        val client = try {
            requireClient()
        } catch (e: SubsonicException) {
            return AccountState.Expired(e.message ?: "Enter Server URL and Username in Options")
        }

        return try {
            val apiVersion = client.ping()
            host?.storage?.set(KEY_UNREACHABLE, null)
            misses.clear()
            AccountState.SignedIn("Connected (Subsonic $apiVersion)")
        } catch (e: SubsonicException) {
            val reason = e.message ?: "Navidrome connection failed"
            markUnreachable(reason)
            AccountState.Expired(reason)
        } catch (e: Exception) {
            val reason = e.message ?: "Unable to reach Navidrome server"
            markUnreachable(reason)
            AccountState.Expired(reason)
        }
    }

    override fun signOut() {
        synchronized(clientLock) {
            cachedClient = null
        }
        clearCaches()
        host?.storage?.set(KEY_UNREACHABLE, null)
    }

    override suspend fun resolve(track: TrackQuery, picks: Map<String, String>): ResolveResult =
        resolveInternal(track, picks, bypassMissCache = false) {}

    override suspend fun diagnose(
        track: TrackQuery,
        picks: Map<String, String>,
        report: (DiagnosticStep) -> Unit,
    ): ResolveResult =
        resolveInternal(track, picks, bypassMissCache = true, report = report)

    private fun resolveInternal(
        track: TrackQuery,
        picks: Map<String, String>,
        bypassMissCache: Boolean,
        report: (DiagnosticStep) -> Unit,
    ): ResolveResult {
        val client = try {
            requireClient()
        } catch (e: SubsonicException) {
            val msg = e.message ?: "Server URL and Username are required"
            report(DiagnosticStep("Configure", false, msg))
            return ResolveResult.Unavailable(msg)
        }

        val key = trackCacheKey(track)
        if (!bypassMissCache && isMissed(key)) {
            report(DiagnosticStep("Find the song", false, "Not on Navidrome"))
            return ResolveResult.NotFound("Not on Navidrome")
        }

        report(DiagnosticStep("Find the song", null, "Searching Navidrome…"))
        val song = try {
            lookupSong(client, track, key, bypassMissCache)
        } catch (e: SubsonicException) {
            val msg = e.message ?: "Navidrome request failed"
            if (e.isAuthError) markUnreachable(msg)
            report(DiagnosticStep("Find the song", false, msg))
            return ResolveResult.Unavailable(msg)
        } catch (e: Exception) {
            val msg = e.message ?: "Navidrome didn't answer"
            report(DiagnosticStep("Find the song", false, msg))
            return ResolveResult.Unavailable(msg)
        }

        if (song == null) {
            report(DiagnosticStep("Find the song", false, "No matching recording of “${track.title}”"))
            return ResolveResult.NotFound("No matching recording on Navidrome")
        }

        report(DiagnosticStep("Find the song", true, "${song.title} · ${song.effectiveArtist()}"))
        report(DiagnosticStep("Stream", null, "Preparing stream URL…"))

        val spec = streamSpecFor(picks[CHOICE_QUALITY] ?: OPTION_HIRES, song)
        val streamUrl = client.streamUrl(song.id, spec.maxBitRate, spec.format)

        report(DiagnosticStep("Stream", true, spec.qualityLabel))
        val catalog = song.toCatalogTrack()
        return ResolveResult.Found(
            SourceStream(
                url = streamUrl,
                format = StreamFormat.Progressive,
                sourceLabel = info.name,
                qualityLabel = spec.qualityLabel,
                codec = spec.codec,
                sampleRateHz = spec.sampleRateHz,
                matched = MatchedTrack(
                    id = song.id,
                    title = song.title,
                    artist = song.effectiveArtist(),
                    album = song.album.takeIf { it.isNotBlank() },
                    durationMs = catalog.durationMs,
                    confidence = TrackMatcher.score(track, catalog),
                ),
            ),
        )
    }

    override suspend fun lyrics(track: TrackQuery): String? {
        val client = buildClientOrNull() ?: return null
        val key = trackCacheKey(track)
        val matched = if (isMissed(key)) null else runCatching { lookupSong(client, track, key) }.getOrNull()
        val artist = matched?.effectiveArtist()?.ifBlank { null } ?: track.artists.firstOrNull().orEmpty()
        val title = matched?.title?.ifBlank { null } ?: track.title
        return runCatching { client.getLyrics(matched?.id, artist, title) }.getOrNull()
    }

    override suspend fun metadata(track: TrackQuery): TrackMetadata? {
        val client = buildClientOrNull() ?: return null
        val key = trackCacheKey(track)
        if (isMissed(key)) return null
        val matched = runCatching { lookupSong(client, track, key) }.getOrNull() ?: return null
        val detailed = if (needsDetailFetch(matched)) {
            runCatching { client.getSong(matched.id) }.getOrNull() ?: matched
        } else {
            matched
        }
        val albumInfo = detailed.albumId.takeIf { it.isNotBlank() }?.let { albumId ->
            albumInfos[albumId] ?: runCatching { client.getAlbumInfo(albumId) }.getOrNull()
                .let { info -> (info ?: SubsonicAlbumInfo()).also { albumInfos[albumId] = it } }
        }

        val meta = TrackMetadata(
            album = detailed.album.takeIf { it.isNotBlank() },
            releaseDate = detailed.year.takeIf { it > 0 }?.toString(),
            genres = detailed.effectiveGenres(),
            writers = detailed.writers,
            producers = detailed.producers,
            label = detailed.recordLabel.ifBlank { albumInfo?.recordLabel.orEmpty() }.takeIf { it.isNotBlank() },
            about = albumInfo?.notes?.takeIf { it.isNotBlank() },
            coverUrl = detailed.coverArt.takeIf { it.isNotBlank() }?.let { client.coverArtUrl(it, COVER_ART_SIZE) },
            isrc = detailed.isrc.takeIf { it.isNotBlank() },
        )
        return meta.takeIf { it != TrackMetadata() }
    }

    protected fun searchCoverEntries(track: TrackQuery): List<Pair<String, Float>> {
        val client = buildClientOrNull() ?: return emptyList()
        val key = trackCacheKey(track)
        matches[key]?.let { cached ->
            val coverId = cached.coverArt.takeIf { it.isNotBlank() } ?: return emptyList()
            val score = TrackMatcher.score(track, cached.toCatalogTrack())
            return listOf(client.coverArtUrl(coverId, LARGE_COVER_ART_SIZE) to score)
        }
        if (isMissed(key) || track.title.isBlank()) return emptyList()
        val ranked = runCatching { searchRankedMatches(client, track) }.getOrNull() ?: return emptyList()
        if (ranked.isEmpty()) {
            misses[key] = System.currentTimeMillis()
            return emptyList()
        }
        matches[key] = ranked.first().first
        misses.remove(key)
        return ranked.distinctBy { it.first.coverArt }.mapNotNull { (song, score) ->
            val coverId = song.coverArt.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            client.coverArtUrl(coverId, LARGE_COVER_ART_SIZE) to score
        }
    }

    protected fun resolveArtistImageUrl(artistName: String): String? {
        val client = buildClientOrNull() ?: return null
        val trimmedName = artistName.trim()
        if (trimmedName.isEmpty()) return null
        val folded = foldArtistName(trimmedName)
        if (folded.isEmpty()) return null
        artistImages[folded]?.let { return it }

        val candidates = runCatching { client.searchArtists(trimmedName, count = 5) }.getOrNull().orEmpty()
        val artist = candidates.firstOrNull { foldArtistName(it.name) == folded }
            ?: candidates.firstOrNull { foldArtistName(it.name).startsWith(folded) }
            ?: return null

        val imageUrl = artist.artistImageUrl.takeIf { it.isNotBlank() }
            ?: artist.coverArt.takeIf { it.isNotBlank() }?.let { client.coverArtUrl(it, COVER_ART_SIZE) }
            ?: client.getArtistInfo2(artist.id)

        if (!imageUrl.isNullOrBlank()) {
            artistImages[folded] = imageUrl
        }
        return imageUrl
    }

    private fun needsDetailFetch(song: SubsonicSong): Boolean =
        song.album.isBlank() || song.year <= 0 || song.effectiveGenres().isEmpty() || song.coverArt.isBlank()

    private fun isMissed(key: String): Boolean {
        val missedAt = misses[key] ?: return false
        if (System.currentTimeMillis() - missedAt < MISS_MEMORY_MS) return true
        misses.remove(key)
        return false
    }

    private fun lookupSong(
        client: SubsonicClient,
        track: TrackQuery,
        key: String,
        bypassMissCache: Boolean = false,
    ): SubsonicSong? {
        if (!bypassMissCache) {
            matches[key]?.let { return it }
            val pooled = synchronized(songPool) { songPool.values.toList() }
            if (pooled.isNotEmpty()) {
                val bestPooled = rankCandidates(track, pooled).firstOrNull()
                if (bestPooled != null && bestPooled.second >= POOL_HIT_THRESHOLD) {
                    matches[key] = bestPooled.first
                    misses.remove(key)
                    return bestPooled.first
                }
            }
        }
        if (track.title.isBlank()) return null
        val found = searchRankedMatches(client, track).firstOrNull()?.first
        host?.storage?.set(KEY_UNREACHABLE, null)
        if (found != null) {
            matches[key] = found
            misses.remove(key)
        } else {
            misses[key] = System.currentTimeMillis()
        }
        return found
    }

    private fun searchRankedMatches(client: SubsonicClient, track: TrackQuery): List<Pair<SubsonicSong, Float>> {
        val coreTitle = TrackMatcher.core(track.title).ifBlank { track.title.trim() }
        val firstArtist = track.artists.firstOrNull().orEmpty().trim()
        val primaryQuery = listOf(coreTitle, firstArtist).filter { it.isNotBlank() }.joinToString(" ")
        val cleanTitle = PUNCTUATION_REGEX.replace(coreTitle, " ").replace(MULTI_SPACE_REGEX, " ").trim()
        val queries = listOf(primaryQuery, coreTitle, cleanTitle)
            .filter { it.isNotBlank() }
            .distinct()

        val candidates = LinkedHashMap<String, SubsonicSong>()
        for (query in queries) {
            val found = client.searchSongs(query, count = 20)
            for (song in found) {
                candidates[song.id] = song
                songPool[song.id] = song
            }
            val currentRanked = rankCandidates(track, candidates.values.toList())
            val bestScore = currentRanked.firstOrNull()?.second ?: 0f
            if (bestScore >= EARLY_STOP_THRESHOLD) return currentRanked
        }
        return rankCandidates(track, candidates.values.toList())
    }

    private fun rankCandidates(track: TrackQuery, songs: List<SubsonicSong>): List<Pair<SubsonicSong, Float>> {
        if (songs.isEmpty()) return emptyList()
        val paired = songs.map { it to it.toCatalogTrack() }
        val ranked = TrackMatcher.ranked(track, paired.map { it.second })
        return ranked.mapNotNull { scored ->
            paired.firstOrNull { it.second === scored.track }?.first?.let { it to scored.score }
        }
    }

    private fun requireClient(): SubsonicClient {
        synchronized(clientLock) {
            cachedClient?.let { return it }
            val activeHost = host ?: throw SubsonicException("Module not attached")
            if (serverUrl.isBlank()) throw SubsonicException("Server URL is not configured in Options")
            if (username.isBlank()) throw SubsonicException("Username is not configured in Options")
            return SubsonicClient(
                rawBaseUrl = serverUrl,
                username = username,
                password = password,
                host = activeHost,
                useLegacyAuth = authMode == AUTH_LEGACY,
            ).also { cachedClient = it }
        }
    }

    private fun clearCaches() {
        songPool.clear()
        matches.clear()
        misses.clear()
        artistImages.clear()
        albumInfos.clear()
    }

    private fun buildClientOrNull(): SubsonicClient? = runCatching { requireClient() }.getOrNull()

    private fun markUnreachable(reason: String) {
        host?.storage?.set(KEY_UNREACHABLE, reason)
        host?.storage?.set(KEY_UNREACHABLE_AT, System.currentTimeMillis().toString())
    }

    private fun trackCacheKey(track: TrackQuery): String =
        "${track.title}|${track.artists.joinToString(",")}|${track.durationMs ?: ""}|${track.isrc.orEmpty()}"

    private data class StreamSpec(
        val maxBitRate: Int,
        val format: String?,
        val codec: String?,
        val qualityLabel: String,
        val sampleRateHz: Int?,
    )

    companion object {
        const val ID = "navichy"
        const val VERSION = "1.0.9"

        const val FIELD_SERVER_URL = "server_url"
        const val FIELD_USERNAME = "username"
        const val FIELD_PASSWORD = "password"
        const val FIELD_AUTH_MODE = "auth_mode"

        const val AUTH_TOKEN = "token"
        const val AUTH_LEGACY = "legacy"

        const val CHOICE_QUALITY = "quality"
        const val OPTION_HIRES = "hires"
        const val OPTION_LOSSLESS = "lossless"
        const val OPTION_FLAC = "flac"
        const val OPTION_HIGH = "high"
        const val OPTION_OPUS = "opus"
        const val OPTION_LOW = "low"

        private const val COVER_ART_SIZE = 800
        internal const val LARGE_COVER_ART_SIZE = 1200
        private const val MAX_CACHE_ENTRIES = 500
        private const val POOL_HIT_THRESHOLD = 0.86f
        private const val EARLY_STOP_THRESHOLD = 0.85f
        private const val KEY_UNREACHABLE = "unreachable"
        private const val KEY_UNREACHABLE_AT = "unreachable_at"
        private const val KEY_CFG_URL = "cfg_server_url"
        private const val KEY_CFG_USER = "cfg_username"
        private const val KEY_CFG_PASS = "cfg_password"
        private const val KEY_CFG_AUTH = "cfg_auth_mode"
        private const val MISS_MEMORY_MS = 30L * 60 * 1000
        private const val UNREACHABLE_RETRY_MS = 10L * 60 * 1000
        private val PUNCTUATION_REGEX = Regex("""[^\p{L}\p{N}\s]+""")
        private val MULTI_SPACE_REGEX = Regex("""\s+""")
        private val COMBINING_MARKS_REGEX = Regex("""\p{InCombiningDiacriticalMarks}+""")

        private fun foldArtistName(name: String): String {
            val normalized = Normalizer.normalize(name, Normalizer.Form.NFKD)
            return COMBINING_MARKS_REGEX.replace(normalized, "").lowercase().trim()
        }

        private fun <V> boundedCache(): MutableMap<String, V> = Collections.synchronizedMap(
            object : LinkedHashMap<String, V>(64, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>): Boolean =
                    size > MAX_CACHE_ENTRIES
            },
        )

        internal fun qualityToMaxBitRate(quality: String): Int = when (quality.trim().lowercase()) {
            OPTION_LOW, "128" -> 128
            OPTION_OPUS, "192" -> 192
            OPTION_HIGH, "320" -> 320
            else -> 0
        }

        private fun streamSpecFor(quality: String, song: SubsonicSong): StreamSpec =
            when (quality.trim().lowercase()) {
                OPTION_LOW, "128" -> StreamSpec(128, "mp3", "MP3", "Low", null)
                OPTION_OPUS, "192" -> StreamSpec(192, "opus", "Opus", "Opus 192", null)
                OPTION_HIGH, "320" -> StreamSpec(320, "mp3", "MP3", "High", null)
                OPTION_FLAC -> StreamSpec(
                    0,
                    "flac",
                    "FLAC",
                    song.formatLosslessDetail("FLAC"),
                    song.samplingRateHz.takeIf { it > 0 },
                )
                else -> StreamSpec(
                    0,
                    null,
                    song.codecBadge(),
                    song.qualityLabel(),
                    song.samplingRateHz.takeIf { it > 0 },
                )
            }
    }
}
