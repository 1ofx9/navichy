package com.navichy.module

import com.mochyy.mochymusic.module.CatalogTrack

internal data class SubsonicSong(
    val id: String,
    val title: String,
    val album: String = "",
    val artist: String = "",
    val displayArtist: String = "",
    val year: Int = 0,
    val genre: String = "",
    val durationSec: Int = 0,
    val bitRateKbps: Int = 0,
    val suffix: String = "",
    val contentType: String = "",
    val coverArt: String = "",
    val samplingRateHz: Int = 0,
    val bitDepth: Int = 0,
    val isrc: String = "",
) {
    fun effectiveArtist(): String = displayArtist.ifBlank { artist }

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
            return if (bitDepth > 16 || samplingRateHz > 48_000) "Hi-Res Lossless" else "Lossless"
        }
        return if (bitRateKbps >= 256) "High" else "Low"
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

internal class SubsonicException(
    message: String,
    val isAuthError: Boolean = false,
) : RuntimeException(message)
