package com.clusterjam.mobile.features.catalog.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.SubcomposeAsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.catalog.domain.model.PhotoLinks
import com.clusterjam.mobile.features.catalog.domain.model.PhotoReference
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot

@Composable
fun CatalogPhotoImage(
    photo: PhotoReference?,
    imageLoader: ImageLoader?,
    resolveLinks: suspend (PhotoSlot, Boolean) -> Result<PhotoLinks>,
    preferThumbnail: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    placeholderIconSize: Dp = 56.dp,
    contentScale: ContentScale = ContentScale.Crop,
) {
    if (photo == null || imageLoader == null) {
        PhotoPlaceholder(modifier = modifier, iconSize = placeholderIconSize)
        return
    }

    val slot = remember(photo) { photo.toSlot() }
    var retryAttempt by remember(slot) { mutableIntStateOf(0) }
    var resolvedUrl by remember(slot) { mutableStateOf<String?>(null) }
    var loadFailed by remember(slot) { mutableStateOf(false) }

    LaunchedEffect(slot, retryAttempt) {
        loadFailed = false
        val result = resolveLinks(slot, retryAttempt > 0)
        val links = result.getOrNull()
        if (links != null) {
            resolvedUrl = if (preferThumbnail) links.thumbnailUrl else links.imageUrl
        } else {
            resolvedUrl = null
            loadFailed = true
        }
    }

    val url = resolvedUrl
    if (url == null || loadFailed) {
        PhotoPlaceholder(modifier = modifier, iconSize = placeholderIconSize)
        return
    }

    val context = LocalContext.current
    val variantKey = if (preferThumbnail) "thumb" else "full"
    val cacheKey =
        "catalog:${slot.productId}:${slot.colorId}:${slot.side.contractValue}:$variantKey"
    val request =
        remember(context, url, cacheKey) {
            ImageRequest.Builder(context)
                .data(url)
                .memoryCacheKey(cacheKey)
                .diskCachePolicy(CachePolicy.DISABLED)
                .crossfade(false)
                .build()
        }

    SubcomposeAsyncImage(
        model = request,
        imageLoader = imageLoader,
        contentDescription = contentDescription,
        contentScale = contentScale,
        modifier = modifier,
        loading = { PhotoPlaceholder(Modifier.fillMaxSize(), placeholderIconSize) },
        error = { PhotoPlaceholder(Modifier.fillMaxSize(), placeholderIconSize) },
        onError = {
            if (retryAttempt == 0) {
                retryAttempt = 1
            } else {
                loadFailed = true
            }
        },
    )
}

@Composable
private fun PhotoPlaceholder(modifier: Modifier, iconSize: Dp) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Icon(
            painterResource(R.drawable.ic_tshirt),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(iconSize),
        )
    }
}
