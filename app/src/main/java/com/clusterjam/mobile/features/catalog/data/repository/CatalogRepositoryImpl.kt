package com.clusterjam.mobile.features.catalog.data.repository

import com.clusterjam.mobile.core.network.SessionAccess
import com.clusterjam.mobile.features.catalog.data.cache.CatalogPhotoLinkCache
import com.clusterjam.mobile.features.catalog.data.mapper.mapCatalogError
import com.clusterjam.mobile.features.catalog.data.mapper.toCatalogReferences
import com.clusterjam.mobile.features.catalog.data.mapper.toPhotoLinks
import com.clusterjam.mobile.features.catalog.data.mapper.toProductCardPage
import com.clusterjam.mobile.features.catalog.data.mapper.toProductDetail
import com.clusterjam.mobile.features.catalog.data.remote.CatalogApiService
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFailure
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFilter
import com.clusterjam.mobile.features.catalog.domain.model.CatalogPage
import com.clusterjam.mobile.features.catalog.domain.model.CatalogReferences
import com.clusterjam.mobile.features.catalog.domain.model.CatalogValidationError
import com.clusterjam.mobile.features.catalog.domain.model.PhotoLinks
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot
import com.clusterjam.mobile.features.catalog.domain.model.ProductCard
import com.clusterjam.mobile.features.catalog.domain.model.ProductDetail
import com.clusterjam.mobile.features.catalog.domain.repository.CatalogRepository
import com.clusterjam.mobile.features.catalog.domain.validation.CatalogFilterValidator
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CatalogRepositoryImpl(
    private val apiService: CatalogApiService,
    private val sessionAccess: SessionAccess,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val requireHttpsLinks: Boolean = true,
    private val clearImageCache: () -> Unit = {},
) : CatalogRepository {
    private val referencesLock = Any()
    private val cacheGeneration = AtomicLong()
    private var cachedReferences: CatalogReferences? = null
    private val photoLinkCache = CatalogPhotoLinkCache(nowMillis = nowMillis)

    override suspend fun getReferences(forceRefresh: Boolean): Result<CatalogReferences> = capture {
        val expectedGeneration = cacheGeneration.get()
        if (!forceRefresh) {
            synchronized(referencesLock) {
                cachedReferences?.let {
                    return@capture it
                }
            }
        }
        val fresh =
            sessionAccess.execute(apiService::getReferences).getOrThrow().toCatalogReferences()
        synchronized(referencesLock) {
            if (cacheGeneration.get() == expectedGeneration) {
                cachedReferences = fresh
            }
        }
        fresh
    }

    override suspend fun getProducts(
        filter: CatalogFilter,
        limit: Int,
        cursor: String?,
    ): Result<CatalogPage<ProductCard>> = capture {
        val normalized = CatalogFilterValidator.normalize(filter)
        CatalogFilterValidator.validateFilter(normalized)?.let(::invalid)
        CatalogFilterValidator.validatePagination(limit, cursor)?.let(::invalid)
        val generation = cacheGeneration.get()
        val page =
            sessionAccess
                .execute { authorization ->
                    apiService.searchProducts(
                        authorization = authorization,
                        name = normalized.name,
                        typeId = normalized.typeId,
                        sizeId = normalized.sizeId,
                        colorId = normalized.colorId,
                        minPriceCents = normalized.minPriceCents,
                        maxPriceCents = normalized.maxPriceCents,
                        limit = limit,
                        cursor = cursor,
                    )
                }
                .getOrThrow()
                .toProductCardPage()
        page.copy(
            items =
                page.items.map { card ->
                    card.copy(cover = card.cover?.copy(cacheVersion = generation))
                },
        )
    }

    override suspend fun getProductDetail(
        productId: String,
        limit: Int,
        cursor: String?,
    ): Result<ProductDetail> = capture {
        if (!CatalogFilterValidator.isValidUuid(productId)) {
            throw CatalogFailure(
                code = "NOT_FOUND",
                status = 404,
                validationError = CatalogValidationError.INVALID_PRODUCT_ID,
            )
        }
        CatalogFilterValidator.validatePagination(limit, cursor)?.let(::invalid)
        val generation = cacheGeneration.get()
        val detail =
            sessionAccess
                .execute { authorization ->
                    apiService.getProductDetail(
                        authorization = authorization,
                        productId = productId,
                        limit = limit,
                        cursor = cursor,
                    )
                }
                .getOrThrow()
                .toProductDetail(productId)
        detail.copy(photos = detail.photos.map { it.copy(cacheVersion = generation) })
    }

    override suspend fun getPhotoLinks(
        slot: PhotoSlot,
        forceRefresh: Boolean,
    ): Result<PhotoLinks> = capture {
        if (!CatalogFilterValidator.isValidUuid(slot.productId)) {
            invalid(CatalogValidationError.INVALID_PRODUCT_ID)
        }
        if (!CatalogFilterValidator.isValidSmallId(slot.colorId)) {
            invalid(CatalogValidationError.INVALID_FILTER_ID)
        }
        photoLinkCache
            .getOrFetch(slot, forceRefresh) {
                capture {
                    sessionAccess
                        .execute { authorization ->
                            apiService.getPhotoLinks(
                                authorization = authorization,
                                productId = slot.productId,
                                colorId = slot.colorId,
                                side = slot.side.contractValue,
                            )
                        }
                        .getOrThrow()
                        .toPhotoLinks(requireHttps = requireHttpsLinks)
                }
            }
            .getOrThrow()
    }

    override fun clearSessionCaches() {
        synchronized(referencesLock) {
            cacheGeneration.incrementAndGet()
            cachedReferences = null
        }
        photoLinkCache.clear()
        clearImageCache()
    }

    private fun invalid(error: CatalogValidationError): Nothing =
        throw CatalogFailure("VALIDATION_ERROR", validationError = error)

    private suspend fun <T> capture(block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(mapCatalogError(error))
            }
        }
}
