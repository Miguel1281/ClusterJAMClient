package com.clusterjam.mobile.features.catalog.domain.repository

import com.clusterjam.mobile.features.catalog.domain.model.CatalogFilter
import com.clusterjam.mobile.features.catalog.domain.model.CatalogPage
import com.clusterjam.mobile.features.catalog.domain.model.CatalogReferences
import com.clusterjam.mobile.features.catalog.domain.model.PhotoLinks
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot
import com.clusterjam.mobile.features.catalog.domain.model.ProductCard
import com.clusterjam.mobile.features.catalog.domain.model.ProductDetail

interface CatalogRepository {
    suspend fun getReferences(forceRefresh: Boolean = false): Result<CatalogReferences>

    suspend fun getProducts(
        filter: CatalogFilter = CatalogFilter(),
        limit: Int = 20,
        cursor: String? = null,
    ): Result<CatalogPage<ProductCard>>

    suspend fun getProductDetail(
        productId: String,
        limit: Int = 100,
        cursor: String? = null,
    ): Result<ProductDetail>

    suspend fun getPhotoLinks(
        slot: PhotoSlot,
        forceRefresh: Boolean = false,
    ): Result<PhotoLinks>

    fun clearSessionCaches()
}
