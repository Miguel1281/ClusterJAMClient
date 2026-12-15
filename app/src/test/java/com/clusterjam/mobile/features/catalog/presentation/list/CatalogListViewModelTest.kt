package com.clusterjam.mobile.features.catalog.presentation.list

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
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot
import com.clusterjam.mobile.features.catalog.domain.model.ProductCard
import com.clusterjam.mobile.features.catalog.domain.model.ProductDetail
import com.clusterjam.mobile.features.catalog.domain.repository.CatalogRepository
import com.clusterjam.mobile.testutils.FakeAuthRepository
import com.clusterjam.mobile.testutils.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogListViewModelTest {
    @get:Rule val mainDispatcher = MainDispatcherRule()

    private val customer = VerifiedIdentity("client-1", "client@example.com", AppRole.CLIENT)

    @Test
    fun initialLoadFetchesReferencesAndFirstPage() = runTest {
        val auth = authenticatedAuth()
        val repo = FakeCatalogRepository()
        val viewModel = CatalogListViewModel(repo, auth, searchDebounceMillis = 0L)

        viewModel.onVisible()
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(CatalogListStatus.CONTENT, state.status)
        assertEquals(1, state.references.types.size)
        assertEquals(listOf("p1"), state.items.map { it.id })
        assertEquals("cursor-1", state.nextCursor)
        assertEquals(listOf(null), repo.recordedCursors)
    }

    @Test
    fun changingFilterResetsCursorAndReloadsFirstPage() = runTest {
        val auth = authenticatedAuth()
        val repo = FakeCatalogRepository()
        val viewModel = CatalogListViewModel(repo, auth, searchDebounceMillis = 0L)
        viewModel.onVisible()
        runCurrent()

        repo.productsAction = { filter, _, cursor ->
            assertNull(cursor)
            assertEquals(1, filter.typeId)
            Result.success(CatalogPage(listOf(card("p-filtered")), nextCursor = null))
        }
        viewModel.selectType(1)
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(CatalogListStatus.CONTENT, state.status)
        assertEquals(listOf("p-filtered"), state.items.map { it.id })
        assertNull(state.nextCursor)
    }

    @Test
    fun loadNextPageAppendsItemsAndPreservesListOnPaginationError() = runTest {
        val auth = authenticatedAuth()
        val repo = FakeCatalogRepository()
        val viewModel = CatalogListViewModel(repo, auth, searchDebounceMillis = 0L)
        viewModel.onVisible()
        runCurrent()

        repo.productsAction = { _, _, cursor ->
            assertEquals("cursor-1", cursor)
            Result.success(CatalogPage(listOf(card("p2")), nextCursor = "cursor-2"))
        }
        viewModel.loadNextPage()
        runCurrent()
        assertEquals(listOf("p1", "p2"), viewModel.uiState.value.items.map { it.id })

        repo.productsAction = { _, _, _ -> Result.failure(CatalogFailure("NETWORK_ERROR")) }
        viewModel.loadNextPage()
        runCurrent()

        val state = viewModel.uiState.value
        assertEquals(listOf("p1", "p2"), state.items.map { it.id })
        assertNotNull(state.loadMoreError)
    }

    @Test
    fun logoutClearsSessionCachesImageCacheAndUiState() = runTest {
        val auth = authenticatedAuth()
        val repo = FakeCatalogRepository()
        var imageCacheCleared = 0
        val viewModel =
            CatalogListViewModel(
                repo,
                auth,
                onClearImageCache = { imageCacheCleared++ },
                searchDebounceMillis = 0L,
            )
        viewModel.onVisible()
        runCurrent()
        assertEquals(CatalogListStatus.CONTENT, viewModel.uiState.value.status)

        auth.states.value = SessionState.Unauthenticated
        runCurrent()

        assertEquals(CatalogListStatus.IDLE, viewModel.uiState.value.status)
        assertTrue(viewModel.uiState.value.items.isEmpty())
        assertTrue(repo.clearCacheCalls >= 1)
        assertTrue(imageCacheCleared >= 1)
    }

    @Test
    fun refreshInvalidatesCachedImagesAndReloadsTheFirstPage() = runTest {
        val repo = FakeCatalogRepository()
        val viewModel = CatalogListViewModel(repo, authenticatedAuth(), searchDebounceMillis = 0L)
        viewModel.onVisible()
        runCurrent()
        val previousClears = repo.clearCacheCalls
        repo.productsAction = { _, _, cursor ->
            assertNull(cursor)
            assertEquals(previousClears + 1, repo.clearCacheCalls)
            Result.success(CatalogPage(listOf(card("updated")), nextCursor = null))
        }

        viewModel.refresh()
        runCurrent()

        assertEquals(previousClears + 1, repo.clearCacheCalls)
        assertEquals(listOf("updated"), viewModel.uiState.value.items.map { it.id })
        assertNull(viewModel.uiState.value.nextCursor)
        assertFalse(viewModel.uiState.value.isRefreshing)
    }

    @Test
    fun sessionVerificationPreservesSearchFiltersResultsAndPagination() = runTest {
        val auth = authenticatedAuth()
        val repo = FakeCatalogRepository()
        val viewModel = CatalogListViewModel(repo, auth, searchDebounceMillis = 0L)
        viewModel.onVisible()
        viewModel.onSearchQueryChange("Playera")
        viewModel.selectType(1)
        val before = viewModel.uiState.value
        val requests = repo.recordedCursors.size
        val clears = repo.clearCacheCalls
        viewModel.onHidden()
        auth.states.value = SessionState.Checking
        assertEquals(before, viewModel.uiState.value)
        auth.states.value = SessionState.RecoverableError(AuthFailure("NETWORK_ERROR"))
        assertEquals(before, viewModel.uiState.value)
        auth.states.value = SessionState.Authenticated(customer)
        viewModel.onVisible()
        assertEquals(before, viewModel.uiState.value)
        assertEquals(requests, repo.recordedCursors.size)
        assertEquals(clears, repo.clearCacheCalls)
        auth.states.value = SessionState.Authenticated(customer.copy(userId = "other"))
        assertEquals("", viewModel.uiState.value.searchQuery)
        assertEquals(CatalogFilter(), viewModel.uiState.value.appliedFilter)
    }

    @Test
    fun interruptedInitialLoadCanResumeAfterVerification() = runTest {
        val auth = authenticatedAuth()
        val repo = FakeCatalogRepository()
        val pending = CompletableDeferred<CatalogPage<ProductCard>>()
        repo.productsAction = { _, _, _ -> Result.success(pending.await()) }
        val viewModel = CatalogListViewModel(repo, auth)
        viewModel.onVisible()
        assertEquals(CatalogListStatus.LOADING, viewModel.uiState.value.status)
        auth.states.value = SessionState.Checking
        assertEquals(CatalogListStatus.IDLE, viewModel.uiState.value.status)
        repo.productsAction = { _, _, _ -> Result.success(CatalogPage(listOf(card("resumed")))) }
        auth.states.value = SessionState.Authenticated(customer)
        assertEquals(CatalogListStatus.CONTENT, viewModel.uiState.value.status)
        assertEquals(listOf("resumed"), viewModel.uiState.value.items.map { it.id })
    }

    private fun authenticatedAuth() =
        FakeAuthRepository().apply { states.value = SessionState.Authenticated(customer) }

    private fun card(id: String) =
        ProductCard(
            id = id,
            typeId = 1,
            name = "Prenda $id",
            basePriceFromCents = 22_000L,
            currency = "MXN",
            available = true,
            cover = null,
        )

    private inner class FakeCatalogRepository : CatalogRepository {
        val recordedCursors = mutableListOf<String?>()
        var clearCacheCalls = 0
        var productsAction:
            suspend (CatalogFilter, Int, String?) -> Result<CatalogPage<ProductCard>> =
            { _, _, _ ->
                Result.success(CatalogPage(listOf(card("p1")), nextCursor = "cursor-1"))
            }

        override suspend fun getReferences(forceRefresh: Boolean): Result<CatalogReferences> =
            Result.success(
                CatalogReferences(
                    types = listOf(GarmentType(1, "Manga corta")),
                    sizes = listOf(GarmentSize(1, "S", 10)),
                    colors = listOf(GarmentColor(1, "Negro", "#000000")),
                ),
            )

        override suspend fun getProducts(
            filter: CatalogFilter,
            limit: Int,
            cursor: String?,
        ): Result<CatalogPage<ProductCard>> {
            recordedCursors += cursor
            return productsAction(filter, limit, cursor)
        }

        override suspend fun getProductDetail(
            productId: String,
            limit: Int,
            cursor: String?,
        ): Result<ProductDetail> = Result.failure(CatalogFailure("NOT_FOUND", status = 404))

        override suspend fun getPhotoLinks(
            slot: PhotoSlot,
            forceRefresh: Boolean,
        ): Result<PhotoLinks> = Result.failure(CatalogFailure("NOT_FOUND", status = 404))

        override fun clearSessionCaches() {
            clearCacheCalls++
        }
    }
}
