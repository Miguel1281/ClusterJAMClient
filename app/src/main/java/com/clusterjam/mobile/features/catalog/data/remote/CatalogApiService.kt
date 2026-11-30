package com.clusterjam.mobile.features.catalog.data.remote

import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogPageCardDto
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogPhotoLinksDto
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogProductDetailDto
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogReferencesDto
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Query

/** Buyer-only Catalog API contract. Admin and internal routes are intentionally excluded. */
interface CatalogApiService {
    @GET("api/v1/catalog/references")
    fun getReferences(
        @Header("Authorization") authorization: String,
    ): Call<CatalogReferencesDto>

    @GET("api/v1/products")
    fun searchProducts(
        @Header("Authorization") authorization: String,
        @Query("name") name: String? = null,
        @Query("typeId") typeId: Int? = null,
        @Query("sizeId") sizeId: Int? = null,
        @Query("colorId") colorId: Int? = null,
        @Query("minPriceCents") minPriceCents: Long? = null,
        @Query("maxPriceCents") maxPriceCents: Long? = null,
        @Query("limit") limit: Int = 20,
        @Query("cursor") cursor: String? = null,
    ): Call<CatalogPageCardDto>

    @GET("api/v1/products/{productId}")
    fun getProductDetail(
        @Header("Authorization") authorization: String,
        @Path("productId") productId: String,
        @Query("limit") limit: Int = 100,
        @Query("cursor") cursor: String? = null,
    ): Call<CatalogProductDetailDto>

    @GET("api/v1/products/{productId}/colors/{colorId}/photos/{side}/links")
    fun getPhotoLinks(
        @Header("Authorization") authorization: String,
        @Path("productId") productId: String,
        @Path("colorId") colorId: Int,
        @Path("side") side: String,
    ): Call<CatalogPhotoLinksDto>
}
