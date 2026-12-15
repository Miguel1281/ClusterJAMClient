package com.clusterjam.mobile.features.catalog.presentation.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.auth.domain.model.SessionState
import com.clusterjam.mobile.features.auth.domain.repository.AuthRepository
import com.clusterjam.mobile.features.auth.presentation.AuthMessage
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFailure
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFilter
import com.clusterjam.mobile.features.catalog.domain.model.CatalogValidationError
import com.clusterjam.mobile.features.catalog.domain.model.PhotoLinks
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot
import com.clusterjam.mobile.features.catalog.domain.repository.CatalogRepository
import com.clusterjam.mobile.features.catalog.domain.validation.CatalogFilterValidator
import com.clusterjam.mobile.features.catalog.presentation.CatalogMessageMapper
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CatalogListViewModel(
    private val catalogRepository: CatalogRepository,
    private val authRepository: AuthRepository,
    private val onClearImageCache: () -> Unit = {},
    private val searchDebounceMillis: Long = 350L,
) : ViewModel() {
    private val _uiState = MutableStateFlow(CatalogListUiState())
    val uiState = _uiState.asStateFlow()

    private var visible = false
    private var ownerId: String? = null
    private var loadGeneration = 0L
    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null
    private var referencesJob: Job? = null
    private var searchDebounceJob: Job? = null

    init {
        viewModelScope.launch {
            authRepository.sessionState.collect { session ->
                if (session == SessionState.Checking || session is SessionState.RecoverableError) {
                    loadGeneration++
                    loadJob?.cancel()
                    loadMoreJob?.cancel()
                    referencesJob?.cancel()
                    searchDebounceJob?.cancel()
                    _uiState.update {
                        it.copy(
                            status =
                                if (it.status == CatalogListStatus.LOADING) CatalogListStatus.IDLE
                                else it.status,
                            isRefreshing = false,
                            isLoadingMore = false,
                        )
                    }
                    return@collect
                }
                val nextOwner = (session as? SessionState.Authenticated)?.identity?.userId
                if (nextOwner != ownerId) {
                    resetForSessionChange(nextOwner)
                }
                if (visible && nextOwner != null) {
                    ensureLoaded()
                }
            }
        }
    }

    fun onVisible() {
        if (visible) return
        visible = true
        if (currentAuthenticatedOwnerId() != null) {
            ensureLoaded()
        }
    }

    fun onHidden() {
        visible = false
        searchDebounceJob?.cancel()
    }

    fun onSearchQueryChange(value: String) {
        val tooLong = value.trim().length > CatalogFilterValidator.MAX_NAME_LENGTH
        _uiState.update {
            it.copy(
                searchQuery = value,
                searchError =
                    if (tooLong)
                        CatalogMessageMapper.validation(CatalogValidationError.NAME_TOO_LONG)
                    else null,
            )
        }
        searchDebounceJob?.cancel()
        if (tooLong) return
        searchDebounceJob = viewModelScope.launch {
            if (searchDebounceMillis > 0L) delay(searchDebounceMillis)
            applySearchQuery(value)
        }
    }

    fun submitSearch() {
        searchDebounceJob?.cancel()
        val query = _uiState.value.searchQuery
        if (query.trim().length > CatalogFilterValidator.MAX_NAME_LENGTH) return
        applySearchQuery(query)
    }

    fun clearSearch() {
        searchDebounceJob?.cancel()
        _uiState.update { it.copy(searchQuery = "", searchError = null) }
        if (_uiState.value.appliedFilter.name != null) {
            applyFilter(_uiState.value.appliedFilter.copy(name = null))
        }
    }

    fun selectType(typeId: Int?) {
        if (_uiState.value.appliedFilter.typeId == typeId) return
        applyFilter(_uiState.value.appliedFilter.copy(typeId = typeId))
    }

    fun applyAdvancedFilters(
        colorId: Int?,
        sizeId: Int?,
        minPriceCents: Long?,
        maxPriceCents: Long?,
    ) {
        val next =
            _uiState.value.appliedFilter.copy(
                colorId = colorId,
                sizeId = sizeId,
                minPriceCents = minPriceCents,
                maxPriceCents = maxPriceCents,
            )
        if (next == _uiState.value.appliedFilter) return
        applyFilter(next)
    }

    fun clearAllFilters() {
        searchDebounceJob?.cancel()
        _uiState.update { it.copy(searchQuery = "", searchError = null) }
        applyFilter(CatalogFilter())
    }

    fun refresh() {
        val owner = currentAuthenticatedOwnerId() ?: return
        catalogRepository.clearSessionCaches()
        if (_uiState.value.references.types.isEmpty() || _uiState.value.referencesError != null) {
            loadReferences(owner, forceRefresh = true)
        }
        loadFirstPage(
            owner,
            _uiState.value.appliedFilter,
            showRefreshing = _uiState.value.items.isNotEmpty(),
        )
    }

    fun loadNextPage() {
        val state = _uiState.value
        val cursor = state.nextCursor?.takeIf { it.isNotBlank() } ?: return
        val owner = currentAuthenticatedOwnerId() ?: return
        if (
            state.status != CatalogListStatus.CONTENT || state.isLoadingMore || state.isRefreshing
        ) {
            return
        }
        val generation = loadGeneration
        val filter = state.appliedFilter
        _uiState.update {
            it.copy(isLoadingMore = true, loadMoreError = null, cursorExpiredOnLoadMore = false)
        }
        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            val result =
                catalogRepository.getProducts(filter = filter, limit = PAGE_SIZE, cursor = cursor)
            if (!isCurrent(generation, owner)) return@launch
            result.fold(
                onSuccess = { page ->
                    _uiState.update { current ->
                        val existingIds = current.items.mapTo(HashSet()) { it.id }
                        val merged = current.items + page.items.filterNot { it.id in existingIds }
                        current.copy(
                            items = merged,
                            nextCursor = page.nextCursor,
                            isLoadingMore = false,
                            loadMoreError = null,
                            cursorExpiredOnLoadMore = false,
                        )
                    }
                },
                onFailure = { error ->
                    val isInvalidCursor = (error as? CatalogFailure)?.status == 422
                    _uiState.update { current ->
                        current.copy(
                            isLoadingMore = false,
                            loadMoreError =
                                if (isInvalidCursor)
                                    AuthMessage(R.string.catalog_error_cursor_reset)
                                else CatalogMessageMapper.failure(error),
                            cursorExpiredOnLoadMore = isInvalidCursor,
                        )
                    }
                },
            )
        }
    }

    suspend fun resolvePhotoLinks(
        slot: PhotoSlot,
        forceRefresh: Boolean = false,
    ): Result<PhotoLinks> {
        if (currentAuthenticatedOwnerId() == null) {
            return Result.failure(CatalogFailure("SESSION_ENDED"))
        }
        return catalogRepository.getPhotoLinks(slot, forceRefresh)
    }

    private fun ensureLoaded() {
        val owner = currentAuthenticatedOwnerId() ?: return
        ownerId = owner
        if (_uiState.value.references.types.isEmpty() && referencesJob?.isActive != true) {
            loadReferences(owner, forceRefresh = false)
        }
        if (_uiState.value.status == CatalogListStatus.IDLE) {
            loadFirstPage(owner, _uiState.value.appliedFilter, showRefreshing = false)
        }
    }

    private fun applySearchQuery(rawQuery: String) {
        val normalized = rawQuery.trim().takeIf { it.isNotEmpty() }
        if (normalized == _uiState.value.appliedFilter.name) return
        applyFilter(_uiState.value.appliedFilter.copy(name = normalized))
    }

    private fun applyFilter(filter: CatalogFilter) {
        val owner = currentAuthenticatedOwnerId() ?: return
        loadFirstPage(owner, filter, showRefreshing = false)
    }

    private fun loadReferences(owner: String, forceRefresh: Boolean) {
        referencesJob?.cancel()
        referencesJob = viewModelScope.launch {
            val result = catalogRepository.getReferences(forceRefresh)
            if (currentAuthenticatedOwnerId() != owner) return@launch
            result.fold(
                onSuccess = { refs ->
                    _uiState.update { it.copy(references = refs, referencesError = null) }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(referencesError = CatalogMessageMapper.failure(error))
                    }
                },
            )
        }
    }

    private fun loadFirstPage(owner: String, filter: CatalogFilter, showRefreshing: Boolean) {
        loadJob?.cancel()
        loadMoreJob?.cancel()
        val generation = ++loadGeneration
        _uiState.update { current ->
            current.copy(
                status =
                    if (showRefreshing && current.items.isNotEmpty()) current.status
                    else CatalogListStatus.LOADING,
                appliedFilter = filter,
                items = if (showRefreshing) current.items else emptyList(),
                nextCursor = null,
                isRefreshing = showRefreshing,
                isLoadingMore = false,
                error = null,
                loadMoreError = null,
                cursorExpiredOnLoadMore = false,
            )
        }
        loadJob = viewModelScope.launch {
            val result =
                catalogRepository.getProducts(filter = filter, limit = PAGE_SIZE, cursor = null)
            if (!isCurrent(generation, owner)) return@launch
            result.fold(
                onSuccess = { page ->
                    _uiState.update { current ->
                        current.copy(
                            status =
                                if (page.items.isEmpty()) CatalogListStatus.EMPTY
                                else CatalogListStatus.CONTENT,
                            items = page.items,
                            nextCursor = page.nextCursor,
                            isRefreshing = false,
                            error = null,
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update { current ->
                        current.copy(
                            status = CatalogListStatus.ERROR,
                            items = emptyList(),
                            nextCursor = null,
                            isRefreshing = false,
                            error = CatalogMessageMapper.failure(error),
                        )
                    }
                },
            )
        }
    }

    private fun resetForSessionChange(nextOwner: String?) {
        loadGeneration++
        loadJob?.cancel()
        loadMoreJob?.cancel()
        referencesJob?.cancel()
        searchDebounceJob?.cancel()
        ownerId = nextOwner
        catalogRepository.clearSessionCaches()
        onClearImageCache()
        _uiState.value = CatalogListUiState()
    }

    private fun currentAuthenticatedOwnerId(): String? =
        (authRepository.sessionState.value as? SessionState.Authenticated)?.identity?.userId

    private fun isCurrent(generation: Long, owner: String): Boolean =
        generation == loadGeneration && currentAuthenticatedOwnerId() == owner

    companion object {
        const val PAGE_SIZE = 20
    }
}
