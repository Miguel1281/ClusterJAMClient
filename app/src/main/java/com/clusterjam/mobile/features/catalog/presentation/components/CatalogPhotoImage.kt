package com.clusterjam.mobile.features.catalog.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.clusterjam.mobile.R
import com.clusterjam.mobile.features.catalog.data.cache.CatalogPhotoFetcher
import com.clusterjam.mobile.features.catalog.data.cache.CatalogPhotoRequest
import com.clusterjam.mobile.features.catalog.data.cache.catalogPhotoCacheKey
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
    val resolver by rememberUpdatedState(resolveLinks)
    val context = LocalContext.current
    val cacheKey = catalogPhotoCacheKey(slot, preferThumbnail, photo.cacheVersion)
    val request =
        remember(context, cacheKey) {
            ImageRequest.Builder(context)
                .data(
                    CatalogPhotoRequest(slot, preferThumbnail) { s, refresh ->
                        resolver(s, refresh)
                    },
                )
                .fetcherFactory(CatalogPhotoFetcher.Factory(), CatalogPhotoRequest::class.java)
                .memoryCacheKey(cacheKey)
                .apply {
                    if (!preferThumbnail) {
                        placeholderMemoryCacheKey(
                            catalogPhotoCacheKey(slot, true, photo.cacheVersion),
                        )
                    }
                }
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
        loading = {
            if (painter.state.painter != null) SubcomposeAsyncImageContent()
            else PhotoPlaceholder(Modifier.fillMaxSize(), placeholderIconSize)
        },
        error = { PhotoPlaceholder(Modifier.fillMaxSize(), placeholderIconSize) },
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
