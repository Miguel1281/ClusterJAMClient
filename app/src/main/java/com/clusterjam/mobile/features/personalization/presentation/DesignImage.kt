package com.clusterjam.mobile.features.personalization.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.personalization.domain.SignedDesignImage
import kotlinx.coroutines.delay

/** Signed URLs and image bytes stay in memory. The API bearer never reaches the image host. */
@Composable
internal fun DesignImage(
    imageKey: String,
    description: String,
    loader: ImageLoader?,
    resolve: suspend () -> Result<SignedDesignImage>,
    modifier: Modifier = Modifier,
    onIntrinsicSize: ((Int, Int) -> Unit)? = null,
) {
    var link by remember(imageKey) { mutableStateOf<SignedDesignImage?>(null) }
    var unavailable by remember(imageKey) { mutableStateOf(false) }
    var retry by remember(imageKey) { mutableIntStateOf(0) }
    val resolver by rememberUpdatedState(resolve)
    val sizeCallback by rememberUpdatedState(onIntrinsicSize)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(imageKey, retry, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            link = null
            unavailable = false
            // Refresh on foreground entry and before expiration, never persist the URL.
            while (true) {
                val result = resolver()
                val signed = result.getOrNull()
                if (signed == null) {
                    unavailable = true
                    break
                }
                link = signed
                delay(
                    (signed.expiresAtMillis - System.currentTimeMillis() - 5000).coerceAtLeast(
                        1000,
                    ),
                )
            }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val signed = link
        if (signed != null && loader != null && !unavailable) {
            AsyncImage(
                model =
                    ImageRequest.Builder(LocalContext.current)
                        .data(signed.url)
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .build(),
                imageLoader = loader,
                contentDescription = description,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { result ->
                    val drawable = result.result.drawable
                    if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
                        sizeCallback?.invoke(drawable.intrinsicWidth, drawable.intrinsicHeight)
                    }
                },
                onError = { if (retry == 0) retry++ else unavailable = true },
            )
        } else
            Text(
                stringResource(
                    if (unavailable) R.string.design_image_unavailable
                    else R.string.design_image_placeholder,
                ),
            )
    }
}
