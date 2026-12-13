package dev.jdtech.jellyfin.player.local.domain

import android.content.SharedPreferences
import dev.jdtech.jellyfin.models.FindroidMediaStream
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.InitialTrackSelection
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.lang.reflect.Proxy
import java.util.UUID
import org.jellyfin.sdk.model.api.MediaStreamType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeriesTrackPreferenceTest {
    private val values = mutableMapOf<String, String>()
    private val userId = UUID.randomUUID()
    private val seriesId = UUID.randomUUID()
    private val audio =
        FindroidMediaStream(
            "Japanese",
            "Japanese",
            "jpn",
            MediaStreamType.AUDIO,
            "aac",
            false,
            null,
            "stereo",
            null,
            null,
            null,
            null,
            index = 2,
        )
    private val subtitle = audio.copy(type = MediaStreamType.SUBTITLE, index = 5, codec = "ass")
    private val source =
        FindroidSource(
            "episode-two",
            "Episode 2",
            FindroidSourceType.REMOTE,
            "file",
            1L,
            listOf(audio.copy(index = 4), subtitle.copy(index = 9)),
        )

    @Test
    fun partialSelectionOnlyOverridesOneMatchingTrack() {
        val saved =
            SeriesTracks(
                QueueTrackFingerprint.fromStream(audio, listOf(audio)),
                subtitlesOff = true,
            )
        val audioOnly = InitialTrackSelection(source.id, audioStreamIndex = 2)
        val subOnly = InitialTrackSelection(source.id, subtitleStreamIndex = 9)
        assertEquals(InitialTrackSelection(source.id, 2, -1), saved.resolve(source, audioOnly))
        assertEquals(InitialTrackSelection(source.id, 4, 9), saved.resolve(source, subOnly))
        assertNull(saved.resolve(source, audioOnly.copy(mediaSourceId = "other")))
    }

    private fun preference(
        server: String = "server",
        user: UUID = userId,
        series: UUID = seriesId,
    ): SeriesTrackPreference {
        return SeriesTrackPreference(testTrackPreferences(values), server, user, series)
    }

    @Test
    fun newSessionRematchesBothStreamsAndScopesChoicesToProfileServerAndSeries() {
        preference().select(MediaStreamType.AUDIO, 2, listOf(audio))
        preference().select(MediaStreamType.SUBTITLE, 5, listOf(subtitle))
        assertEquals(InitialTrackSelection(source.id, 4, 9), preference().selection(source))
        assertNull(preference(server = "other").selection(source))
        assertNull(preference(user = UUID.randomUUID()).selection(source))
        assertNull(preference(series = UUID.randomUUID()).selection(source))
    }

    @Test
    fun subtitlesOffSurvivesMissingAudioAndDefaultClearsOneChoiceAtATime() {
        preference().select(MediaStreamType.AUDIO, 2, listOf(audio))
        preference()
            .select(MediaStreamType.SUBTITLE, InitialTrackSelection.SUBTITLE_OFF, emptyList())
        val dub = source.copy(mediaStreams = listOf(audio.copy(language = "eng")))
        assertEquals(InitialTrackSelection(source.id, null, -1), preference().selection(dub))
        assertEquals(InitialTrackSelection(source.id, 4, -1), preference().selection(source))
        preference().select(MediaStreamType.SUBTITLE, null, emptyList())
        assertEquals(InitialTrackSelection(source.id, 4, null), preference().selection(source))
        preference().select(MediaStreamType.AUDIO, null, emptyList())
        assertNull(preference().selection(source))
        assertEquals(0, values.size)
    }

    @Test
    fun invalidSelectionDoesNotEraseChoiceAndMalformedPreferenceIsIgnored() {
        preference().select(MediaStreamType.SUBTITLE, 5, listOf(subtitle))
        preference().select(MediaStreamType.SUBTITLE, 2, listOf(audio))
        assertEquals(9, preference().selection(source)?.subtitleStreamIndex)
        values[values.keys.single()] = "{bad"
        assertNull(preference().selection(source))
    }
}

internal fun testTrackPreferences(
    values: MutableMap<String, String> = mutableMapOf(),
): AppPreferences {
    val storage =
        Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java, SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "getString" -> values[args[0] as String]
                "edit" -> proxy
                "putString" -> {
                    val key = args[0] as String
                    val value = args[1] as String?
                    if (value == null) values.remove(key) else values[key] = value
                    proxy
                }
                "apply" -> Unit
                else -> error("Unexpected preference call: ${method.name}")
            }
        } as SharedPreferences
    return AppPreferences(storage)
}
