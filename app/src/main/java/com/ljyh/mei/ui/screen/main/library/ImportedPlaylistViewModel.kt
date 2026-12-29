package com.ljyh.mei.ui.screen.main.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.ljyh.mei.data.model.room.Playlist
import com.ljyh.mei.data.model.room.PlaylistSongCrossRef
import com.ljyh.mei.data.model.room.PlaylistType
import com.ljyh.mei.data.model.room.Song
import com.ljyh.mei.data.model.room.SourceType
import com.ljyh.mei.di.AppDatabase
import com.ljyh.mei.source.playlist.ExternalPlaylistImporter
import com.ljyh.mei.source.playlist.IMPORTED_PLAYLIST_AUTHOR
import com.ljyh.mei.source.playlist.IMPORTED_PROVIDER_ID
import com.ljyh.mei.source.playlist.PlaylistImportException
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PlaylistImportUiState(
    val importing: Boolean = false,
    val error: String? = null,
    val lastImportedTitle: String? = null,
    val lastImportedCount: Int = 0,
)

@HiltViewModel
class ImportedPlaylistViewModel @Inject constructor(
    private val database: AppDatabase,
) : ViewModel() {
    val importedPlaylists: StateFlow<List<Playlist>> = database.playlistDao()
        .observePlaylistsByAuthor(IMPORTED_PLAYLIST_AUTHOR)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val mutableUiState = MutableStateFlow(PlaylistImportUiState())
    val uiState: StateFlow<PlaylistImportUiState> = mutableUiState.asStateFlow()

    fun clearError() {
        mutableUiState.value = mutableUiState.value.copy(error = null)
    }

    fun clearSuccessNotice() {
        mutableUiState.value = mutableUiState.value.copy(lastImportedTitle = null, lastImportedCount = 0)
    }

    fun importPlaylist(rawInput: String, onSuccess: (Playlist) -> Unit = {}) {
        if (mutableUiState.value.importing) return
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            mutableUiState.value = mutableUiState.value.copy(error = "请先粘贴歌单链接")
            return
        }
        viewModelScope.launch {
            mutableUiState.value = PlaylistImportUiState(importing = true)
            try {
                val parsed = ExternalPlaylistImporter.importFromInput(trimmed)
                val now = System.currentTimeMillis()
                val playlistId = "imported:${parsed.platform.id}:${parsed.sourceId}"
                val playlist = Playlist(
                    id = playlistId,
                    title = parsed.title,
                    cover = parsed.coverUrl,
                    author = IMPORTED_PLAYLIST_AUTHOR,
                    authorName = "${parsed.platform.displayName} · ${parsed.creatorName}".take(100),
                    authorAvatar = "",
                    count = parsed.tracks.size,
                    type = PlaylistType.USER,
                    description = parsed.description.takeIf { it.isNotBlank() },
                    createdAt = now,
                    updatedAt = now,
                    providerId = IMPORTED_PROVIDER_ID,
                    providerPlaylistId = parsed.sourceId,
                )
                val songs = ArrayList<Song>(parsed.tracks.size)
                val refs = ArrayList<PlaylistSongCrossRef>(parsed.tracks.size)
                val seenSongIds = HashSet<String>(parsed.tracks.size)
                parsed.tracks.forEachIndexed { index, track ->
                    val rawKey = track.providerTrackId.ifBlank { "${track.title}|${track.artists.joinToString(",")}|$index" }
                    var songId = "imp:${parsed.platform.id}:$rawKey"
                    if (!seenSongIds.add(songId)) {
                        songId = "imp:${parsed.platform.id}:${rawKey}_$index"
                        seenSongIds.add(songId)
                    }
                    songs += Song(
                        id = songId,
                        title = track.title,
                        artist = track.artists,
                        album = track.album,
                        cover = track.coverUrl,
                        duration = track.durationMs,
                        path = null,
                        sourceType = SourceType.STREAM,
                        addedAt = now,
                        updatedAt = now,
                        providerId = track.providerId,
                        providerTrackId = track.providerTrackId.ifBlank { songId },
                    )
                    refs += PlaylistSongCrossRef(
                        playlistId = playlistId,
                        songId = songId,
                        sortOrder = index,
                        addedAt = now,
                    )
                }

                withContext(Dispatchers.IO) {
                    database.withTransaction {
                        database.playlistDao().insertPlaylist(playlist)
                        database.playlistSongCrossRefDao().deleteByPlaylist(playlistId)
                        songs.chunked(250).forEach { database.songDao().insertSongs(it) }
                        refs.chunked(250).forEach { database.playlistSongCrossRefDao().insertAll(it) }
                    }
                }
                mutableUiState.value = PlaylistImportUiState(
                    importing = false,
                    lastImportedTitle = playlist.title,
                    lastImportedCount = songs.size,
                )
                onSuccess(playlist)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: PlaylistImportException) {
                mutableUiState.value = PlaylistImportUiState(
                    importing = false,
                    error = error.message ?: "导入歌单失败",
                )
            } catch (error: Exception) {
                mutableUiState.value = PlaylistImportUiState(
                    importing = false,
                    error = "导入失败：${error.message ?: "网络异常，请检查链接后重试"}",
                )
            }
        }
    }

    fun deleteImportedPlaylist(playlistId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            database.withTransaction {
                database.playlistSongCrossRefDao().deleteByPlaylist(playlistId)
                database.playlistDao().deletePlaylistById(playlistId)
            }
        }
    }
}
