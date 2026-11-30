package com.clusterjam.mobile.features.catalog.presentation.detail

import com.clusterjam.mobile.features.auth.presentation.AuthMessage
import com.clusterjam.mobile.features.catalog.domain.model.CatalogReferences
import com.clusterjam.mobile.features.catalog.domain.model.PhotoReference
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSide
import com.clusterjam.mobile.features.catalog.domain.model.ProductVariant

enum class ProductDetailStatus {
    IDLE,
    LOADING,
    CONTENT,
    NOT_FOUND,
    ERROR,
}

data class ColorOption(
    val colorId: Int,
    val name: String?,
    val hex: String?,
    val hasStock: Boolean,
)

data class SizeOption(
    val sizeId: Int,
    val code: String?,
    val order: Int,
    val availableForColor: Boolean,
    val inStockForColor: Boolean,
)

data class ProductDetailUiState(
    val productId: String = "",
    val status: ProductDetailStatus = ProductDetailStatus.IDLE,
    val productName: String = "",
    val typeName: String? = null,
    val description: String? = null,
    val references: CatalogReferences = CatalogReferences(),
    val variants: List<ProductVariant> = emptyList(),
    val photos: List<PhotoReference> = emptyList(),
    val nextVariantsCursor: String? = null,
    val selectedColorId: Int? = null,
    val selectedSizeId: Int? = null,
    val selectedSide: PhotoSide = PhotoSide.FRONT,
    val isLoadingMoreVariants: Boolean = false,
    val error: AuthMessage? = null,
    val loadMoreError: AuthMessage? = null,
) {
    val hasMoreVariants: Boolean
        get() = !nextVariantsCursor.isNullOrBlank()

    val selectedVariant: ProductVariant?
        get() = variants.find { it.colorId == selectedColorId && it.sizeId == selectedSizeId }

    val minPriceCents: Long?
        get() = variants.minOfOrNull { it.basePriceCents }

    val currency: String
        get() = selectedVariant?.currency ?: variants.firstOrNull()?.currency ?: "MXN"

    val colorOptions: List<ColorOption>
        get() {
            val presentIds = variants.map { it.colorId }.distinct()
            val refOrder = references.colors.withIndex().associate { it.value.id to it.index }
            return presentIds
                .sortedWith(compareBy({ refOrder[it] ?: Int.MAX_VALUE }, { it }))
                .map { colorId ->
                    val ref = references.colorById(colorId)
                    ColorOption(
                        colorId = colorId,
                        name = ref?.name,
                        hex = ref?.hex,
                        hasStock = variants.any { it.colorId == colorId && it.isAvailable },
                    )
                }
        }

    val sizeOptions: List<SizeOption>
        get() {
            val presentIds = variants.map { it.sizeId }.distinct()
            return presentIds
                .map { sizeId ->
                    val ref = references.sizeById(sizeId)
                    val matchingVariant = variants.find {
                        it.colorId == selectedColorId && it.sizeId == sizeId
                    }
                    SizeOption(
                        sizeId = sizeId,
                        code = ref?.code,
                        order = ref?.order ?: Int.MAX_VALUE,
                        availableForColor = matchingVariant != null,
                        inStockForColor = matchingVariant?.isAvailable == true,
                    )
                }
                .sortedWith(compareBy({ it.order }, { it.sizeId }))
        }

    val selectedColorOption: ColorOption?
        get() = colorOptions.find { it.colorId == selectedColorId }

    val photosForSelectedColor: List<PhotoReference>
        get() = photos.filter { it.colorId == selectedColorId }

    val activePhoto: PhotoReference?
        get() =
            photosForSelectedColor.find { it.side == selectedSide }
                ?: photosForSelectedColor.firstOrNull()

    val hasFrontPhoto: Boolean
        get() = photosForSelectedColor.any { it.side == PhotoSide.FRONT }

    val hasBackPhoto: Boolean
        get() = photosForSelectedColor.any { it.side == PhotoSide.BACK }
}
