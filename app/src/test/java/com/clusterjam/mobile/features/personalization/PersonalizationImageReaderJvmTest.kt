package com.clusterjam.mobile.features.personalization

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.clusterjam.mobile.features.personalization.data.AndroidPersonalizationImageReader
import com.clusterjam.mobile.features.personalization.domain.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalizationImageReaderJvmTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val reader = AndroidPersonalizationImageReader(context.contentResolver)

    private fun png(width: Int = 32, height: Int = 24): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            bitmap.recycle()
            stream.toByteArray()
        }
    }

    private fun stream(bytes: ByteArray): String {
        val uri = Uri.parse("content://photos/private")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(bytes))
        return uri.toString()
    }

    @Test
    fun originalPngBytesArePreservedAndNotReencoded() = runBlocking {
        val bytes = png()
        val image = reader.read(stream(bytes)).getOrThrow()
        assertEquals("image/png", image.mimeType)
        assertArrayEquals(bytes, image.bytes)
        assertFalse(image.toString().contains("photos"))
    }

    @Test
    fun unsupportedAndMalformedImagesNeverBecomeUploadPayloads() = runBlocking {
        for (uri in
            listOf(
                "file:///private/image.png",
                "https://example.test/image.png",
                "invalid",
            )) assertTrue(reader.read(uri).isFailure)
        for (bytes in listOf(byteArrayOf(), "not an image".toByteArray(), png(8193, 1))) {
            val failure = reader.read(stream(bytes)).exceptionOrNull() as PersonalizationFailure
            assertEquals(PersonalizationFailureReason.INVALID_IMAGE, failure.reason)
        }
    }

    @Test
    fun oversizedStreamIsStoppedAtTheByteLimitAndClosed() = runBlocking {
        var closed = false
        var emitted = 0
        val uri = Uri.parse("content://photos/oversized")
        val input =
            object : InputStream() {
                override fun read(): Int {
                    emitted++
                    return 0
                }

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    emitted += length
                    return length
                }

                override fun close() {
                    closed = true
                }
            }
        shadowOf(context.contentResolver).registerInputStream(uri, input)
        assertTrue(reader.read(uri.toString()).isFailure)
        assertTrue(closed)
        assertTrue(emitted in 10_000_001..10_008_192)
    }
}
