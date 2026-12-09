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

@Composable
fun PersonalizationRoute(
    model: PersonalizationViewModel,
    imageLoader: ImageLoader,
    onBack: () -> Unit,
    onCatalog: () -> Unit,
    onPickPhoto: () -> Unit,
) {
    val state by model.uiState.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<(() -> Unit)?>(null) }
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
        if (state.dirty || state.uncertain || state.busy) confirm = action else action()
    }
    fun back() = guarded {
        if (state.editor) model.openLibrary()
        else {
            model.close()
            onBack()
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
            moreTemplates = model::loadMoreTemplates,
            side = model::selectSide,
            zone = model::selectZone,
            move = model::move,
            size = model::chooseSize,
            print = model::choosePrint,
            morePrints = model::loadMorePrints,
            upload = onPickPhoto,
            remove = model::removeSelection,
            save = model::save,
            copy = model::copyDesign,
            analyze = model::analyze,
            previews = model::checkPreviews,
        ),
        DesignImages(
            imageLoader,
            model::resolveArtwork,
            model::resolvePrint,
            model::resolvePreview,
        ),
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
