package com.clusterjam.mobile.features.personalization.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader
import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.orders.domain.OrdersFailure
import com.clusterjam.mobile.features.orders.domain.OrdersFailureReason
import com.clusterjam.mobile.features.personalization.domain.PersonalizationFailure
import kotlinx.coroutines.launch

@Composable
fun PersonalizationRoute(
    model: PersonalizationViewModel,
    imageLoader: ImageLoader,
    onBack: () -> Unit,
    onCatalog: () -> Unit,
    onPickPhoto: () -> Unit,
    onAddToCart: (suspend (variantId: String, designId: String, quantity: Int) -> Result<Unit>)? =
        null,
    onOpenCart: (() -> Unit)? = null,
    onPayNow: (suspend (String, String, Int) -> Result<Unit>)? = null,
    onOpenCheckout: (() -> Unit)? = null,
) {
    val state by model.uiState.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<(() -> Unit)?>(null) }
    var cartAdding by remember { mutableStateOf(false) }
    var cartFeedbackRes by remember(state.saved?.id) { mutableStateOf<Int?>(null) }
    var cartFeedbackIsError by remember(state.saved?.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(model, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> model.onVisible()
                Lifecycle.Event.ON_STOP -> model.onHidden()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) model.onVisible()
        onDispose {
            lifecycle.removeObserver(observer)
            model.onHidden()
        }
    }
    fun guarded(action: () -> Unit) {
        if (state.dirty || state.uncertain || state.busy || cartAdding) confirm = action
        else action()
    }
    fun back() {
        if (state.editor && state.step == EditorStep.REVIEW) {
            model.backFromReview()
            return
        }
        if (state.editor && state.step == EditorStep.CHOOSE_TEMPLATE) {
            model.close()
            onBack()
            return
        }
        guarded {
            if (state.editor && state.openedFromLibrary) model.openLibrary()
            else if (model.backToTemplateChooser()) Unit
            else {
                model.close()
                onBack()
            }
        }
    }
    fun submitDesign(quantity: Int, checkout: Boolean) {
        val submit = (if (checkout) onPayNow else onAddToCart) ?: return
        if (cartAdding) return
        cartAdding = true
        cartFeedbackRes = null
        cartFeedbackIsError = false
        scope.launch {
            val result =
                try {
                    model
                        .preparePurchase()
                        .fold(
                            onSuccess = { submit(it.variantId, it.id, quantity) },
                            onFailure = { Result.failure(it) },
                        )
                } finally {
                    cartAdding = false
                }
            result.fold(
                onSuccess = {
                    model.close()
                    val destination = if (checkout) onOpenCheckout else onOpenCart
                    destination?.invoke()
                },
                onFailure = { error ->
                    if (error is PersonalizationFailure) return@fold
                    cartFeedbackIsError = true
                    cartFeedbackRes =
                        when ((error as? OrdersFailure)?.reason) {
                            OrdersFailureReason.CONFLICT -> R.string.design_cart_duplicate
                            OrdersFailureReason.DESIGN_NOT_READY -> R.string.design_cart_not_ready
                            OrdersFailureReason.NETWORK -> R.string.orders_error_network
                            else -> R.string.orders_error_unavailable
                        }
                },
            )
        }
    }
    BackHandler(onBack = ::back)
    PersonalizationScreen(
        state.copy(busy = state.busy || cartAdding),
        DesignActions(
            back = ::back,
            catalog = {
                model.close()
                onCatalog()
            },
            reload = { if (state.conflict) guarded { model.reload(true) } else model.reload() },
            open = model::openDesign,
            moreDesigns = model::loadMoreDesigns,
            template = model::selectTemplate,
            confirmTemplateSwitch = model::confirmTemplateSwitch,
            cancelTemplateSwitch = model::cancelTemplateSwitch,
            enterEditor = model::enterEditor,
            openReview = model::openReview,
            backFromReview = model::backFromReview,
            moreTemplates = model::loadMoreTemplates,
            side = model::selectSide,
            zone = model::selectZone,
            move = model::move,
            size = model::chooseSize,
            sizePreset = model::applySizePreset,
            scaleBy = model::scaleSelectedBy,
            moveBy = model::moveSelectedBy,
            rotateBy = model::rotateSelectedBy,
            center = model::centerSelected,
            print = model::choosePrint,
            morePrints = model::loadMorePrints,
            upload = onPickPhoto,
            remove = model::removeSelection,
            save = model::save,
            copy = model::copyDesign,
            analyze = model::analyze,
            addToCart =
                if (onAddToCart != null) {
                    { quantity ->
                        submitDesign(quantity, false)
                    }
                } else null,
            payNow =
                if (onPayNow != null) {
                    { quantity ->
                        submitDesign(quantity, true)
                    }
                } else null,
            openCart =
                if (onOpenCart != null) {
                    {
                        model.close()
                        onOpenCart()
                    }
                } else null,
        ),
        DesignImages(
            imageLoader,
            model::resolveArtwork,
            model::resolvePrint,
            model::loadLibraryThumbnail,
        ),
        cartAdding = cartAdding,
        cartFeedbackRes = cartFeedbackRes,
        cartFeedbackIsError = cartFeedbackIsError,
    )
    confirm?.let { action ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.design_leave_title)) },
            text = {
                Text(
                    stringResource(
                        if (state.uncertain) R.string.design_leave_uncertain
                        else R.string.design_leave_body,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirm = null
                        action()
                    },
                ) {
                    Text(stringResource(R.string.design_discard))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) {
                    Text(stringResource(R.string.design_keep_editing))
                }
            },
        )
    }
}
