package com.zionhuang.innertube

import com.zionhuang.innertube.models.Artist
import com.zionhuang.innertube.models.BrowseEndpoint
import com.zionhuang.innertube.models.MusicCarouselShelfRenderer
import com.zionhuang.innertube.models.MusicResponsiveListItemRenderer
import com.zionhuang.innertube.models.MusicShelfRenderer
import com.zionhuang.innertube.models.MusicTwoRowItemRenderer
import com.zionhuang.innertube.models.NavigationEndpoint
import com.zionhuang.innertube.models.Run
import com.zionhuang.innertube.models.Runs
import com.zionhuang.innertube.models.SectionListRenderer
import com.zionhuang.innertube.models.SongItem
import com.zionhuang.innertube.models.Thumbnail
import com.zionhuang.innertube.models.ThumbnailRenderer
import com.zionhuang.innertube.models.Thumbnails
import com.zionhuang.innertube.models.WatchEndpoint
import com.zionhuang.innertube.pages.ArtistPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtistPageCreditsTest {
    private val thumbnail = ThumbnailRenderer(ThumbnailRenderer.MusicThumbnailRenderer(
        Thumbnails(listOf(Thumbnail("owned-fixture-thumbnail", 120, 120))), null, null), null, null)
    private val separator = Run(" & ", null)
    private val bullet = Run(" • ", null)

    @Test fun responsiveShelfKeepsEveryLinkedCollaboratorWithoutDroppingTheSecond() {
        val source = shelf(listOf(artist("Primary", "UCprimary"), separator,
            artist("Featured", "UCfeatured"), separator, artist("Guest", "UCguest")))
        assertEquals(listOf("UCprimary", "UCfeatured", "UCguest"), source.artists.map { it.id })
        assertEquals(listOf("Primary", "Featured", "Guest"), source.artists.map { it.name })
    }

    @Test fun responsiveShelfRetainsPlainFallbackDisplayCreditsWithoutInventingIds() {
        val source = shelf(listOf(Run("Primary", null), separator, Run("Guest", null)))
        assertEquals(listOf(Artist("Primary", null), Artist("Guest", null)), source.artists)
    }

    @Test fun carouselKeepsLinkedFeaturingAfterPrimaryArtist() {
        val source = carousel(listOf(artist("Primary", "UCprimary"), separator, artist("Featured", "UCfeatured")))
        assertEquals(listOf("UCprimary", "UCfeatured"), source.artists.map { it.id })
    }

    @Test fun typedCreditsAreNotConfusedWithTypeViewsOrAlbumLabels() {
        val source = carousel(listOf(Run("Видео", null), bullet, artist("Primary", "UCprimary"), separator,
            artist("Featured", "UCfeatured"), bullet, linked("Album", "MPREalbum", "MUSIC_PAGE_TYPE_ALBUM"),
            bullet, Run("123 views", null)))
        assertEquals(listOf(Artist("Primary", "UCprimary"), Artist("Featured", "UCfeatured")), source.artists)
    }

    @Test fun carouselPlainFallbackKeepsBothNamesBeforeTheMetadataSeparator() {
        val source = carousel(listOf(Run("Primary", null), separator, Run("Guest", null), bullet, Run("123 views", null)))
        assertEquals(listOf(Artist("Primary", null), Artist("Guest", null)), source.artists)
    }

    @Test fun explicitlyTypedAlbumIsNotAnArtistCredit() {
        val source = carousel(listOf(linked("Album", "MPREalbum", "MUSIC_PAGE_TYPE_ALBUM"), bullet, Run("2026", null)))
        assertEquals(emptyList<Artist>(), source.artists)
    }

    @Test fun unknownNameRemainsUnknownInsteadOfBorrowingAnArtistIdentity() {
        val source = carousel(listOf(Run("Same display name", null)))
        assertEquals("Same display name", source.artists.single().name)
        assertNull(source.artists.single().id)
    }

    @Test fun libraryArtistTypedCreditIsPreservedAlongsideThePrimaryArtist() {
        val credits = listOf(artist("Primary", "UCprimary"), separator,
            linked("Library guest", "UClibrary", "MUSIC_PAGE_TYPE_LIBRARY_ARTIST"))
        assertEquals(listOf("UCprimary", "UClibrary"), shelf(credits).artists.map { it.id })
        assertEquals(listOf("UCprimary", "UClibrary"), carousel(credits).artists.map { it.id })
    }

    private fun artist(name: String, identity: String) = linked(name, identity, "MUSIC_PAGE_TYPE_ARTIST")

    private fun linked(name: String, identity: String, type: String) = Run(name, NavigationEndpoint(
        browseEndpoint = BrowseEndpoint(identity, browseEndpointContextSupportedConfigs =
            BrowseEndpoint.BrowseEndpointContextSupportedConfigs(
                BrowseEndpoint.BrowseEndpointContextSupportedConfigs.BrowseEndpointContextMusicConfig(type)))))

    private fun section(shelf: MusicShelfRenderer? = null, carousel: MusicCarouselShelfRenderer? = null) =
        SectionListRenderer.Content(musicCarouselShelfRenderer = carousel, musicShelfRenderer = shelf,
            musicCardShelfRenderer = null, musicPlaylistShelfRenderer = null, musicDescriptionShelfRenderer = null,
            musicResponsiveHeaderRenderer = null, musicEditablePlaylistDetailHeaderRenderer = null,
            gridRenderer = null, itemSectionRenderer = null)

    private fun shelf(credits: List<Run>): SongItem {
        fun column(runs: List<Run>) = MusicResponsiveListItemRenderer.FlexColumn(
            MusicResponsiveListItemRenderer.FlexColumn.MusicResponsiveListItemFlexColumnRenderer(Runs(runs)))
        val renderer = MusicResponsiveListItemRenderer(badges = null, fixedColumns = null,
            flexColumns = listOf(column(listOf(Run("Recording", null))), column(credits)),
            thumbnail = thumbnail, menu = null,
            playlistItemData = MusicResponsiveListItemRenderer.PlaylistItemData(null, "owned-video"),
            overlay = null, navigationEndpoint = null)
        val shelf = MusicShelfRenderer(Runs(listOf(Run("Совместные", null))),
            listOf(MusicShelfRenderer.Content(renderer, null)), null, null, null)
        return ArtistPage.fromSectionListRendererContent(section(shelf = shelf))!!.items.single() as SongItem
    }

    private fun carousel(credits: List<Run>): SongItem {
        val renderer = MusicTwoRowItemRenderer(Runs(listOf(Run("Recording", null))), Runs(credits), null, null,
            thumbnail, NavigationEndpoint(watchEndpoint = WatchEndpoint(videoId = "owned-video")), null)
        val header = MusicCarouselShelfRenderer.Header(MusicCarouselShelfRenderer.Header.MusicCarouselShelfBasicHeaderRenderer(
            null, Runs(listOf(Run("共同制作", null))), null, null))
        val carousel = MusicCarouselShelfRenderer(header, listOf(MusicCarouselShelfRenderer.Content(renderer, null, null)), "", null)
        return ArtistPage.fromSectionListRendererContent(section(carousel = carousel))!!.items.single() as SongItem
    }
}
