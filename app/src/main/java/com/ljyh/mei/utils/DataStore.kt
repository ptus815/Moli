package com.ljyh.mei.utils

import android.content.Context
import androidx.annotation.WorkerThread
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.sqlite.db.SimpleSQLiteQuery
import com.ljyh.mei.constants.AccompanimentLyricTextBoldKey
import com.ljyh.mei.constants.AccentColorKey
import com.ljyh.mei.constants.DefaultAccentColorArgb
import com.ljyh.mei.constants.MeshAnimationMode
import com.ljyh.mei.constants.MeshAnimationModeKey
import com.ljyh.mei.constants.NormalLyricTextBoldKey
import com.ljyh.mei.constants.NormalLyricTextWeightKey
import com.ljyh.mei.constants.TranslationLyricTextWeightKey
import com.ljyh.mei.constants.ThemeColorMode
import com.ljyh.mei.constants.ThemeColorModeKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import kotlin.properties.ReadOnlyProperty

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
    produceMigrations = { listOf(LyricWeightMigration, ThemeColorMigration, MeshAnimationModeMigration) },
)

/**
 * Single shared subscription to the settings DataStore. Every
 * [rememberPreference] derives from this StateFlow instead of opening its own
 * `dataStore.data` collection, so a settings write fans out through one
 * upstream flow rather than one per call site.
 */
object SharedPreferences {
    @Volatile
    private var flow: StateFlow<Preferences?>? = null

    fun flow(context: Context): StateFlow<Preferences?> =
        flow ?: synchronized(this) {
            flow ?: context.applicationContext.dataStore.data
                .stateIn(
                    CoroutineScope(SupervisorJob() + Dispatchers.IO),
                    SharingStarted.Eagerly,
                    null,
                ).also { flow = it }
        }
}

internal object LyricWeightMigration : DataMigration<Preferences> {
    private val keys = listOf(
        NormalLyricTextBoldKey to NormalLyricTextWeightKey,
        AccompanimentLyricTextBoldKey to TranslationLyricTextWeightKey,
    )

    override suspend fun shouldMigrate(currentData: Preferences) = keys.any { (old, _) -> old in currentData }

    override suspend fun migrate(currentData: Preferences): Preferences = currentData.toMutablePreferences().apply {
        for ((old, weight) in keys) {
            val bold = currentData[old] ?: continue
            if (weight !in this) this[weight] = if (bold) 700 else 400
            remove(old)
        }
    }

    override suspend fun cleanUp() = Unit
}

internal object ThemeColorMigration : DataMigration<Preferences> {
    private val legacyDynamicThemeKey = booleanPreferencesKey("dynamicTheme")

    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        legacyDynamicThemeKey in currentData ||
            (ThemeColorModeKey !in currentData && AccentColorKey in currentData)

    override suspend fun migrate(currentData: Preferences): Preferences = currentData.toMutablePreferences().apply {
        if (ThemeColorModeKey !in this) {
            val customAccent = this[AccentColorKey]?.takeUnless { it == DefaultAccentColorArgb }
            this[ThemeColorModeKey] = when {
                this[legacyDynamicThemeKey] == true -> ThemeColorMode.Artwork
                customAccent != null -> ThemeColorMode.Custom
                else -> ThemeColorMode.Default
            }.name
            if (customAccent == null) remove(AccentColorKey)
        }
        remove(legacyDynamicThemeKey)
    }

    override suspend fun cleanUp() = Unit
}

internal object MeshAnimationModeMigration : DataMigration<Preferences> {
    private val legacyStaticModeKey = booleanPreferencesKey("meshStaticMode")
    private val legacyPlayingKey = booleanPreferencesKey("meshPlaying")

    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        legacyStaticModeKey in currentData || legacyPlayingKey in currentData

    override suspend fun migrate(currentData: Preferences): Preferences = currentData.toMutablePreferences().apply {
        if (MeshAnimationModeKey !in this) {
            this[MeshAnimationModeKey] = when {
                this[legacyStaticModeKey] == true -> MeshAnimationMode.Static
                this[legacyPlayingKey] == false -> MeshAnimationMode.Always
                else -> MeshAnimationMode.FollowPlayback
            }.name
        }
        remove(legacyStaticModeKey)
        remove(legacyPlayingKey)
    }

    override suspend fun cleanUp() = Unit
}

@WorkerThread
operator fun <T> DataStore<Preferences>.get(key: Preferences.Key<T>): T? =
    runBlocking(Dispatchers.IO) {
        data.first()[key]
    }

@WorkerThread
fun <T> DataStore<Preferences>.get(key: Preferences.Key<T>, defaultValue: T): T =
    runBlocking(Dispatchers.IO) {
        data.first()[key] ?: defaultValue
    }

fun <T> preference(
    context: Context,
    key: Preferences.Key<T>,
    defaultValue: T,
) = ReadOnlyProperty<Any?, T> { _, _ -> context.dataStore[key] ?: defaultValue }

inline fun <reified T : Enum<T>> enumPreference(
    context: Context,
    key: Preferences.Key<String>,
    defaultValue: T,
) = ReadOnlyProperty<Any?, T> { _, _ -> context.dataStore[key].toEnum(defaultValue) }

@Composable
fun <T> rememberPreference(
    key: Preferences.Key<T>,
    defaultValue: T,
): MutableState<T> {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val shared = remember(context) { SharedPreferences.flow(context) }
    val initial = remember(key, shared, defaultValue) { shared.value?.get(key) ?: defaultValue }
    val state = remember(key, shared, defaultValue) {
        shared
            .map { it?.get(key) ?: defaultValue }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = initial)

    return remember(state, key, coroutineScope) {
        object : MutableState<T> {
            override var value: T
                get() = state.value
                set(value) {
                    coroutineScope.launch {
                        context.dataStore.edit {
                            it[key] = value
                        }
                    }
                }

            override fun component1() = value
            override fun component2(): (T) -> Unit = { value = it }
        }
    }
}

@Composable
inline fun <reified T : Enum<T>> rememberEnumPreference(
    key: Preferences.Key<String>,
    defaultValue: T,
): MutableState<T> {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    // 监听 Flow
    val shared = remember(context) { SharedPreferences.flow(context) }
    val initial = remember(key, shared, defaultValue) {
        shared.value?.get(key).toEnum(defaultValue = defaultValue)
    }
    val state = remember(key, shared, defaultValue) {
        shared
            .map { it?.get(key).toEnum(defaultValue = defaultValue) }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = initial)

    return remember(state, key, coroutineScope) {
        object : MutableState<T> {
            override var value: T
                get() = state.value
                set(value) {
                    coroutineScope.launch {
                        context.dataStore.edit {
                            it[key] = value.name
                        }
                    }
                }

            override fun component1() = value
            override fun component2(): (T) -> Unit = { value = it }
        }
    }
}

// 辅助扩展函数保持不变
inline fun <reified T : Enum<T>> String?.toEnum(defaultValue: T): T =
    this?.let { value ->
        enumValues<T>().firstOrNull { it.name.equals(value, ignoreCase = true) }
    } ?: defaultValue

fun String.toSQLiteQuery(): SimpleSQLiteQuery = SimpleSQLiteQuery(this)

fun String.toInetSocketAddress(): InetSocketAddress {
    val (host, port) = split(":")
    return InetSocketAddress.createUnresolved(host, port.toInt())
}
