package com.ljyh.mei.source.mv

import android.content.Context
import androidx.compose.runtime.Immutable
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ljyh.mei.constants.CookieKey
import com.ljyh.mei.data.model.MediaMetadata
import com.ljyh.mei.source.api.ProviderIds
import com.ljyh.mei.utils.dataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Immutable
data class MvStream(
    val quality: Int,
    val label: String,
    val url: String,
)

@Immutable
data class MvInfo(
    val mvId: String,
    val title: String,
    val artistName: String,
    val coverUrl: String?,
    val durationMs: Long,
    val streams: List<MvStream>,
    val referer: String = NETEASE_REFERER,
) {
    val preferredStream: MvStream?
        get() = streams.firstOrNull()
}

sealed interface MvUiState {
    data object Idle : MvUiState
    data object Loading : MvUiState
    data class Ready(val mv: MvInfo) : MvUiState
    data object Unavailable : MvUiState
    data class Error(val message: String) : MvUiState
}

@Immutable
data class MvFeedItem(
    val mvId: Long,
    val title: String,
    val artistName: String,
    val coverUrl: String?,
    val playCount: Long = 0L,
    val durationMs: Long = 0L,
)

enum class MvFeedCategory(val areas: List<String>) {
    RANDOM(listOf("全部", "内地", "港台", "欧美", "日本", "韩国")),
    CHINESE(listOf("内地", "港台")),
    WESTERN(listOf("欧美")),
    JAPAN_KOREA(listOf("日本", "韩国")),
}

internal data class MvSearchCandidate(
    val mvId: Long,
    val title: String,
    val artistName: String,
    val coverUrl: String?,
    val durationMs: Long,
)

internal const val NETEASE_REFERER = "https://music.163.com/"
internal const val QQ_REFERER = "https://y.qq.com/"
internal const val MV_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

@Singleton
class MvRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val client by lazy {
        OkHttpClient.Builder()
            .connectionPool(okhttp3.ConnectionPool(2, 30, TimeUnit.SECONDS))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val cacheMutex = Mutex()
    private val cache = object : LinkedHashMap<String, MvUiState>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MvUiState>?): Boolean = size > 24
    }

    companion object {
        /** Shared lazy OkHttpClient for MV video playback so overlays never leak thread/connection pools. */
        val videoHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectionPool(okhttp3.ConnectionPool(2, 30, TimeUnit.SECONDS))
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .build()
        }
    }

    suspend fun resolveMv(metadata: MediaMetadata, forceRefresh: Boolean = false): MvUiState {
        val key = cacheKey(metadata)
        if (!forceRefresh) {
            cacheMutex.withLock {
                cache[key]?.let { cached ->
                    if (cached is MvUiState.Ready || cached is MvUiState.Unavailable) return cached
                }
            }
        }
        val result = withContext(Dispatchers.IO) {
            try {
                val cookie = runCatching { context.dataStore.data.first()[CookieKey].orEmpty() }.getOrDefault("")
                val neteaseResult = resolveNeteaseMv(metadata, cookie)
                if (neteaseResult != null) {
                    MvUiState.Ready(neteaseResult)
                } else {
                    val qqResult = resolveQQMv(metadata)
                    if (qqResult != null) MvUiState.Ready(qqResult) else MvUiState.Unavailable
                }
            } catch (error: Exception) {
                Timber.tag("MvRepository").w(error, "Failed to resolve MV for %s", metadata.title)
                MvUiState.Error(error.message ?: "MV load error")
            }
        }
        if (result is MvUiState.Ready || result is MvUiState.Unavailable) {
            cacheMutex.withLock { cache[key] = result }
        }
        return result
    }

    /**
     * Resolves playable stream URLs for a known NetEase MV ID (used by the streaming MV feed).
     */
    suspend fun resolveMvById(
        mvId: Long,
        fallbackTitle: String = "",
        fallbackArtist: String = "",
        fallbackCover: String? = null,
        fallbackDurationMs: Long = 0L,
        forceRefresh: Boolean = false,
    ): MvUiState {
        val key = "mv:$mvId"
        if (!forceRefresh) {
            cacheMutex.withLock {
                cache[key]?.let { cached ->
                    if (cached is MvUiState.Ready) return cached
                }
            }
        }
        val result = withContext(Dispatchers.IO) {
            try {
                val cookie = runCatching { context.dataStore.data.first()[CookieKey].orEmpty() }.getOrDefault("")
                val info = fetchNeteaseMvInfoByFields(
                    mvId = mvId,
                    fallbackTitle = fallbackTitle,
                    fallbackArtist = fallbackArtist,
                    fallbackCover = fallbackCover,
                    fallbackDurationMs = fallbackDurationMs,
                    cookie = cookie,
                )
                if (info != null) MvUiState.Ready(info) else MvUiState.Unavailable
            } catch (error: Exception) {
                Timber.tag("MvRepository").w(error, "Failed to resolve MV id=%d", mvId)
                MvUiState.Error(error.message ?: "MV load error")
            }
        }
        if (result is MvUiState.Ready) {
            cacheMutex.withLock { cache[key] = result }
        }
        return result
    }

    /**
     * Fetches a randomized discovery batch of MVs for the Spotify-style vertical video stream.
     */
    suspend fun fetchRandomMvFeed(
        category: MvFeedCategory = MvFeedCategory.RANDOM,
        excludeIds: Set<Long> = emptySet(),
    ): List<MvFeedItem> = withContext(Dispatchers.IO) {
        val cookie = runCatching { context.dataStore.data.first()[CookieKey].orEmpty() }.getOrDefault("")
        val collected = LinkedHashMap<Long, MvFeedItem>()
        val random = kotlin.random.Random(System.nanoTime())
        val orders = listOf("最热", "上升最快", "最新")

        // Pull from 2 randomized slices of /api/mv/all for variety and high hit rate.
        val chosenAreas = if (category == MvFeedCategory.RANDOM) {
            category.areas.shuffled(random).take(2)
        } else {
            listOf(category.areas.random(random), category.areas.random(random))
        }
        for (area in chosenAreas) {
            val order = orders.random(random)
            val offset = random.nextInt(0, 12) * 15
            val form = FormBody.Builder()
                .add("area", area)
                .add("type", "全部")
                .add("order", order)
                .add("limit", "24")
                .add("offset", offset.toString())
                .build()
            val body = executeNeteasePost("https://music.163.com/api/mv/all", form, cookie)
                ?: executeNeteasePost("https://interface.music.163.com/api/mv/all", form, cookie)
            body?.let(::parseNeteaseMvFeedItems)?.forEach { item ->
                if (item.mvId !in excludeIds) collected.putIfAbsent(item.mvId, item)
            }
        }

        // Mix in trending / personalized / newest endpoints so the stream stays fresh and never runs dry.
        if (category == MvFeedCategory.RANDOM || collected.size < 12) {
            val topArea = if (category == MvFeedCategory.RANDOM) "" else category.areas.first()
            val topForm = FormBody.Builder()
                .add("area", topArea)
                .add("limit", "24")
                .add("offset", (random.nextInt(0, 4) * 12).toString())
                .build()
            val topBody = executeNeteasePost("https://music.163.com/api/top/mv", topForm, cookie)
            topBody?.let(::parseNeteaseMvFeedItems)?.forEach { item ->
                if (item.mvId !in excludeIds) collected.putIfAbsent(item.mvId, item)
            }
        }

        if (collected.size < 10) {
            val firstArea = if (category == MvFeedCategory.RANDOM) "" else category.areas.first()
            val firstForm = FormBody.Builder()
                .add("area", firstArea)
                .add("limit", "30")
                .build()
            val firstBody = executeNeteasePost("https://music.163.com/api/mv/first", firstForm, cookie)
            firstBody?.let(::parseNeteaseMvFeedItems)?.forEach { item ->
                if (item.mvId !in excludeIds) collected.putIfAbsent(item.mvId, item)
            }
        }

        if (collected.size < 8) {
            val rcmdBody = executeNeteasePost(
                "https://music.163.com/api/personalized/mv",
                FormBody.Builder().build(),
                cookie,
            )
            rcmdBody?.let(::parseNeteaseMvFeedItems)?.forEach { item ->
                if (item.mvId !in excludeIds) collected.putIfAbsent(item.mvId, item)
            }
        }

        collected.values.toList().shuffled(random)
    }

    private fun cacheKey(metadata: MediaMetadata): String =
        "${metadata.trackRef.providerId}:${metadata.trackRef.trackId}:${metadata.title}"

    private fun resolveNeteaseMv(metadata: MediaMetadata, cookie: String): MvInfo? {
        var mvId = 0L
        val songId = if (metadata.trackRef.providerId == ProviderIds.NETEASE) {
            metadata.id.takeIf { it > 0L } ?: metadata.trackRef.trackId.toLongOrNull() ?: 0L
        } else 0L

        if (songId > 0L) {
            mvId = fetchNeteaseSongMvId(songId, cookie)
        }

        if (mvId <= 0L && metadata.title.isNotBlank()) {
            val artist = metadata.artists.firstOrNull()?.name.orEmpty()
            val query = listOf(metadata.title, artist).filter { it.isNotBlank() }.joinToString(" ")
            val candidates = searchNeteaseMv(query, cookie)
            val best = selectBestMvCandidate(metadata.title, metadata.artists.map { it.name }, candidates)
            if (best != null) {
                mvId = best.mvId
            }
        }

        if (mvId <= 0L) return null
        return fetchNeteaseMvInfo(mvId, metadata, cookie)
    }

    private fun fetchNeteaseSongMvId(songId: Long, cookie: String): Long {
        val form = FormBody.Builder()
            .add("c", "[{\"id\":$songId}]")
            .build()
        val body = executeNeteasePost("https://interface.music.163.com/api/v3/song/detail", form, cookie)
            ?: return 0L
        return parseNeteaseSongMvId(body)
    }

    private fun searchNeteaseMv(keyword: String, cookie: String): List<MvSearchCandidate> {
        val form = FormBody.Builder()
            .add("s", keyword)
            .add("type", "1004")
            .add("limit", "8")
            .add("offset", "0")
            .build()
        val body = executeNeteasePost("https://interface.music.163.com/api/search/get/", form, cookie)
            ?: return emptyList()
        return parseNeteaseMvSearchCandidates(body)
    }

    private fun fetchNeteaseMvInfo(mvId: Long, fallbackMetadata: MediaMetadata, cookie: String): MvInfo? =
        fetchNeteaseMvInfoByFields(
            mvId = mvId,
            fallbackTitle = fallbackMetadata.title,
            fallbackArtist = fallbackMetadata.artists.joinToString { it.name },
            fallbackCover = fallbackMetadata.coverUrl,
            fallbackDurationMs = fallbackMetadata.duration,
            cookie = cookie,
        )

    private fun fetchNeteaseMvInfoByFields(
        mvId: Long,
        fallbackTitle: String,
        fallbackArtist: String,
        fallbackCover: String?,
        fallbackDurationMs: Long,
        cookie: String,
    ): MvInfo? {
        val detailForm = FormBody.Builder()
            .add("id", mvId.toString())
            .build()
        val detailBody = executeNeteasePost("https://music.163.com/api/mv/detail", detailForm, cookie)
            ?: executeNeteasePost("https://interface.music.163.com/api/v1/mv/detail", detailForm, cookie)
        val parsed = detailBody?.let { parseNeteaseMvDetail(it, mvId) }

        val streamsByQuality = linkedMapOf<Int, MvStream>()
        parsed?.streams?.forEach { stream ->
            if (stream.url.startsWith("http")) {
                streamsByQuality[stream.quality] = stream
            }
        }

        // Also query the enhance/play/mv/url endpoint for high resolutions if detail had none or fewer.
        val qualitiesToTry = listOf(1080, 720, 480, 240)
        for (q in qualitiesToTry) {
            if (q in streamsByQuality) continue
            if (streamsByQuality.isNotEmpty() && q < 720) break
            val urlForm = FormBody.Builder()
                .add("id", mvId.toString())
                .add("r", q.toString())
                .build()
            val urlBody = executeNeteasePost("https://music.163.com/api/song/enhance/play/mv/url", urlForm, cookie)
            val resolvedUrl = urlBody?.let(::parseNeteaseMvUrl)
            if (!resolvedUrl.isNullOrBlank()) {
                streamsByQuality[q] = MvStream(quality = q, label = "${q}P", url = resolvedUrl)
            }
        }

        val sortedStreams = streamsByQuality.values.sortedByDescending { it.quality }
        if (sortedStreams.isEmpty()) return null

        return MvInfo(
            mvId = mvId.toString(),
            title = parsed?.title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
            artistName = parsed?.artistName?.takeIf { it.isNotBlank() } ?: fallbackArtist,
            coverUrl = parsed?.coverUrl ?: fallbackCover,
            durationMs = parsed?.durationMs?.takeIf { it > 0L } ?: fallbackDurationMs,
            streams = sortedStreams,
            referer = NETEASE_REFERER,
        )
    }

    private fun resolveQQMv(metadata: MediaMetadata): MvInfo? {
        if (metadata.title.isBlank()) return null
        val artist = metadata.artists.firstOrNull()?.name.orEmpty()
        val query = listOf(metadata.title, artist).filter { it.isNotBlank() }.joinToString(" ")
        val searchPayload = JsonObject().apply {
            add("req", JsonObject().apply {
                addProperty("module", "music.search.SearchCgiService")
                addProperty("method", "DoSearchForQQMusicDesktop")
                add("param", JsonObject().apply {
                    addProperty("query", query)
                    addProperty("search_type", 4)
                    addProperty("num_per_page", 5)
                    addProperty("page_num", 1)
                })
            })
        }
        val searchUrl = "https://u.y.qq.com/cgi-bin/musicu.fcg".toHttpUrl().newBuilder()
            .addQueryParameter("data", searchPayload.toString())
            .build()
        val searchBody = executeGet(searchUrl.toString(), QQ_REFERER) ?: return null
        val vidMatch = parseQQMvSearchVid(searchBody, metadata.title, metadata.artists.map { it.name }) ?: return null

        val urlPayload = JsonObject().apply {
            add("getMvUrl", JsonObject().apply {
                addProperty("module", "gosrf.Stream.MvUrlProxy")
                addProperty("method", "GetMvUrls")
                add("param", JsonObject().apply {
                    add("vids", JsonParser.parseString("[\"${vidMatch.first}\"]"))
                    addProperty("request_typet", 10001)
                })
            })
        }
        val playUrl = "https://u.y.qq.com/cgi-bin/musicu.fcg".toHttpUrl().newBuilder()
            .addQueryParameter("data", urlPayload.toString())
            .build()
        val urlBody = executeGet(playUrl.toString(), QQ_REFERER) ?: return null
        val streams = parseQQMvStreams(urlBody, vidMatch.first)
        if (streams.isEmpty()) return null
        return MvInfo(
            mvId = "qq:${vidMatch.first}",
            title = vidMatch.second.ifBlank { metadata.title },
            artistName = metadata.artists.joinToString { it.name },
            coverUrl = metadata.coverUrl,
            durationMs = metadata.duration,
            streams = streams,
            referer = QQ_REFERER,
        )
    }

    private fun executeNeteasePost(url: String, form: FormBody, cookie: String): String? {
        val builder = Request.Builder()
            .url(url)
            .post(form)
            .header("User-Agent", MV_USER_AGENT)
            .header("Referer", NETEASE_REFERER)
        if (cookie.isNotBlank()) {
            builder.header("Cookie", cookie)
        }
        return runCatching {
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body.string()
            }
        }.getOrNull()
    }

    private fun executeGet(url: String, referer: String): String? {
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", MV_USER_AGENT)
            .header("Referer", referer)
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body.string()
            }
        }.getOrNull()
    }
}

internal fun parseNeteaseSongMvId(jsonText: String): Long {
    val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return 0L
    val songs = root.getAsJsonArray("songs") ?: return 0L
    val first = songs.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: return 0L
    return first.getLongField("mv").takeIf { it > 0L }
        ?: first.getLongField("mvid").takeIf { it > 0L }
        ?: 0L
}

internal fun parseNeteaseMvSearchCandidates(jsonText: String): List<MvSearchCandidate> {
    val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return emptyList()
    val result = root.get("result")?.takeIf { it.isJsonObject }?.asJsonObject ?: return emptyList()
    val mvs = result.get("mvs")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
    return mvs.mapNotNull { element ->
        val obj = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val id = obj.getLongField("id")
        if (id <= 0L) return@mapNotNull null
        val name = obj.getStringField("name").orEmpty()
        val artist = obj.getStringField("artistName").orEmpty()
        val cover = obj.getStringField("cover")
        val duration = obj.getLongField("duration")
        MvSearchCandidate(id, name, artist, cover, duration)
    }
}

internal fun selectBestMvCandidate(
    trackTitle: String,
    trackArtists: List<String>,
    candidates: List<MvSearchCandidate>,
): MvSearchCandidate? {
    if (candidates.isEmpty()) return null
    val normTitle = normalizeMvToken(trackTitle)
    val normArtists = trackArtists.map(::normalizeMvToken).filter { it.isNotBlank() }
    if (normTitle.isBlank()) return candidates.first()

    var best: MvSearchCandidate? = null
    var bestScore = -1
    for (candidate in candidates) {
        val cTitle = normalizeMvToken(candidate.title)
        val cArtist = normalizeMvToken(candidate.artistName)
        var score = 0
        when {
            cTitle == normTitle -> score += 100
            cTitle.contains(normTitle) || normTitle.contains(cTitle) -> score += 70
            else -> score += 0
        }
        if (normArtists.any { it == cArtist }) {
            score += 60
        } else if (normArtists.any { cArtist.contains(it) || it.contains(cArtist) }) {
            score += 40
        }
        if (score > bestScore) {
            bestScore = score
            best = candidate
        }
    }
    return best?.takeIf { bestScore >= 60 }
}

internal fun parseNeteaseMvDetail(jsonText: String, mvId: Long): MvInfo? {
    val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return null
    val data = root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
    val title = data.getStringField("name").orEmpty()
    val artistName = data.getStringField("artistName").orEmpty()
    val coverUrl = data.getStringField("cover")
    val durationMs = data.getLongField("duration")
    val streams = mutableListOf<MvStream>()
    val brs = data.get("brs")
    if (brs != null && brs.isJsonObject) {
        brs.asJsonObject.entrySet().forEach { (key, value) ->
            val quality = key.toIntOrNull() ?: return@forEach
            val url = value.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            if (url.startsWith("http")) {
                streams += MvStream(quality = quality, label = "${quality}P", url = url)
            }
        }
    }
    return MvInfo(
        mvId = mvId.toString(),
        title = title,
        artistName = artistName,
        coverUrl = coverUrl,
        durationMs = durationMs,
        streams = streams.sortedByDescending { it.quality },
        referer = NETEASE_REFERER,
    )
}

internal fun parseNeteaseMvUrl(jsonText: String): String? {
    val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return null
    val data = root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
    return data.getStringField("url")?.takeIf { it.startsWith("http") }
}

internal fun parseQQMvSearchVid(
    jsonText: String,
    trackTitle: String,
    trackArtists: List<String>,
): Pair<String, String>? {
    val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return null
    val list = root.getAsJsonObject("req")
        ?.getAsJsonObject("data")
        ?.getAsJsonObject("body")
        ?.getAsJsonObject("mv")
        ?.getAsJsonArray("list")
        ?: return null
    val normTitle = normalizeMvToken(trackTitle)
    val normArtists = trackArtists.map(::normalizeMvToken).filter { it.isNotBlank() }
    var best: Pair<String, String>? = null
    var bestScore = -1
    for (item in list) {
        val obj = item.takeIf { it.isJsonObject }?.asJsonObject ?: continue
        val vid = obj.getStringField("v_id").orEmpty()
        if (vid.isBlank()) continue
        val title = obj.getStringField("mv_name").orEmpty()
        val singer = obj.getStringField("singer_name").orEmpty()
        val cTitle = normalizeMvToken(title)
        val cArtist = normalizeMvToken(singer)
        var score = 0
        if (cTitle == normTitle) score += 100 else if (cTitle.contains(normTitle) || normTitle.contains(cTitle)) score += 70
        if (normArtists.any { cArtist.contains(it) || it.contains(cArtist) }) score += 50
        if (score > bestScore) {
            bestScore = score
            best = vid to title
        }
    }
    return best?.takeIf { bestScore >= 60 }
}

internal fun parseQQMvStreams(jsonText: String, vid: String): List<MvStream> {
    val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return emptyList()
    val mvObj = root.getAsJsonObject("getMvUrl")
        ?.getAsJsonObject("data")
        ?.getAsJsonObject(vid)
        ?: return emptyList()
    val mp4Array = mvObj.getAsJsonArray("mp4") ?: return emptyList()
    val qualityMap = mapOf(40 to 1080, 30 to 720, 20 to 480, 10 to 240)
    val result = linkedMapOf<Int, MvStream>()
    for (entry in mp4Array) {
        val obj = entry.takeIf { it.isJsonObject }?.asJsonObject ?: continue
        val type = obj.getLongField("type").toInt()
        val freeflow = obj.getAsJsonArray("freeflow_url") ?: continue
        val url = freeflow.firstOrNull()?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        if (!url.startsWith("http")) continue
        val quality = qualityMap[type] ?: (type * 24).coerceIn(240, 1080)
        result[quality] = MvStream(quality = quality, label = "${quality}P", url = url)
    }
    return result.values.sortedByDescending { it.quality }
}

internal fun parseNeteaseMvFeedItems(jsonText: String): List<MvFeedItem> {
    val root = runCatching { JsonParser.parseString(jsonText).asJsonObject }.getOrNull() ?: return emptyList()
    val array = root.get("data")?.takeIf { it.isJsonArray }?.asJsonArray
        ?: root.get("result")?.takeIf { it.isJsonArray }?.asJsonArray
        ?: root.get("mvs")?.takeIf { it.isJsonArray }?.asJsonArray
        ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val id = obj.getLongField("id")
        if (id <= 0L) return@mapNotNull null
        val title = obj.getStringField("name") ?: return@mapNotNull null
        val artistName = obj.getStringField("artistName")
            ?: obj.get("artists")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject?.getStringField("name") }
                ?.joinToString(" / ")
                ?.takeIf { it.isNotBlank() }
            ?: ""
        val rawCover = obj.getStringField("cover")
            ?: obj.getStringField("picUrl")
            ?: obj.getStringField("imgurl16v9")
            ?: obj.getStringField("imgurl")
        val coverUrl = rawCover?.let {
            if (it.startsWith("http://")) "https://${it.removePrefix("http://")}" else it
        }
        val playCount = obj.getLongField("playCount")
        val durationMs = obj.getLongField("duration")
        MvFeedItem(
            mvId = id,
            title = title,
            artistName = artistName,
            coverUrl = coverUrl,
            playCount = playCount,
            durationMs = durationMs,
        )
    }
}

internal fun formatMvPlayCount(count: Long): String = when {
    count >= 100_000_000L -> String.format(Locale.US, "%.1f亿", count / 100_000_000.0)
    count >= 10_000L -> String.format(Locale.US, "%.1f万", count / 10_000.0)
    count > 0L -> count.toString()
    else -> ""
}

private fun normalizeMvToken(raw: String): String {
    return raw.lowercase(Locale.ROOT)
        .replace(Regex("\\([^)]*\\)|（[^）]*）|\\[[^]]*\\]"), "")
        .replace(Regex("[^\\p{L}\\p{Nd}]"), "")
        .trim()
}

private fun JsonObject.getStringField(name: String): String? =
    get(name)?.takeIf(JsonElement::isJsonPrimitive)?.asString?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonObject.getLongField(name: String): Long =
    get(name)?.takeIf(JsonElement::isJsonPrimitive)?.let { runCatching { it.asLong }.getOrDefault(0L) } ?: 0L
