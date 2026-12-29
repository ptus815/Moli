package com.ljyh.mei.source.playlist

import java.util.Base64
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ljyh.mei.source.api.ProviderIds
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

enum class ExternalPlaylistPlatform(val id: String, val displayName: String) {
    QQ("qq", "QQ 音乐"),
    NETEASE("netease", "网易云音乐"),
    KUWO("kuwo", "酷我音乐"),
    KUGOU("kugou", "酷狗音乐"),
    MIGU("migu", "咪咕音乐"),
    QISHUI("qishui", "汽水音乐"),
    BODIAN("bodian", "波点音乐"),
    JOOX("joox", "JOOX"),
    BILIBILI("bilibili", "B站"),
    APPLE_MUSIC("apple", "Apple Music"),
}

data class ParsedPlaylistLink(
    val platform: ExternalPlaylistPlatform,
    val id: String,
    val kind: String = "playlist",
    val normalizedUrl: String = "",
    val extra: String = "",
)

data class ImportedTrack(
    val title: String,
    val artists: List<String>,
    val album: String = "",
    val coverUrl: String = "",
    val durationMs: Long = 0L,
    val providerId: String = IMPORTED_PROVIDER_ID,
    val providerTrackId: String = "",
)

data class ImportedPlaylistResult(
    val platform: ExternalPlaylistPlatform,
    val sourceId: String,
    val title: String,
    val coverUrl: String,
    val creatorName: String,
    val description: String = "",
    val tracks: List<ImportedTrack>,
)

const val IMPORTED_PROVIDER_ID = "imported"
const val IMPORTED_PLAYLIST_AUTHOR = "imported_local"
const val IMPORTED_PLAYLIST_MAX_SONGS = 5_000

class PlaylistImportException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Parses public playlists from 10 music platforms without requiring login:
 * QQ Music, NetEase Cloud Music, Kuwo, Kugou (including Kugou codes), Migu,
 * Qishui, Bodian, JOOX, Bilibili public favlists, and Apple Music.
 */
object ExternalPlaylistImporter {
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val MOBILE_UA =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 16_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.5 Mobile/15E148 Safari/604.1"
    private const val KUGOU_SIGN_KEY = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt"

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val random = SecureRandom()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val appleTokenLock = Mutex()
    @Volatile private var cachedAppleToken: String? = null
    @Volatile private var cachedAppleTokenExpireMs: Long = 0L

    private val urlRegex = Regex("""https?://[^\s<>"'\u3000\u200b（【《「『“‘，。；！、：？）】》」』”’〉,;!\]]+""", RegexOption.IGNORE_CASE)
    private val bareUrlRegex = Regex("""(?i)(?:^|[\s(（【])((?:music\.163\.com|y\.music\.163\.com|163cn\.tv|y\.qq\.com|i\.y\.qq\.com|c6\.y\.qq\.com|c\.y\.qq\.com|qishui\.douyin\.com|music\.douyin\.com|kugou\.com|www\.kugou\.com|m\.kugou\.com|t\d?\.kugou\.com|activity\.kugou\.com|kuwo\.cn|www\.kuwo\.cn|m\.kuwo\.cn|t\.kuwo\.cn|h5app\.kuwo\.cn|bodian\.kuwo\.cn|music\.migu\.cn|m\.music\.migu\.cn|www\.joox\.com|joox\.com|space\.bilibili\.com|www\.bilibili\.com|bilibili\.com|b23\.tv|music\.apple\.com)/[^\s<>"'\u3000\u200b，。；！、：？）】》」』”’〉,;!\]]+)""")
    private val kugouCodeRegex = Regex("""(?i)^(?:(?:酷狗码|kugou\s*code)\s*[:：]?\s*)?([0-9]{4,20})$""")
    private val trailingPunct = charArrayOf('，', '。', '；', '！', '、', '：', '？', '）', '】', '》', '」', '』', '”', '’', '〉', ',', ';', '!', ')', ']', '\u200b')

    internal fun parseLink(rawInput: String): ParsedPlaylistLink? {
        val cleaned = rawInput
            .replace("\\/", "/")
            .replace("\\u0026", "&", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .trim()
        if (cleaned.isEmpty()) return null

        val candidateUrls = buildList {
            urlRegex.findAll(cleaned).forEach { add(it.value.trimEnd(*trailingPunct)) }
            if (isEmpty()) {
                bareUrlRegex.findAll(cleaned).forEach { add("https://" + it.groupValues[1].trimEnd(*trailingPunct)) }
            }
        }
        for (rawUrl in candidateUrls) {
            parseUrl(rawUrl)?.let { return it }
        }
        kugouCodeRegex.matchEntire(cleaned)?.let { match ->
            return ParsedPlaylistLink(ExternalPlaylistPlatform.KUGOU, match.groupValues[1], kind = "code")
        }
        return null
    }

    internal fun parseUrl(rawUrl: String): ParsedPlaylistLink? {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        val rawPath = uri.rawPath.orEmpty()
        val query = parseQueryParams(uri.rawQuery)
        val fragment = uri.rawFragment.orEmpty()
        val (effectivePath, effectiveQuery) = if (fragment.startsWith("/")) {
            val fragPath = fragment.substringBefore('?')
            val fragQuery = if ('?' in fragment) parseQueryParams(fragment.substringAfter('?')) else emptyMap()
            fragPath to (query + fragQuery)
        } else {
            rawPath to query
        }

        return when {
            // 1. NetEase Cloud Music
            host in setOf("music.163.com", "y.music.163.com", "163cn.tv", "163cn.com") -> {
                val id = Regex("""(?:^|/)playlist/(\d+)""").find(effectivePath)?.groupValues?.get(1)
                    ?: effectiveQuery["id"]?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                    ?: ""
                ParsedPlaylistLink(ExternalPlaylistPlatform.NETEASE, id, normalizedUrl = rawUrl)
            }
            // 2. QQ Music
            host in setOf("y.qq.com", "i.y.qq.com", "i2.y.qq.com", "c.y.qq.com", "c6.y.qq.com", "u.y.qq.com", "u6.y.qq.com") -> {
                val id = Regex("""/(?:playlist|playsquare)/(\d+)""").find(effectivePath)?.groupValues?.get(1)
                    ?: effectiveQuery["id"]?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                    ?: effectiveQuery["disstid"]?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                    ?: effectiveQuery["tid"]?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                    ?: ""
                ParsedPlaylistLink(ExternalPlaylistPlatform.QQ, id, normalizedUrl = rawUrl)
            }
            // 3. Bodian Music (check before Kuwo since Bodian uses kuwo.cn subdomains)
            host in setOf("bodian.kuwo.cn", "bd-api.kuwo.cn") ||
                (host == "h5app.kuwo.cn" && effectivePath.contains("bodian", ignoreCase = true)) -> {
                val id = effectiveQuery["playlistId"]
                    ?: effectiveQuery["pid"]
                    ?: effectiveQuery["id"]
                    ?: Regex("""/playlist/(?:info/)?(\d+)""").find(effectivePath)?.groupValues?.get(1)
                    ?: ""
                val source = effectiveQuery["source"] ?: effectiveQuery["sourceType"] ?: "5"
                ParsedPlaylistLink(ExternalPlaylistPlatform.BODIAN, id, normalizedUrl = rawUrl, extra = source)
            }
            // 4. Kuwo Music
            host in setOf("kuwo.cn", "www.kuwo.cn", "m.kuwo.cn", "t.kuwo.cn", "nplserver.kuwo.cn", "h5app.kuwo.cn") -> {
                val id = Regex("""/playlist_detail/(\d+)""").find(effectivePath)?.groupValues?.get(1)
                    ?: effectiveQuery["pid"]?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                    ?: effectiveQuery["id"]?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                    ?: ""
                ParsedPlaylistLink(ExternalPlaylistPlatform.KUWO, id, normalizedUrl = rawUrl)
            }
            // 5. Kugou Music
            host == "kugou.com" || host.endsWith(".kugou.com") -> {
                val collection = effectiveQuery["global_specialid"]
                    ?: effectiveQuery["global_collection_id"]
                    ?: Regex("""(collection_\d+_\d+_\d+_\d+)""").find(rawUrl)?.groupValues?.get(1)
                val gcid = Regex("""/songlist/(gcid_[A-Za-z0-9]+)""").find(effectivePath)?.groupValues?.get(1)
                    ?: effectiveQuery["src_cid"]?.takeIf { Regex("""^[A-Za-z0-9]{10,24}$""").matches(it) }?.let { "gcid_$it" }
                val special = Regex("""/special/single/(\d+)""").find(effectivePath)?.groupValues?.get(1)
                    ?: effectiveQuery["specialid"]?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                    ?: effectiveQuery["id"]?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                when {
                    !collection.isNullOrBlank() -> ParsedPlaylistLink(ExternalPlaylistPlatform.KUGOU, collection, kind = "collection", normalizedUrl = rawUrl)
                    !gcid.isNullOrBlank() -> ParsedPlaylistLink(ExternalPlaylistPlatform.KUGOU, gcid, kind = "gcid", normalizedUrl = rawUrl)
                    !special.isNullOrBlank() -> ParsedPlaylistLink(ExternalPlaylistPlatform.KUGOU, special, kind = "special", normalizedUrl = rawUrl)
                    else -> ParsedPlaylistLink(ExternalPlaylistPlatform.KUGOU, "", kind = "short", normalizedUrl = rawUrl)
                }
            }
            // 6. Migu Music
            host in setOf("music.migu.cn", "m.music.migu.cn", "app.c.nf.migu.cn", "c.musicapp.migu.cn") -> {
                val id = Regex("""/playlist/(\d+)""").find(effectivePath)?.groupValues?.get(1)
                    ?: effectiveQuery["id"]?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                    ?: effectiveQuery["playlistId"]?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                    ?: effectiveQuery["musicListId"]?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                    ?: ""
                ParsedPlaylistLink(ExternalPlaylistPlatform.MIGU, id, normalizedUrl = rawUrl)
            }
            // 7. Qishui / Douyin Music
            host in setOf("qishui.douyin.com", "music.douyin.com", "beta-luna.douyin.com", "api.qishui.com", "api5-lf.qishui.com") -> {
                val id = effectiveQuery["playlist_id"]
                    ?: Regex("""/playlist/(\d+)""").find(effectivePath)?.groupValues?.get(1)
                    ?: ""
                ParsedPlaylistLink(ExternalPlaylistPlatform.QISHUI, id, normalizedUrl = rawUrl)
            }
            // 8. JOOX
            host == "joox.com" || host.endsWith(".joox.com") -> {
                val match = Regex("""/([a-z]{2})/playlist/([^/?#]+)""", RegexOption.IGNORE_CASE).find(effectivePath)
                val region = match?.groupValues?.get(1)?.lowercase(Locale.ROOT) ?: effectiveQuery["country"] ?: "hk"
                val id = match?.groupValues?.get(2)
                    ?: effectiveQuery["playlistid"]
                    ?: effectiveQuery["playlist_id"]
                    ?: effectiveQuery["id"]
                    ?: ""
                ParsedPlaylistLink(ExternalPlaylistPlatform.JOOX, id, normalizedUrl = rawUrl, extra = region)
            }
            // 9. Bilibili (public favlist + b23.tv shortlink + BV multipart/season fallback)
            host == "bilibili.com" || host.endsWith(".bilibili.com") || host == "b23.tv" -> {
                val fid = effectiveQuery["fid"]?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                    ?: effectiveQuery["media_id"]?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                    ?: Regex("""/ml(\d+)""").find(effectivePath)?.groupValues?.get(1)
                val bvid = Regex("""(BV[0-9A-Za-z]+)""").find(effectivePath)?.groupValues?.get(1)
                when {
                    !fid.isNullOrBlank() -> ParsedPlaylistLink(ExternalPlaylistPlatform.BILIBILI, fid, kind = "favlist", normalizedUrl = rawUrl)
                    !bvid.isNullOrBlank() -> ParsedPlaylistLink(ExternalPlaylistPlatform.BILIBILI, bvid, kind = "video", normalizedUrl = rawUrl)
                    else -> ParsedPlaylistLink(ExternalPlaylistPlatform.BILIBILI, "", kind = "short", normalizedUrl = rawUrl)
                }
            }
            // 10. Apple Music
            host == "music.apple.com" -> {
                val segments = effectivePath.split('/').filter(String::isNotBlank)
                val storefront = segments.firstOrNull()?.takeIf { it.length == 2 && it.all(Char::isLetter) }?.lowercase(Locale.ROOT) ?: "cn"
                val playlistId = Regex("""/playlists?/(?:[^/?#]+/)?(pl\.[A-Za-z0-9._-]+)""").find(effectivePath)?.groupValues?.get(1)
                    ?: Regex("""/playlists?/([^/?#]+)""").find(effectivePath)?.groupValues?.get(1)
                    ?: ""
                ParsedPlaylistLink(ExternalPlaylistPlatform.APPLE_MUSIC, playlistId, normalizedUrl = rawUrl, extra = storefront)
            }
            else -> null
        }
    }

    suspend fun importFromInput(rawInput: String): ImportedPlaylistResult = withContext(Dispatchers.IO) {
        var parsed = parseLink(rawInput)
            ?: throw PlaylistImportException("未能识别歌单链接，请粘贴 QQ、网易云、酷我、酷狗、咪咕、汽水、波点、JOOX、B站或 Apple Music 公开歌单链接")

        // Expand short links when ID isn't present in the initial URL
        if (parsed.id.isBlank() && parsed.normalizedUrl.isNotBlank()) {
            val resolvedUrl = resolveRedirectUrl(
                parsed.normalizedUrl,
                if (parsed.platform == ExternalPlaylistPlatform.KUGOU) MOBILE_UA else DESKTOP_UA,
            )
            parsed = parseUrl(resolvedUrl)
                ?: throw PlaylistImportException("短链接展开后未能识别有效歌单 ID")
        }

        if (parsed.id.isBlank()) {
            throw PlaylistImportException("未能从链接中解析出有效的歌单 ID，请确认粘贴的是公开歌单链接")
        }

        val result = when (parsed.platform) {
            ExternalPlaylistPlatform.NETEASE -> fetchNeteasePlaylist(parsed.id)
            ExternalPlaylistPlatform.QQ -> fetchQQPlaylist(parsed.id)
            ExternalPlaylistPlatform.KUWO -> fetchKuwoPlaylist(parsed.id)
            ExternalPlaylistPlatform.KUGOU -> fetchKugouPlaylist(parsed)
            ExternalPlaylistPlatform.MIGU -> fetchMiguPlaylist(parsed.id)
            ExternalPlaylistPlatform.QISHUI -> fetchQishuiPlaylist(parsed.id)
            ExternalPlaylistPlatform.BODIAN -> fetchBodianPlaylist(parsed.id, parsed.extra.ifBlank { "5" })
            ExternalPlaylistPlatform.JOOX -> fetchJooxPlaylist(parsed.id, parsed.extra.ifBlank { "hk" })
            ExternalPlaylistPlatform.BILIBILI -> fetchBilibiliPlaylist(parsed)
            ExternalPlaylistPlatform.APPLE_MUSIC -> fetchAppleMusicPlaylist(parsed.id, parsed.extra.ifBlank { "cn" })
        }

        if (result.tracks.isEmpty()) {
            throw PlaylistImportException("歌单为空或未公开，无法导入")
        }
        result.copy(tracks = result.tracks.take(IMPORTED_PLAYLIST_MAX_SONGS))
    }

    // -------------------------------------------------------------------------
    // 1. NetEase Cloud Music
    // -------------------------------------------------------------------------
    private suspend fun fetchNeteasePlaylist(playlistId: String): ImportedPlaylistResult {
        val v6Result = runCatching { fetchNeteaseV6(playlistId) }.getOrNull()
        if (v6Result != null && v6Result.tracks.isNotEmpty()) return v6Result

        // Fallback to legacy endpoint
        val legacyBody = httpGet(
            "https://music.163.com/api/playlist/detail?id=${encode(playlistId)}",
            mapOf("Referer" to "https://music.163.com/", "User-Agent" to DESKTOP_UA),
        )
        val root = parseJsonObject(legacyBody)
        val code = root.int("code")
        if (code == 401 || code == 403) throw PlaylistImportException("该网易云歌单未公开，请先设置为公开")
        val result = root.obj("result")
        val name = result.str("name").ifBlank { throw PlaylistImportException("网易云歌单不存在或暂时不可访问") }
        val cover = normalizeImageUrl(result.str("coverImgUrl"))
        val creator = result.obj("creator").str("nickname").ifBlank { "网易云音乐" }
        val tracks = result.arr("tracks").mapNotNull { parseNeteaseTrack(it.asJsonObjectOrNull()) }
        return ImportedPlaylistResult(
            platform = ExternalPlaylistPlatform.NETEASE,
            sourceId = playlistId,
            title = name,
            coverUrl = cover,
            creatorName = creator,
            description = result.str("description"),
            tracks = tracks,
        )
    }

    private suspend fun fetchNeteaseV6(playlistId: String): ImportedPlaylistResult {
        val form = FormBody.Builder()
            .add("id", playlistId)
            .add("n", "100000")
            .build()
        val body = httpPost(
            "https://music.163.com/api/v6/playlist/detail",
            form,
            mapOf("Referer" to "https://music.163.com/", "User-Agent" to DESKTOP_UA),
        )
        val root = parseJsonObject(body)
        val code = root.int("code")
        if (code == 401 || code == 403) throw PlaylistImportException("该网易云歌单未公开，请先设置为公开")
        val playlist = root.obj("playlist")
        val name = playlist.str("name").ifBlank { throw PlaylistImportException("网易云歌单不存在或未公开") }
        val cover = normalizeImageUrl(playlist.str("coverImgUrl"))
        val creator = playlist.obj("creator").str("nickname").ifBlank { "网易云音乐" }
        val description = playlist.str("description")

        val seedTracks = LinkedHashMap<String, ImportedTrack>()
        playlist.arr("tracks").forEach { el ->
            parseNeteaseTrack(el.asJsonObjectOrNull())?.let { seedTracks[it.providerTrackId] = it }
        }
        val allIds = playlist.arr("trackIds").mapNotNull { el ->
            el.asJsonObjectOrNull()?.str("id")?.takeIf { it.isNotBlank() }
        }.distinct().take(IMPORTED_PLAYLIST_MAX_SONGS)

        if (allIds.isEmpty()) {
            return ImportedPlaylistResult(
                platform = ExternalPlaylistPlatform.NETEASE,
                sourceId = playlistId,
                title = name,
                coverUrl = cover,
                creatorName = creator,
                description = description,
                tracks = seedTracks.values.toList(),
            )
        }

        val missingIds = allIds.filter { it !in seedTracks }
        if (missingIds.isNotEmpty()) {
            val semaphore = Semaphore(4)
            val fetchedChunks = coroutineScope {
                missingIds.chunked(200).map { chunk ->
                    async {
                        semaphore.withPermit {
                            runCatching { fetchNeteaseSongChunk(chunk) }.getOrDefault(emptyList())
                        }
                    }
                }.awaitAll()
            }
            fetchedChunks.flatten().forEach { seedTracks[it.providerTrackId] = it }
        }

        val orderedTracks = allIds.mapNotNull { seedTracks[it] }
        return ImportedPlaylistResult(
            platform = ExternalPlaylistPlatform.NETEASE,
            sourceId = playlistId,
            title = name,
            coverUrl = cover.ifBlank { orderedTracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
            creatorName = creator,
            description = description,
            tracks = orderedTracks,
        )
    }

    private fun fetchNeteaseSongChunk(chunk: List<String>): List<ImportedTrack> {
        val cParam = chunk.joinToString(",", "[", "]") { """{"id":"$it"}""" }
        val form = FormBody.Builder().add("c", cParam).build()
        val body = httpPost(
            "https://music.163.com/api/v3/song/detail",
            form,
            mapOf("Referer" to "https://music.163.com/", "User-Agent" to DESKTOP_UA),
        )
        val root = parseJsonObject(body)
        if (root.int("code") == 200) {
            return root.arr("songs").mapNotNull { parseNeteaseTrack(it.asJsonObjectOrNull()) }
        }
        val legacyBody = httpGet(
            "https://music.163.com/api/song/detail?ids=${encode(chunk.joinToString(",", "[", "]"))}",
            mapOf("Referer" to "https://music.163.com/", "User-Agent" to DESKTOP_UA),
        )
        return parseJsonObject(legacyBody).arr("songs").mapNotNull { parseNeteaseTrack(it.asJsonObjectOrNull()) }
    }

    private fun parseNeteaseTrack(obj: JsonObject?): ImportedTrack? {
        if (obj == null) return null
        val id = obj.str("id")
        val title = obj.str("name")
        if (id.isBlank() || title.isBlank()) return null
        val artists = obj.arr("ar").mapNotNull { it.asJsonObjectOrNull()?.str("name")?.takeIf(String::isNotBlank) }
            .ifEmpty { obj.arr("artists").mapNotNull { it.asJsonObjectOrNull()?.str("name")?.takeIf(String::isNotBlank) } }
        val albumObj = obj.objOrNull("al") ?: obj.objOrNull("album")
        val album = albumObj?.str("name").orEmpty()
        val cover = normalizeImageUrl(albumObj?.str("picUrl").orEmpty())
        val durationMs = obj.long("dt").takeIf { it > 0L } ?: obj.long("duration")
        return ImportedTrack(
            title = title,
            artists = artists,
            album = album,
            coverUrl = cover,
            durationMs = durationMs,
            providerId = ProviderIds.NETEASE,
            providerTrackId = id,
        )
    }

    // -------------------------------------------------------------------------
    // 2. QQ Music
    // -------------------------------------------------------------------------
    private fun fetchQQPlaylist(playlistId: String): ImportedPlaylistResult {
        val headers = mapOf("Referer" to "https://y.qq.com/", "User-Agent" to DESKTOP_UA)
        val urls = listOf(
            "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&disstid=${encode(playlistId)}&format=json&g_tk=5381&loginUin=0&hostUin=0&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq&needNewCode=0",
            "https://i.y.qq.com/v8/fcg-bin/fcg_v8_playlist_cp.fcg?id=${encode(playlistId)}&format=json&newsong=1&platform=jqspaframe.json",
            "https://i.y.qq.com/qzone-music/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&disstid=${encode(playlistId)}&format=json&platform=yqq",
        )
        var best: ImportedPlaylistResult? = null
        for (endpoint in urls) {
            val parsed = runCatching {
                val body = httpGet(endpoint, headers)
                parseQQLegacyResponse(playlistId, body)
            }.getOrNull()
            if (parsed != null && (best == null || parsed.tracks.size > best.tracks.size)) {
                best = parsed
                if (parsed.tracks.isNotEmpty()) break
            }
        }
        if (best != null && best.tracks.isNotEmpty()) return best

        // Paginated plain musicu.fcg fallback
        val idLong = playlistId.toLongOrNull() ?: throw PlaylistImportException("QQ 音乐歌单 ID 无效")
        val tracks = mutableListOf<ImportedTrack>()
        val seen = HashSet<String>()
        var title = "QQ 音乐歌单"
        var cover = ""
        var creator = "QQ 音乐"
        var total = Int.MAX_VALUE
        var begin = 0
        while (begin < total && tracks.size < IMPORTED_PLAYLIST_MAX_SONGS) {
            val payload = """{"comm":{"ct":24,"cv":0},"req_0":{"module":"music.srfDissInfo.aiDissInfo","method":"uniform_get_Dissinfo","param":{"disstid":$idLong,"enc_host_uin":"","tag":1,"userinfo":1,"song_begin":$begin,"song_num":60,"onlysonglist":0}}}"""
            val body = httpPost("https://u.y.qq.com/cgi-bin/musicu.fcg", payload.toRequestBody(JSON_MEDIA_TYPE), headers)
            val data = parseJsonObject(body).obj("req_0").obj("data")
            val dir = data.obj("dirinfo")
            if (begin == 0) {
                title = dir.str("title").ifBlank { title }
                cover = normalizeImageUrl(dir.str("picurl"))
                creator = dir.obj("creator").str("nick").ifBlank { creator }
                total = dir.int("songnum").takeIf { it > 0 } ?: total
            }
            val list = data.arr("songlist")
            if (list.isEmpty()) break
            var added = 0
            list.forEach { el ->
                val song = el.asJsonObjectOrNull() ?: return@forEach
                val mid = song.str("mid").ifBlank { song.str("songmid") }
                val name = song.str("name").ifBlank { song.str("songname") }
                if (name.isBlank()) return@forEach
                val dedupeKey = mid.ifBlank { "$name|${song.str("id")}" }
                if (!seen.add(dedupeKey)) return@forEach
                val singers = song.arr("singer").mapNotNull { it.asJsonObjectOrNull()?.str("name")?.takeIf(String::isNotBlank) }
                val albumObj = song.objOrNull("album")
                val albumName = albumObj?.str("name")?.ifBlank { song.str("albumname") } ?: song.str("albumname")
                val albumMid = albumObj?.str("mid")?.ifBlank { song.str("albummid") } ?: song.str("albummid")
                val songCover = if (albumMid.isNotBlank()) "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg" else ""
                val durationMs = song.long("interval").takeIf { it > 0L }?.times(1000L) ?: 0L
                tracks += ImportedTrack(
                    title = name,
                    artists = singers,
                    album = albumName,
                    coverUrl = songCover,
                    durationMs = durationMs,
                    providerId = if (mid.isNotBlank()) "qqmusic" else IMPORTED_PROVIDER_ID,
                    providerTrackId = mid.ifBlank { "qq_${playlistId}_${tracks.size}" },
                )
                added++
            }
            if (added == 0) break
            begin += list.size
        }
        if (tracks.isEmpty()) throw PlaylistImportException("QQ 音乐歌单暂时不可访问，请确认歌单已公开")
        return ImportedPlaylistResult(
            platform = ExternalPlaylistPlatform.QQ,
            sourceId = playlistId,
            title = title,
            coverUrl = cover.ifBlank { tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
            creatorName = creator,
            tracks = tracks,
        )
    }

    private fun parseQQLegacyResponse(playlistId: String, body: String): ImportedPlaylistResult? {
        val clean = body.trim().removePrefix("jsonCallback(").removeSuffix(")").trim()
        val root = parseJsonObject(clean)
        val cdlist = root.arr("cdlist").takeIf { it.isNotEmpty() }
            ?: root.obj("data").arr("cdlist")
        val first = cdlist.firstOrNull()?.asJsonObjectOrNull() ?: return null
        val title = first.str("dissname").ifBlank { "QQ 音乐歌单" }
        val cover = normalizeImageUrl(first.str("logo").ifBlank { first.str("picurl") })
        val creator = first.str("nickname").ifBlank { first.str("nick").ifBlank { "QQ 音乐" } }
        val seen = HashSet<String>()
        val tracks = first.arr("songlist").mapNotNull { el ->
            val song = el.asJsonObjectOrNull() ?: return@mapNotNull null
            val mid = song.str("songmid").ifBlank { song.str("mid") }
            val name = song.str("songname").ifBlank { song.str("name") }
            if (name.isBlank()) return@mapNotNull null
            val key = mid.ifBlank { "$name|${song.str("songid")}" }
            if (!seen.add(key)) return@mapNotNull null
            val singers = song.arr("singer").mapNotNull { it.asJsonObjectOrNull()?.str("name")?.takeIf(String::isNotBlank) }
            val albumObj = song.objOrNull("album")
            val albumName = song.str("albumname").ifBlank { albumObj?.str("name").orEmpty() }
            val albumMid = song.str("albummid").ifBlank { albumObj?.str("mid").orEmpty() }
            val songCover = if (albumMid.isNotBlank()) "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg" else ""
            val durationMs = song.long("interval").takeIf { it > 0L }?.times(1000L) ?: 0L
            ImportedTrack(
                title = name,
                artists = singers,
                album = albumName,
                coverUrl = songCover,
                durationMs = durationMs,
                providerId = if (mid.isNotBlank()) "qqmusic" else IMPORTED_PROVIDER_ID,
                providerTrackId = mid.ifBlank { "qq_${playlistId}_${seen.size}" },
            )
        }
        if (tracks.isEmpty()) return null
        return ImportedPlaylistResult(
            platform = ExternalPlaylistPlatform.QQ,
            sourceId = playlistId,
            title = title,
            coverUrl = cover.ifBlank { tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
            creatorName = creator,
            description = first.str("desc"),
            tracks = tracks,
        )
    }

    // -------------------------------------------------------------------------
    // 3. Kuwo Music
    // -------------------------------------------------------------------------
    private fun fetchKuwoPlaylist(playlistId: String): ImportedPlaylistResult {
        val headers = mapOf("Referer" to "https://www.kuwo.cn/playlist_detail/$playlistId", "User-Agent" to DESKTOP_UA)
        val tracks = mutableListOf<ImportedTrack>()
        val seen = HashSet<String>()
        var title = "酷我歌单"
        var cover = ""
        var creator = "酷我音乐"
        var total = Int.MAX_VALUE
        var page = 0
        while (tracks.size < total && tracks.size < IMPORTED_PLAYLIST_MAX_SONGS && page < 10) {
            val url = "https://nplserver.kuwo.cn/pl.svc?encode=utf-8&identity=kuwo&keyset=pl2012&op=getlistinfo&pid=${encode(playlistId)}&pn=$page&rn=1000&ttime=2006012011"
            val root = parseJsonObject(httpGet(url, headers))
            if (!root.str("result").equals("ok", ignoreCase = true)) break
            if (page == 0) {
                title = root.str("title").ifBlank { title }
                cover = normalizeImageUrl(root.str("pic"))
                creator = root.str("uname").ifBlank { creator }
                total = root.int("total").takeIf { it > 0 } ?: total
            }
            val list = root.arr("musiclist")
            if (list.isEmpty()) break
            var added = 0
            list.forEach { el ->
                val song = el.asJsonObjectOrNull() ?: return@forEach
                val id = song.str("id").ifBlank { song.str("musicrid").removePrefix("MUSIC_") }
                val name = song.str("name").ifBlank { song.str("FSONGNAME") }
                if (name.isBlank()) return@forEach
                val key = id.ifBlank { "$name|${song.str("artist")}" }
                if (!seen.add(key)) return@forEach
                val artistStr = song.str("artist").ifBlank { song.str("FARTIST") }
                val artists = artistStr.split('&', '/', '、').map(String::trim).filter(String::isNotBlank)
                val durationMs = song.long("duration").takeIf { it > 0L }?.times(1000L) ?: 0L
                tracks += ImportedTrack(
                    title = name,
                    artists = artists,
                    album = song.str("album"),
                    coverUrl = normalizeImageUrl(song.str("pic")),
                    durationMs = durationMs,
                    providerId = IMPORTED_PROVIDER_ID,
                    providerTrackId = "kw_${id.ifBlank { "${playlistId}_${tracks.size}" }}",
                )
                added++
            }
            if (added == 0 || list.size < 1000) break
            page++
        }
        if (tracks.isEmpty()) throw PlaylistImportException("酷我歌单不存在、未公开或暂不可访问")
        return ImportedPlaylistResult(
            platform = ExternalPlaylistPlatform.KUWO,
            sourceId = playlistId,
            title = title,
            coverUrl = cover.ifBlank { tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
            creatorName = creator,
            tracks = tracks,
        )
    }

    // -------------------------------------------------------------------------
    // 4. Kugou Music (code / gcid / collection / special)
    // -------------------------------------------------------------------------
    private fun fetchKugouPlaylist(link: ParsedPlaylistLink): ImportedPlaylistResult = when (link.kind) {
        "code" -> fetchKugouByCode(link.id)
        "gcid" -> fetchKugouByGcid(link.id)
        "collection" -> fetchKugouPages(link.id, isCollection = true)
        else -> fetchKugouPages(link.id, isCollection = false)
    }

    private fun fetchKugouByCode(code: String): ImportedPlaylistResult {
        val payload = """{"appid":1001,"clientver":9020,"mid":"21511157a05844bd085308bc76ef3343","clienttime":640612895,"key":"36164c4015e704673c588ee202b9ecb8","data":"$code"}"""
        val body = httpPost(
            "https://t.kugou.com/command/",
            payload.toRequestBody(JSON_MEDIA_TYPE),
            mapOf("KG-RC" to "1", "KG-THash" to "network_super_call.cpp:3676261689:379"),
        )
        val root = parseJsonObject(body)
        if (root.int("status") != 1) throw PlaylistImportException("酷狗码无效或已过期")
        val data = root.obj("data")
        val info = data.obj("info")
        val name = info.str("name").ifBlank { "酷狗歌单" }
        val collectionId = info.str("global_collection_id")
        val specialId = info.str("id")
        val inlineTracks = data.arr("list").mapIndexedNotNull { idx, el ->
            parseKugouSong(el.asJsonObjectOrNull(), "kg_code_${code}_$idx")
        }
        val expanded = when {
            collectionId.startsWith("collection_") -> runCatching { fetchKugouPages(collectionId, isCollection = true) }.getOrNull()
            specialId.toLongOrNull()?.let { it > 0 } == true -> runCatching { fetchKugouPages(specialId, isCollection = false) }.getOrNull()
            else -> null
        }
        if (expanded != null && expanded.tracks.size >= inlineTracks.size) {
            return expanded.copy(title = name.ifBlank { expanded.title })
        }
        return ImportedPlaylistResult(
            platform = ExternalPlaylistPlatform.KUGOU,
            sourceId = code,
            title = name,
            coverUrl = inlineTracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty(),
            creatorName = "酷狗音乐",
            tracks = inlineTracks,
        )
    }

    private fun fetchKugouByGcid(gcid: String): ImportedPlaylistResult {
        val html = httpGet("https://m.kugou.com/songlist/$gcid/", mapOf("User-Agent" to MOBILE_UA))
        val markerIdx = html.indexOf("window.\$output")
        if (markerIdx < 0) throw PlaylistImportException("酷狗分享页未返回可读取的公开歌单")
        val jsonStart = html.indexOf('{', markerIdx)
        val jsonPayload = extractBalancedJson(html, jsonStart)
            ?: throw PlaylistImportException("酷狗分享页数据解析失败")
        val root = parseJsonObject(jsonPayload)
        val info = root.obj("info")
        val listInfo = info.obj("listinfo")
        val name = listInfo.str("name").ifBlank { "酷狗歌单" }
        val cover = normalizeImageUrl(listInfo.str("pic").replace("{size}", "400"))
        val collectionId = listInfo.str("global_collection_id").ifBlank { root.str("global_collection_id") }
        val specialId = listInfo.str("specialid")
        val owner = listInfo.long("list_create_userid")
        val previewTracks = info.arr("songs").mapIndexedNotNull { idx, el ->
            parseKugouSong(el.asJsonObjectOrNull(), "kg_gcid_${gcid}_$idx")
        }

        val candidates = listOfNotNull(
            collectionId.takeIf { it.startsWith("collection_") }?.let { it to true },
            specialId.takeIf { it.toLongOrNull()?.let { n -> n > 0 } == true }?.let { it to false },
            deriveKugouCollectionFromGcid(gcid, owner)?.takeIf { it != collectionId }?.let { it to true },
        )
        for ((cid, isCol) in candidates) {
            val full = runCatching { fetchKugouPages(cid, isCollection = isCol) }.getOrNull()
            if (full != null && full.tracks.size > previewTracks.size) {
                return full.copy(
                    title = name.ifBlank { full.title },
                    coverUrl = cover.ifBlank { full.coverUrl },
                )
            }
        }
        return ImportedPlaylistResult(
            platform = ExternalPlaylistPlatform.KUGOU,
            sourceId = gcid,
            title = name,
            coverUrl = cover,
            creatorName = "酷狗音乐",
            tracks = previewTracks,
        )
    }

    private fun deriveKugouCollectionFromGcid(gcid: String, owner: Long): String? {
        if (owner <= 0L || !gcid.startsWith("gcid_")) return null
        val parts = gcid.removePrefix("gcid_").split('z')
        if (parts.size != 4 || parts[0] != "3" || parts[3].length != 3 || parts[3][0] != '0') return null
        val uid = parts[1].toLongOrNull(35) ?: return null
        val listId = parts[2].toLongOrNull(35) ?: return null
        if (uid != owner || listId <= 0L) return null
        return "collection_3_${uid}_${listId}_0"
    }

    private fun fetchKugouPages(id: String, isCollection: Boolean): ImportedPlaylistResult {
        val headers = mapOf("User-Agent" to MOBILE_UA, "Referer" to "https://activity.kugou.com/")
        var title = "酷狗歌单"
        var cover = ""
        var creator = "酷狗音乐"

        runCatching {
            val infoUrl = if (isCollection) {
                val params = kugouCommonParams().apply {
                    put("global_specialid", id)
                    put("specialid", "0")
                    put("sign", "h5")
                }
                "https://mobiles.kugou.com/v5/special/info_v2?" + buildQuery(kugouSignedParams(params))
            } else {
                "https://mobilecdn.kugou.com/api/v3/special/info?specialid=${encode(id)}"
            }
            val meta = parseJsonObject(httpGet(infoUrl, headers))
            if (meta.int("status") == 1) {
                val data = meta.obj("data")
                title = data.str("specialname").ifBlank { title }
                cover = normalizeImageUrl(data.str("imgurl").replace("{size}", "400"))
                creator = data.str("nickname").ifBlank { creator }
            }
        }

        val tracks = mutableListOf<ImportedTrack>()
        val seen = HashSet<String>()
        var page = 1
        while (tracks.size < IMPORTED_PLAYLIST_MAX_SONGS && page <= 55) {
            val endpointUrl = if (isCollection) {
                val params = kugouCommonParams().apply {
                    put("page", page.toString())
                    put("pagesize", "100")
                    put("uid", "0")
                    put("appid", "1058")
                    put("token", "")
                    put("type", "0")
                    put("module", "playlist")
                    put("global_collection_id", id)
                }
                "https://pubsongscdn.kugou.com/v2/get_other_list_file?" + buildQuery(kugouSignedParams(params))
            } else {
                "https://mobilecdn.kugou.com/api/v3/special/song?page=$page&pagesize=100&specialid=${encode(id)}&version=9108&area_code=1"
            }
            val root = runCatching { parseJsonObject(httpGet(endpointUrl, headers)) }.getOrNull() ?: break
            if (root.int("status") != 1) break
            val list = root.obj("data").arr("info")
            if (list.isEmpty()) break
            var added = 0
            list.forEachIndexed { idx, el ->
                val song = parseKugouSong(el.asJsonObjectOrNull(), "kg_${id}_${page}_$idx") ?: return@forEachIndexed
                val dedupeKey = song.providerTrackId
                if (seen.add(dedupeKey)) {
                    tracks += song
                    added++
                }
            }
            if (added == 0 || list.size < 100) break
            page++
        }
        if (tracks.isEmpty()) throw PlaylistImportException("酷狗歌单不存在、未公开或触发频率限制")
        return ImportedPlaylistResult(
            platform = ExternalPlaylistPlatform.KUGOU,
            sourceId = id,
            title = title,
            coverUrl = cover.ifBlank { tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
            creatorName = creator,
            tracks = tracks,
        )
    }

    private fun parseKugouSong(song: JsonObject?, fallbackId: String): ImportedTrack? {
        if (song == null) return null
        val hash = song.str("hash")
        var rawTitle = song.str("songname").ifBlank { song.str("name") }.ifBlank { song.str("filename") }
        if (rawTitle.isBlank()) return null
        var artists = song.arr("singerinfo").mapNotNull { it.asJsonObjectOrNull()?.str("name")?.takeIf(String::isNotBlank) }
        if (artists.isEmpty()) {
            val singerName = song.str("singername")
            if (singerName.isNotBlank()) artists = singerName.split('、', '/', '&').map(String::trim).filter(String::isNotBlank)
        }
        if (artists.isNotEmpty()) {
            for (sep in listOf("、", " / ", ", ", "&")) {
                val prefix = artists.joinToString(sep) + " - "
                if (rawTitle.startsWith(prefix)) {
                    rawTitle = rawTitle.removePrefix(prefix).trim()
                    break
                }
            }
        } else if (" - " in rawTitle) {
            val parts = rawTitle.split(" - ", limit = 2)
            artists = parts[0].split('、', '/', '&').map(String::trim).filter(String::isNotBlank)
            rawTitle = parts[1].trim()
        }
        val durationMs = (song.long("duration").takeIf { it > 0L } ?: song.long("timelen").div(1000L)).times(1000L)
        val cover = normalizeImageUrl(
            song.str("album_sizable_cover").ifBlank { song.str("cover") }.replace("{size}", "400"),
        )
        return ImportedTrack(
            title = rawTitle,
            artists = artists,
            album = song.str("album_name").ifBlank { song.str("remark") },
            coverUrl = cover,
            durationMs = durationMs,
            providerId = IMPORTED_PROVIDER_ID,
            providerTrackId = if (hash.isNotBlank()) "kg_$hash" else fallbackId,
        )
    }

    private fun kugouCommonParams(): MutableMap<String, String> = linkedMapOf(
        "srcappid" to "2919",
        "clientver" to "20000",
        "clienttime" to System.currentTimeMillis().toString(),
        "mid" to randomHex(16),
        "uuid" to randomHex(16),
        "dfid" to "-",
    )

    private fun kugouSignedParams(params: MutableMap<String, String>): Map<String, String> {
        val sortedKeys = params.keys.filter { it != "signature" }.sorted()
        val raw = buildString {
            append(KUGOU_SIGN_KEY)
            sortedKeys.forEach { k ->
                append(k)
                append('=')
                append(params.getValue(k))
            }
            append(KUGOU_SIGN_KEY)
        }
        params["signature"] = md5Hex(raw)
        return params
    }

    // -------------------------------------------------------------------------
    // 5. Migu Music
    // -------------------------------------------------------------------------
    private fun fetchMiguPlaylist(playlistId: String): ImportedPlaylistResult {
        val headers = mapOf("Referer" to "https://music.migu.cn/", "User-Agent" to DESKTOP_UA)
        var title = "咪咕歌单"
        var cover = ""
        var creator = "咪咕音乐"
        var total = Int.MAX_VALUE

        runCatching {
            val meta = parseJsonObject(httpGet("https://app.c.nf.migu.cn/resource/playlist/v2.0?playlistId=${encode(playlistId)}", headers))
            if (meta.str("code") == "000000") {
                val data = meta.obj("data")
                title = data.str("title").ifBlank { title }
                cover = normalizeImageUrl(data.obj("imgItem").str("img"))
                creator = data.str("ownerName").ifBlank { creator }
                total = data.int("musicNum").takeIf { it > 0 } ?: total
            }
        }

        val tracks = mutableListOf<ImportedTrack>()
        val seen = HashSet<String>()
        var page = 1
        while (tracks.size < total && tracks.size < IMPORTED_PLAYLIST_MAX_SONGS && page <= 105) {
            val pageSongs = fetchMiguPage(playlistId, page, headers)
            if (pageSongs.isEmpty()) break
            var added = 0
            pageSongs.forEach { track ->
                if (seen.add(track.providerTrackId)) {
                    tracks += track
                    added++
                }
            }
            if (added == 0 || pageSongs.size < 50) break
            page++
        }
        if (tracks.isEmpty()) throw PlaylistImportException("咪咕歌单不存在、未公开或暂不可访问")
        return ImportedPlaylistResult(
            platform = ExternalPlaylistPlatform.MIGU,
            sourceId = playlistId,
            title = title,
            coverUrl = cover.ifBlank { tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
            creatorName = creator,
            tracks = tracks,
        )
    }

    private fun fetchMiguPage(playlistId: String, pageNo: Int, headers: Map<String, String>): List<ImportedTrack> {
        val primary = runCatching {
            val url = "https://app.c.nf.migu.cn/MIGUM3.0/resource/playlist/song/v2.0?playlistId=${encode(playlistId)}&pageNo=$pageNo&pageSize=50"
            val root = parseJsonObject(httpGet(url, headers))
            if (root.str("code") != "000000") return@runCatching emptyList()
            root.obj("data").arr("songList").mapIndexedNotNull { idx, el ->
                val song = el.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
                val name = song.str("songName")
                if (name.isBlank()) return@mapIndexedNotNull null
                val id = song.str("contentId").ifBlank { song.str("songId") }.ifBlank { "${playlistId}_${pageNo}_$idx" }
                val artists = song.arr("singerList").mapNotNull { it.asJsonObjectOrNull()?.str("name")?.takeIf(String::isNotBlank) }
                val cover = normalizeImageUrl(song.arr("imgItems").firstOrNull()?.asJsonObjectOrNull()?.str("img").orEmpty())
                ImportedTrack(
                    title = name,
                    artists = artists,
                    album = song.str("album"),
                    coverUrl = cover,
                    durationMs = parseClockDurationMs(song.str("length")),
                    providerId = IMPORTED_PROVIDER_ID,
                    providerTrackId = "mg_$id",
                )
            }
        }.getOrDefault(emptyList())
        if (primary.isNotEmpty()) return primary

        return runCatching {
            val url = "https://app.c.nf.migu.cn/MIGUM3.0/v1.0/user/queryMusicListSongs.do?musicListId=${encode(playlistId)}&pageNo=$pageNo&pageSize=50"
            val root = parseJsonObject(httpGet(url, headers))
            if (root.str("code") != "000000") return@runCatching emptyList()
            root.arr("list").mapIndexedNotNull { idx, el ->
                val song = el.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
                val name = song.str("songName")
                if (name.isBlank()) return@mapIndexedNotNull null
                val id = song.str("contentId").ifBlank { song.str("songId") }.ifBlank { "${playlistId}_${pageNo}_$idx" }
                val artists = song.str("singer").split('/', '、', '&').map(String::trim).filter(String::isNotBlank)
                ImportedTrack(
                    title = name,
                    artists = artists,
                    album = song.str("album"),
                    providerId = IMPORTED_PROVIDER_ID,
                    providerTrackId = "mg_$id",
                )
            }
        }.getOrDefault(emptyList())
    }

    // -------------------------------------------------------------------------
    // 6. Qishui Music (Douyin)
    // -------------------------------------------------------------------------
    private fun fetchQishuiPlaylist(playlistId: String): ImportedPlaylistResult {
        val endpoints = listOf(
            "https://beta-luna.douyin.com/luna/playlist/detail",
            "https://api.qishui.com/luna/playlist/detail",
            "https://api5-lf.qishui.com/luna/playlist/detail",
        )
        val headers = mapOf("User-Agent" to "Luna/19.1.0 Android")
        val tracks = mutableListOf<ImportedTrack>()
        val seen = HashSet<String>()
        val seenCursors = HashSet<String>()
        var cursor = "0"
        var preferredHost = 0
        var title = "汽水歌单"
        var cover = ""
        var creator = "汽水音乐"

        while (tracks.size < IMPORTED_PLAYLIST_MAX_SONGS && seenCursors.add(cursor) && seenCursors.size <= 60) {
            val payload = """{"playlist_id":"$playlistId","cursor":"$cursor","count":200}"""
            var pageObj: JsonObject? = null
            for (attempt in endpoints.indices) {
                val idx = (preferredHost + attempt) % endpoints.size
                val candidate = runCatching {
                    val body = httpPost(endpoints[idx], payload.toRequestBody(JSON_MEDIA_TYPE), headers)
                    val obj = parseJsonObject(body)
                    if (obj.int("status_code") == 0 && obj.objOrNull("playlist") != null) obj else null
                }.getOrNull()
                if (candidate != null) {
                    pageObj = candidate
                    preferredHost = idx
                    break
                }
            }
            if (pageObj == null) break
            val pl = pageObj.obj("playlist")
            if (tracks.isEmpty()) {
                title = pl.str("title").ifBlank { title }
                cover = normalizeImageUrl(pl.obj("url_cover").let { c ->
                    c.arr("urls").firstOrNull()?.asStringOrEmpty().orEmpty().ifBlank { c.str("uri") }
                })
                creator = pl.obj("owner").str("nickname").ifBlank { creator }
            }
            var added = 0
            pageObj.arr("media_resources").forEach { el ->
                val media = el.asJsonObjectOrNull() ?: return@forEach
                if (media.str("type") != "track") return@forEach
                val entity = media.obj("entity")
                val trackObj = entity.objOrNull("track_wrapper")?.objOrNull("track")
                    ?: entity.objOrNull("track")
                    ?: return@forEach
                val name = trackObj.str("name")
                if (name.isBlank()) return@forEach
                val id = trackObj.str("id").ifBlank { "${playlistId}_${tracks.size}" }
                if (!seen.add(id)) return@forEach
                val artists = trackObj.arr("artists").mapNotNull { it.asJsonObjectOrNull()?.str("name")?.takeIf(String::isNotBlank) }
                val albumObj = trackObj.objOrNull("album")
                val trackCover = normalizeImageUrl(albumObj?.objOrNull("url_cover")?.arr("urls")?.firstOrNull()?.asStringOrEmpty().orEmpty())
                val durationMs = trackObj.long("duration")
                tracks += ImportedTrack(
                    title = name,
                    artists = artists,
                    album = albumObj?.str("name").orEmpty(),
                    coverUrl = trackCover,
                    durationMs = durationMs,
                    providerId = IMPORTED_PROVIDER_ID,
                    providerTrackId = "qishui_$id",
                )
                added++
            }
            val hasMore = pageObj.get("has_more")?.takeIf(JsonElement::isJsonPrimitive)?.asBoolean == true
            val nextCursor = pageObj.str("next_cursor")
            if (!hasMore || nextCursor.isBlank() || added == 0) break
            cursor = nextCursor
        }
        if (tracks.isEmpty()) throw PlaylistImportException("汽水音乐歌单不存在、未公开或暂时不可访问")
        return ImportedPlaylistResult(
            platform = ExternalPlaylistPlatform.QISHUI,
            sourceId = playlistId,
            title = title,
            coverUrl = cover.ifBlank { tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
            creatorName = creator,
            tracks = tracks,
        )
    }

    // -------------------------------------------------------------------------
    // 7. Bodian Music
    // -------------------------------------------------------------------------
    private fun fetchBodianPlaylist(playlistId: String, source: String): ImportedPlaylistResult {
        val deviceId = md5Hex(randomHex(16))
        val headers = mapOf(
            "User-Agent" to "Dart/3.3 (dart:io)",
            "plat" to "win",
            "api-ver" to "application/json",
            "channel" to "W1",
            "brand" to "Windows 11 Pro for Workstations",
            "net" to "wifi",
            "ver" to "1.1.5",
            "svrver" to "13",
            "devid" to deviceId,
            "qimei36" to deviceId,
            "Referer" to "https://h5app.kuwo.cn/m/bodian/collection.html?playlistId=${encode(playlistId)}&source=${encode(source)}",
        )
        var title = "波点歌单"
        var cover = ""
        var total = Int.MAX_VALUE

        runCatching {
            val infoBody = httpGet("https://bd-api.kuwo.cn/api/service/playlist/info/${encode(playlistId)}?source=${encode(source)}&uid=-1&token=", headers)
            val infoRoot = parseJsonObject(infoBody)
            if (infoRoot.int("code") == 200) {
                val data = infoRoot.obj("data")
                if (data.int("isPrivate") != 0 || data.get("isPrivate")?.takeIf(JsonElement::isJsonPrimitive)?.asString == "true") {
                    throw PlaylistImportException("该波点音乐歌单未公开")
                }
                title = data.str("name").ifBlank { title }
                cover = normalizeImageUrl(data.str("pic"))
                total = data.int("musicCount").takeIf { it > 0 } ?: total
            }
        }

        val tracks = mutableListOf<ImportedTrack>()
        val seen = HashSet<String>()
        var page = 1
        while (tracks.size < total && tracks.size < IMPORTED_PLAYLIST_MAX_SONGS && page <= 55) {
            val url = "https://bd-api.kuwo.cn/api/service/playlist/${encode(playlistId)}/musicList?source=${encode(source)}&pn=$page&rn=100&uid=-1&token="
            val root = runCatching { parseJsonObject(httpGet(url, headers)) }.getOrNull() ?: break
            if (root.int("code") != 200) break
            val list = root.obj("data").arr("list")
            if (list.isEmpty()) break
            var added = 0
            list.forEachIndexed { idx, el ->
                val song = el.asJsonObjectOrNull() ?: return@forEachIndexed
                val name = song.str("name").ifBlank { song.str("songName") }
                if (name.isBlank()) return@forEachIndexed
                val id = song.str("id").ifBlank { song.str("rid") }.ifBlank { "${playlistId}_${page}_$idx" }
                if (!seen.add(id)) return@forEachIndexed
                val artists = song.str("artist").split('&', '/', '、').map(String::trim).filter(String::isNotBlank)
                val durationMs = song.long("duration").takeIf { it > 0L }?.times(1000L) ?: 0L
                tracks += ImportedTrack(
                    title = name,
                    artists = artists,
                    album = song.str("album"),
                    coverUrl = normalizeImageUrl(song.str("pic")),
                    durationMs = durationMs,
                    providerId = IMPORTED_PROVIDER_ID,
                    providerTrackId = "bd_$id",
                )
                added++
            }
            if (added == 0 || list.size < 100) break
            page++
        }
        if (tracks.isEmpty()) throw PlaylistImportException("波点音乐歌单不存在、未公开或暂不可访问")
        return ImportedPlaylistResult(
            platform = ExternalPlaylistPlatform.BODIAN,
            sourceId = playlistId,
            title = title,
            coverUrl = cover.ifBlank { tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
            creatorName = "波点音乐",
            tracks = tracks,
        )
    }

    // -------------------------------------------------------------------------
    // 8. JOOX
    // -------------------------------------------------------------------------
    private fun fetchJooxPlaylist(playlistId: String, preferredRegion: String): ImportedPlaylistResult {
        val regions = (listOf(preferredRegion, "hk", "sg", "id", "my", "th")).distinct()
        val headers = mapOf("User-Agent" to DESKTOP_UA)

        // 1) Try openjoox v3 API
        for (region in regions) {
            val apiResult = runCatching {
                val url = "https://cache.api.joox.com/openjoox/v3/playlist?country=$region&lang=zh_cn&id=${encode(playlistId)}"
                val root = parseJsonObject(httpGet(url, headers))
                val name = root.str("name").ifBlank { root.str("title") }.ifBlank { "JOOX 歌单" }
                val cover = normalizeImageUrl(root.arr("images").firstOrNull()?.asJsonObjectOrNull()?.str("url").orEmpty())
                val items = root.obj("tracks").arr("items").ifEmpty { root.arr("items") }
                val tracks = items.mapIndexedNotNull { idx, el ->
                    val wrapper = el.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
                    val info = wrapper.objOrNull("track_info") ?: wrapper
                    val title = info.str("name").ifBlank { info.str("song_name") }
                    if (title.isBlank()) return@mapIndexedNotNull null
                    val artists = info.arr("artist_list").mapNotNull { it.asJsonObjectOrNull()?.str("name")?.takeIf(String::isNotBlank) }
                    val songCover = normalizeImageUrl(info.arr("images").firstOrNull()?.asJsonObjectOrNull()?.str("url").orEmpty())
                    val durationMs = info.long("play_duration").takeIf { it > 0L }?.times(1000L) ?: 0L
                    ImportedTrack(
                        title = title,
                        artists = artists,
                        album = info.str("album_name"),
                        coverUrl = songCover,
                        durationMs = durationMs,
                        providerId = IMPORTED_PROVIDER_ID,
                        providerTrackId = "joox_${info.str("id").ifBlank { "${playlistId}_$idx" }}",
                    )
                }
                if (tracks.isEmpty()) null else ImportedPlaylistResult(
                    platform = ExternalPlaylistPlatform.JOOX,
                    sourceId = playlistId,
                    title = name,
                    coverUrl = cover.ifBlank { tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
                    creatorName = "JOOX",
                    tracks = tracks,
                )
            }.getOrNull()
            if (apiResult != null) return apiResult
        }

        // 2) Fallback: __NEXT_DATA__ HTML scrape
        for (region in regions) {
            val htmlResult = runCatching {
                val html = httpGet("https://www.joox.com/$region/playlist/${encode(playlistId)}", headers)
                val match = Regex("""<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(html)
                    ?: return@runCatching null
                val nextData = parseJsonObject(match.groupValues[1])
                val pageProps = nextData.obj("props").obj("pageProps")
                val detail = pageProps.objOrNull("playlistDetail")
                    ?: pageProps.objOrNull("initialState")?.objOrNull("playlist")
                    ?: pageProps
                val title = detail.str("playlistName").ifBlank { detail.str("name") }.ifBlank { "JOOX 歌单" }
                val cover = normalizeImageUrl(detail.arr("images").firstOrNull()?.asJsonObjectOrNull()?.str("url").orEmpty())
                val rawTracks = detail.obj("tracks").arr("items")
                    .ifEmpty { detail.arr("trackList") }
                    .ifEmpty { pageProps.obj("allPlaylistTracks").arr("items") }
                val tracks = rawTracks.mapIndexedNotNull { idx, el ->
                    val item = el.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
                    val songTitle = item.str("name").ifBlank { item.str("songName") }
                    if (songTitle.isBlank()) return@mapIndexedNotNull null
                    val artists = item.arr("artist_list").ifEmpty { item.arr("artistList") }
                        .mapNotNull { it.asJsonObjectOrNull()?.str("name")?.takeIf(String::isNotBlank) }
                    ImportedTrack(
                        title = songTitle,
                        artists = artists,
                        album = item.str("album_name").ifBlank { item.str("albumName") },
                        coverUrl = normalizeImageUrl(item.arr("images").firstOrNull()?.asJsonObjectOrNull()?.str("url").orEmpty()),
                        durationMs = item.long("play_duration").takeIf { it > 0L }?.times(1000L) ?: 0L,
                        providerId = IMPORTED_PROVIDER_ID,
                        providerTrackId = "joox_${item.str("id").ifBlank { "${playlistId}_$idx" }}",
                    )
                }
                if (tracks.isEmpty()) null else ImportedPlaylistResult(
                    platform = ExternalPlaylistPlatform.JOOX,
                    sourceId = playlistId,
                    title = title,
                    coverUrl = cover.ifBlank { tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
                    creatorName = "JOOX",
                    tracks = tracks,
                )
            }.getOrNull()
            if (htmlResult != null) return htmlResult
        }
        throw PlaylistImportException("JOOX 歌单不存在或暂时不可访问")
    }

    // -------------------------------------------------------------------------
    // 9. Bilibili (Public Favlist + BV collection fallback)
    // -------------------------------------------------------------------------
    private fun fetchBilibiliPlaylist(link: ParsedPlaylistLink): ImportedPlaylistResult {
        val headers = mapOf("Referer" to "https://www.bilibili.com/", "User-Agent" to DESKTOP_UA)
        if (link.kind == "video") {
            return fetchBilibiliVideoCollection(link.id, headers)
        }
        val mediaId = link.id
        val tracks = mutableListOf<ImportedTrack>()
        val seen = HashSet<String>()
        var title = "B站收藏夹"
        var cover = ""
        var creator = "B站"
        var page = 1
        while (tracks.size < IMPORTED_PLAYLIST_MAX_SONGS && page <= 250) {
            val url = "https://api.bilibili.com/x/v3/fav/resource/list?media_id=${encode(mediaId)}&pn=$page&ps=20&platform=web"
            val root = parseJsonObject(httpGet(url, headers))
            val code = root.int("code")
            if (code == -403 || code == 11010) {
                throw PlaylistImportException("该 B站 收藏夹未公开，仅支持导入公开收藏夹")
            }
            if (code != 0) break
            val data = root.obj("data")
            if (page == 1) {
                val info = data.obj("info")
                title = info.str("title").ifBlank { title }
                cover = normalizeImageUrl(info.str("cover"))
                creator = info.obj("upper").str("name").ifBlank { creator }
            }
            val medias = data.arr("medias")
            if (medias.isEmpty()) break
            medias.forEachIndexed { idx, el ->
                val item = el.asJsonObjectOrNull() ?: return@forEachIndexed
                if (item.int("attr") == 9) return@forEachIndexed // deleted/invalid item
                val rawTitle = item.str("title").trim()
                if (rawTitle.isBlank() || rawTitle == "已失效视频") return@forEachIndexed
                val bvid = item.str("bvid").ifBlank { item.str("id") }.ifBlank { "${mediaId}_${page}_$idx" }
                if (!seen.add(bvid)) return@forEachIndexed
                val upper = item.obj("upper").str("name")
                val (cleanTitle, artists) = parseBilibiliTrackMeta(rawTitle, upper)
                tracks += ImportedTrack(
                    title = cleanTitle,
                    artists = artists,
                    album = title,
                    coverUrl = normalizeImageUrl(item.str("cover")),
                    durationMs = item.long("duration").takeIf { it > 0L }?.times(1000L) ?: 0L,
                    providerId = IMPORTED_PROVIDER_ID,
                    providerTrackId = "bili_$bvid",
                )
            }
            val hasMore = data.get("has_more")?.takeIf(JsonElement::isJsonPrimitive)?.asBoolean == true
            if (!hasMore) break
            page++
        }
        if (tracks.isEmpty()) throw PlaylistImportException("B站公开收藏夹为空或未公开")
        return ImportedPlaylistResult(
            platform = ExternalPlaylistPlatform.BILIBILI,
            sourceId = mediaId,
            title = title,
            coverUrl = cover.ifBlank { tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
            creatorName = creator,
            tracks = tracks,
        )
    }

    private fun fetchBilibiliVideoCollection(bvid: String, headers: Map<String, String>): ImportedPlaylistResult {
        val root = parseJsonObject(httpGet("https://api.bilibili.com/x/web-interface/view?bvid=${encode(bvid)}", headers))
        if (root.int("code") != 0) throw PlaylistImportException("B站链接暂时不可访问，请使用公开收藏夹链接")
        val data = root.obj("data")
        val owner = data.obj("owner").str("name").ifBlank { "B站" }
        val cover = normalizeImageUrl(data.str("pic"))
        val season = data.objOrNull("ugc_season")
        if (season != null) {
            val title = season.str("title").ifBlank { data.str("title") }
            val tracks = season.arr("sections").flatMap { sec ->
                sec.asJsonObjectOrNull()?.arr("episodes").orEmpty().mapIndexedNotNull { idx, epEl ->
                    val ep = epEl.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
                    val epTitle = ep.str("title").ifBlank { return@mapIndexedNotNull null }
                    val (cleanTitle, artists) = parseBilibiliTrackMeta(epTitle, owner)
                    val epBvid = ep.str("bvid").ifBlank { "${bvid}_ep_$idx" }
                    ImportedTrack(
                        title = cleanTitle,
                        artists = artists,
                        album = title,
                        coverUrl = normalizeImageUrl(ep.obj("arc").str("pic")).ifBlank { cover },
                        durationMs = ep.obj("arc").long("duration").times(1000L),
                        providerId = IMPORTED_PROVIDER_ID,
                        providerTrackId = "bili_$epBvid",
                    )
                }
            }
            if (tracks.isNotEmpty()) {
                return ImportedPlaylistResult(ExternalPlaylistPlatform.BILIBILI, bvid, title, cover, owner, tracks = tracks)
            }
        }
        val title = data.str("title").ifBlank { "B站合集" }
        val pages = data.arr("pages").mapIndexedNotNull { idx, pEl ->
            val p = pEl.asJsonObjectOrNull() ?: return@mapIndexedNotNull null
            val part = p.str("part").ifBlank { title }
            val (cleanTitle, artists) = parseBilibiliTrackMeta(part, owner)
            ImportedTrack(
                title = cleanTitle,
                artists = artists,
                album = title,
                coverUrl = cover,
                durationMs = p.long("duration").times(1000L),
                providerId = IMPORTED_PROVIDER_ID,
                providerTrackId = "bili_${bvid}_p$idx",
            )
        }
        return ImportedPlaylistResult(ExternalPlaylistPlatform.BILIBILI, bvid, title, cover, owner, tracks = pages)
    }

    private fun parseBilibiliTrackMeta(rawTitle: String, upper: String): Pair<String, List<String>> {
        val stripped = rawTitle
            .replace(Regex("""【[^】]{1,20}】"""), "")
            .replace(Regex("""\[[^\]]{1,20}\]"""), "")
            .trim()
            .ifBlank { rawTitle.trim() }
        val dashIdx = stripped.indexOf(" - ")
        if (dashIdx > 0) {
            val left = stripped.substring(0, dashIdx).trim()
            val right = stripped.substring(dashIdx + 3).trim()
            if (left.isNotBlank() && right.isNotBlank()) {
                return right to left.split('/', '、', '&').map(String::trim).filter(String::isNotBlank)
            }
        }
        return stripped to listOfNotNull(upper.takeIf(String::isNotBlank))
    }

    // -------------------------------------------------------------------------
    // 10. Apple Music Public Playlist
    // -------------------------------------------------------------------------
    private suspend fun fetchAppleMusicPlaylist(playlistId: String, storefront: String): ImportedPlaylistResult {
        val token = getAppleDeveloperToken()
        val headers = mapOf(
            "Authorization" to "Bearer $token",
            "Origin" to "https://music.apple.com",
            "Referer" to "https://music.apple.com/",
            "User-Agent" to DESKTOP_UA,
        )
        val firstUrl = "https://amp-api.music.apple.com/v1/catalog/$storefront/playlists/${encode(playlistId)}?limit%5Btracks%5D=300"
        val root = parseJsonObject(httpGet(firstUrl, headers))
        val item = root.arr("data").firstOrNull()?.asJsonObjectOrNull()
            ?: throw PlaylistImportException("Apple Music 公开歌单不存在或未公开")
        val attrs = item.obj("attributes")
        val title = attrs.str("name").ifBlank { "Apple Music 歌单" }
        val cover = normalizeImageUrl(attrs.obj("artwork").str("url").replace("{w}", "600").replace("{h}", "600"))
        val creator = attrs.str("curatorName").ifBlank { "Apple Music" }
        val description = attrs.obj("description").str("standard")

        val tracksRel = item.obj("relationships").obj("tracks")
        val tracks = mutableListOf<ImportedTrack>()
        fun appendPage(dataArr: List<JsonElement>) {
            dataArr.forEachIndexed { idx, el ->
                val obj = el.asJsonObjectOrNull() ?: return@forEachIndexed
                val tAttrs = obj.obj("attributes")
                val songTitle = tAttrs.str("name")
                if (songTitle.isBlank()) return@forEachIndexed
                val artistStr = tAttrs.str("artistName")
                val artists = artistStr.split('&', ',', '、').map(String::trim).filter(String::isNotBlank)
                val songCover = normalizeImageUrl(tAttrs.obj("artwork").str("url").replace("{w}", "300").replace("{h}", "300"))
                tracks += ImportedTrack(
                    title = songTitle,
                    artists = artists,
                    album = tAttrs.str("albumName"),
                    coverUrl = songCover,
                    durationMs = tAttrs.long("durationInMillis"),
                    providerId = IMPORTED_PROVIDER_ID,
                    providerTrackId = "apple_${obj.str("id").ifBlank { "${playlistId}_${tracks.size}_$idx" }}",
                )
            }
        }
        appendPage(tracksRel.arr("data"))
        var nextUri = tracksRel.str("next")
        var pageCount = 0
        while (nextUri.isNotBlank() && tracks.size < IMPORTED_PLAYLIST_MAX_SONGS && pageCount < 25) {
            val fullNext = if (nextUri.startsWith("http")) nextUri else "https://amp-api.music.apple.com$nextUri"
            val nextRoot = parseJsonObject(httpGet(fullNext, headers))
            val nextData = nextRoot.arr("data")
            if (nextData.isEmpty()) break
            appendPage(nextData)
            nextUri = nextRoot.str("next")
            pageCount++
        }
        return ImportedPlaylistResult(
            platform = ExternalPlaylistPlatform.APPLE_MUSIC,
            sourceId = playlistId,
            title = title,
            coverUrl = cover.ifBlank { tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() },
            creatorName = creator,
            description = description,
            tracks = tracks,
        )
    }

    private suspend fun getAppleDeveloperToken(): String {
        val now = System.currentTimeMillis()
        cachedAppleToken?.takeIf { now < cachedAppleTokenExpireMs }?.let { return it }
        return appleTokenLock.withLock {
            val again = System.currentTimeMillis()
            cachedAppleToken?.takeIf { again < cachedAppleTokenExpireMs }?.let { return@withLock it }
            val homeHtml = httpGet("https://music.apple.com/us/browse", mapOf("User-Agent" to DESKTOP_UA))
            val bundleMatch = Regex("""(?:src|href)=["']([^"']*assets/index[^"']*\.js)["']""", RegexOption.IGNORE_CASE).find(homeHtml)
                ?: throw PlaylistImportException("无法获取 Apple Music 公共访问凭证")
            val bundlePath = bundleMatch.groupValues[1]
            val jsUrl = if (bundlePath.startsWith("http")) bundlePath else "https://music.apple.com/${bundlePath.trimStart('/')}"
            val jsBody = httpGet(jsUrl, mapOf("User-Agent" to DESKTOP_UA))
            val jwtRegex = Regex("""eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+""")
            var fallback: String? = null
            var chosen: String? = null
            for (m in jwtRegex.findAll(jsBody)) {
                val tok = m.value
                if (fallback == null) fallback = tok
                val parts = tok.split('.')
                if (parts.size != 3) continue
                val headerText = runCatching {
                    String(Base64.getUrlDecoder().decode(parts[0]), Charsets.UTF_8)
                }.getOrNull().orEmpty()
                val claimsText = runCatching {
                    String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
                }.getOrNull().orEmpty()
                if ("WebPlayKid" in headerText || "AMPWebPlay" in claimsText) {
                    chosen = tok
                    break
                }
            }
            val token = chosen ?: fallback ?: throw PlaylistImportException("无法解析 Apple Music 访问令牌")
            cachedAppleToken = token
            cachedAppleTokenExpireMs = System.currentTimeMillis() + 15 * 60_000L
            token
        }
    }

    // -------------------------------------------------------------------------
    // HTTP & JSON Helpers
    // -------------------------------------------------------------------------
    private fun resolveRedirectUrl(url: String, userAgent: String): String {
        val req = Request.Builder().url(url).header("User-Agent", userAgent).get().build()
        httpClient.newCall(req).execute().use { resp ->
            return resp.request.url.toString()
        }
    }

    private fun httpGet(url: String, headers: Map<String, String> = emptyMap()): String {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> builder.header(k, v) }
        httpClient.newCall(builder.build()).execute().use { resp ->
            val body = resp.body.string()
            if (!resp.isSuccessful && body.isBlank()) {
                throw IOException("HTTP ${resp.code}")
            }
            return body
        }
    }

    private fun httpPost(url: String, body: okhttp3.RequestBody, headers: Map<String, String> = emptyMap()): String {
        val builder = Request.Builder().url(url).post(body)
        headers.forEach { (k, v) -> builder.header(k, v) }
        httpClient.newCall(builder.build()).execute().use { resp ->
            val text = resp.body.string()
            if (!resp.isSuccessful && text.isBlank()) {
                throw IOException("HTTP ${resp.code}")
            }
            return text
        }
    }

    private fun parseJsonObject(text: String): JsonObject =
        runCatching { JsonParser.parseString(text).asJsonObject }.getOrElse {
            throw PlaylistImportException("平台返回的数据格式无效")
        }

    private fun extractBalancedJson(source: String, startIndex: Int): String? {
        if (startIndex < 0 || startIndex >= source.length || source[startIndex] != '{') return null
        var depth = 0
        var inString = false
        var escape = false
        for (i in startIndex until source.length) {
            val c = source[i]
            if (escape) {
                escape = false
                continue
            }
            if (c == '\\' && inString) {
                escape = true
                continue
            }
            if (c == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (c == '{') depth++
                else if (c == '}') {
                    depth--
                    if (depth == 0) return source.substring(startIndex, i + 1)
                }
            }
        }
        return null
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        rawQuery.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            if (key.isNotBlank()) {
                result[key] = runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
            }
        }
        return result
    }

    private fun parseClockDurationMs(text: String): Long {
        val parts = text.trim().split(':')
        if (parts.size !in 2..3) return 0L
        val nums = parts.map { it.toLongOrNull() ?: return 0L }
        return nums.fold(0L) { acc, v -> acc * 60L + v } * 1000L
    }

    private fun normalizeImageUrl(url: String): String {
        val trimmed = url.trim()
        return when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://") -> "https://" + trimmed.removePrefix("http://")
            else -> trimmed
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun buildQuery(params: Map<String, String>): String =
        params.entries.joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }

    private fun randomHex(byteCount: Int): String {
        val buf = ByteArray(byteCount)
        random.nextBytes(buf)
        return buf.joinToString("") { "%02x".format(it) }
    }

    private fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun JsonElement?.asJsonObjectOrNull(): JsonObject? =
        if (this != null && this.isJsonObject) this.asJsonObject else null

    private fun JsonElement?.asStringOrEmpty(): String =
        if (this != null && this.isJsonPrimitive) this.asString else ""

    private fun JsonObject.objOrNull(key: String): JsonObject? = get(key).asJsonObjectOrNull()
    private fun JsonObject.obj(key: String): JsonObject = objOrNull(key) ?: JsonObject()
    private fun JsonObject.arr(key: String): List<JsonElement> =
        get(key)?.takeIf(JsonElement::isJsonArray)?.asJsonArray?.toList().orEmpty()
    private fun JsonObject.str(key: String): String = get(key).asStringOrEmpty().trim()
    private fun JsonObject.int(key: String): Int =
        get(key)?.takeIf(JsonElement::isJsonPrimitive)?.let { runCatching { it.asInt }.getOrNull() ?: it.asString.toIntOrNull() } ?: 0
    private fun JsonObject.long(key: String): Long =
        get(key)?.takeIf(JsonElement::isJsonPrimitive)?.let { runCatching { it.asLong }.getOrNull() ?: it.asString.toLongOrNull() } ?: 0L
}
