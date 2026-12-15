package com.clusterjam.mobile.features.catalog.domain.model

data class GarmentType(val id: Int, val name: String)

data class GarmentSize(val id: Int, val code: String, val order: Int)

data class GarmentColor(val id: Int, val name: String, val hex: String)

data class CatalogReferences(
    val types: List<GarmentType> = emptyList(),
    val sizes: List<GarmentSize> = emptyList(),
    val colors: List<GarmentColor> = emptyList(),
) {
    fun typeName(typeId: Int): String? = types.find { it.id == typeId }?.name

    fun sizeById(sizeId: Int): GarmentSize? = sizes.find { it.id == sizeId }

    fun colorById(colorId: Int): GarmentColor? = colors.find { it.id == colorId }
}

enum class PhotoSide(val contractValue: String) {
    FRONT("FRONT"),
    BACK("BACK");

    companion object {
        fun fromContract(value: String?): PhotoSide? = entries.find { it.contractValue == value }
    }
}

data class PhotoSlot(val productId: String, val colorId: Int, val side: PhotoSide)

data class PhotoReference(
    val productId: String,
    val colorId: Int,
    val side: PhotoSide,
    val cacheVersion: Long = 0,
) {
    fun toSlot(): PhotoSlot = PhotoSlot(productId, colorId, side)
}

data class PhotoLinks(
    val imageUrl: String,
    val thumbnailUrl: String,
    val expiresAtMillis: Long,
)

data class CatalogFilter(
    val name: String? = null,
    val typeId: Int? = null,
    val sizeId: Int? = null,
    val colorId: Int? = null,
    val minPriceCents: Long? = null,
    val maxPriceCents: Long? = null,
) {
    val isEmpty: Boolean
        get() =
            name.isNullOrBlank() &&
                typeId == null &&
                sizeId == null &&
                colorId == null &&
                minPriceCents == null &&
                maxPriceCents == null

    val activeAdvancedFilterCount: Int
        get() =
            listOf(
                    sizeId != null,
                    colorId != null,
                    minPriceCents != null || maxPriceCents != null,
                )
                .count { it }
}

data class CatalogPage<T>(
    val items: List<T>,
    val nextCursor: String? = null,
) {
    val hasMore: Boolean
        get() = !nextCursor.isNullOrBlank()
}

data class ProductCard(
    val id: String,
    val typeId: Int,
    val name: String,
    val basePriceFromCents: Long,
    val currency: String,
    val available: Boolean,
    val cover: PhotoReference?,
)

data class ProductVariant(
    val id: String,
    val productId: String,
    val sizeId: Int,
    val colorId: Int,
    val sku: String,
    val basePriceCents: Long,
    val currency: String,
    val availableQuantity: Int,
) {
    val isAvailable: Boolean
        get() = availableQuantity > 0
}

data class ProductDetail(
    val id: String,
    val typeId: Int,
    val name: String,
    val description: String?,
    val variants: CatalogPage<ProductVariant>,
    val photos: List<PhotoReference>,
)
