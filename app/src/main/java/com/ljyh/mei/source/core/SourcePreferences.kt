package com.ljyh.mei.source.core

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.core.DataStore
import com.google.gson.Gson
import com.ljyh.mei.source.api.*
import com.ljyh.mei.utils.dataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class SourceSettings(
    val autoFallbackEnabled: Boolean = true,
    val preferOriginalProvider: Boolean = true,
    val fallbackOrder: List<String> = emptyList(),
    val preferredBrowseProvider: String = ProviderIds.NETEASE,
    val preferredSearchProvider: String = ProviderIds.NETEASE,
    val disabledTrackFallbacks: Set<String> = emptySet(),
    val manualMatches: Map<String, String> = emptyMap(),
    val allowAlternateVersions: Boolean = false,
    val fallbackOrderCustomized: Boolean = false,
)

/**
 * Built-in local music and full platform sources (e.g. NetEase, QQ Music) stay pinned to the
 * bottom of the default playback fallback order until the user manually drags them, while
 * playback-only custom scripts (e.g. LX JS sources) stay at the top so auto-switching races them first.
 */
internal fun isPinnedBottomFallbackProvider(provider: MusicProvider): Boolean =
    provider.isBuiltIn ||
        (provider as? OriginalTrackPlaybackCapability)?.originalTrackPlaybackOnly != true

internal fun arrangePlayableFallbackOrder(
    savedOrder: List<String>,
    playableProviders: List<MusicProvider>,
    customized: Boolean,
): List<String> {
    val byId = playableProviders.associateBy { it.instanceId.value }
    val availableIds = byId.keys
    val savedVisible = savedOrder.filter { it in availableIds }.distinct()
    val newlyAdded = playableProviders.map { it.instanceId.value }.filter { it !in savedVisible }

    if (!customized) {
        val orderedVisible = savedVisible + newlyAdded
        val customTop = orderedVisible.filter { !isPinnedBottomFallbackProvider(byId.getValue(it)) }
        val platformBottom = orderedVisible.filter {
            val provider = byId.getValue(it)
            isPinnedBottomFallbackProvider(provider) && !provider.isBuiltIn
        }
        val localBottom = orderedVisible.filter { byId.getValue(it).isBuiltIn }
        return (customTop + platformBottom + localBottom).distinct()
    }

    if (newlyAdded.isEmpty()) return savedVisible
    val newCustom = newlyAdded.filter { !isPinnedBottomFallbackProvider(byId.getValue(it)) }
    val newPinned = newlyAdded.filter { isPinnedBottomFallbackProvider(byId.getValue(it)) }
    if (newCustom.isEmpty()) return (savedVisible + newPinned).distinct()

    // Insert newly imported custom/LX sources right before any trailing pinned-bottom block
    // while preserving the user's manually dragged order for every existing item.
    val trailingPinnedStart = savedVisible.indexOfLast { !isPinnedBottomFallbackProvider(byId.getValue(it)) }
        .let { lastCustom -> if (lastCustom >= 0) lastCustom + 1 else savedVisible.indexOfFirst { isPinnedBottomFallbackProvider(byId.getValue(it)) } }
    return if (trailingPinnedStart < 0) {
        (savedVisible + newCustom + newPinned).distinct()
    } else {
        (savedVisible.take(trailingPinnedStart) + newCustom + savedVisible.drop(trailingPinnedStart) + newPinned).distinct()
    }
}

@Singleton
class SourcePreferences internal constructor(private val store: DataStore<Preferences>) {
    @Inject constructor(@ApplicationContext context: Context) : this(context.dataStore)
    private val gson = Gson()
    private val key = stringPreferencesKey("source_settings_v1")
    private class DecodedCache(val raw: String?, val value: SourceSettings)
    @Volatile
    private var cache: DecodedCache? = null

    val latest: SourceSettings?
        get() = cache?.value

    fun seed(prefs: Preferences): SourceSettings = decodeRaw(prefs[key])

    private fun decodeRaw(raw: String?): SourceSettings {
        cache?.takeIf { it.raw == raw }?.let { return it.value }
        val decoded = raw?.let { runCatching { gson.fromJson(it, SourceSettings::class.java) }.getOrNull() } ?: SourceSettings()
        cache = DecodedCache(raw, decoded)
        return decoded
    }

    val settings: Flow<SourceSettings> = store.data
        .map { prefs -> prefs[key] }
        .distinctUntilChanged()
        .map(::decodeRaw)
        .distinctUntilChanged()
    suspend fun snapshot(): SourceSettings = settings.first()
    suspend fun update(transform: (SourceSettings) -> SourceSettings) {
        store.edit { prefs ->
            val old = decodeRaw(prefs[key])
            val next = transform(old)
            if (next != old) {
                val encoded = gson.toJson(next)
                prefs[key] = encoded
                cache = DecodedCache(encoded, next)
            }
        }
    }
    suspend fun syncDefaultFallbackOrder(playableProviders: List<MusicProvider>) {
        if (playableProviders.isEmpty()) return
        update { current ->
            if (current.fallbackOrderCustomized) return@update current
            val arranged = arrangePlayableFallbackOrder(current.fallbackOrder, playableProviders, customized = false)
            val missingSaved = current.fallbackOrder.filter { it !in arranged }
            val next = (arranged + missingSaved).distinct()
            if (next == current.fallbackOrder) current else current.copy(fallbackOrder = next)
        }
    }
    suspend fun bind(origin: TrackRef, target: TrackRef) = update {
        it.copy(manualMatches = it.manualMatches + (TrackRefCodec.encode(origin) + "|" + target.providerId to TrackRefCodec.encode(target)))
    }
}
