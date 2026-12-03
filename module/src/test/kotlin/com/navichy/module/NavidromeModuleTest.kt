package com.navichy.module

import com.mochyy.mochymusic.module.AccountState
import com.mochyy.mochymusic.module.HttpResponse
import com.mochyy.mochymusic.module.ResolveResult
import com.mochyy.mochymusic.module.StreamFormat
import com.mochyy.mochymusic.module.TrackQuery
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavidromeModuleTest {

    @Test
    fun resolveLyricsAndMetadataWorkWithoutRedundantGetSong() = runBlocking {
        var getSongCalls = 0
        val host = FakeHost { req ->
            when {
                "ping.view" in req.url -> HttpResponse(
                    200,
                    """{"subsonic-response":{"status":"ok","version":"1.16.1"}}""".toByteArray(),
                )
                "search3.view" in req.url -> HttpResponse(
                    200,
                    """
                    {
                      "subsonic-response": {
                        "status": "ok",
                        "searchResult3": {
                          "song": [
                            {
                              "id": "song-99",
                              "title": "Eastside (with Halsey & Khalid)",
                              "album": "Eastside",
                              "artist": "benny blanco",
                              "displayArtist": "benny blanco, Halsey, Khalid",
                              "year": 2018,
                              "genre": "Pop",
                              "duration": 173,
                              "suffix": "flac",
                              "samplingRate": 44100,
                              "bitDepth": 16,
                              "coverArt": "cov-99"
                            }
                          ]
                        }
                      }
                    }
                    """.trimIndent().toByteArray(),
                )
                "getLyricsBySongId.view" in req.url -> HttpResponse(
                    200,
                    """
                    {
                      "subsonic-response": {
                        "status": "ok",
                        "lyricsList": {
                          "structuredLyrics": [
                            {
                              "synced": true,
                              "line": [{ "start": 5000, "value": "When I was young" }]
                            }
                          ]
                        }
                      }
                    }
                    """.trimIndent().toByteArray(),
                )
                "getSong.view" in req.url -> {
                    getSongCalls++
                    HttpResponse(404, ByteArray(0))
                }
                else -> HttpResponse(404, ByteArray(0))
            }
        }

        val module = NavidromeModule()
        module.attach(host)
        module.onFields(
            mapOf(
                NavidromeModule.FIELD_SERVER_URL to "http://100.64.0.5:4533/",
                NavidromeModule.FIELD_USERNAME to "subash",
                NavidromeModule.FIELD_PASSWORD to "secret",
            ),
        )

        val verified = module.verifyAccount()
        assertTrue(verified is AccountState.SignedIn)

        val query = TrackQuery(
            title = "Eastside",
            artists = listOf("benny blanco", "Halsey", "Khalid"),
            durationMs = 173_000L,
        )

        val lossless = module.resolve(query, mapOf(NavidromeModule.CHOICE_QUALITY to NavidromeModule.OPTION_LOSSLESS))
        assertTrue(lossless is ResolveResult.Found)
        val stream = (lossless as ResolveResult.Found).stream
        assertEquals(StreamFormat.Progressive, stream.format)
        assertEquals("FLAC", stream.codec)
        assertEquals("Lossless", stream.qualityLabel)
        assertEquals(44_100, stream.sampleRateHz)
        assertTrue(stream.url.startsWith("http://100.64.0.5:4533/rest/stream.view?"))
        assertTrue("format=raw" in stream.url)

        val high = module.resolve(query, mapOf(NavidromeModule.CHOICE_QUALITY to NavidromeModule.OPTION_HIGH))
        val highStream = (high as ResolveResult.Found).stream
        assertEquals("MP3", highStream.codec)
        assertEquals("High", highStream.qualityLabel)
        assertTrue("maxBitRate=320" in highStream.url)

        val lyrics = module.lyrics(query)
        assertEquals("[00:05.00] When I was young", lyrics)

        val metadata = module.metadata(query)
        assertNotNull(metadata)
        assertEquals("Eastside", metadata!!.album)
        assertEquals("2018", metadata.releaseDate)
        assertEquals(listOf("Pop"), metadata.genres)
        assertTrue(metadata.coverUrl!!.contains("/rest/getCoverArt.view?"))
        assertEquals(0, getSongCalls)
    }

    @Test
    fun transientErrorsDoNotLockAccountAndDurationsDoNotCollide() = runBlocking {
        var searchCalls = 0
        val host = FakeHost { req ->
            if ("search3.view" in req.url) {
                searchCalls++
                if (searchCalls == 1) {
                    HttpResponse(503, ByteArray(0))
                } else {
                    HttpResponse(
                        200,
                        """
                        {
                          "subsonic-response": {
                            "status": "ok",
                            "searchResult3": {
                              "song": [
                                { "id": "short", "title": "Track", "artist": "Artist", "duration": 180, "suffix": "flac" },
                                { "id": "long", "title": "Track", "artist": "Artist", "duration": 360, "suffix": "flac" }
                              ]
                            }
                          }
                        }
                        """.trimIndent().toByteArray(),
                    )
                }
            } else {
                HttpResponse(404, ByteArray(0))
            }
        }

        val module = NavidromeModule()
        module.attach(host)
        module.onFields(
            mapOf(
                NavidromeModule.FIELD_SERVER_URL to "https://music.example.com",
                NavidromeModule.FIELD_USERNAME to "user",
                NavidromeModule.FIELD_PASSWORD to "pass",
            ),
        )

        val firstTry = module.resolve(TrackQuery("Track", listOf("Artist"), durationMs = 180_000L), emptyMap())
        assertTrue(firstTry is ResolveResult.Unavailable)
        assertTrue(module.accountState() is AccountState.SignedIn)

        val shortRes = module.resolve(TrackQuery("Track", listOf("Artist"), durationMs = 180_000L), emptyMap())
        val longRes = module.resolve(TrackQuery("Track", listOf("Artist"), durationMs = 360_000L), emptyMap())
        assertEquals("short", (shortRes as ResolveResult.Found).stream.matched.id)
        assertEquals("long", (longRes as ResolveResult.Found).stream.matched.id)
    }

    @Test
    fun missingSettingsReturnUnavailableAndAuthErrorsClearOnUpdate() = runBlocking {
        val host = FakeHost {
            HttpResponse(200, """{"subsonic-response":{"status":"failed","error":{"code":40,"message":"Bad credentials"}}}""".toByteArray())
        }
        val module = NavidromeModule()
        module.attach(host)

        val missing = module.resolve(TrackQuery("Song", listOf("Artist")), emptyMap())
        assertTrue(missing is ResolveResult.Unavailable)

        module.onFields(
            mapOf(
                NavidromeModule.FIELD_SERVER_URL to "https://music.example.com",
                NavidromeModule.FIELD_USERNAME to "user",
                NavidromeModule.FIELD_PASSWORD to "wrong",
            ),
        )
        val badVerify = module.verifyAccount()
        assertTrue(badVerify is AccountState.Expired)
        assertTrue(module.accountState() is AccountState.Expired)

        module.onFields(
            mapOf(
                NavidromeModule.FIELD_SERVER_URL to "https://music.example.com",
                NavidromeModule.FIELD_USERNAME to "user",
                NavidromeModule.FIELD_PASSWORD to "fixed",
            ),
        )
        assertTrue(module.accountState() is AccountState.SignedIn)
    }
}
