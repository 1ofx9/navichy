package com.navichy.module

import com.mochyy.mochymusic.module.HttpRequest
import com.mochyy.mochymusic.module.HttpResponse
import com.mochyy.mochymusic.module.ModuleHost
import com.mochyy.mochymusic.module.ModuleStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class SubsonicClientTest {

    @Test
    fun sanitizeBaseUrlNormalizesAndRejectsUnsafeParts() {
        assertEquals("https://music.example.com", SubsonicClient.sanitizeBaseUrl("https://music.example.com///"))
        assertEquals("https://music.example.com", SubsonicClient.sanitizeBaseUrl("music.example.com"))
        assertEquals("https://music.example.com", SubsonicClient.sanitizeBaseUrl("music.example.com/"))
        assertEquals("https://music.example.com", SubsonicClient.sanitizeBaseUrl("\u200Bhttps://music.example.com/#/\uFEFF"))
        assertEquals("https://music.example.com", SubsonicClient.sanitizeBaseUrl("https://music.example.com/app/#/login"))
        assertEquals("https://music.example.com/navidrome", SubsonicClient.sanitizeBaseUrl("HTTPS://music.example.com/navidrome/"))
        assertEquals("https://music.example.com/navidrome", SubsonicClient.sanitizeBaseUrl("https://music.example.com/navidrome/app/"))
        assertEquals("http://100.64.0.5:4533", SubsonicClient.sanitizeBaseUrl("http://100.64.0.5:4533/rest/"))
        assertEquals("http://100.64.0.5:4533", SubsonicClient.sanitizeBaseUrl("  http://100.64.0.5:4533/ "))
        assertEquals("http://100.64.0.5:4533", SubsonicClient.sanitizeBaseUrl("100.64.0.5:4533"))
        assertEquals("http://192.168.1.25", SubsonicClient.sanitizeBaseUrl("192.168.1.25"))
        assertEquals("http://nas.local:4533", SubsonicClient.sanitizeBaseUrl("nas.local:4533"))
        assertEquals("http://music.example.com:4533", SubsonicClient.sanitizeBaseUrl("music.example.com:4533"))
        assertEquals("https://navidrome.ts.net", SubsonicClient.sanitizeBaseUrl("navidrome.ts.net"))
        assertThrows(SubsonicException::class.java) { SubsonicClient.sanitizeBaseUrl("   ") }
        assertThrows(SubsonicException::class.java) { SubsonicClient.sanitizeBaseUrl("ftp://music.example.com") }
        assertThrows(SubsonicException::class.java) { SubsonicClient.sanitizeBaseUrl("https://user:pass@music.example.com") }
        assertThrows(SubsonicException::class.java) { SubsonicClient.sanitizeBaseUrl("https://music.example.com?foo=bar") }
        assertThrows(SubsonicException::class.java) { SubsonicClient.sanitizeBaseUrl("https://music.example.com#frag") }
    }

    @Test
    fun authParamsGenerateValidSaltedMd5TokenAndLegacyHex() {
        val host = FakeHost()
        val client = SubsonicClient("https://music.example.com", "alice", "s3cr3t", host)
        val params = client.authParams()

        assertEquals("alice", params["u"])
        assertEquals("1.16.1", params["v"])
        assertEquals("Navichy", params["c"])
        assertEquals("json", params["f"])

        val salt = params["s"].orEmpty()
        assertTrue(salt.length == 16)
        val expected = MessageDigest.getInstance("MD5")
            .digest(("s3cr3t$salt").toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, params["t"])

        val legacy = SubsonicClient("https://music.example.com", "alice", "s3cr3t", host, useLegacyAuth = true)
        val legacyParams = legacy.authParams()
        assertEquals("enc:733363723374", legacyParams["p"])
        assertNull(legacyParams["t"])
        assertNull(legacyParams["s"])
    }

    @Test
    fun searchSongsParsesArraySingleObjectFloatsAndOpenSubsonicFields() {
        val arrayHost = FakeHost { req ->
            assertTrue(req.url.contains("/rest/search3.view?"))
            HttpResponse(
                200,
                """
                {
                  "subsonic-response": {
                    "status": "ok",
                    "version": "1.16.1",
                    "searchResult3": {
                      "song": [
                        {
                          "id": "tr-1",
                          "title": "Eastside",
                          "album": "Eastside",
                          "albumId": "al-1",
                          "artist": "benny blanco",
                          "artistId": "ar-1",
                          "displayArtist": "benny blanco, Halsey & Khalid",
                          "duration": 173.8,
                          "suffix": "flac",
                          "samplingRate": 96000,
                          "bitDepth": 24,
                          "coverArt": "al-1",
                          "isrc": ["USUG11801234"],
                          "genre": "Pop",
                          "genres": [{ "name": "Pop" }, { "name": "Electropop" }],
                          "contributors": [
                            { "role": "composer", "artist": { "name": "Benjamin Levin" } },
                            { "role": "producer", "artist": { "name": "Cashmere Cat" } }
                          ],
                          "recordLabels": [{ "name": "Friends Keep Secrets" }]
                        }
                      ]
                    }
                  }
                }
                """.trimIndent().toByteArray(),
            )
        }
        val songs = SubsonicClient("https://music.example.com", "u", "p", arrayHost).searchSongs("Eastside")
        assertEquals(1, songs.size)
        assertEquals("tr-1", songs[0].id)
        assertEquals("al-1", songs[0].albumId)
        assertEquals("ar-1", songs[0].artistId)
        assertEquals(173, songs[0].durationSec)
        assertEquals("benny blanco, Halsey & Khalid", songs[0].effectiveArtist())
        assertEquals("USUG11801234", songs[0].isrc)
        assertEquals(listOf("Pop", "Electropop"), songs[0].effectiveGenres())
        assertEquals(listOf("Benjamin Levin"), songs[0].writers)
        assertEquals(listOf("Cashmere Cat"), songs[0].producers)
        assertEquals("Friends Keep Secrets", songs[0].recordLabel)
        assertEquals("FLAC", songs[0].codecBadge())
        assertEquals("Hi-Res Lossless · 24-bit / 96 kHz", songs[0].qualityLabel())

        val singleHost = FakeHost {
            HttpResponse(
                200,
                """
                {
                  "subsonic-response": {
                    "status": "ok",
                    "searchResult3": {
                      "song": { "id": "tr-2", "title": "Solo", "artist": "Artist", "suffix": "mp3", "bitRate": 320, "isrc": "GBAAA1100001" }
                    }
                  }
                }
                """.trimIndent().toByteArray(),
            )
        }
        val single = SubsonicClient("https://music.example.com", "u", "p", singleHost).searchSongs("Solo")
        assertEquals(1, single.size)
        assertEquals("GBAAA1100001", single[0].isrc)
        assertEquals("MP3", single[0].codecBadge())
        assertEquals("High", single[0].qualityLabel())
    }

    @Test
    fun getLyricsAppliesOffsetHandlesSingleObjectsAndFallsBackToValue() {
        val syncedHost = FakeHost { req ->
            if ("getLyricsBySongId.view" in req.url) {
                HttpResponse(
                    200,
                    """
                    {
                      "subsonic-response": {
                        "status": "ok",
                        "lyricsList": {
                          "structuredLyrics": [
                            {
                              "synced": true,
                              "offset": 500,
                              "line": [
                                { "start": 12340, "value": "First line" },
                                { "value": "No timestamp" },
                                { "start": 75050, "value": "Second line" }
                              ]
                            }
                          ]
                        }
                      }
                    }
                    """.trimIndent().toByteArray(),
                )
            } else {
                HttpResponse(404, ByteArray(0))
            }
        }
        val synced = SubsonicClient("https://music.example.com", "u", "p", syncedHost)
            .getLyrics("tr-1", "Artist", "Title")
        assertEquals("[00:12.84] First line\n[01:15.55] Second line", synced)

        val singleObjHost = FakeHost { req ->
            if ("getLyricsBySongId.view" in req.url) {
                HttpResponse(
                    200,
                    """
                    {
                      "subsonic-response": {
                        "status": "ok",
                        "lyricsList": {
                          "structuredLyrics": {
                            "synced": true,
                            "line": { "start": 2000, "value": "Single line" }
                          }
                        }
                      }
                    }
                    """.trimIndent().toByteArray(),
                )
            } else {
                HttpResponse(404, ByteArray(0))
            }
        }
        assertEquals(
            "[00:02.00] Single line",
            SubsonicClient("https://music.example.com", "u", "p", singleObjHost).getLyrics("tr-1", "Artist", "Title"),
        )

        val fallbackValueHost = FakeHost { req ->
            if ("getLyricsBySongId.view" in req.url) {
                HttpResponse(200, """{"subsonic-response":{"status":"ok","lyricsList":{}}}""".toByteArray())
            } else {
                HttpResponse(
                    200,
                    """{"subsonic-response":{"status":"ok","lyrics":{"artist":"Artist","title":"Title","value":"Line one\nLine two"}}}""".toByteArray(),
                )
            }
        }
        val plain = SubsonicClient("https://music.example.com", "u", "p", fallbackValueHost)
            .getLyrics("tr-1", "Artist", "Title")
        assertEquals("Line one\nLine two", plain)
    }

    @Test
    fun streamUrlRespectsQualityMode() {
        val client = SubsonicClient("http://100.64.0.5:4533", "u", "p", FakeHost())
        val raw = client.streamUrl("42", 0)
        assertTrue(raw.startsWith("http://100.64.0.5:4533/rest/stream.view?"))
        assertTrue("id=42" in raw)
        assertTrue("format=raw" in raw)

        val flac = client.streamUrl("42", 0, "flac")
        assertTrue("format=flac" in flac)
        assertFalse("maxBitRate=" in flac)

        val opus = client.streamUrl("42", 192, "opus")
        assertTrue("maxBitRate=192" in opus)
        assertTrue("format=opus" in opus)
        assertTrue("estimateContentLength=true" in opus)

        val transcoded = client.streamUrl("42", 320)
        assertTrue("maxBitRate=320" in transcoded)
        assertTrue("format=mp3" in transcoded)
        assertTrue("estimateContentLength=true" in transcoded)
    }

    @Test
    fun artistImageRejectsLastFmPlaceholder() {
        val host = FakeHost { req ->
            when {
                "getArtistInfo2.view" in req.url -> HttpResponse(
                    200,
                    """
                    {
                      "subsonic-response": {
                        "status": "ok",
                        "artistInfo2": {
                          "largeImageUrl": "https://lastfm.freetls.fastly.net/i/u/300x300/2a96cbd8b46e442fc41c2b86b821562f.png",
                          "mediumImageUrl": "https://img.example.com/artist-real.jpg"
                        }
                      }
                    }
                    """.trimIndent().toByteArray(),
                )
                else -> HttpResponse(404, ByteArray(0))
            }
        }
        val img = SubsonicClient("https://music.example.com", "u", "p", host).getArtistInfo2("ar-1")
        assertEquals("https://img.example.com/artist-real.jpg", img)
    }

    @Test
    fun subsonicAndGuardErrorsAreDistinguished() {
        val authHost = FakeHost {
            HttpResponse(
                200,
                """{"subsonic-response":{"status":"failed","error":{"code":40,"message":"Wrong username or password"}}}""".toByteArray(),
            )
        }
        val err = assertThrows(SubsonicException::class.java) {
            SubsonicClient("https://music.example.com", "u", "bad", authHost).ping()
        }
        assertTrue(err.isAuthError)
        assertNotNull(err.message)

        val guardHost = FakeHost { HttpResponse(403, ByteArray(0), mapOf("x-mochy-guard" to "blocked")) }
        val guardErr = assertThrows(SubsonicException::class.java) {
            SubsonicClient("http://100.64.0.5:4533", "u", "p", guardHost).ping()
        }
        assertTrue(guardErr.message!!.contains("Local network & Tailscale"))

        val proxyHost = FakeHost { HttpResponse(403, ByteArray(0)) }
        val proxyErr = assertThrows(SubsonicException::class.java) {
            SubsonicClient("https://music.example.com", "u", "p", proxyHost).ping()
        }
        assertFalse(proxyErr.message!!.contains("Local network & Tailscale"))
        assertTrue(proxyErr.message!!.contains("HTTP 403"))

        val emptyHost = FakeHost {
            HttpResponse(200, """{"subsonic-response":{"status":"ok"}}""".toByteArray())
        }
        assertNull(SubsonicClient("https://music.example.com", "u", "p", emptyHost).getSong("missing"))
    }
}

internal class FakeHost(
    private val responder: (HttpRequest) -> HttpResponse = { HttpResponse(200, """{"subsonic-response":{"status":"ok"}}""".toByteArray()) },
) : ModuleHost {
    private val map = mutableMapOf<String, String>()

    override val storage = object : ModuleStorage {
        override fun get(key: String): String? = map[key]
        override fun set(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    override fun http(request: HttpRequest): HttpResponse = responder(request)

    override fun log(message: String) = Unit

    override val folder: File = File(System.getProperty("java.io.tmpdir"), "navichy-test")
}
