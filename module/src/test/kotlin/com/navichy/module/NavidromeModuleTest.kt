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
        assertEquals("Lossless · 16-bit / 44.1 kHz", stream.qualityLabel)
        assertEquals(44_100, stream.sampleRateHz)
        assertTrue(stream.url.startsWith("http://100.64.0.5:4533/rest/stream.view?"))
        assertTrue("format=raw" in stream.url)

        val flac = module.resolve(query, mapOf(NavidromeModule.CHOICE_QUALITY to NavidromeModule.OPTION_FLAC))
        val flacStream = (flac as ResolveResult.Found).stream
        assertEquals("FLAC", flacStream.codec)
        assertEquals("FLAC · 16-bit / 44.1 kHz", flacStream.qualityLabel)
        assertTrue("format=flac" in flacStream.url)

        val opus = module.resolve(query, mapOf(NavidromeModule.CHOICE_QUALITY to NavidromeModule.OPTION_OPUS))
        val opusStream = (opus as ResolveResult.Found).stream
        assertEquals("Opus", opusStream.codec)
        assertEquals("Opus 192", opusStream.qualityLabel)
        assertTrue("format=opus" in opusStream.url)
        assertTrue("maxBitRate=192" in opusStream.url)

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

    @Test
    fun coverModuleAndDiagnoseMissBypassWork() = runBlocking {
        var addedToServer = false
        val host = FakeHost { req ->
            when {
                "search3.view" in req.url && "artistCount=5" in req.url -> HttpResponse(
                    200,
                    """
                    {
                      "subsonic-response": {
                        "status": "ok",
                        "searchResult3": {
                          "artist": [
                            { "id": "ar-1", "name": "The Midnight", "coverArt": "ar-cov-1" }
                          ]
                        }
                      }
                    }
                    """.trimIndent().toByteArray(),
                )
                "search3.view" in req.url -> HttpResponse(
                    200,
                    if (!addedToServer) {
                        """{"subsonic-response":{"status":"ok","searchResult3":{}}}"""
                    } else {
                        """
                        {
                          "subsonic-response": {
                            "status": "ok",
                            "searchResult3": {
                              "song": [
                                {
                                  "id": "tr-50",
                                  "title": "Sunset",
                                  "artist": "The Midnight",
                                  "album": "Endless Summer",
                                  "albumId": "al-50",
                                  "duration": 275,
                                  "suffix": "flac",
                                  "coverArt": "cov-50",
                                  "isrc": ["US1234567890"],
                                  "genres": [{ "name": "Synthwave" }],
                                  "contributors": [{ "role": "composer", "artist": { "name": "Tyler Lyle" } }]
                                }
                              ]
                            }
                          }
                        }
                        """.trimIndent()
                    }.toByteArray(),
                )
                "getAlbumInfo2.view" in req.url -> HttpResponse(
                    200,
                    """{"subsonic-response":{"status":"ok","albumInfo":{"notes":"1980s synthwave classic."}}}""".toByteArray(),
                )
                "getAlbum.view" in req.url -> HttpResponse(
                    200,
                    """{"subsonic-response":{"status":"ok","album":{"id":"al-50","recordLabels":[{"name":"Silk Music"}]}}}""".toByteArray(),
                )
                else -> HttpResponse(404, ByteArray(0))
            }
        }

        val module = NavidromeModule()
        module.attach(host)
        module.onFields(
            mapOf(
                NavidromeModule.FIELD_SERVER_URL to "100.64.0.5:4533",
                NavidromeModule.FIELD_USERNAME to "user",
                NavidromeModule.FIELD_PASSWORD to "pass",
            ),
        )

        val query = TrackQuery("Sunset", listOf("The Midnight"), durationMs = 275_000L)
        assertTrue(module.resolve(query, emptyMap()) is ResolveResult.NotFound)

        addedToServer = true
        // Regular resolve remembers miss, while diagnose (Test button) bypasses the miss cache.
        assertTrue(module.resolve(query, emptyMap()) is ResolveResult.NotFound)
        val diag = module.diagnose(query, emptyMap()) {}
        assertTrue(diag is ResolveResult.Found)

        val meta = module.metadata(query)
        assertNotNull(meta)
        assertEquals(listOf("Synthwave"), meta!!.genres)
        assertEquals(listOf("Tyler Lyle"), meta.writers)
        assertEquals("Silk Music", meta.label)
        assertEquals("1980s synthwave classic.", meta.about)
        assertEquals("US1234567890", meta.isrc)
    }

    @Test
    fun legacyAuthAndSongPoolReuseWork() = runBlocking {
        var searchCalls = 0
        val host = FakeHost { req ->
            when {
                "ping.view" in req.url -> {
                    assertTrue("p=enc%3A736563726574" in req.url)
                    HttpResponse(200, """{"subsonic-response":{"status":"ok","version":"1.16.1"}}""".toByteArray())
                }
                "search3.view" in req.url -> {
                    searchCalls++
                    HttpResponse(
                        200,
                        """
                        {
                          "subsonic-response": {
                            "status": "ok",
                            "searchResult3": {
                              "song": [
                                { "id": "p-1", "title": "Afterglow", "artist": "Chvrches", "duration": 192, "suffix": "flac" },
                                { "id": "p-2", "title": "Clearest Blue", "artist": "Chvrches", "duration": 233, "suffix": "flac" }
                              ]
                            }
                          }
                        }
                        """.trimIndent().toByteArray(),
                    )
                }
                else -> HttpResponse(404, ByteArray(0))
            }
        }

        val module = NavidromeModule()
        module.attach(host)
        module.onFields(
            mapOf(
                NavidromeModule.FIELD_SERVER_URL to "https://music.example.com/app/",
                NavidromeModule.FIELD_USERNAME to "user",
                NavidromeModule.FIELD_PASSWORD to "secret",
                NavidromeModule.FIELD_AUTH_MODE to NavidromeModule.AUTH_LEGACY,
            ),
        )

        assertTrue(module.verifyAccount() is AccountState.SignedIn)
        assertTrue(module.resolve(TrackQuery("Afterglow", listOf("Chvrches"), durationMs = 192_000L), emptyMap()) is ResolveResult.Found)
        // Second track was already cached in songPool from the first search3 response (0 extra search calls).
        val pooled = module.resolve(TrackQuery("Clearest Blue", listOf("Chvrches"), durationMs = 233_000L), emptyMap())
        assertTrue(pooled is ResolveResult.Found)
        assertEquals("p-2", (pooled as ResolveResult.Found).stream.matched.id)
        assertEquals(1, searchCalls)
    }

    @Test
    fun sandboxRestartRestoresPersistedFieldsOnAttach() = runBlocking {
        val host = FakeHost { req ->
            when {
                "ping.view" in req.url -> HttpResponse(200, """{"subsonic-response":{"status":"ok","version":"1.16.1"}}""".toByteArray())
                "search3.view" in req.url -> {
                    assertTrue(req.url.startsWith("https://music.example.com/rest/search3.view?"))
                    HttpResponse(
                        200,
                        """
                        {
                          "subsonic-response": {
                            "status": "ok",
                            "searchResult3": {
                              "song": [
                                { "id": "sb-1", "title": "Afterglow", "artist": "Chvrches", "duration": 192, "suffix": "flac" }
                              ]
                            }
                          }
                        }
                        """.trimIndent().toByteArray(),
                    )
                }
                else -> HttpResponse(404, ByteArray(0))
            }
        }

        val initial = NavidromeModule()
        initial.attach(host)
        initial.onFields(
            mapOf(
                NavidromeModule.FIELD_SERVER_URL to "music.example.com/",
                NavidromeModule.FIELD_USERNAME to "alice",
                NavidromeModule.FIELD_PASSWORD to "secret",
                NavidromeModule.FIELD_AUTH_MODE to NavidromeModule.AUTH_TOKEN,
            ),
        )

        // Simulate Mochy SandboxBridge restart: new instance gets attach() without onFields().
        val restarted = NavidromeModule()
        restarted.attach(host)

        assertTrue(restarted.verifyAccount() is AccountState.SignedIn)
        val result = restarted.resolve(TrackQuery("Afterglow", listOf("Chvrches"), durationMs = 192_000L), emptyMap())
        assertTrue(result is ResolveResult.Found)
    }
}
