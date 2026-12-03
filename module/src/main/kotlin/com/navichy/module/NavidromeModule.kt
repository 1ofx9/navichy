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
import java.util.Collections

class NavidromeModule : SourceModule, LyricsModule, MetadataModule, ModuleFields {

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
    )

    override val choices: List<ModuleChoice> = listOf(
        ModuleChoice(
            id = CHOICE_QUALITY,
            label = "Stream",
            options = listOf(
                StreamOption(OPTION_HIRES, "Hi-Res / Source", "Original file stream (24-bit FLAC, ALAC, etc.)"),
                StreamOption(OPTION_LOSSLESS, "Lossless", "Direct stream without transcoding"),
                StreamOption(OPTION_HIGH, "High (320 kbps)", "Transcoded 320 kbps MP3"),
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
    private var cachedClient: SubsonicClient? = null

    private val matches = boundedCache<SubsonicSong>()
    private val misses = boundedCache<Long>()

    override fun attach(host: ModuleHost) {
        this.host = host
        cachedClient = null
    }

    override fun onFields(values: Map<String, String>) {
        val nextUrl = values[FIELD_SERVER_URL].orEmpty().trim()
        val nextUser = values[FIELD_USERNAME].orEmpty().trim()
        val nextPass = values[FIELD_PASSWORD].orEmpty()

        val changed = nextUrl != serverUrl || nextUser != username || nextPass != password
        serverUrl = nextUrl
        username = nextUser
        password = nextPass

        if (changed) {
            cachedClient = null
            matches.clear()
            misses.clear()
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
        cachedClient = null
        matches.clear()
        misses.clear()
        host?.storage?.set(KEY_UNREACHABLE, null)
    }

    override suspend fun resolve(track: TrackQuery, picks: Map<String, String>): ResolveResult =
        diagnose(track, picks) {}

    override suspend fun diagnose(
        track: TrackQuery,
        picks: Map<String, String>,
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
        if (isMissed(key)) {
            report(DiagnosticStep("Find the song", false, "Not on Navidrome"))
            return ResolveResult.NotFound("Not on Navidrome")
        }

        report(DiagnosticStep("Find the song", null, "Searching Navidrome…"))
        val song = try {
            lookupSong(client, track, key)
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

        val maxBitRate = qualityToMaxBitRate(picks[CHOICE_QUALITY] ?: OPTION_HIRES)
        val streamUrl = client.streamUrl(song.id, maxBitRate)
        val codec = if (maxBitRate > 0) "MP3" else song.codecBadge()
        val qualityLabel = when (maxBitRate) {
            128 -> "Low"
            320 -> "High"
            else -> song.qualityLabel()
        }

        report(DiagnosticStep("Stream", true, qualityLabel))
        val catalog = song.toCatalogTrack()
        return ResolveResult.Found(
            SourceStream(
                url = streamUrl,
                format = StreamFormat.Progressive,
                sourceLabel = info.name,
                qualityLabel = qualityLabel,
                codec = codec,
                sampleRateHz = if (maxBitRate == 0) song.samplingRateHz.takeIf { it > 0 } else null,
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

        val meta = TrackMetadata(
            album = detailed.album.takeIf { it.isNotBlank() },
            releaseDate = detailed.year.takeIf { it > 0 }?.toString(),
            genres = detailed.genre.takeIf { it.isNotBlank() }?.let(::listOf).orEmpty(),
            coverUrl = detailed.coverArt.takeIf { it.isNotBlank() }?.let { client.coverArtUrl(it, 800) },
            isrc = detailed.isrc.takeIf { it.isNotBlank() },
        )
        return meta.takeIf { it != TrackMetadata() }
    }

    private fun needsDetailFetch(song: SubsonicSong): Boolean =
        song.album.isBlank() || song.year <= 0 || song.genre.isBlank() || song.coverArt.isBlank()

    private fun isMissed(key: String): Boolean {
        val missedAt = misses[key] ?: return false
        if (System.currentTimeMillis() - missedAt < MISS_MEMORY_MS) return true
        misses.remove(key)
        return false
    }

    private fun lookupSong(client: SubsonicClient, track: TrackQuery, key: String): SubsonicSong? {
        matches[key]?.let { return it }
        if (track.title.isBlank()) return null
        val found = findBestMatch(client, track)
        host?.storage?.set(KEY_UNREACHABLE, null)
        if (found != null) {
            matches[key] = found
            misses.remove(key)
        } else {
            misses[key] = System.currentTimeMillis()
        }
        return found
    }

    private fun findBestMatch(client: SubsonicClient, track: TrackQuery): SubsonicSong? {
        val coreTitle = TrackMatcher.core(track.title).ifBlank { track.title.trim() }
        val firstArtist = track.artists.firstOrNull().orEmpty().trim()
        val primaryQuery = listOf(coreTitle, firstArtist).filter { it.isNotBlank() }.joinToString(" ")

        rankCandidates(track, client.searchSongs(primaryQuery, count = 20))?.let { return it }

        if (firstArtist.isNotBlank() && coreTitle.isNotBlank()) {
            rankCandidates(track, client.searchSongs(coreTitle, count = 20))?.let { return it }
        }
        return null
    }

    private fun rankCandidates(track: TrackQuery, songs: List<SubsonicSong>): SubsonicSong? {
        if (songs.isEmpty()) return null
        val paired = songs.map { it to it.toCatalogTrack() }
        val best = TrackMatcher.ranked(track, paired.map { it.second }).firstOrNull() ?: return null
        return paired.firstOrNull { it.second === best.track }?.first
    }

    private fun requireClient(): SubsonicClient {
        cachedClient?.let { return it }
        val activeHost = host ?: throw SubsonicException("Module not attached")
        if (serverUrl.isBlank()) throw SubsonicException("Server URL is not configured in Options")
        if (username.isBlank()) throw SubsonicException("Username is not configured in Options")
        return SubsonicClient(serverUrl, username, password, activeHost).also { cachedClient = it }
    }

    private fun buildClientOrNull(): SubsonicClient? = runCatching { requireClient() }.getOrNull()

    private fun markUnreachable(reason: String) {
        host?.storage?.set(KEY_UNREACHABLE, reason)
        host?.storage?.set(KEY_UNREACHABLE_AT, System.currentTimeMillis().toString())
    }

    private fun trackCacheKey(track: TrackQuery): String =
        "${track.title}|${track.artists.joinToString(",")}|${track.durationMs ?: ""}|${track.isrc.orEmpty()}"

    companion object {
        const val ID = "navichy"
        const val VERSION = "1.0.4"

        const val FIELD_SERVER_URL = "server_url"
        const val FIELD_USERNAME = "username"
        const val FIELD_PASSWORD = "password"

        const val CHOICE_QUALITY = "quality"
        const val OPTION_HIRES = "hires"
        const val OPTION_LOSSLESS = "lossless"
        const val OPTION_HIGH = "high"
        const val OPTION_LOW = "low"

        private const val MAX_CACHE_ENTRIES = 500
        private const val KEY_UNREACHABLE = "unreachable"
        private const val KEY_UNREACHABLE_AT = "unreachable_at"
        private const val MISS_MEMORY_MS = 30L * 60 * 1000
        private const val UNREACHABLE_RETRY_MS = 10L * 60 * 1000

        private fun <V> boundedCache(): MutableMap<String, V> = Collections.synchronizedMap(
            object : LinkedHashMap<String, V>(64, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>): Boolean =
                    size > MAX_CACHE_ENTRIES
            },
        )

        internal fun qualityToMaxBitRate(quality: String): Int = when (quality.trim().lowercase()) {
            OPTION_LOW, "128" -> 128
            OPTION_HIGH, "320" -> 320
            else -> 0
        }
    }
}
