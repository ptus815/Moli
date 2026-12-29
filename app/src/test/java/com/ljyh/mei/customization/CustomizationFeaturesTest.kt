package com.ljyh.mei.customization

import androidx.media3.common.Format
import com.ljyh.mei.constants.ProgressBarStyle
import com.ljyh.mei.playback.suppliesOriginalTrack
import com.ljyh.mei.playback.suppliesSelectableQuality
import com.ljyh.mei.source.api.SourceException
import com.ljyh.mei.source.mv.MvFeedCategory
import com.ljyh.mei.source.mv.MvSearchCandidate
import com.ljyh.mei.source.mv.formatMvPlayCount
import com.ljyh.mei.source.mv.parseNeteaseMvDetail
import com.ljyh.mei.source.mv.parseNeteaseMvFeedItems
import com.ljyh.mei.source.mv.parseNeteaseMvSearchCandidates
import com.ljyh.mei.source.mv.parseNeteaseMvUrl
import com.ljyh.mei.source.mv.parseNeteaseSongMvId
import com.ljyh.mei.source.mv.parseQQMvStreams
import com.ljyh.mei.source.mv.selectBestMvCandidate
import com.ljyh.mei.source.script.CompatibilityAudioInfo
import com.ljyh.mei.source.script.ScriptNetworkPolicy
import com.ljyh.mei.utils.toEnum
import java.net.InetAddress
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomizationFeaturesTest {

    @Test
    fun progressBarStyle_removesWaveAndFallsBackSafelyToLinear() {
        val names = ProgressBarStyle.entries.map { it.name }
        assertFalse("WAVE style should be removed", "WAVE" in names)
        assertEquals(
            listOf("LINEAR", "NEON_GLOW", "SPECTRUM", "STARLIGHT", "MINIMAL"),
            names,
        )
        // Legacy saved WAVE preference must gracefully fall back to LINEAR (直线音符).
        assertEquals(ProgressBarStyle.LINEAR, "WAVE".toEnum(ProgressBarStyle.LINEAR))
        assertEquals(ProgressBarStyle.NEON_GLOW, "NEON_GLOW".toEnum(ProgressBarStyle.LINEAR))
        assertEquals(ProgressBarStyle.SPECTRUM, "SPECTRUM".toEnum(ProgressBarStyle.LINEAR))
        assertEquals(ProgressBarStyle.STARLIGHT, "STARLIGHT".toEnum(ProgressBarStyle.LINEAR))
        assertEquals(ProgressBarStyle.MINIMAL, "MINIMAL".toEnum(ProgressBarStyle.LINEAR))
    }

    @Test
    fun mvFeedParser_parsesAllAndPersonalizedShapesAndNormalizesCovers() {
        val mvAllJson = """
            {"data":[
              {"id":1001,"name":"Neon Lights","artistName":"Artist A","cover":"http://p1.music.126.net/a.jpg","playCount":125400,"duration":215000},
              {"id":1002,"name":"Midnight","artists":[{"name":"Singer X"},{"name":"Singer Y"}],"picUrl":"https://p2.music.126.net/b.jpg","playCount":980,"duration":180000},
              {"id":0,"name":"Invalid"}
            ]}
        """.trimIndent()
        val parsedAll = parseNeteaseMvFeedItems(mvAllJson)
        assertEquals(2, parsedAll.size)
        assertEquals(1001L, parsedAll[0].mvId)
        assertEquals("https://p1.music.126.net/a.jpg", parsedAll[0].coverUrl)
        assertEquals("Artist A", parsedAll[0].artistName)
        assertEquals("12.5万", formatMvPlayCount(parsedAll[0].playCount))
        assertEquals("Singer X / Singer Y", parsedAll[1].artistName)
        assertEquals("980", formatMvPlayCount(parsedAll[1].playCount))

        val personalizedJson = """
            {"result":[
              {"id":2001,"name":"Starlight","artistName":"Star","picUrl":"http://p3.music.126.net/c.jpg","playCount":250000000,"duration":240000}
            ]}
        """.trimIndent()
        val parsedPersonalized = parseNeteaseMvFeedItems(personalizedJson)
        assertEquals(1, parsedPersonalized.size)
        assertEquals(2001L, parsedPersonalized[0].mvId)
        assertEquals("https://p3.music.126.net/c.jpg", parsedPersonalized[0].coverUrl)
        assertEquals("2.5亿", formatMvPlayCount(parsedPersonalized[0].playCount))
        assertTrue(MvFeedCategory.RANDOM.areas.contains("全部"))
    }

    @Test
    fun mvParsers_extractNeteaseAndQQStreamsAndMatchBestCandidate() {
        assertEquals(14651234L, parseNeteaseSongMvId("""{"songs":[{"id":123,"mv":14651234}]}"""))
        assertEquals(0L, parseNeteaseSongMvId("""{"songs":[{"id":123,"mv":0}]}"""))

        val searchJson = """
            {"result":{"mvs":[
              {"id":101,"name":"Other Song","artistName":"Someone","duration":200000},
              {"id":202,"name":"서점에 갔다가 (Official MV)","artistName":"Yoonguitar","duration":263000}
            ]}}
        """.trimIndent()
        val candidates = parseNeteaseMvSearchCandidates(searchJson)
        assertEquals(2, candidates.size)
        val matched = selectBestMvCandidate("서점에 갔다가", listOf("Yoonguitar"), candidates)
        assertNotNull(matched)
        assertEquals(202L, matched?.mvId)

        val detailJson = """
            {"data":{"id":202,"name":"서점에 갔다가","artistName":"Yoonguitar","duration":263000,
              "brs":{"480":"https://cdn.example/480.mp4","1080":"https://cdn.example/1080.mp4"}}}
        """.trimIndent()
        val info = parseNeteaseMvDetail(detailJson, 202L)
        assertNotNull(info)
        assertEquals(2, info?.streams?.size)
        assertEquals(1080, info?.streams?.first()?.quality)
        assertEquals("https://cdn.example/1080.mp4", info?.preferredStream?.url)

        assertEquals(
            "https://cdn.example/mv.mp4",
            parseNeteaseMvUrl("""{"data":{"url":"https://cdn.example/mv.mp4"}}"""),
        )

        val qqUrlJson = """
            {"getMvUrl":{"data":{"vid123":{"mp4":[
              {"type":20,"freeflow_url":["https://qq.example/480.mp4"]},
              {"type":40,"freeflow_url":["https://qq.example/1080.mp4"]}
            ]}}}}
        """.trimIndent()
        val qqStreams = parseQQMvStreams(qqUrlJson, "vid123")
        assertEquals(2, qqStreams.size)
        assertEquals(1080, qqStreams.first().quality)
        assertEquals("https://qq.example/1080.mp4", qqStreams.first().url)

        val noMatch = selectBestMvCandidate(
            "Completely Unrelated Track",
            listOf("Unknown Artist"),
            listOf(MvSearchCandidate(1L, "Another Song", "Other Singer", null, 1000L)),
        )
        assertNull(noMatch)
    }

    @Test
    fun lxCompatibilityNetworkPolicy_allowsPublicHttpAndIp_blocksPrivateHosts() {
        val policy = ScriptNetworkPolicy(
            domains = emptyList(),
            strictRedirects = true,
            allowUnrestrictedCompatibilityNetwork = true,
        )
        // Public domains, custom ports, and public IPv4 endpoints used by LX sources must be allowed.
        assertEquals("http://103.79.184.97/api", policy.validateUrl("http://103.79.184.97/api").toString())
        assertEquals("http://103.79.184.97:8080/url", policy.validateUrl("http://103.79.184.97:8080/url").toString())
        assertEquals("http://yinyue.haitangw.net/music", policy.validateUrl("http://yinyue.haitangw.net/music").toString())
        assertEquals("https://raw.githubusercontent.com/pdone/lx-music-source/main/allinone/latest.js",
            policy.validateUrl("https://raw.githubusercontent.com/pdone/lx-music-source/main/allinone/latest.js").toString())

        // Loopback, LAN, link-local, and local domains must stay blocked.
        listOf(
            "http://127.0.0.1/secret",
            "http://localhost/secret",
            "http://192.168.1.1/admin",
            "http://10.0.0.5/internal",
            "http://172.16.0.1/internal",
            "http://169.254.169.254/latest/meta-data",
            "http://service.local/api",
        ).forEach { blocked ->
            assertThrows(SourceException::class.java) { policy.validateUrl(blocked) }
        }

        // DNS resolution checks allow public IPs and block private resolved IPs.
        val publicResolver = Dns { listOf(InetAddress.getByName("103.79.184.97")) }
        assertEquals(1, policy.resolveHost("api.example.com", publicResolver).size)
        val privateResolver = Dns { listOf(InetAddress.getByName("127.0.0.1")) }
        assertThrows(SourceException::class.java) { policy.resolveHost("evil.example.com", privateResolver) }
    }

    @Test
    fun lxAudioProbe_matchesRelaxedTolerance() {
        val info = CompatibilityAudioInfo(
            durationMs = 215_000L,
            format = Format.Builder().setSampleMimeType("audio/mpeg").setAverageBitrate(320_000).build(),
            length = 8_600_000L,
            contentId = "lx:audio/mpeg:44100:2:abc",
        )
        assertEquals("exhigh", info.quality)
        assertTrue(info.matchesRelaxed(215_000L))
        assertTrue(info.matchesRelaxed(205_000L))
        assertFalse(info.matchesRelaxed(150_000L))
        assertFalse(info.matchesRelaxed(0L))
    }

    @Test
    fun miniPlayerLyric_tracksActiveCueAndNextBoundary() {
        val cues = listOf(
            com.ljyh.mei.ui.component.player.MiniLyricCue(1_000L, 4_000L, "第一句歌词"),
            com.ljyh.mei.ui.component.player.MiniLyricCue(5_000L, 9_000L, "第二句歌词"),
        )
        assertEquals(null to 1_000L, com.ljyh.mei.ui.component.player.findActiveMiniLyric(cues, 500L))
        assertEquals("第一句歌词" to 4_000L, com.ljyh.mei.ui.component.player.findActiveMiniLyric(cues, 1_500L))
        assertEquals(null to 5_000L, com.ljyh.mei.ui.component.player.findActiveMiniLyric(cues, 4_200L))
        assertEquals("第二句歌词" to 9_000L, com.ljyh.mei.ui.component.player.findActiveMiniLyric(cues, 7_000L))
        assertEquals(null to -1L, com.ljyh.mei.ui.component.player.findActiveMiniLyric(cues, 10_000L))
    }

    @Test
    fun lxQualityPolicy_allowsSelectableQualityCheckmarkWithoutBreakingOriginalCheck() {
        val origin = com.ljyh.mei.source.api.TrackRef("netease", "12345")
        val lxResolution = com.ljyh.mei.source.api.PlaybackResolution(
            originTrackRef = origin,
            resolvedTrackRef = com.ljyh.mei.source.api.TrackRef("lx-source", "netease:12345"),
            actualAudioProviderId = "lx-source",
            instanceId = com.ljyh.mei.source.api.ProviderInstanceId("script:lx-source:default"),
            resource = com.ljyh.mei.source.api.AudioResource("https://cdn.example/song.flac", "lossless"),
            attempts = emptyList(),
            alternateVersion = false,
        )
        assertFalse(lxResolution.suppliesOriginalTrack(origin))
        assertTrue(lxResolution.suppliesSelectableQuality(origin))
        assertFalse(lxResolution.copy(alternateVersion = true).suppliesSelectableQuality(origin))
    }
}
