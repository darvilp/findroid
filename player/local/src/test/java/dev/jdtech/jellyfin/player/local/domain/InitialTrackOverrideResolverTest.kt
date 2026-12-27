package dev.jdtech.jellyfin.player.local.domain

import androidx.media3.common.C
import dev.jdtech.jellyfin.models.FindroidMediaStream
import dev.jdtech.jellyfin.models.InitialTrackSelection
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.Track
import java.util.UUID
import org.jellyfin.sdk.model.api.MediaStreamType
import org.junit.Assert.assertEquals
import org.junit.Test

class InitialTrackOverrideResolverTest {
    private fun item() =
        PlayerItem(
            name = "Episode",
            itemId = UUID.randomUUID(),
            mediaSourceId = "source",
            playbackPosition = 0,
            hasServerTrackDefaults = true,
            defaultAudioStreamIndex = 1,
            defaultSubtitleStreamIndex = 3,
        )

    private fun runtimeSubtitle() =
        runtimeAudio(3)
            .copy(
                type = C.TRACK_TYPE_TEXT,
                label = "English",
                rawLanguage = "eng",
                codec = "text/x-ssa",
            )

    @Test
    fun alwaysShowRespectsOffAndWaitsForSupportedTracks() {
        val track = runtimeSubtitle()
        val defaults = item().copy(defaultSubtitleStreamIndex = null)
        fun resolve(item: PlayerItem, vararg tracks: Track) =
            InitialTrackOverrideResolver.resolve(
                item,
                listOf(subtitle(3)),
                tracks.toList(),
                alwaysShowSubtitles = true,
            )
        assertEquals(
            emptyList<InitialTrackOverride>(),
            resolve(defaults, track.copy(supported = false)),
        )
        assertEquals(listOf(InitialTrackOverride.Select(track, false)), resolve(defaults, track))
        assertEquals(
            listOf(InitialTrackOverride.Disable(C.TRACK_TYPE_TEXT)),
            resolve(
                defaults.copy(initialSubtitleStreamIndex = InitialTrackSelection.SUBTITLE_OFF),
                track,
            ),
        )
    }

    @Test
    fun alwaysShowPrefersLocalLanguageThenServerOverArbitraryRuntimeOrder() {
        val english = runtimeSubtitle()
        val french = english.copy(groupIndex = 9, label = "French", rawLanguage = "fra")
        fun resolve(language: String?) =
            InitialTrackOverrideResolver.resolve(
                item(),
                listOf(subtitle(3)),
                listOf(french, english),
                preferredSubtitleLanguage = language,
                alwaysShowSubtitles = true,
            )
        assertEquals(listOf(InitialTrackOverride.Select(french, false)), resolve("fr"))
        assertEquals(listOf(InitialTrackOverride.Select(english, false)), resolve(null))
    }

    @Test
    fun `server defaults select both tracks without teaching the queue`() {
        assertEquals(
            listOf(
                InitialTrackOverride.Select(runtimeAudio(2), false),
                InitialTrackOverride.Select(runtimeSubtitle(), false),
            ),
            InitialTrackOverrideResolver.resolve(
                item(),
                listOf(audio(1), subtitle(3)),
                listOf(runtimeAudio(2), runtimeSubtitle()),
            ),
        )
    }

    @Test
    fun `one explicit type does not suppress the other server default`() {
        val streams = listOf(audio(1), subtitle(3))
        val tracks = listOf(runtimeAudio(2), runtimeSubtitle())
        assertEquals(
            listOf(
                InitialTrackOverride.Select(runtimeAudio(2)),
                InitialTrackOverride.Select(runtimeSubtitle(), false),
            ),
            InitialTrackOverrideResolver.resolve(
                item().copy(initialAudioStreamIndex = 1),
                streams,
                tracks,
            ),
        )
        assertEquals(
            listOf(
                InitialTrackOverride.Select(runtimeAudio(2), false),
                InitialTrackOverride.Disable(C.TRACK_TYPE_TEXT),
            ),
            InitialTrackOverrideResolver.resolve(
                item().copy(initialSubtitleStreamIndex = -1),
                streams,
                tracks,
            ),
        )
    }

    @Test
    fun `invalid audio default cannot select a subtitle as audio`() {
        assertEquals(
            listOf(InitialTrackOverride.Select(runtimeSubtitle(), false)),
            InitialTrackOverrideResolver.resolve(
                item().copy(defaultAudioStreamIndex = 3),
                listOf(audio(1), subtitle(3)),
                listOf(runtimeAudio(2), runtimeSubtitle()),
            ),
        )
    }

    @Test
    fun `local languages independently suppress server choices`() {
        val streams = listOf(audio(1), subtitle(3))
        val tracks = listOf(runtimeAudio(2), runtimeSubtitle())
        assertEquals(
            listOf(InitialTrackOverride.Select(runtimeSubtitle(), false)),
            InitialTrackOverrideResolver.resolve(
                item(),
                streams,
                tracks,
                preferredAudioLanguage = "eng",
            ),
        )
        assertEquals(
            listOf(InitialTrackOverride.Select(runtimeAudio(2), false)),
            InitialTrackOverrideResolver.resolve(
                item(),
                streams,
                tracks,
                preferredSubtitleLanguage = "jpn",
            ),
        )
        assertEquals(
            emptyList<InitialTrackOverride>(),
            InitialTrackOverrideResolver.resolve(item(), streams, tracks, "eng", "jpn"),
        )
    }

    @Test
    fun `explicit choices override local languages and remain queue intent`() {
        assertEquals(
            listOf(
                InitialTrackOverride.Select(runtimeAudio(2)),
                InitialTrackOverride.Disable(C.TRACK_TYPE_TEXT),
            ),
            InitialTrackOverrideResolver.resolve(
                item().copy(initialAudioStreamIndex = 1, initialSubtitleStreamIndex = -1),
                listOf(audio(1), subtitle(3)),
                listOf(runtimeAudio(2), runtimeSubtitle()),
                "eng",
                "eng",
            ),
        )
    }

    @Test
    fun `remote no subtitle and invalid subtitle disable while offline missing defaults do not`() {
        for (index in listOf(null, -1, 99, 1)) {
            assertEquals(
                listOf(InitialTrackOverride.Disable(C.TRACK_TYPE_TEXT, false)),
                InitialTrackOverrideResolver.resolve(
                    item().copy(defaultAudioStreamIndex = null, defaultSubtitleStreamIndex = index),
                    listOf(audio(1), subtitle(3)),
                    listOf(runtimeSubtitle()),
                ),
            )
        }
        assertEquals(
            emptyList<InitialTrackOverride>(),
            InitialTrackOverrideResolver.resolve(
                item().copy(hasServerTrackDefaults = false),
                emptyList(),
                emptyList(),
            ),
        )
    }

    @Test
    fun `unavailable subtitle stays off but can resolve on a later callback`() {
        val source = item().copy(defaultAudioStreamIndex = null)
        assertEquals(
            listOf(InitialTrackOverride.Disable(C.TRACK_TYPE_TEXT, false, pending = true)),
            InitialTrackOverrideResolver.resolve(source, listOf(subtitle(3)), emptyList()),
        )
        assertEquals(
            listOf(InitialTrackOverride.Select(runtimeSubtitle(), false)),
            InitialTrackOverrideResolver.resolve(
                source,
                listOf(subtitle(3)),
                listOf(runtimeSubtitle()),
            ),
        )
    }

    @Test
    fun `external subtitle uses its server index and unsupported audio is ignored`() {
        val external = subtitle(3).copy(isExternal = true, path = "https://example.invalid/sub.ass")
        val track = runtimeSubtitle().copy(id = "3")
        assertEquals(
            listOf(InitialTrackOverride.Select(track, false)),
            InitialTrackOverrideResolver.resolve(
                item(),
                listOf(audio(1), external),
                listOf(runtimeAudio(2).copy(supported = false), track),
            ),
        )
    }

    @Test
    fun `same item can have different server defaults in a new user session`() {
        val source = item().copy(defaultAudioStreamIndex = null)
        val streams = listOf(subtitle(3))
        val tracks = listOf(runtimeSubtitle())
        assertEquals(
            listOf(InitialTrackOverride.Select(runtimeSubtitle(), false)),
            InitialTrackOverrideResolver.resolve(source, streams, tracks),
        )
        assertEquals(
            listOf(InitialTrackOverride.Disable(C.TRACK_TYPE_TEXT, false)),
            InitialTrackOverrideResolver.resolve(
                source.copy(defaultSubtitleStreamIndex = null),
                streams,
                tracks,
            ),
        )
    }

    @Test
    fun `exact audio and subtitle off become runtime override actions`() {
        val item =
            PlayerItem(
                name = "Episode",
                itemId = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"),
                mediaSourceId = "source-1",
                playbackPosition = 0,
                initialAudioStreamIndex = 1,
                initialSubtitleStreamIndex = InitialTrackSelection.SUBTITLE_OFF,
            )
        val stream = audio(index = 1)
        val track = runtimeAudio(group = 2)

        assertEquals(
            listOf(
                InitialTrackOverride.Select(track),
                InitialTrackOverride.Disable(C.TRACK_TYPE_TEXT),
            ),
            InitialTrackOverrideResolver.resolve(
                item = item,
                jellyfinStreams = listOf(stream),
                runtimeTracks = listOf(track),
            ),
        )
    }

    @Test
    fun `a missing runtime track remains unresolved for a later callback`() {
        val item =
            PlayerItem(
                name = "Episode",
                itemId = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"),
                mediaSourceId = "source-1",
                playbackPosition = 0,
                initialAudioStreamIndex = 1,
                initialSubtitleStreamIndex = 3,
            )

        assertEquals(
            listOf(InitialTrackOverride.Select(runtimeAudio(group = 2))),
            InitialTrackOverrideResolver.resolve(
                item = item,
                jellyfinStreams = listOf(audio(index = 1), subtitle(index = 3)),
                runtimeTracks = listOf(runtimeAudio(group = 2)),
            ),
        )
    }

    private fun audio(index: Int) =
        FindroidMediaStream(
            title = "Japanese",
            displayTitle = "Japanese",
            language = "jpn",
            type = MediaStreamType.AUDIO,
            codec = "aac",
            isExternal = false,
            path = null,
            channelLayout = "stereo",
            videoRangeType = null,
            height = null,
            width = null,
            videoDoViTitle = null,
            index = index,
        )

    private fun subtitle(index: Int) =
        FindroidMediaStream(
            title = "English",
            displayTitle = "English",
            language = "eng",
            type = MediaStreamType.SUBTITLE,
            codec = "ass",
            isExternal = false,
            path = null,
            channelLayout = null,
            videoRangeType = null,
            height = null,
            width = null,
            videoDoViTitle = null,
            index = index,
        )

    private fun runtimeAudio(group: Int) =
        Track(
            type = C.TRACK_TYPE_AUDIO,
            groupIndex = group,
            trackIndex = 0,
            label = "Japanese",
            language = "Japanese",
            codec = "audio/aac",
            selected = false,
            supported = true,
            rawLanguage = "jpn",
        )
}
