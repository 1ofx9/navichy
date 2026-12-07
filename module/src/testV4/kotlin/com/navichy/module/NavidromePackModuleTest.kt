package com.navichy.module

import com.mochyy.mochymusic.module.HttpResponse
import com.mochyy.mochymusic.module.ModuleFeature
import com.mochyy.mochymusic.module.TrackQuery
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavidromePackModuleTest {

    @Test
    fun coverModuleSearchesCoversAndResolvesArtistImage() = runBlocking {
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
                              "duration": 275,
                              "suffix": "flac",
                              "coverArt": "cov-50"
                            }
                          ]
                        }
                      }
                    }
                    """.trimIndent().toByteArray(),
                )
                else -> HttpResponse(404, ByteArray(0))
            }
        }

        val module = NavidromePackModule()
        assertEquals(NavidromeModule.ID, module.info.id)
        assertEquals(NavidromeModule.VERSION, module.info.version)
        assertTrue(ModuleFeature.Cover in module.adds)
        module.attach(host)
        module.onFields(
            mapOf(
                NavidromeModule.FIELD_SERVER_URL to "100.64.0.5:4533",
                NavidromeModule.FIELD_USERNAME to "user",
                NavidromeModule.FIELD_PASSWORD to "pass",
            ),
        )

        val query = TrackQuery("Sunset", listOf("The Midnight"), durationMs = 275_000L)
        val covers = module.searchCovers(query)
        assertEquals(1, covers.size)
        assertTrue(covers[0].url.contains("getCoverArt.view"))
        assertTrue(covers[0].url.contains("size=1200"))

        val artistImg = module.resolveArtistImage("The Midnight")
        assertNotNull(artistImg)
        assertTrue(artistImg!!.contains("getCoverArt.view"))
    }
}
