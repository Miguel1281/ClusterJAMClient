package com.clusterjam.mobile.features.catalog.data.remote.dto

data class CatalogTypeDto(
    val id: Int? = null,
    val name: String? = null,
)

data class CatalogSizeDto(
    val id: Int? = null,
    val code: String? = null,
    val order: Int? = null,
)

data class CatalogColorDto(
    val id: Int? = null,
    val name: String? = null,
    val hex: String? = null,
)

data class CatalogReferencesDto(
    val types: List<CatalogTypeDto?>? = null,
    val sizes: List<CatalogSizeDto?>? = null,
    val colors: List<CatalogColorDto?>? = null,
)

data class CatalogPhotoRefDto(
    val colorId: Int? = null,
    val side: String? = null,
    val linksPath: String? = null,
)

data class CatalogCardDto(
    val id: String? = null,
    val typeId: Int? = null,
    val name: String? = null,
    val basePriceFromCents: Long? = null,
    val currency: String? = null,
    val available: Boolean? = null,
    val cover: CatalogPhotoRefDto? = null,
)

data class CatalogPageCardDto(
    val items: List<CatalogCardDto?>? = null,
    val nextCursor: String? = null,
)

data class CatalogVariantDto(
    val id: String? = null,
    val productId: String? = null,
    val sizeId: Int? = null,
    val colorId: Int? = null,
    val sku: String? = null,
    val basePriceCents: Long? = null,
    val currency: String? = null,
    val availableQuantity: Int? = null,
)

data class CatalogPageVariantDto(
    val items: List<CatalogVariantDto?>? = null,
    val nextCursor: String? = null,
)

data class CatalogProductDetailDto(
    val id: String? = null,
    val typeId: Int? = null,
    val name: String? = null,
    val description: String? = null,
    val variants: CatalogPageVariantDto? = null,
    val photos: List<CatalogPhotoRefDto?>? = null,
)

data class CatalogPhotoLinksDto(
    val imageUrl: String? = null,
    val thumbnailUrl: String? = null,
    val expiresAt: String? = null,
)
