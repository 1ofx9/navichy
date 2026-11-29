package com.navichy.module

import com.mochyy.mochymusic.module.HttpRequest
import com.mochyy.mochymusic.module.HttpResponse
import com.mochyy.mochymusic.module.ModuleHost
import com.mochyy.mochymusic.module.ModuleStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class SubsonicClientTest {

    @Test
    fun sanitizeBaseUrlNormalizesAndValidates() {
        assertEquals("https://music.example.com", SubsonicClient.sanitizeBaseUrl("https://music.example.com///"))
        assertEquals("http://100.64.0.5:4533", SubsonicClient.sanitizeBaseUrl("  http://100.64.0.5:4533/ "))
        assertEquals("https://navidrome.ts.net", SubsonicClient.sanitizeBaseUrl("navidrome.ts.net"))
        assertThrows(SubsonicException::class.java) { SubsonicClient.sanitizeBaseUrl("   ") }
        assertThrows(SubsonicException::class.java) { SubsonicClient.sanitizeBaseUrl("ftp://music.example.com") }
    }

    @Test
    fun authParamsGenerateValidSaltedMd5Token() {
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
    }

    @Test
    fun searchSongsParsesArrayAndSingleObject() {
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
                          "artist": "benny blanco",
                          "displayArtist": "benny blanco, Halsey & Khalid",
                          "duration": 173,
                          "suffix": "flac",
                          "samplingRate": 96000,
                          "bitDepth": 24,
                          "coverArt": "al-1"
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
        assertEquals("benny blanco, Halsey & Khalid", songs[0].effectiveArtist())
        assertEquals("FLAC", songs[0].codecBadge())
        assertEquals("Hi-Res Lossless", songs[0].qualityLabel())

        val singleHost = FakeHost {
            HttpResponse(
                200,
                """
                {
                  "subsonic-response": {
                    "status": "ok",
                    "searchResult3": {
                      "song": { "id": "tr-2", "title": "Solo", "artist": "Artist", "suffix": "mp3", "bitRate": 320 }
                    }
                  }
                }
                """.trimIndent().toByteArray(),
            )
        }
        val single = SubsonicClient("https://music.example.com", "u", "p", singleHost).searchSongs("Solo")
        assertEquals(1, single.size)
        assertEquals("MP3", single[0].codecBadge())
        assertEquals("High", single[0].qualityLabel())
    }

    @Test
    fun getLyricsFormatsSyncedLrcAndFallsBackToPlain() {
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
                              "line": [
                                { "start": 12340, "value": "First line" },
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
        assertEquals("[00:12.34] First line\n[01:15.05] Second line", synced)

        val fallbackHost = FakeHost { req ->
            if ("getLyricsBySongId.view" in req.url) {
                HttpResponse(200, """{"subsonic-response":{"status":"ok","lyricsList":{}}}""".toByteArray())
            } else {
                HttpResponse(
                    200,
                    """{"subsonic-response":{"status":"ok","lyrics":{"content":"Line one\nLine two"}}}""".toByteArray(),
                )
            }
        }
        val plain = SubsonicClient("https://music.example.com", "u", "p", fallbackHost)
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

        val transcoded = client.streamUrl("42", 320)
        assertTrue("maxBitRate=320" in transcoded)
    }

    @Test
    fun subsonicErrorsPropagateWithFlags() {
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

        val guardHost = FakeHost { HttpResponse(403, ByteArray(0)) }
        val guardErr = assertThrows(SubsonicException::class.java) {
            SubsonicClient("http://100.64.0.5:4533", "u", "p", guardHost).ping()
        }
        assertTrue(guardErr.message!!.contains("Local network & Tailscale"))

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
