package com.clusterjam.mobile.features.personalization.data

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.media.ExifInterface
import androidx.core.net.toUri
import com.clusterjam.mobile.features.personalization.domain.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidPersonalizationImageReader(private val resolver: ContentResolver) :
    PersonalizationImageReader {
    override suspend fun read(uri: String): Result<UploadImage> =
        withContext(Dispatchers.IO) {
            try {
                val content = uri.toUri()
                require(content.scheme == "content")
                val bytes =
                    resolver.openInputStream(content)?.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            require(output.size() + count <= 10_000_000)
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    } ?: throw IllegalArgumentException()
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                require(
                    bounds.outMimeType in setOf("image/png", "image/jpeg") &&
                        bounds.outWidth in 1..8192 &&
                        bounds.outHeight in 1..8192 &&
                        bounds.outWidth.toLong() * bounds.outHeight <= 16_000_000L,
                )
                val swapped =
                    try {
                        val orientation =
                            ExifInterface(ByteArrayInputStream(bytes))
                                .getAttributeInt(
                                    ExifInterface.TAG_ORIENTATION,
                                    ExifInterface.ORIENTATION_NORMAL,
                                )
                        orientation in
                            setOf(
                                ExifInterface.ORIENTATION_ROTATE_90,
                                ExifInterface.ORIENTATION_ROTATE_270,
                                ExifInterface.ORIENTATION_TRANSPOSE,
                                ExifInterface.ORIENTATION_TRANSVERSE,
                            )
                    } catch (_: Exception) {
                        false
                    }
                val orientedWidth = if (swapped) bounds.outHeight else bounds.outWidth
                val orientedHeight = if (swapped) bounds.outWidth else bounds.outHeight
                Result.success(
                    UploadImage(bytes, bounds.outMimeType, orientedWidth, orientedHeight),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                Result.failure(PersonalizationFailure(PersonalizationFailureReason.INVALID_IMAGE))
            }
        }
}
