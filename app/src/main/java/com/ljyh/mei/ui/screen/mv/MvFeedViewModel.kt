package com.ljyh.mei.ui.screen.mv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ljyh.mei.source.mv.MvFeedCategory
import com.ljyh.mei.source.mv.MvFeedItem
import com.ljyh.mei.source.mv.MvRepository
import com.ljyh.mei.source.mv.MvUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MvFeedViewModel @Inject constructor(
    private val mvRepository: MvRepository,
) : ViewModel() {

    private val _items = MutableStateFlow<List<MvFeedItem>>(emptyList())
    val items: StateFlow<List<MvFeedItem>> = _items.asStateFlow()

    private val _isLoadingInitial = MutableStateFlow(false)
    val isLoadingInitial: StateFlow<Boolean> = _isLoadingInitial.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _resolvedStates = MutableStateFlow<Map<Long, MvUiState>>(emptyMap())
    val resolvedStates: StateFlow<Map<Long, MvUiState>> = _resolvedStates.asStateFlow()

    private val _likedMvIds = MutableStateFlow<Set<Long>>(emptySet())
    val likedMvIds: StateFlow<Set<Long>> = _likedMvIds.asStateFlow()

    private var feedLoadJob: Job? = null
    private val activeResolveJobs = mutableMapOf<Long, Job>()

    fun ensureLoaded() {
        if (_items.value.isEmpty() && !_isLoadingInitial.value) {
            loadFresh()
        }
    }

    fun shuffleRefresh() {
        loadFresh()
    }

    fun toggleLike(mvId: Long) {
        _likedMvIds.update { current ->
            if (mvId in current) current - mvId else current + mvId
        }
    }

    private fun loadFresh() {
        feedLoadJob?.cancel()
        activeResolveJobs.values.forEach { it.cancel() }
        activeResolveJobs.clear()
        _resolvedStates.value = emptyMap()
        _isLoadingInitial.value = true
        _errorMessage.value = null
        feedLoadJob = viewModelScope.launch {
            val batch = runCatching {
                mvRepository.fetchRandomMvFeed(category = MvFeedCategory.RANDOM, excludeIds = emptySet())
            }.getOrDefault(emptyList())
            _isLoadingInitial.value = false
            if (batch.isEmpty()) {
                _errorMessage.value = "empty"
            } else {
                _items.value = batch
                prefetchAround(0)
            }
        }
    }

    fun onPageSettled(index: Int) {
        prefetchAround(index)
        trimResolvedWindow(index)
        val currentList = _items.value
        if (currentList.isNotEmpty() && index >= currentList.size - 4 && !_isLoadingMore.value) {
            loadMore()
        }
    }

    private fun trimResolvedWindow(centerIndex: Int) {
        val list = _items.value
        if (list.isEmpty() || _resolvedStates.value.size <= 8) return
        val keepIds = HashSet<Long>(6)
        for (i in (centerIndex - 2).coerceAtLeast(0)..(centerIndex + 2).coerceAtMost(list.lastIndex)) {
            keepIds.add(list[i].mvId)
        }
        _resolvedStates.update { current -> current.filterKeys { it in keepIds } }
    }

    private fun loadMore() {
        val existingIds = _items.value.mapTo(HashSet()) { it.mvId }
        _isLoadingMore.value = true
        viewModelScope.launch {
            val more = runCatching {
                mvRepository.fetchRandomMvFeed(category = MvFeedCategory.RANDOM, excludeIds = existingIds)
            }.getOrDefault(emptyList())
            _isLoadingMore.value = false
            if (more.isNotEmpty()) {
                _items.update { current ->
                    val seen = current.mapTo(HashSet()) { it.mvId }
                    current + more.filter { seen.add(it.mvId) }
                }
            }
        }
    }

    fun retryResolve(item: MvFeedItem) {
        resolveItem(item, forceRefresh = true)
    }

    private fun prefetchAround(index: Int) {
        val list = _items.value
        if (list.isEmpty()) return
        val end = (index + 1).coerceAtMost(list.lastIndex)
        for (i in index.coerceAtLeast(0)..end) {
            resolveItem(list[i], forceRefresh = false)
        }
    }

    private fun resolveItem(item: MvFeedItem, forceRefresh: Boolean) {
        val existing = _resolvedStates.value[item.mvId]
        if (!forceRefresh && (existing is MvUiState.Ready || existing is MvUiState.Loading)) {
            return
        }
        if (activeResolveJobs[item.mvId]?.isActive == true && !forceRefresh) return
        activeResolveJobs[item.mvId]?.cancel()
        _resolvedStates.update { it + (item.mvId to MvUiState.Loading) }
        activeResolveJobs[item.mvId] = viewModelScope.launch {
            val state = mvRepository.resolveMvById(
                mvId = item.mvId,
                fallbackTitle = item.title,
                fallbackArtist = item.artistName,
                fallbackCover = item.coverUrl,
                fallbackDurationMs = item.durationMs,
                forceRefresh = forceRefresh,
            )
            _resolvedStates.update { it + (item.mvId to state) }
            activeResolveJobs.remove(item.mvId)
        }
    }
}
