package com.clusterjam.mobile.features.orders.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clusterjam.mobile.features.auth.domain.model.SessionState
import com.clusterjam.mobile.features.auth.domain.repository.AuthRepository
import com.clusterjam.mobile.features.orders.domain.*
import com.clusterjam.mobile.features.personalization.domain.*
import com.clusterjam.mobile.features.profile.domain.model.CustomerAddress
import com.clusterjam.mobile.features.profile.domain.repository.ProfileRepository
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CartViewModel(
    private val ordersRepository: OrdersRepository,
    private val personalizationRepository: PersonalizationRepository,
    private val profileRepository: ProfileRepository,
    private val auth: AuthRepository,
    private val savedState: SavedStateHandle = SavedStateHandle(),
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {
    private val _uiState = MutableStateFlow(CartUiState())
    val uiState = _uiState.asStateFlow()

    private var owner: String? = savedState[KEY_OWNER] ?: currentOwner()
    private var checkoutQuoteId: String? = savedState[KEY_CHECKOUT_QUOTE_ID]
    private var checkoutIdempotencyKey: String? = savedState[KEY_CHECKOUT_IDEMPOTENCY_KEY]
    private var visible = false
    private var generation = 0L
    private var readJob: Job? = null
    private var writeJob: Job? = null
    private var addressesJob: Job? = null
    private var thumbnailLoader = GarmentPreviewLoader(personalizationRepository)
    private val cartVisible = MutableStateFlow(false)
    private val quoteRefresh = MutableStateFlow(0L)

    private data class QuoteRequest(
        val owner: String,
        val cartId: String,
        val cartVersion: Int,
        val etag: String,
        val mode: DeliveryMode,
        val address: CustomerAddress?,
        val refresh: Long,
        val epoch: Long,
    )

    init {
        viewModelScope.launch {
            combine(_uiState, cartVisible, quoteRefresh) { state, shown, refresh ->
                    if (shown) quoteRequest(state, refresh) else null
                }
                .distinctUntilChanged()
                .collectLatest { request ->
                    if (request != null && !_uiState.value.quoteMatchesSelection(nowMillis())) {
                        calculateQuote(request)
                    }
                }
        }
        viewModelScope.launch {
            auth.sessionState.collect { session ->
                when (session) {
                    is SessionState.Authenticated -> {
                        val next = currentOwner()
                        if (owner != null && owner != next) resetState()
                        owner = next
                        persistCheckoutKey()
                        if (visible) refresh()
                    }
                    SessionState.Unauthenticated,
                    is SessionState.AccessDenied -> {
                        resetState()
                        owner = null
                    }
                    else -> {
                        generation++
                        readJob?.cancel()
                        addressesJob?.cancel()
                        _uiState.value = CartUiState()
                    }
                }
            }
        }
    }

    fun onVisible() {
        visible = true
        cartVisible.value = true
        val verified = currentOwner() ?: return
        if (owner != null && owner != verified) resetState()
        owner = verified
        refresh()
    }

    fun preloadIfNeeded(enabled: Boolean = true) {
        if (!enabled || visible || _uiState.value.cart != null || _uiState.value.loading) return
        refresh()
    }

    fun onHidden() {
        visible = false
        cartVisible.value = false
        readJob?.cancel()
        addressesJob?.cancel()
    }

    fun refresh() {
        val verified = currentOwner() ?: return
        if (writeJob?.isActive == true) return
        owner = verified
        readJob?.cancel()
        val epoch = ++generation
        _uiState.update {
            it.copy(loading = it.cart == null, busy = it.cart != null, error = null)
        }
        readJob = viewModelScope.launch {
            val result = ordersRepository.openCart()
            if (!isCurrent(epoch, verified)) return@launch
            result.fold(
                onSuccess = { cart ->
                    val currentQuote = _uiState.value.quote
                    val keepQuote =
                        currentQuote != null &&
                            currentQuote.cartId == cart.cartId &&
                            currentQuote.cartVersion == cart.version &&
                            currentQuote.state == QuoteState.VIGENTE &&
                            currentQuote.expiresAtMillis > nowMillis()
                    if (!keepQuote) clearCheckoutKey()
                    _uiState.update {
                        it.copy(
                            loading = false,
                            busy = false,
                            cart = cart,
                            quote = if (keepQuote) currentQuote else null,
                            error = null,
                        )
                    }
                    enrichCartItems(cart, epoch, verified)
                    if (_uiState.value.deliveryMode == DeliveryMode.ENVIO) {
                        loadAddresses()
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(loading = false, busy = false, error = failureReason(error))
                    }
                },
            )
        }
    }

    suspend fun addDesignToCart(
        variantId: String,
        designId: String,
        quantity: Int,
        designRevisionHint: String? = null,
        reuseExisting: Boolean = false,
    ): Result<CartSnapshot> {
        val verified =
            currentOwner() ?: return Result.failure(OrdersFailure(OrdersFailureReason.SESSION))
        if (owner != null && owner != verified) resetState()
        owner = verified
        val safeQuantity = quantity.coerceIn(1, MAX_ITEM_QUANTITY)
        val epoch = ++generation
        readJob?.cancel()
        _uiState.update { it.copy(busy = true, error = null, notice = null) }
        return try {
            val cart =
                _uiState.value.cart?.takeIf { !reuseExisting && it.state == CartState.ACTIVE }
                    ?: ordersRepository.openCart().getOrThrow()
            val initialDesign = personalizationRepository.design(designId).getOrNull()?.design
            val revision =
                resolveDesignRevision(designId)
                    ?: normalizeDesignRevision(designRevisionHint)
                    ?: throw OrdersFailure(OrdersFailureReason.DESIGN_NOT_READY)
            suspend fun putDesign(
                target: CartSnapshot,
                designRevision: String,
            ): Result<CartSnapshot> {
                val existing =
                    target.items.find {
                        reuseExisting && it.variantId == variantId && it.designId == designId
                    }
                if (existing?.quantity == safeQuantity) return Result.success(target)
                return if (existing == null) {
                    ordersRepository.addCartItem(
                        target.cartId,
                        target.etag,
                        variantId,
                        designId,
                        safeQuantity,
                        designRevision,
                    )
                } else {
                    ordersRepository.updateCartItem(
                        target.cartId,
                        existing.itemId,
                        target.etag,
                        variantId,
                        designId,
                        safeQuantity,
                        designRevision,
                    )
                }
            }
            var attempt = putDesign(cart, revision)
            var readinessRetries = 0
            var staleRetries = 0
            while (attempt.isFailure) {
                val error = attempt.exceptionOrNull()!!
                when ((error as? OrdersFailure)?.reason) {
                    OrdersFailureReason.DESIGN_NOT_READY -> {
                        if (readinessRetries++ >= 10) throw error
                        delay(2_000L)
                    }
                    OrdersFailureReason.STALE_VERSION -> {
                        if (staleRetries++ >= 2) throw error
                    }
                    else -> throw error
                }
                if (!isCurrent(epoch, verified)) throw CancellationException("Cart owner changed")
                val fresh = personalizationRepository.design(designId).getOrThrow()
                if (
                    initialDesign == null ||
                        fresh.design.ownerId != verified ||
                        fresh.design.variantId != initialDesign.variantId ||
                        fresh.design.templateId != initialDesign.templateId ||
                        !equivalentSelections(fresh.design.applications, initialDesign.applications)
                ) {
                    throw OrdersFailure(OrdersFailureReason.DESIGN_NOT_READY)
                }
                val freshCart = ordersRepository.openCart().getOrThrow()
                attempt = putDesign(freshCart, normalizeDesignRevision(fresh.etag) ?: throw error)
            }
            val updated = attempt.getOrThrow()
            if (isCurrent(epoch, verified)) {
                clearCheckoutKey()
                _uiState.update {
                    it.copy(
                        loading = false,
                        busy = false,
                        cart = updated,
                        quote = null,
                        error = null,
                        notice = CartNotice.ITEM_ADDED,
                    )
                }
                enrichCartItems(updated, epoch, verified)
            }
            Result.success(updated)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val reason = failureReason(error)
            if (isCurrent(epoch, verified)) {
                _uiState.update { it.copy(loading = false, busy = false, error = reason) }
            }
            Result.failure(OrdersFailure(reason))
        }
    }

    fun updateItemQuantity(itemId: String, newQuantity: Int) {
        if (newQuantity <= 0) {
            removeItem(itemId)
            return
        }
        val cart = _uiState.value.cart ?: return
        val item = cart.items.find { it.itemId == itemId } ?: return
        val verified = currentOwner() ?: return
        if (_uiState.value.busy || _uiState.value.checkingOut) return
        val clamped = newQuantity.coerceIn(1, MAX_ITEM_QUANTITY)
        if (clamped == item.quantity) return
        val epoch = ++generation
        readJob?.cancel()
        _uiState.update { it.copy(busy = true, error = null, notice = null) }
        writeJob = viewModelScope.launch {
            try {
                val cachedRevision = _uiState.value.itemVisuals[item.designId]?.designRevision
                val revision =
                    normalizeDesignRevision(cachedRevision)
                        ?: resolveDesignRevision(item.designId)
                        ?: throw OrdersFailure(OrdersFailureReason.DESIGN_NOT_READY)
                val updated =
                    ordersRepository
                        .updateCartItem(
                            cartId = cart.cartId,
                            itemId = item.itemId,
                            ifMatch = cart.etag,
                            variantId = item.variantId,
                            designId = item.designId,
                            quantity = clamped,
                            designRevision = revision,
                        )
                        .getOrThrow()
                if (!isCurrent(epoch, verified)) return@launch
                clearCheckoutKey()
                _uiState.update {
                    it.copy(
                        busy = false,
                        cart = updated,
                        quote = null,
                        error = null,
                        notice = CartNotice.ITEM_UPDATED,
                    )
                }
                enrichCartItems(updated, epoch, verified)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                handleCartMutationFailure(error, epoch, verified)
            }
        }
    }

    fun removeItem(itemId: String) {
        val cart = _uiState.value.cart ?: return
        val verified = currentOwner() ?: return
        if (_uiState.value.busy || _uiState.value.checkingOut) return
        val epoch = ++generation
        readJob?.cancel()
        _uiState.update { it.copy(busy = true, error = null, notice = null) }
        writeJob = viewModelScope.launch {
            try {
                val updated =
                    ordersRepository.removeCartItem(cart.cartId, itemId, cart.etag).getOrThrow()
                if (!isCurrent(epoch, verified)) return@launch
                clearCheckoutKey()
                _uiState.update {
                    it.copy(
                        busy = false,
                        cart = updated,
                        quote = null,
                        error = null,
                        notice = CartNotice.ITEM_REMOVED,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                handleCartMutationFailure(error, epoch, verified)
            }
        }
    }

    fun selectDeliveryMode(mode: DeliveryMode) {
        if (_uiState.value.busy || _uiState.value.checkingOut) return
        if (_uiState.value.deliveryMode == mode) return
        clearCheckoutKey()
        _uiState.update {
            it.copy(
                deliveryMode = mode,
                quote = null,
                error = null,
                notice = null,
            )
        }
        if (mode == DeliveryMode.ENVIO) {
            loadAddresses()
        }
    }

    fun selectAddress(addressId: String) {
        if (_uiState.value.busy || _uiState.value.checkingOut) return
        if (_uiState.value.selectedAddressId == addressId) return
        clearCheckoutKey()
        _uiState.update {
            it.copy(
                selectedAddressId = addressId,
                quote = null,
                error = null,
                notice = null,
            )
        }
    }

    fun loadAddresses() {
        val verified = currentOwner() ?: return
        addressesJob?.cancel()
        val epoch = generation
        if (_uiState.value.deliveryMode == DeliveryMode.ENVIO) clearCheckoutKey()
        _uiState.update {
            it.copy(
                loadingAddresses = true,
                addressesError = false,
                quote = if (it.deliveryMode == DeliveryMode.ENVIO) null else it.quote,
            )
        }
        addressesJob = viewModelScope.launch {
            val result = profileRepository.getMyAddresses()
            if (!isCurrent(epoch, verified)) return@launch
            result.fold(
                onSuccess = { snapshot ->
                    val items = snapshot.items
                    val currentSelected = _uiState.value.selectedAddressId
                    val nextSelected =
                        currentSelected?.takeIf { id -> items.any { it.id == id } }
                            ?: items
                                .firstOrNull {
                                    it.fields.isDefault &&
                                        isSupportedMexicoShippingAddress(
                                            it.fields.country,
                                            it.fields.postalCode,
                                        )
                                }
                                ?.id
                            ?: items
                                .firstOrNull {
                                    isSupportedMexicoShippingAddress(
                                        it.fields.country,
                                        it.fields.postalCode,
                                    )
                                }
                                ?.id
                            ?: items.firstOrNull()?.id
                    _uiState.update {
                        it.copy(
                            loadingAddresses = false,
                            addresses = items,
                            selectedAddressId = nextSelected,
                            addressesError = false,
                        )
                    }
                },
                onFailure = {
                    _uiState.update {
                        it.copy(loadingAddresses = false, addressesError = true)
                    }
                },
            )
        }
    }

    fun requestQuote() {
        if (!_uiState.value.canRequestQuote || !visible) return
        clearCheckoutKey()
        _uiState.update { it.copy(quote = null, error = null) }
        quoteRefresh.value++
    }

    private fun quoteRequest(state: CartUiState, refresh: Long): QuoteRequest? {
        val verified = currentOwner() ?: return null
        val cart = state.cart ?: return null
        if (owner != verified || !state.quoteInputReady) return null
        return QuoteRequest(
            verified,
            cart.cartId,
            cart.version,
            cart.etag,
            state.deliveryMode,
            if (state.deliveryMode == DeliveryMode.ENVIO) state.selectedAddress else null,
            refresh,
            generation,
        )
    }

    private suspend fun calculateQuote(request: QuoteRequest) {
        val epoch = generation
        fun currentRequest() =
            visible &&
                isCurrent(epoch, request.owner) &&
                quoteRequest(_uiState.value, quoteRefresh.value) == request
        clearCheckoutKey()
        _uiState.update { it.copy(quoting = true, quote = null) }
        try {
            // Coalesce rapid delivery/address changes before contacting the server.
            delay(350L)
            if (!currentRequest()) return
            val quote =
                ordersRepository
                    .createQuote(
                        cartId = request.cartId,
                        ifMatch = request.etag,
                        deliveryMode = request.mode,
                        addressId = request.address?.id,
                    )
                    .getOrThrow()
            if (!currentRequest()) return
            prepareCheckoutKeyForQuote(quote.quoteId)
            _uiState.update {
                it.copy(
                    quoting = false,
                    quote = quote,
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val reason = failureReason(error)
            if (!currentRequest()) return
            _uiState.update { it.copy(quoting = false, error = reason) }
            if (reason == OrdersFailureReason.STALE_VERSION) {
                refreshAfterStaleCart(epoch, request.owner)
            }
        } finally {
            // collectLatest awaits cancellation before starting the next calculation.
            _uiState.update { it.copy(quoting = false) }
        }
    }

    fun confirmCheckout() {
        val state = _uiState.value
        val quote = state.quote ?: return
        val verified = currentOwner() ?: return
        if (!state.canConfirmCheckout(nowMillis())) {
            if (quote.expiresAtMillis <= nowMillis()) {
                clearCheckoutKey()
                _uiState.update { it.copy(quote = null, notice = CartNotice.QUOTE_EXPIRED) }
                requestQuote()
            }
            return
        }
        val key = ensureCheckoutKeyForQuote(quote.quoteId)
        val epoch = ++generation
        readJob?.cancel()
        _uiState.update { it.copy(checkingOut = true, error = null, notice = null) }
        writeJob = viewModelScope.launch {
            try {
                val receipt = ordersRepository.checkout(quote.quoteId, key).getOrThrow()
                if (!isCurrent(epoch, verified)) return@launch
                clearCheckoutKey()
                _uiState.update {
                    it.copy(
                        checkingOut = false,
                        cart = null,
                        quote = null,
                        itemVisuals = emptyMap(),
                        error = null,
                        notice = null,
                        completedCheckout = receipt,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val reason = failureReason(error)
                if (!isCurrent(epoch, verified)) return@launch
                val invalidateQuote =
                    reason in
                        setOf(
                            OrdersFailureReason.QUOTE_UNAVAILABLE,
                            OrdersFailureReason.QUOTE_CHANGED,
                            OrdersFailureReason.SHIPPING_ADDRESS_CHANGED,
                            OrdersFailureReason.DESIGN_NOT_READY,
                        )
                if (invalidateQuote) clearCheckoutKey()
                _uiState.update {
                    it.copy(
                        checkingOut = false,
                        quote = if (invalidateQuote) null else it.quote,
                        error = reason,
                    )
                }
                if (reason == OrdersFailureReason.SHIPPING_ADDRESS_CHANGED) {
                    loadAddresses()
                }
            }
        }
    }

    fun consumeCompletedCheckout() {
        _uiState.update { it.copy(completedCheckout = null) }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(error = null, notice = null) }
    }

    suspend fun resolveArtwork(selection: DesignSelection): Result<SignedDesignImage> {
        val verified = owner
        if (verified == null || currentOwner() != verified) {
            return Result.failure(PersonalizationFailure(PersonalizationFailureReason.SESSION))
        }
        val result = thumbnailLoader.artwork(selection)
        return if (owner == verified && currentOwner() == verified) result
        else Result.failure(PersonalizationFailure(PersonalizationFailureReason.SESSION))
    }

    private suspend fun resolveDesignRevision(designId: String): String? =
        personalizationRepository.design(designId).getOrNull()?.etag?.let(::normalizeDesignRevision)

    private suspend fun enrichCartItems(cart: CartSnapshot, epoch: Long, verified: String) {
        if (cart.items.isEmpty()) return
        val existing = _uiState.value.itemVisuals
        val missingIds =
            cart.items
                .map { it.designId }
                .distinct()
                .filter { id ->
                    val current = existing[id]
                    current == null ||
                        current.designRevision == null ||
                        current.garmentPreview == null
                }
        if (missingIds.isEmpty()) return
        val loader = thumbnailLoader
        val fetched = coroutineScope {
            missingIds
                .map { id ->
                    async {
                        val doc = personalizationRepository.design(id).getOrNull()
                        if (
                            doc != null &&
                                doc.design.ownerId == verified &&
                                isCurrent(epoch, verified)
                        ) {
                            id to
                                CartItemVisual(
                                    designId = id,
                                    designVersion = doc.design.version,
                                    garmentPreview =
                                        loader
                                            .load(verified, doc.design, readDetails = false)
                                            .getOrNull(),
                                    designRevision = normalizeDesignRevision(doc.etag),
                                )
                        } else {
                            null
                        }
                    }
                }
                .awaitAll()
                .filterNotNull()
                .toMap()
        }
        if (fetched.isEmpty() || !isCurrent(epoch, verified)) return
        _uiState.update { it.copy(itemVisuals = it.itemVisuals + fetched) }
    }

    private suspend fun handleCartMutationFailure(
        error: Exception,
        epoch: Long,
        verified: String,
    ) {
        val reason = failureReason(error)
        if (!isCurrent(epoch, verified)) return
        _uiState.update { it.copy(busy = false, error = reason) }
        if (reason == OrdersFailureReason.STALE_VERSION) {
            refreshAfterStaleCart(epoch, verified)
        }
    }

    private suspend fun refreshAfterStaleCart(epoch: Long, verified: String) {
        val fresh = ordersRepository.openCart().getOrNull() ?: return
        if (!isCurrent(epoch, verified)) return
        clearCheckoutKey()
        _uiState.update {
            it.copy(
                cart = fresh,
                quote = null,
                notice = CartNotice.CART_REFRESHED,
            )
        }
        enrichCartItems(fresh, epoch, verified)
    }

    private fun prepareCheckoutKeyForQuote(quoteId: String) {
        checkoutQuoteId = quoteId
        checkoutIdempotencyKey = UUID.randomUUID().toString()
        persistCheckoutKey()
    }

    private fun ensureCheckoutKeyForQuote(quoteId: String): String {
        val existing = checkoutIdempotencyKey?.takeIf {
            checkoutQuoteId == quoteId && isValidOrderUuid(it)
        }
        if (existing != null) return existing
        val created = UUID.randomUUID().toString()
        checkoutQuoteId = quoteId
        checkoutIdempotencyKey = created
        persistCheckoutKey()
        return created
    }

    private fun clearCheckoutKey() {
        checkoutQuoteId = null
        checkoutIdempotencyKey = null
        savedState.remove<Any>(KEY_CHECKOUT_QUOTE_ID)
        savedState.remove<Any>(KEY_CHECKOUT_IDEMPOTENCY_KEY)
    }

    private fun persistCheckoutKey() {
        savedState[KEY_OWNER] = owner
        savedState[KEY_CHECKOUT_QUOTE_ID] = checkoutQuoteId
        savedState[KEY_CHECKOUT_IDEMPOTENCY_KEY] = checkoutIdempotencyKey
    }

    private fun resetState() {
        generation++
        thumbnailLoader = GarmentPreviewLoader(personalizationRepository)
        readJob?.cancel()
        writeJob?.cancel()
        addressesJob?.cancel()
        clearCheckoutKey()
        savedState.remove<Any>(KEY_OWNER)
        _uiState.value = CartUiState()
    }

    private fun failureReason(error: Throwable): OrdersFailureReason =
        (error as? OrdersFailure)?.reason ?: OrdersFailureReason.UNAVAILABLE

    private fun currentOwner(): String? =
        (auth.sessionState.value as? SessionState.Authenticated)?.identity?.userId?.lowercase()

    private fun isCurrent(epoch: Long, verified: String): Boolean =
        generation == epoch && owner == verified && currentOwner() == verified

    companion object {
        private const val MAX_ITEM_QUANTITY = 99
        private const val KEY_OWNER = "orders.cart.owner"
        private const val KEY_CHECKOUT_QUOTE_ID = "orders.cart.checkoutQuoteId"
        private const val KEY_CHECKOUT_IDEMPOTENCY_KEY = "orders.cart.checkoutKey"
    }
}
