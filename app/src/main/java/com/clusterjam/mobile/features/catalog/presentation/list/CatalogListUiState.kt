package com.clusterjam.mobile.features.catalog.presentation.list

import com.clusterjam.mobile.features.auth.presentation.AuthMessage
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFilter
import com.clusterjam.mobile.features.catalog.domain.model.CatalogReferences
import com.clusterjam.mobile.features.catalog.domain.model.ProductCard

enum class CatalogListStatus {
    IDLE,
    LOADING,
    CONTENT,
    EMPTY,
    ERROR,
}

data class CatalogListUiState(
    val status: CatalogListStatus = CatalogListStatus.IDLE,
    val references: CatalogReferences = CatalogReferences(),
    val referencesError: AuthMessage? = null,
    val searchQuery: String = "",
    val searchError: AuthMessage? = null,
    val appliedFilter: CatalogFilter = CatalogFilter(),
    val items: List<ProductCard> = emptyList(),
    val nextCursor: String? = null,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: AuthMessage? = null,
    val loadMoreError: AuthMessage? = null,
    val cursorExpiredOnLoadMore: Boolean = false,
) {
    val hasMore: Boolean
        get() = !nextCursor.isNullOrBlank()

    val hasActiveFilters: Boolean
        get() = !appliedFilter.isEmpty
}
