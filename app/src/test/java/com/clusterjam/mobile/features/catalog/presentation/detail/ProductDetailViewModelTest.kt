package com.clusterjam.mobile.features.catalog.presentation.detail

import com.clusterjam.mobile.features.auth.domain.model.AppRole
import com.clusterjam.mobile.features.auth.domain.model.AuthFailure
import com.clusterjam.mobile.features.auth.domain.model.SessionState
import com.clusterjam.mobile.features.auth.domain.model.VerifiedIdentity
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFailure
import com.clusterjam.mobile.features.catalog.domain.model.CatalogFilter
import com.clusterjam.mobile.features.catalog.domain.model.CatalogPage
import com.clusterjam.mobile.features.catalog.domain.model.CatalogReferences
import com.clusterjam.mobile.features.catalog.domain.model.GarmentColor
import com.clusterjam.mobile.features.catalog.domain.model.GarmentSize
import com.clusterjam.mobile.features.catalog.domain.model.GarmentType
import com.clusterjam.mobile.features.catalog.domain.model.PhotoLinks
import com.clusterjam.mobile.features.catalog.domain.model.PhotoReference
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSide
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot
import com.clusterjam.mobile.features.catalog.domain.model.ProductCard
import com.clusterjam.mobile.features.catalog.domain.model.ProductDetail
import com.clusterjam.mobile.features.catalog.domain.model.ProductVariant
import com.clusterjam.mobile.features.catalog.domain.repository.CatalogRepository
import com.clusterjam.mobile.testutils.FakeAuthRepository
import com.clusterjam.mobile.testutils.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProductDetailViewModelTest {
    @get:Rule val mainDispatcher = MainDispatcherRule()

    private val customer = VerifiedIdentity("client-1", "client@example.com", AppRole.CLIENT)
    private val productId = "11111111-1111-4111-8111-111111111111"

    @Test
    fun loadPreselectsFirstInStockColorAndSizeInOrder() = runTest {
        val viewModel = ProductDetailViewModel(FakeCatalogRepository(), authenticatedAuth())

        viewModel.load(productId)
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(ProductDetailStatus.CONTENT, state.status)
        assertEquals("Manga corta", state.typeName)
        assertEquals(1, state.selectedColorId)
        assertEquals(2, state.selectedSizeId) // Size S (1) is out of stock; M (2) has stock
        assertEquals(PhotoSide.FRONT, state.selectedSide)
        assertEquals("SKU-NEG-M", state.selectedVariant?.sku)
        assertEquals(listOf("S", "M", "L"), state.sizeOptions.map { it.code })
    }

    @Test
    fun selectingColorUpdatesVariantPriceGalleryAndFallsBackToAvailableSize() = runTest {
        val viewModel = ProductDetailViewModel(FakeCatalogRepository(), authenticatedAuth())
        viewModel.load(productId)
        runCurrent()

        // Color 2 only has size L (3) and BACK photo
        viewModel.selectColor(2)

        val state = viewModel.uiState.value
        assertEquals(2, state.selectedColorId)
        assertEquals(3, state.selectedSizeId)
        assertEquals(PhotoSide.BACK, state.selectedSide)
        assertEquals(25_000L, state.selectedVariant?.basePriceCents)
        assertEquals("SKU-BLA-L", state.selectedVariant?.sku)
    }

    @Test
    fun loadMoreVariantsMergesVariantsAndDeduplicatesPhotos() = runTest {
        val repo = FakeCatalogRepository()
        val viewModel = ProductDetailViewModel(repo, authenticatedAuth())
        viewModel.load(productId)
        runCurrent()
        assertEquals("next-variants", viewModel.uiState.value.nextVariantsCursor)

        repo.detailAction = { _, _, cursor ->
            assertEquals("next-variants", cursor)
            Result.success(
                ProductDetail(
                    id = productId,
                    typeId = 1,
                    name = "Playera Clásica",
                    description = "Algodón 100%",
                    variants =
                        CatalogPage(
                            items =
                                listOf(
                                    ProductVariant(
                                        id = "v4",
                                        productId = productId,
                                        sizeId = 1,
                                        colorId = 2,
                                        sku = "SKU-BLA-S",
                                        basePriceCents = 25_000L,
                                        currency = "MXN",
                                        availableQuantity = 4,
                                    ),
                                ),
                            nextCursor = null,
                        ),
                    photos =
                        listOf(
                            PhotoReference(productId, 2, PhotoSide.BACK), // Duplicate
                            PhotoReference(productId, 2, PhotoSide.FRONT), // New
                        ),
                ),
            )
        }

        viewModel.loadMoreVariants()
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(4, state.variants.size)
        assertEquals(4, state.photos.size)
        assertNull(state.nextVariantsCursor)
    }

    @Test
    fun notFoundFailureTransitionsToNotFoundState() = runTest {
        val repo =
            FakeCatalogRepository().apply {
                detailAction = { _, _, _ ->
                    Result.failure(CatalogFailure("NOT_FOUND", status = 404))
                }
            }
        val viewModel = ProductDetailViewModel(repo, authenticatedAuth())

        viewModel.load(productId)
        runCurrent()

        assertEquals(ProductDetailStatus.NOT_FOUND, viewModel.uiState.value.status)
    }

    @Test
    fun sessionVerificationPreservesSelectedVariantAndGallery() = runTest {
        val auth = authenticatedAuth()
        val repo = FakeCatalogRepository()
        val viewModel = ProductDetailViewModel(repo, auth)
        viewModel.load(productId)
        viewModel.selectColor(2)
        val before = viewModel.uiState.value
        auth.states.value = SessionState.Checking
        assertEquals(before, viewModel.uiState.value)
        auth.states.value = SessionState.RecoverableError(AuthFailure("NETWORK_ERROR"))
        assertEquals(before, viewModel.uiState.value)
        auth.states.value = SessionState.Authenticated(customer)
        repo.detailAction = { _, _, _ -> error("The loaded product must be reused") }
        viewModel.load(productId)
        assertEquals(before, viewModel.uiState.value)
        auth.states.value = SessionState.Authenticated(customer.copy(userId = "other"))
        assertEquals(ProductDetailUiState(), viewModel.uiState.value)
    }

    @Test
    fun interruptedProductLoadCanResumeAfterVerification() = runTest {
        val auth = authenticatedAuth()
        val repo = FakeCatalogRepository()
        val originalAction = repo.detailAction
        val pending = CompletableDeferred<Unit>()
        repo.detailAction = { id, limit, cursor ->
            pending.await()
            originalAction(id, limit, cursor)
        }
        val viewModel = ProductDetailViewModel(repo, auth)
        viewModel.load(productId)
        assertEquals(ProductDetailStatus.LOADING, viewModel.uiState.value.status)
        auth.states.value = SessionState.Checking
        assertEquals(ProductDetailStatus.IDLE, viewModel.uiState.value.status)
        repo.detailAction = originalAction
        auth.states.value = SessionState.Authenticated(customer)
        viewModel.load(productId)
        assertEquals(ProductDetailStatus.CONTENT, viewModel.uiState.value.status)
    }

    private fun authenticatedAuth() =
        FakeAuthRepository().apply { states.value = SessionState.Authenticated(customer) }

    private inner class FakeCatalogRepository : CatalogRepository {
        var detailAction: suspend (String, Int, String?) -> Result<ProductDetail> = { _, _, _ ->
            Result.success(
                ProductDetail(
                    id = productId,
                    typeId = 1,
                    name = "Playera Clásica",
                    description = "Algodón 100%",
                    variants =
                        CatalogPage(
                            items =
                                listOf(
                                    ProductVariant(
                                        id = "v1",
                                        productId = productId,
                                        sizeId = 1,
                                        colorId = 1,
                                        sku = "SKU-NEG-S",
                                        basePriceCents = 22_000L,
                                        currency = "MXN",
                                        availableQuantity = 0,
                                    ),
                                    ProductVariant(
                                        id = "v2",
                                        productId = productId,
                                        sizeId = 2,
                                        colorId = 1,
                                        sku = "SKU-NEG-M",
                                        basePriceCents = 22_000L,
                                        currency = "MXN",
                                        availableQuantity = 7,
                                    ),
                                    ProductVariant(
                                        id = "v3",
                                        productId = productId,
                                        sizeId = 3,
                                        colorId = 2,
                                        sku = "SKU-BLA-L",
                                        basePriceCents = 25_000L,
                                        currency = "MXN",
                                        availableQuantity = 3,
                                    ),
                                ),
                            nextCursor = "next-variants",
                        ),
                    photos =
                        listOf(
                            PhotoReference(productId, 1, PhotoSide.FRONT),
                            PhotoReference(productId, 1, PhotoSide.BACK),
                            PhotoReference(productId, 2, PhotoSide.BACK),
                        ),
                ),
            )
        }

        override suspend fun getReferences(forceRefresh: Boolean): Result<CatalogReferences> =
            Result.success(
                CatalogReferences(
                    types = listOf(GarmentType(1, "Manga corta")),
                    sizes =
                        listOf(
                            GarmentSize(1, "S", 10),
                            GarmentSize(2, "M", 20),
                            GarmentSize(3, "L", 30),
                        ),
                    colors =
                        listOf(
                            GarmentColor(1, "Negro", "#000000"),
                            GarmentColor(2, "Blanco", "#FFFFFF"),
                        ),
                ),
            )

        override suspend fun getProducts(
            filter: CatalogFilter,
            limit: Int,
            cursor: String?,
        ): Result<CatalogPage<ProductCard>> = Result.success(CatalogPage(emptyList()))

        override suspend fun getProductDetail(
            productId: String,
            limit: Int,
            cursor: String?,
        ): Result<ProductDetail> = detailAction(productId, limit, cursor)

        override suspend fun getPhotoLinks(
            slot: PhotoSlot,
            forceRefresh: Boolean,
        ): Result<PhotoLinks> = Result.failure(CatalogFailure("NOT_FOUND", status = 404))

        override fun clearSessionCaches() = Unit
    }
}
