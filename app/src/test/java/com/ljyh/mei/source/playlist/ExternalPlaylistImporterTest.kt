package com.ljyh.mei.source.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalPlaylistImporterTest {

    @Test
    fun parsesNeteaseWebFragmentAndShortLinks() {
        val hashLink = ExternalPlaylistImporter.parseLink(
            "分享歌单《夜听》 https://music.163.com/#/playlist?id=24381616&uct2=abc （来自@网易云音乐）",
        )
        assertNotNull(hashLink)
        assertEquals(ExternalPlaylistPlatform.NETEASE, hashLink!!.platform)
        assertEquals("24381616", hashLink.id)

        val mobileLink = ExternalPlaylistImporter.parseLink("https://y.music.163.com/m/playlist?id=123456789")
        assertEquals(ExternalPlaylistPlatform.NETEASE, mobileLink?.platform)
        assertEquals("123456789", mobileLink?.id)

        val shortLink = ExternalPlaylistImporter.parseLink("https://163cn.tv/AbCdEf")
        assertEquals(ExternalPlaylistPlatform.NETEASE, shortLink?.platform)
        assertEquals("", shortLink?.id)
    }

    @Test
    fun parsesQQMusicPlaylistVariants() {
        val web = ExternalPlaylistImporter.parseLink("https://y.qq.com/n/ryqq/playlist/9042514875")
        assertEquals(ExternalPlaylistPlatform.QQ, web?.platform)
        assertEquals("9042514875", web?.id)

        val mobile = ExternalPlaylistImporter.parseLink(
            "分享一个宝藏歌单 https://i.y.qq.com/n2/m/share/details/taoge.html?id=8123456789&hosteuin=ow",
        )
        assertEquals(ExternalPlaylistPlatform.QQ, mobile?.platform)
        assertEquals("8123456789", mobile?.id)

        val shortLink = ExternalPlaylistImporter.parseLink("https://c6.y.qq.com/base/fcgi-bin/u?__=xyz123")
        assertEquals(ExternalPlaylistPlatform.QQ, shortLink?.platform)
        assertEquals("", shortLink?.id)
    }

    @Test
    fun parsesKuwoAndDisambiguatesBodian() {
        val kuwo = ExternalPlaylistImporter.parseLink("https://www.kuwo.cn/playlist_detail/3456789012")
        assertEquals(ExternalPlaylistPlatform.KUWO, kuwo?.platform)
        assertEquals("3456789012", kuwo?.id)

        val bodian = ExternalPlaylistImporter.parseLink(
            "https://bodian.kuwo.cn/h5/playlist/index.html?playlistId=77889900&source=5",
        )
        assertEquals(ExternalPlaylistPlatform.BODIAN, bodian?.platform)
        assertEquals("77889900", bodian?.id)
        assertEquals("5", bodian?.extra)

        val bodianH5 = ExternalPlaylistImporter.parseLink(
            "https://h5app.kuwo.cn/m/bodian/playlist.html?id=11223344&sourceType=4",
        )
        assertEquals(ExternalPlaylistPlatform.BODIAN, bodianH5?.platform)
        assertEquals("11223344", bodianH5?.id)
        assertEquals("4", bodianH5?.extra)
    }

    @Test
    fun parsesKugouVariantsAndKugouCode() {
        val collection = ExternalPlaylistImporter.parseLink(
            "https://www.kugou.com/yy/special/single/123.html?global_collection_id=collection_3_123456789_10_0",
        )
        assertEquals(ExternalPlaylistPlatform.KUGOU, collection?.platform)
        assertEquals("collection", collection?.kind)
        assertEquals("collection_3_123456789_10_0", collection?.id)

        val gcid = ExternalPlaylistImporter.parseLink("https://m.kugou.com/share/songlist/gcid_3z2abc456789")
        assertEquals(ExternalPlaylistPlatform.KUGOU, gcid?.platform)
        assertEquals("gcid", gcid?.kind)
        assertEquals("gcid_3z2abc456789", gcid?.id)

        val special = ExternalPlaylistImporter.parseLink("https://www.kugou.com/yy/special/single/543210.html")
        assertEquals(ExternalPlaylistPlatform.KUGOU, special?.platform)
        assertEquals("special", special?.kind)
        assertEquals("543210", special?.id)

        val code = ExternalPlaylistImporter.parseLink("酷狗码：9876543")
        assertEquals(ExternalPlaylistPlatform.KUGOU, code?.platform)
        assertEquals("code", code?.kind)
        assertEquals("9876543", code?.id)
    }

    @Test
    fun parsesMiguQishuiAndJooxLinks() {
        val migu = ExternalPlaylistImporter.parseLink("https://music.migu.cn/v3/music/playlist/198765432")
        assertEquals(ExternalPlaylistPlatform.MIGU, migu?.platform)
        assertEquals("198765432", migu?.id)

        val qishui = ExternalPlaylistImporter.parseLink(
            "推荐给你一个汽水音乐歌单 https://qishui.douyin.com/s/ie2AbCdE/",
        )
        assertEquals(ExternalPlaylistPlatform.QISHUI, qishui?.platform)
        assertEquals("", qishui?.id)

        val qishuiDirect = ExternalPlaylistImporter.parseLink(
            "https://music.douyin.com/qishui/share/playlist?playlist_id=7312345678901234567",
        )
        assertEquals(ExternalPlaylistPlatform.QISHUI, qishuiDirect?.platform)
        assertEquals("7312345678901234567", qishuiDirect?.id)

        val joox = ExternalPlaylistImporter.parseLink("https://www.joox.com/hk/playlist/AbCdEf123456")
        assertEquals(ExternalPlaylistPlatform.JOOX, joox?.platform)
        assertEquals("AbCdEf123456", joox?.id)
        assertEquals("hk", joox?.extra)
    }

    @Test
    fun parsesBilibiliAndAppleMusicLinks() {
        val favlist = ExternalPlaylistImporter.parseLink(
            "https://space.bilibili.com/12345/favlist?fid=24681012&ftype=create",
        )
        assertEquals(ExternalPlaylistPlatform.BILIBILI, favlist?.platform)
        assertEquals("favlist", favlist?.kind)
        assertEquals("24681012", favlist?.id)

        val ml = ExternalPlaylistImporter.parseLink("https://www.bilibili.com/medialist/detail/ml99887766")
        assertEquals(ExternalPlaylistPlatform.BILIBILI, ml?.platform)
        assertEquals("favlist", ml?.kind)
        assertEquals("99887766", ml?.id)

        val b23 = ExternalPlaylistImporter.parseLink("https://b23.tv/abcXYZ1")
        assertEquals(ExternalPlaylistPlatform.BILIBILI, b23?.platform)
        assertEquals("short", b23?.kind)

        val apple = ExternalPlaylistImporter.parseLink(
            "https://music.apple.com/cn/playlist/favorites/pl.u-8aAVZ6qFv123456",
        )
        assertEquals(ExternalPlaylistPlatform.APPLE_MUSIC, apple?.platform)
        assertEquals("pl.u-8aAVZ6qFv123456", apple?.id)
        assertEquals("cn", apple?.extra)
    }

    @Test
    fun parsesBareUrlsWithoutSchemeAndRejectsUnsupportedText() {
        val bare = ExternalPlaylistImporter.parseLink("打开看看 music.163.com/playlist?id=66778899，很好听！")
        assertEquals(ExternalPlaylistPlatform.NETEASE, bare?.platform)
        assertEquals("66778899", bare?.id)

        assertNull(ExternalPlaylistImporter.parseLink(""))
        assertNull(ExternalPlaylistImporter.parseLink("https://example.com/playlist/123"))
    }
}
