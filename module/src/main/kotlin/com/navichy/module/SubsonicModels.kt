package com.navichy.module

import com.mochyy.mochymusic.module.CatalogTrack

internal data class SubsonicSong(
    val id: String,
    val title: String,
    val album: String = "",
    val albumId: String = "",
    val artist: String = "",
    val artistId: String = "",
    val displayArtist: String = "",
    val year: Int = 0,
    val genre: String = "",
    val genres: List<String> = emptyList(),
    val durationSec: Int = 0,
    val bitRateKbps: Int = 0,
    val suffix: String = "",
    val contentType: String = "",
    val coverArt: String = "",
    val samplingRateHz: Int = 0,
    val bitDepth: Int = 0,
    val isrc: String = "",
    val writers: List<String> = emptyList(),
    val producers: List<String> = emptyList(),
    val recordLabel: String = "",
) {
    fun effectiveArtist(): String = displayArtist.ifBlank { artist }

    fun effectiveGenres(): List<String> = when {
        genres.isNotEmpty() -> genres
        genre.isNotBlank() -> listOf(genre)
        else -> emptyList()
    }

    fun codecBadge(): String? = when (suffix.lowercase()) {
        "flac" -> "FLAC"
        "alac" -> "ALAC"
        "m4a" -> if (contentType.contains("alac", ignoreCase = true)) "ALAC" else "AAC"
        "aac" -> "AAC"
        "mp3" -> "MP3"
        "opus" -> "Opus"
        "ogg", "oga" -> {
            val ct = contentType.lowercase()
            when {
                "flac" in ct -> "FLAC"
                "opus" in ct -> "Opus"
                else -> "Vorbis"
            }
        }
        "wav", "aiff", "aif" -> "PCM"
        "wma" -> "WMA"
        "wv" -> "WavPack"
        "ape" -> "APE"
        "dsf", "dff" -> "DSD"
        else -> suffix.takeIf { it.isNotBlank() }?.uppercase()
    }

    fun qualityLabel(): String {
        val badge = codecBadge()
        val isLossless = badge in setOf("FLAC", "ALAC", "PCM", "WavPack", "APE", "DSD")
        if (isLossless) {
            val base = if (bitDepth > 16 || samplingRateHz > 48_000) "Hi-Res Lossless" else "Lossless"
            return formatLosslessDetail(base)
        }
        return if (bitRateKbps >= 256) "High" else "Low"
    }

    fun formatLosslessDetail(base: String): String {
        val details = buildList {
            if (bitDepth > 0) add("${bitDepth}-bit")
            if (samplingRateHz > 0) {
                val rate = if (samplingRateHz % 1000 == 0) {
                    "${samplingRateHz / 1000} kHz"
                } else {
                    String.format(java.util.Locale.US, "%.1f kHz", samplingRateHz / 1000.0)
                }
                add(rate)
            }
        }
        return if (details.isEmpty()) base else "$base · ${details.joinToString(" / ")}"
    }

    fun toCatalogTrack(): CatalogTrack = CatalogTrack(
        id = id,
        title = title,
        artist = effectiveArtist(),
        album = album.takeIf { it.isNotBlank() },
        durationMs = durationSec.takeIf { it > 0 }?.toLong()?.times(1000L),
        isrc = isrc.takeIf { it.isNotBlank() },
    )
}

internal data class SubsonicArtist(
    val id: String,
    val name: String,
    val coverArt: String = "",
    val artistImageUrl: String = "",
)

internal data class SubsonicAlbumInfo(
    val notes: String = "",
    val recordLabel: String = "",
)

internal class SubsonicException(
    message: String,
    val isAuthError: Boolean = false,
) : RuntimeException(message)
