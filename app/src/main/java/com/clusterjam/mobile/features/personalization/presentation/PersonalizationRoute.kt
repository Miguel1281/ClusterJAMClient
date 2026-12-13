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
    BackHandler(onBack = ::back)
    PersonalizationScreen(
        state,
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
            transformCommit = model::updateSelectedTransform,
            reportGeometry = model::reportImageGeometry,
            print = model::choosePrint,
            morePrints = model::loadMorePrints,
            upload = onPickPhoto,
            remove = model::removeSelection,
            save = model::save,
            copy = model::copyDesign,
            analyze = model::analyze,
            previews = model::checkPreviews,
            addToCart =
                if (onAddToCart != null) {
                    { variantId, designId, quantity ->
                        if (!cartAdding) {
                            cartAdding = true
                            cartFeedbackRes = null
                            cartFeedbackIsError = false
                            scope.launch {
                                val result = onAddToCart(variantId, designId, quantity)
                                cartAdding = false
                                result.fold(
                                    onSuccess = {
                                        model.close()
                                        onOpenCart?.invoke()
                                    },
                                    onFailure = { error ->
                                        val reason =
                                            (error
                                                    as?
                                                    com.clusterjam.mobile.features.orders.domain.OrdersFailure)
                                                ?.reason
                                        cartFeedbackIsError = true
                                        cartFeedbackRes =
                                            when (reason) {
                                                com.clusterjam.mobile.features.orders.domain
                                                    .OrdersFailureReason
                                                    .CONFLICT -> R.string.design_cart_duplicate
                                                com.clusterjam.mobile.features.orders.domain
                                                    .OrdersFailureReason
                                                    .DESIGN_NOT_READY ->
                                                    R.string.design_cart_not_ready
                                                com.clusterjam.mobile.features.orders.domain
                                                    .OrdersFailureReason
                                                    .NETWORK -> R.string.orders_error_network
                                                else -> R.string.orders_error_unavailable
                                            }
                                    },
                                )
                            }
                        }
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
            model::resolvePreview,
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
