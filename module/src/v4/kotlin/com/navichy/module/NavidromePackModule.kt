package com.navichy.module

import com.mochyy.mochymusic.module.CoverModule
import com.mochyy.mochymusic.module.ModuleFeature
import com.mochyy.mochymusic.module.TrackQuery
import com.mochyy.mochymusic.module.catalog.CoverCandidate

class NavidromePackModule : NavidromeModule(), CoverModule {

    override val adds: Set<ModuleFeature> = super<NavidromeModule>.adds + ModuleFeature.Cover

    override suspend fun searchCovers(track: TrackQuery): List<CoverCandidate> =
        searchCoverEntries(track).map { (url, score) ->
            CoverCandidate(
                source = info.name,
                url = url,
                width = NavidromeModule.LARGE_COVER_ART_SIZE,
                height = NavidromeModule.LARGE_COVER_ART_SIZE,
                score = score,
            )
        }

    override suspend fun resolveArtistImage(artistName: String, artistId: String?): String? =
        resolveArtistImageUrl(artistName)
}
