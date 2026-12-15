package com.clusterjam.mobile.features.catalog.presentation.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clusterjam.mobile.features.auth.domain.model.SessionState
import com.clusterjam.mobile.features.auth.domain.repository.AuthRepository
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFailure
import com.clusterjam.mobile.features.catalog.domain.model.CatalogReferences
import com.clusterjam.mobile.features.catalog.domain.model.PhotoLinks
import com.clusterjam.mobile.features.catalog.domain.model.PhotoReference
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSide
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot
import com.clusterjam.mobile.features.catalog.domain.model.ProductVariant
import com.clusterjam.mobile.features.catalog.domain.repository.CatalogRepository
import com.clusterjam.mobile.features.catalog.presentation.CatalogMessageMapper
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ProductDetailViewModel(
    private val catalogRepository: CatalogRepository,
    private val authRepository: AuthRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ProductDetailUiState())
    val uiState = _uiState.asStateFlow()

    private var ownerId: String? = null
    private var loadGeneration = 0L
    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null

    init {
        viewModelScope.launch {
            authRepository.sessionState.collect { session ->
                if (session == SessionState.Checking || session is SessionState.RecoverableError) {
                    loadGeneration++
                    loadJob?.cancel()
                    loadMoreJob?.cancel()
                    _uiState.update {
                        it.copy(
                            status =
                                if (it.status == ProductDetailStatus.LOADING)
                                    ProductDetailStatus.IDLE
                                else it.status,
                            isLoadingMoreVariants = false,
                        )
                    }
                    return@collect
                }
                val nextOwner = (session as? SessionState.Authenticated)?.identity?.userId
                if (nextOwner != ownerId) {
                    ownerId = nextOwner
                    loadGeneration++
                    loadJob?.cancel()
                    loadMoreJob?.cancel()
                    _uiState.value = ProductDetailUiState()
                }
            }
        }
    }

    fun load(productId: String, forceRefresh: Boolean = false) {
        val owner = currentAuthenticatedOwnerId() ?: return
        val current = _uiState.value
        if (
            !forceRefresh &&
                current.productId == productId &&
                current.status in setOf(ProductDetailStatus.LOADING, ProductDetailStatus.CONTENT)
        ) {
            return
        }
        if (forceRefresh) catalogRepository.clearSessionCaches()
        ownerId = owner
        loadJob?.cancel()
        loadMoreJob?.cancel()
        val generation = ++loadGeneration
        _uiState.value =
            ProductDetailUiState(
                productId = productId,
                status = ProductDetailStatus.LOADING,
            )

        loadJob = viewModelScope.launch {
            val detailRequest = async {
                catalogRepository.getProductDetail(
                    productId = productId,
                    limit = DETAIL_PAGE_SIZE,
                    cursor = null,
                )
            }
            val references =
                catalogRepository
                    .getReferences(forceRefresh = false)
                    .getOrDefault(
                        CatalogReferences(),
                    )
            if (!isCurrent(generation, owner)) return@launch

            val detailResult = detailRequest.await()
            if (!isCurrent(generation, owner)) return@launch

            detailResult.fold(
                onSuccess = { detail ->
                    val variants = detail.variants.items
                    val initialColor = pickInitialColor(variants, references)
                    val initialSize = pickSizeForColor(variants, initialColor, null, references)
                    val initialSide = pickSideForColor(detail.photos, initialColor)
                    _uiState.value =
                        ProductDetailUiState(
                            productId = detail.id,
                            status = ProductDetailStatus.CONTENT,
                            productName = detail.name,
                            typeName = references.typeName(detail.typeId),
                            description = detail.description,
                            references = references,
                            variants = variants,
                            photos = detail.photos,
                            nextVariantsCursor = detail.variants.nextCursor,
                            selectedColorId = initialColor,
                            selectedSizeId = initialSize,
                            selectedSide = initialSide,
                        )
                },
                onFailure = { error ->
                    val failure = error as? CatalogFailure
                    val isNotFound = failure?.code == "NOT_FOUND" || failure?.status == 404
                    _uiState.value =
                        ProductDetailUiState(
                            productId = productId,
                            status =
                                if (isNotFound) ProductDetailStatus.NOT_FOUND
                                else ProductDetailStatus.ERROR,
                            error = CatalogMessageMapper.failure(error),
                        )
                },
            )
        }
    }

    fun retry() {
        val id = _uiState.value.productId.takeIf { it.isNotBlank() } ?: return
        load(id, forceRefresh = true)
    }

    fun selectColor(colorId: Int) {
        _uiState.update { current ->
            if (current.selectedColorId == colorId) return@update current
            val nextSize =
                pickSizeForColor(
                    variants = current.variants,
                    colorId = colorId,
                    preferredSizeId = current.selectedSizeId,
                    references = current.references,
                )
            val nextSide = pickSideForColor(current.photos, colorId)
            current.copy(
                selectedColorId = colorId,
                selectedSizeId = nextSize,
                selectedSide = nextSide,
            )
        }
    }

    fun selectSize(sizeId: Int) {
        _uiState.update { current ->
            val exists =
                current.variants.any {
                    it.colorId == current.selectedColorId && it.sizeId == sizeId
                }
            if (!exists || current.selectedSizeId == sizeId) return@update current
            current.copy(selectedSizeId = sizeId)
        }
    }

    fun selectSide(side: PhotoSide) {
        _uiState.update { current ->
            val exists =
                current.photos.any { it.colorId == current.selectedColorId && it.side == side }
            if (!exists || current.selectedSide == side) return@update current
            current.copy(selectedSide = side)
        }
    }

    fun loadMoreVariants() {
        val state = _uiState.value
        val cursor = state.nextVariantsCursor?.takeIf { it.isNotBlank() } ?: return
        val owner = currentAuthenticatedOwnerId() ?: return
        if (state.status != ProductDetailStatus.CONTENT || state.isLoadingMoreVariants) return
        val generation = loadGeneration
        val productId = state.productId
        _uiState.update { it.copy(isLoadingMoreVariants = true, loadMoreError = null) }

        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            val result =
                catalogRepository.getProductDetail(
                    productId = productId,
                    limit = DETAIL_PAGE_SIZE,
                    cursor = cursor,
                )
            if (!isCurrent(generation, owner)) return@launch
            result.fold(
                onSuccess = { pageDetail ->
                    _uiState.update { current ->
                        val existingVariantIds = current.variants.mapTo(HashSet()) { it.id }
                        val mergedVariants =
                            current.variants +
                                pageDetail.variants.items.filterNot {
                                    it.id in existingVariantIds
                                }
                        val existingPhotoKeys =
                            current.photos.mapTo(HashSet()) { it.colorId to it.side }
                        val mergedPhotos =
                            current.photos +
                                pageDetail.photos.filterNot {
                                    (it.colorId to it.side) in existingPhotoKeys
                                }
                        current.copy(
                            variants = mergedVariants,
                            photos = mergedPhotos,
                            nextVariantsCursor = pageDetail.variants.nextCursor,
                            isLoadingMoreVariants = false,
                            loadMoreError = null,
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update { current ->
                        current.copy(
                            isLoadingMoreVariants = false,
                            loadMoreError = CatalogMessageMapper.failure(error),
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

    private fun pickInitialColor(
        variants: List<ProductVariant>,
        references: CatalogReferences,
    ): Int? {
        if (variants.isEmpty()) return null
        val refOrder = references.colors.withIndex().associate { it.value.id to it.index }
        val orderedColors =
            variants
                .map { it.colorId }
                .distinct()
                .sortedWith(compareBy({ refOrder[it] ?: Int.MAX_VALUE }, { it }))
        return orderedColors.firstOrNull { colorId ->
            variants.any { it.colorId == colorId && it.isAvailable }
        } ?: orderedColors.firstOrNull()
    }

    private fun pickSizeForColor(
        variants: List<ProductVariant>,
        colorId: Int?,
        preferredSizeId: Int?,
        references: CatalogReferences,
    ): Int? {
        if (colorId == null) return null
        val forColor = variants.filter { it.colorId == colorId }
        if (forColor.isEmpty()) return null
        if (preferredSizeId != null && forColor.any { it.sizeId == preferredSizeId }) {
            return preferredSizeId
        }
        val ordered =
            forColor.sortedWith(
                compareBy(
                    { references.sizeById(it.sizeId)?.order ?: Int.MAX_VALUE },
                    { it.sizeId },
                ),
            )
        return ordered.firstOrNull { it.isAvailable }?.sizeId ?: ordered.firstOrNull()?.sizeId
    }

    private fun pickSideForColor(photos: List<PhotoReference>, colorId: Int?): PhotoSide {
        val forColor = photos.filter { it.colorId == colorId }
        return when {
            forColor.any { it.side == PhotoSide.FRONT } -> PhotoSide.FRONT
            forColor.any { it.side == PhotoSide.BACK } -> PhotoSide.BACK
            else -> PhotoSide.FRONT
        }
    }

    private fun currentAuthenticatedOwnerId(): String? =
        (authRepository.sessionState.value as? SessionState.Authenticated)?.identity?.userId

    private fun isCurrent(generation: Long, owner: String): Boolean =
        generation == loadGeneration && currentAuthenticatedOwnerId() == owner

    companion object {
        const val DETAIL_PAGE_SIZE = 100
    }
}
