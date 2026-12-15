package com.clusterjam.mobile.features.catalog.data.cache

import android.net.Uri
import coil.ImageLoader
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options
import com.clusterjam.mobile.features.catalog.domain.model.PhotoLinks
import com.clusterjam.mobile.features.catalog.domain.model.PhotoSlot
import kotlinx.coroutines.CancellationException

/** Coil checks the bitmap cache before this fetcher requests a signed URL. */
internal class CatalogPhotoRequest(
    val slot: PhotoSlot,
    val thumbnail: Boolean,
    val resolve: suspend (PhotoSlot, Boolean) -> Result<PhotoLinks>,
)

internal fun catalogPhotoCacheKey(slot: PhotoSlot, thumbnail: Boolean, version: Long): String =
    "catalog:${slot.productId}:${slot.colorId}:${slot.side.contractValue}:" +
        "${if (thumbnail) "thumb" else "full"}:$version"

internal class CatalogPhotoFetcher(
    private val data: CatalogPhotoRequest,
    private val options: Options,
    private val loader: ImageLoader,
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        repeat(2) { attempt ->
            val links = data.resolve(data.slot, attempt > 0).getOrThrow()
            val url = if (data.thumbnail) links.thumbnailUrl else links.imageUrl
            val mapped = loader.components.map(Uri.parse(url), options)
            val delegate = checkNotNull(loader.components.newFetcher(mapped, options, loader)).first
            try {
                return delegate.fetch()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (attempt > 0) throw error
            }
        }
        error("Photo fetch attempts exhausted")
    }

    class Factory : Fetcher.Factory<CatalogPhotoRequest> {
        override fun create(data: CatalogPhotoRequest, options: Options, imageLoader: ImageLoader) =
            CatalogPhotoFetcher(data, options, imageLoader)
    }
}
