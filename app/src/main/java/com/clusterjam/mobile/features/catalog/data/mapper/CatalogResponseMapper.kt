package com.clusterjam.mobile.features.catalog.data.mapper

import com.clusterjam.mobile.core.network.IsoInstantParser
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogCardDto
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogColorDto
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogPageCardDto
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogPageVariantDto
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogPhotoLinksDto
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogPhotoRefDto
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogProductDetailDto
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogReferencesDto
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogSizeDto
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogTypeDto
import com.clusterjam.mobile.features.catalog.data.remote.dto.CatalogVariantDto
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFailure
import com.clusterjam.mobile.features.catalog.domain.model.CatalogPage
import com.clusterjam.mobile.features.catalog.domain.model.CatalogReferences
import com.clusterjam.mobile.features.catalog.domain.model.GarmentColor
import com.clusterjam.mobile.features.catalog.domain.model.GarmentSize
import com.clusterjam.mobile.features.catalog.domain.model.GarmentType
import com.clusterjam.mobile.features.catalog.domain.model.PhotoLinks
import com.clusterjam.mobile.features.catalog.domain.model.PhotoReference
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSide
import com.clusterjam.mobile.features.catalog.domain.model.ProductCard
import com.clusterjam.mobile.features.catalog.domain.model.ProductDetail
import com.clusterjam.mobile.features.catalog.domain.model.ProductVariant
import com.clusterjam.mobile.features.catalog.domain.validation.CatalogFilterValidator
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import retrofit2.Response

private val HEX_COLOR_REGEX = Regex("^#[0-9A-Fa-f]{6}$")

internal fun Response<CatalogReferencesDto>.toCatalogReferences(): CatalogReferences {
    val body = requireOkBody()
    val types = body.types?.map { it?.toDomain() ?: invalidResponse() } ?: invalidResponse()
    val sizes =
        body.sizes?.map { it?.toDomain() ?: invalidResponse() }?.sortedBy { it.order }
            ?: invalidResponse()
    val colors = body.colors?.map { it?.toDomain() ?: invalidResponse() } ?: invalidResponse()
    return CatalogReferences(types = types, sizes = sizes, colors = colors)
}

internal fun Response<CatalogPageCardDto>.toProductCardPage(): CatalogPage<ProductCard> {
    val body = requireOkBody()
    val items = body.items?.map { it?.toDomain() ?: invalidResponse() } ?: invalidResponse()
    val nextCursor = body.nextCursor?.takeIf { it.isNotBlank() }
    return CatalogPage(items = items, nextCursor = nextCursor)
}

internal fun Response<CatalogProductDetailDto>.toProductDetail(
    expectedProductId: String,
): ProductDetail {
    val body = requireOkBody()
    val id =
        body.id?.takeIf {
            CatalogFilterValidator.isValidUuid(it) &&
                it.equals(expectedProductId, ignoreCase = true)
        } ?: invalidResponse()
    val typeId = body.typeId?.takeIf(CatalogFilterValidator::isValidSmallId) ?: invalidResponse()
    val name = body.name?.trim()?.takeIf { it.isNotEmpty() } ?: invalidResponse()
    val description = body.description?.takeIf { it.isNotBlank() }
    val variants = body.variants?.toDomain(id) ?: invalidResponse()
    val photos = body.photos?.map { it?.toDomain(id) ?: invalidResponse() } ?: invalidResponse()
    return ProductDetail(
        id = id,
        typeId = typeId,
        name = name,
        description = description,
        variants = variants,
        photos = photos,
    )
}

internal fun Response<CatalogPhotoLinksDto>.toPhotoLinks(
    requireHttps: Boolean = true,
): PhotoLinks {
    val body = requireOkBody()
    val imageUrl = validateSignedUrl(body.imageUrl, requireHttps)
    val thumbnailUrl = validateSignedUrl(body.thumbnailUrl, requireHttps)
    val expiresAtMillis = IsoInstantParser.parseEpochMillis(body.expiresAt) ?: invalidResponse()
    return PhotoLinks(
        imageUrl = imageUrl,
        thumbnailUrl = thumbnailUrl,
        expiresAtMillis = expiresAtMillis,
    )
}

private fun CatalogTypeDto.toDomain(): GarmentType {
    val validId = id?.takeIf(CatalogFilterValidator::isValidSmallId) ?: invalidResponse()
    val validName = name?.trim()?.takeIf { it.isNotEmpty() } ?: invalidResponse()
    return GarmentType(id = validId, name = validName)
}

private fun CatalogSizeDto.toDomain(): GarmentSize {
    val validId = id?.takeIf(CatalogFilterValidator::isValidSmallId) ?: invalidResponse()
    val validCode = code?.trim()?.takeIf { it.isNotEmpty() } ?: invalidResponse()
    val validOrder = order?.takeIf { it >= 0 } ?: invalidResponse()
    return GarmentSize(id = validId, code = validCode, order = validOrder)
}

private fun CatalogColorDto.toDomain(): GarmentColor {
    val validId = id?.takeIf(CatalogFilterValidator::isValidSmallId) ?: invalidResponse()
    val validName = name?.trim()?.takeIf { it.isNotEmpty() } ?: invalidResponse()
    val validHex =
        hex?.trim()?.uppercase(java.util.Locale.ROOT)?.takeIf { HEX_COLOR_REGEX.matches(it) }
            ?: invalidResponse()
    return GarmentColor(id = validId, name = validName, hex = validHex)
}

private fun CatalogCardDto.toDomain(): ProductCard {
    val validId = id?.takeIf(CatalogFilterValidator::isValidUuid) ?: invalidResponse()
    val validTypeId = typeId?.takeIf(CatalogFilterValidator::isValidSmallId) ?: invalidResponse()
    val validName = name?.trim()?.takeIf { it.isNotEmpty() } ?: invalidResponse()
    val validPrice = basePriceFromCents?.takeIf { it >= 0L } ?: invalidResponse()
    val validCurrency = currency?.trim()?.takeIf { it.isNotEmpty() } ?: invalidResponse()
    val validAvailable = available ?: invalidResponse()
    val validCover = cover?.toDomain(validId)
    return ProductCard(
        id = validId,
        typeId = validTypeId,
        name = validName,
        basePriceFromCents = validPrice,
        currency = validCurrency,
        available = validAvailable,
        cover = validCover,
    )
}

private fun CatalogPageVariantDto.toDomain(productId: String): CatalogPage<ProductVariant> {
    val mapped = items?.map { it?.toDomain(productId) ?: invalidResponse() } ?: invalidResponse()
    val cursor = nextCursor?.takeIf { it.isNotBlank() }
    return CatalogPage(items = mapped, nextCursor = cursor)
}

private fun CatalogVariantDto.toDomain(expectedProductId: String): ProductVariant {
    val validId = id?.takeIf(CatalogFilterValidator::isValidUuid) ?: invalidResponse()
    val validProductId =
        productId?.takeIf {
            CatalogFilterValidator.isValidUuid(it) &&
                it.equals(expectedProductId, ignoreCase = true)
        } ?: invalidResponse()
    val validSizeId = sizeId?.takeIf(CatalogFilterValidator::isValidSmallId) ?: invalidResponse()
    val validColorId = colorId?.takeIf(CatalogFilterValidator::isValidSmallId) ?: invalidResponse()
    val validSku = sku?.trim()?.takeIf { it.isNotEmpty() } ?: invalidResponse()
    val validPrice = basePriceCents?.takeIf { it >= 0L } ?: invalidResponse()
    val validCurrency = currency?.trim()?.takeIf { it.isNotEmpty() } ?: invalidResponse()
    val validQty = availableQuantity?.takeIf { it >= 0 } ?: invalidResponse()
    return ProductVariant(
        id = validId,
        productId = validProductId,
        sizeId = validSizeId,
        colorId = validColorId,
        sku = validSku,
        basePriceCents = validPrice,
        currency = validCurrency,
        availableQuantity = validQty,
    )
}

private fun CatalogPhotoRefDto.toDomain(productId: String): PhotoReference {
    val validColorId = colorId?.takeIf(CatalogFilterValidator::isValidSmallId) ?: invalidResponse()
    val validSide = PhotoSide.fromContract(side) ?: invalidResponse()
    return PhotoReference(productId = productId, colorId = validColorId, side = validSide)
}

private fun validateSignedUrl(raw: String?, requireHttps: Boolean): String {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: invalidResponse()
    val url = trimmed.toHttpUrlOrNull() ?: invalidResponse()
    val allowedSchemes = if (requireHttps) setOf("https") else setOf("https", "http")
    if (url.scheme !in allowedSchemes || url.username.isNotEmpty() || url.password.isNotEmpty()) {
        invalidResponse()
    }
    return trimmed
}

private fun <T> Response<T>.requireOkBody(): T {
    if (code() != 200) invalidResponse()
    return body() ?: invalidResponse()
}

private fun invalidResponse(): Nothing = throw CatalogFailure("INVALID_RESPONSE")
