package com.clusterjam.mobile

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil.ImageLoader
import coil.request.CachePolicy
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.features.personalization.data.AndroidPersonalizationImageReader
import com.clusterjam.mobile.features.personalization.domain.*
import com.clusterjam.mobile.features.personalization.presentation.*
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PersonalizationPresentationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val size = ZoneSize("size", "SMALL", 140.0, 180.0)
    private val medium =
        size.copy(id = "medium", label = "MEDIUM", widthMm = 180.0, heightMm = 230.0)
    private val zone =
        PrintZone(
            "chest",
            "PECHO",
            DesignSide.FRONT,
            150.0,
            170.0,
            200.0,
            260.0,
            listOf(size, medium),
        )
    private val back = zone.copy(id = "back", code = "ESPALDA", side = DesignSide.BACK)
    private val template =
        DesignTemplate(
            "template",
            "product",
            1,
            1,
            true,
            Dimensions(500.0, 650.0),
            Dimensions(500.0, 650.0),
            listOf(zone, back),
        )
    private val print = PrintArtwork("print", "JAM original", "version", "thumbnail")
    private val application = DesignSelection("chest", "size", printVersionId = "version")
    private val document =
        SavedDesign(
            "11111111-1111-4111-8111-111111111111",
            "owner",
            "variant",
            "template",
            DesignStatus.BORRADOR,
            3,
            listOf(application),
            "preview-front",
            "preview-back",
        )

    private fun images(): DesignImages {
        val bitmap = Bitmap.createBitmap(500, 650, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.rgb(192, 100, 63)
        canvas.drawCircle(250f, 200f, 142f, paint)
        paint.color = Color.rgb(226, 169, 103)
        canvas.drawCircle(190f, 150f, 80f, paint)
        paint.color = Color.rgb(33, 31, 29)
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        paint.textSize = 132f
        canvas.drawText("JAM", 250f, 455f, paint)
        paint.textSize = 30f
        canvas.drawText("MAKE IT YOURS", 250f, 510f, paint)
        val bytes =
            ByteArrayOutputStream()
                .apply { bitmap.compress(Bitmap.CompressFormat.PNG, 100, this) }
                .toByteArray()
        bitmap.recycle()
        val client =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    check(chain.request().header("Authorization") == null)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(bytes.toResponseBody("image/png".toMediaType()))
                        .build()
                }
                .build()
        val loader =
            ImageLoader.Builder(compose.activity)
                .okHttpClient(client)
                .diskCachePolicy(CachePolicy.DISABLED)
                .build()
        fun signed(id: String) =
            Result.success(
                SignedDesignImage(
                    id,
                    "https://images.example.com/$id",
                    System.currentTimeMillis() + 600_000,
                ),
            )
        return DesignImages(
            loader,
            { signed(it.fileId ?: "version") },
            { signed(it.thumbnailId) },
            { _, _, id -> signed(id) },
        )
    }

    @Test
    fun editorSelectsAllowedSizeUploadsAndSavesWithoutInventingCoordinates() {
        var state by
            mutableStateOf(
                PersonalizationUiState(
                    editor = true,
                    template = template,
                    selections = listOf(application),
                    selectedZoneId = zone.id,
                    prints = listOf(print),
                    dirty = true,
                ),
            )
        var uploaded = false
        var saved = false
        val images = images()
        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    PersonalizationScreen(
                        state,
                        DesignActions(
                            size = { id ->
                                state =
                                    state.copy(
                                        selections = listOf(application.copy(zoneSizeId = id)),
                                    )
                            },
                            upload = { uploaded = true },
                            save = { saved = true },
                        ),
                        images,
                    )
                }
            }
        }
        compose.onNodeWithTag("saveDesign").assertIsEnabled().assertIsDisplayed()
        compose.waitForIdle()
        screenshot("personalization-editor")
        compose.onNodeWithTag("designEditorList").performScrollToNode(hasText("Mediano"))
        compose.onNodeWithText("Mediano").performClick()
        compose.runOnIdle { assertEquals("medium", state.selectedApplication?.zoneSizeId) }
        compose.onNodeWithTag("designEditorList").performScrollToNode(hasText("Subir mi imagen"))
        compose.onNodeWithText("Subir mi imagen").performClick()
        compose.runOnIdle { assertTrue(uploaded) }
        screenshot("personalization-artwork")
        compose.onNodeWithTag("saveDesign").performClick()
        compose.runOnIdle { assertTrue(saved) }
    }

    @Test
    fun libraryOpensOwnedDesignAndKeepsPaginationAccessible() {
        var opened: String? = null
        val images = images()
        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    PersonalizationScreen(
                        PersonalizationUiState(
                            designs =
                                listOf(
                                    document,
                                    document.copy(
                                        id = "22222222-2222-4222-8222-222222222222",
                                        status = DesignStatus.CONGELADO,
                                    ),
                                ),
                            designsCursor = "next",
                        ),
                        DesignActions(open = { opened = it }),
                        images,
                    )
                }
            }
        }
        compose.onNodeWithText("Tu colección creativa.").assertIsDisplayed()
        screenshot("personalization-library")
        compose.onAllNodesWithTag("designCard")[0].performClick()
        compose.runOnIdle { assertEquals(document.id, opened) }
        compose.onNodeWithText("Cargar más").assertIsDisplayed()
    }

    @Test
    fun compactEditorWithLargeTextKeepsSaveAndZoneControlsAccessible() {
        val images = images()
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                ClusterJAMClientTheme {
                    Surface(Modifier.requiredSize(320.dp, 568.dp)) {
                        PersonalizationScreen(
                            PersonalizationUiState(
                                editor = true,
                                template = template,
                                selections = listOf(application),
                                selectedZoneId = zone.id,
                                prints = listOf(print),
                                dirty = true,
                            ),
                            images = images,
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("saveDesign").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("designEditorList").performScrollToNode(hasText("Mediano"))
        compose.onNodeWithText("Mediano").assertIsDisplayed()
        screenshot("personalization-large-text")
    }

    @Test
    fun longPressDragSnapsToAnAllowedEmptyZone() {
        val sleeve =
            zone.copy(
                id = "sleeve",
                code = "MANGA",
                x = 30.0,
                y = 120.0,
                width = 100.0,
                height = 100.0,
                sizes = listOf(size.copy(id = "sleeve-size", widthMm = 80.0, heightMm = 80.0)),
            )
        var moved: Pair<String, String>? = null
        val images = images()
        compose.setContent {
            ClusterJAMClientTheme {
                Surface(Modifier.fillMaxSize()) {
                    PersonalizationScreen(
                        PersonalizationUiState(
                            editor = true,
                            template = template.copy(zones = listOf(zone, sleeve)),
                            selections = listOf(application),
                            selectedZoneId = zone.id,
                            dirty = true,
                        ),
                        DesignActions(move = { from, to -> moved = from to to }),
                        images,
                    )
                }
            }
        }
        compose.onNodeWithTag("designBoard").performTouchInput {
            down(Offset(width * .5f, height * (300f / 650f)))
            advanceEventTime(800)
            moveTo(Offset(width * .16f, height * (170f / 650f)), 500)
            up()
        }
        compose.runOnIdle { assertEquals("chest" to "sleeve", moved) }
    }

    @Test
    fun photoReaderPreservesTheOriginalPngAndRejectsExternalUris() = runBlocking {
        val resolver = compose.activity.contentResolver
        val bitmap = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888)
        val original =
            ByteArrayOutputStream()
                .apply { bitmap.compress(Bitmap.CompressFormat.PNG, 100, this) }
                .toByteArray()
        bitmap.recycle()
        val values =
            ContentValues().apply {
                put(
                    MediaStore.Images.Media.DISPLAY_NAME,
                    "cluster-jam-design-test-${System.nanoTime()}.png",
                )
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            }
        val uri =
            requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            resolver.openOutputStream(uri)!!.use { it.write(original) }
            val reader = AndroidPersonalizationImageReader(resolver)
            val image = reader.read(uri.toString()).getOrThrow()
            assertArrayEquals(original, image.bytes)
            assertEquals("image/png", image.mimeType)
            assertTrue(reader.read("https://external.example.com/photo.png").isFailure)
        } finally {
            resolver.delete(uri, null, null)
        }
    }

    private fun screenshot(name: String) {
        val folder =
            File(compose.activity.getExternalFilesDir(null), "personalization").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use {
            compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
