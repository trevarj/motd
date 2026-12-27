package io.github.trevarj.motd.ui.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.attachment.AttachmentPrefs
import io.github.trevarj.motd.attachment.AttachmentPrefsImpl
import io.github.trevarj.motd.attachment.AttachmentUploaderImpl
import io.github.trevarj.motd.attachment.PasteBackendConfig
import io.github.trevarj.motd.attachment.UploadMetadataSanitizer
import io.github.trevarj.motd.audio.MediaRouteResolver
import io.github.trevarj.motd.testing.NoopConnectionManager
import io.github.trevarj.motd.ui.imageviewer.EditDocument
import io.github.trevarj.motd.ui.imageviewer.EditTool
import io.github.trevarj.motd.ui.imageviewer.EditorImage
import io.github.trevarj.motd.ui.imageviewer.EditorViewport
import io.github.trevarj.motd.ui.imageviewer.ImageEditCanvas
import io.github.trevarj.motd.ui.share.PendingShare
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp")
class ImageEditorUiTest {
    private val scale =
        object : MotionDurationScale {
            override var scaleFactor by mutableFloatStateOf(0f)
        }

    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule(effectContext = scale)

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var original: File
    private lateinit var viewModel: AttachmentViewModel
    private val shared get() = PendingShare.File(Uri.fromFile(original), "image/png")

    private class ConsentRead {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val returned = CompletableDeferred<Unit>()
    }

    private var pauseNextRead: ConsentRead? = null

    @Before
    fun prepare() {
        original = File.createTempFile("ui-edit-", ".png", context.cacheDir)
        Bitmap.createBitmap(240, 160, Bitmap.Config.ARGB_8888).also { bitmap ->
            bitmap.eraseColor(Color.BLUE)
            original.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        val prefs = AttachmentPrefsImpl(context)
        runBlocking { prefs.setConfig(PasteBackendConfig()) }
        val consentPrefs =
            object : AttachmentPrefs by prefs {
                override val config =
                    flow {
                        val paused = pauseNextRead
                        if (paused == null) {
                            emitAll(prefs.config)
                        } else {
                            pauseNextRead = null
                            val settings = prefs.config.first()
                            paused.started.complete(Unit)
                            paused.release.await()
                            try {
                                emit(settings)
                            } finally {
                                paused.returned.complete(Unit)
                            }
                        }
                    }
            }
        viewModel =
            AttachmentViewModel(
                consentPrefs,
                AttachmentUploaderImpl(context, NoopConnectionManager(), MediaRouteResolver { null }, UploadMetadataSanitizer(context), prefs),
            )
    }

    @After
    fun cleanup() {
        viewModel.viewModelScope.cancel()
        original.delete()
    }

    @Composable
    private fun Review(large: Boolean = false) {
        MotdTheme(dynamicColor = false) {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, if (large) 1.7f else 1f),
                LocalLayoutDirection provides if (large) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                AttachmentSheets(
                    open = true,
                    currentDraft = "keep this draft",
                    networkId = null,
                    sojuFileHostUrl = null,
                    sharedFile = shared,
                    onDismiss = { error("Review must not dismiss the attachment") },
                    onInsertUrl = { error("Review must not send a link") },
                    onReplaceDraft = { error("Review must not replace the draft") },
                    onOpenNetworkSettings = {},
                    viewModel = viewModel,
                    prepareUploadCompletion = { error("A superseded confirmation must not authorize an upload") },
                )
            }
        }
    }

    private fun await(tag: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun enterEditor() {
        await("attachment_edit_image")
        compose.onNodeWithTag("attachment_edit_image").performScrollTo().performClick()
        await("image_edit_canvas")
        compose.onNodeWithTag("attachment_upload").assertDoesNotExist()
    }

    @Test
    fun grabbingACropRefitFreezesItsPixelMappingUntilExplicitFit() {
        scale.scaleFactor = 1f
        val image = EditorImage(Bitmap.createBitmap(240, 160, Bitmap.Config.ARGB_8888))
        val doc = EditDocument(image.frame)
        val crop = IntRect(60, 40, 180, 120)
        val dragHalfSize = Offset(48f, 24f)
        lateinit var viewport: EditorViewport
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val scope = rememberCoroutineScope()
                viewport = remember { EditorViewport(scope) }
                ImageEditCanvas(image, viewport, doc, null, "Editor", Modifier.size(272.dp, 192.dp))
            }
        }
        val canvas = compose.onNodeWithTag("image_edit_canvas")
        canvas.assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            doc.choose(EditTool.CROP)
            doc.crop = crop
            doc.applyCrop()
            viewport.reframe(doc.page.frame, 16f)
            doc.choose(EditTool.COVER)
        }
        compose.mainClock.advanceTimeBy(48)

        fun grab() {
            canvas.performTouchInput {
                down(center - dragHalfSize)
                moveTo(center + dragHalfSize)
            }
        }
        grab()
        compose.mainClock.advanceTimeBy(400)
        canvas.performTouchInput { up() }
        compose.mainClock.advanceTimeByFrame()
        val grabbed = compose.runOnIdle { checkNotNull(doc.region).bounds }
        // Neither the old 1:1 pose nor the 2:1 target. Releasing a mark
        // and undoing it must not finish the interrupted animation.
        assertTrue(grabbed.width in 50..94)
        compose.runOnIdle { doc.undo() }
        compose.mainClock.advanceTimeByFrame()
        // Adding and lifting a second finger cancels the mark, not the pose.
        canvas.performTouchInput {
            down(0, center - Offset(30f, 0f))
            down(1, center + Offset(30f, 0f))
            up(1)
            up(0)
        }
        compose.runOnIdle { assertNull(doc.region) }
        grab()
        canvas.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(grabbed, doc.region?.bounds)
            doc.undo()
            scale.scaleFactor = 0f
        }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { viewport.fit() }
        grab()
        canvas.performTouchInput { up() }
        // The 120 × 80 crop fits the 240 × 160 inset viewport at exactly 2×.
        val cropCenter = IntOffset(crop.width / 2, crop.height / 2)
        val fittedHalfSize = (dragHalfSize / 2f).round()
        compose.runOnIdle { assertEquals(IntRect(cropCenter - fittedHalfSize, cropCenter + fittedHalfSize), doc.region?.bounds) }
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun pinchInterruptsFreehandAndAReleasedStrokeIsOneUndoStep() {
        compose.setContent { Review() }
        enterEditor()
        val canvas = compose.onNodeWithTag("image_edit_canvas")
        val before = canvas.getUnclippedBoundsInRoot()
        val review = compose.onNodeWithTag("image_edit_review")
        compose.onNodeWithTag("image_edit_more").performClick()
        compose.onNodeWithTag("image_edit_draw").performClick()
        assertEquals(before, canvas.getUnclippedBoundsInRoot())
        canvas.performTouchInput {
            down(0, center - Offset(55f, 0f))
            moveTo(0, center)
        }
        review.assertIsNotEnabled()
        canvas.performTouchInput {
            down(1, center + Offset(70f, 0f))
            moveTo(0, center - Offset(35f, 0f))
            moveTo(1, center + Offset(100f, 0f))
            up(1)
            moveTo(0, center + Offset(35f, 0f))
            up(0)
        }
        review.assertIsNotEnabled()
        canvas.performTouchInput {
            down(center - Offset(65f, 10f))
            moveTo(center + Offset(0f, 18f))
            moveTo(center + Offset(65f, -10f))
            up()
        }
        review.assertIsEnabled()
        compose.onNodeWithTag("image_edit_undo").performClick()
        review.assertIsNotEnabled()
        compose.onNodeWithTag("image_edit_more").performClick()
        compose.onNodeWithTag("image_edit_shapes").performClick()
        compose.onNodeWithTag("image_edit_arrow").performClick().assertIsSelected()
        canvas.performTouchInput {
            down(center - Offset(70f, 30f))
            moveTo(center + Offset(70f, -30f))
            cancel()
        }
        review.assertIsNotEnabled()
        canvas.performTouchInput {
            down(center - Offset(70f, 30f))
            moveTo(center + Offset(70f, -30f))
            up()
        }
        review.assertIsEnabled()
        compose.onNodeWithTag("image_edit_more").performClick()
        compose.onNodeWithTag("image_edit_blur").performClick()
        compose.onNodeWithText(context.getString(R.string.image_edit_blur_hint)).assertIsDisplayed()
        compose.onNodeWithTag("image_edit_add_blur").performClick()
        val strength = context.getString(R.string.image_edit_strength)
        compose.onNodeWithContentDescription(context.getString(R.string.image_edit_increase, strength)).performClick()
        compose.onNodeWithText("$strength 4").assertExists()
        compose.onNodeWithTag("image_edit_undo").performClick()
        compose.onNodeWithText("$strength 3").assertExists()
    }

    @Test
    fun abandoningResultThenDiscardingEditsRestoresOnlyTheStaticOriginalReview() {
        compose.setContent { Review() }
        enterEditor()
        compose.onNodeWithTag("image_edit_cover").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("image_edit_oval").performClick()
        compose.onNodeWithTag("image_edit_add_cover").performClick()
        compose.onNodeWithTag("image_edit_review").performClick()
        await("image_edit_result")
        compose.onNodeWithTag("image_edit_canvas").assertDoesNotExist()
        compose.onNodeWithTag("image_edit_back").performClick()
        compose.onNodeWithTag("image_edit_review").assertIsEnabled()
        compose.onNodeWithTag("image_edit_back").performClick()
        compose.onNodeWithTag("image_edit_discard").performClick()
        await("attachment_original")
        compose.onNodeWithTag("attachment_edited").assertDoesNotExist()
        compose.onNodeWithTag("attachment_thumbnail").performScrollTo().performClick()
        compose.onNodeWithTag("attachment_review_dialog").assertIsDisplayed()
        compose.onNodeWithTag("attachment_review_close").performClick()
        compose.onNodeWithTag("attachment_upload").assertIsEnabled()
        compose.runOnIdle { assertNull(viewModel.attempt.value) }
    }

    @Test
    @Config(qualifiers = "w340dp-h680dp")
    fun largeRtlNumericCropAndCoverStayUsableAndAcceptancePreservesChosenHost() {
        compose.setContent { Review(large = true) }
        await("attachment_change_destination")
        compose.onNodeWithTag("attachment_change_destination").performScrollTo().performClick()
        compose.onNodeWithText(AttachmentBackend.X0_AT.label).performScrollTo().performClick()
        await("attachment_upload")
        // Dispatch the real click while its sheet is attached. Hold the fresh settings
        // read in startUpload until the original request has been replaced by the edit.
        val originalConsent = ConsentRead()
        compose.runOnIdle { pauseNextRead = originalConsent }
        compose.onNodeWithTag("attachment_upload").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { originalConsent.started.isCompleted }
        enterEditor()
        compose.onNodeWithTag("image_edit_crop").performScrollTo().performClick()
        compose.onNodeWithTag("image_edit_adjust").performScrollTo().performClick()
        compose.onNodeWithTag("image_edit_options").assertIsDisplayed()
        compose
            .onNodeWithTag("image_edit_width")
            .performScrollTo()
            .assertIsDisplayed()
            .performTextReplacement("120")
        compose.onNodeWithTag("image_edit_options_apply").performClick()
        compose.onNodeWithTag("image_edit_options").assertDoesNotExist()
        compose.onNodeWithTag("image_edit_apply_crop").assertIsDisplayed().performClick()
        compose.onNodeWithTag("image_edit_cover").performScrollTo().performClick()
        compose
            .onNodeWithTag("image_edit_add_cover")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.onNodeWithTag("image_edit_rotate").performScrollTo().performClick()
        compose.onNodeWithTag("image_edit_review").assertIsDisplayed().performClick()
        await("image_edit_result")
        compose.onNodeWithText(context.getString(R.string.image_edit_dimensions, 160, 120), substring = true).assertExists()
        compose.onNodeWithText(context.getString(R.string.image_edit_cover_count, 1)).assertExists()
        compose.onNodeWithTag("image_edit_use_copy").assertIsDisplayed().performClick()
        await("attachment_edited")
        compose.runOnUiThread { originalConsent.release.complete(Unit) }
        compose.waitUntil(5_000) { originalConsent.returned.isCompleted }
        compose.onNodeWithTag("attachment_original").assertDoesNotExist()
        compose.onNodeWithTag("attachment_strip_metadata_row").assertDoesNotExist()
        compose.onNodeWithText(AttachmentBackend.X0_AT.label).assertExists()
        compose.onNodeWithText(context.getString(R.string.upload_privacy_public_title)).assertExists()
        compose.onNodeWithTag("attachment_upload").assertIsDisplayed()
        compose.runOnIdle { assertNull(viewModel.attempt.value) }
    }

    @Test
    fun restoredEditorWithoutItsInMemoryOwnerNeverReopensIncomingImageForUpload() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Review() }
        enterEditor()
        compose.onNodeWithTag("image_edit_cover").performClick()
        compose.onNodeWithTag("image_edit_add_cover").performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(context.getString(R.string.upload_content_unavailable)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("attachment_upload").assertDoesNotExist()
        compose.onNodeWithTag("attachment_thumbnail").assertDoesNotExist()
    }

    @Test
    fun onePhotoInAnAlbumKeepsBatchConsentRatherThanExposingAnEditor() {
        compose.runOnUiThread { viewModel.queueBatch(42, listOf(shared)) }
        val request = checkNotNull(viewModel.batchRequest.value)
        compose.setContent {
            MotdTheme {
                AttachmentBatchSheets(
                    request = request,
                    networkId = null,
                    sojuFileHostUrl = null,
                    viewModel = viewModel,
                    onFinished = { error("Opening an album must not send") },
                )
            }
        }
        await("attachment-batch-review")
        compose.onNodeWithText(context.getString(R.string.image_edit_batch_hint)).assertExists()
        compose.onNodeWithTag("attachment_edit_image").assertDoesNotExist()
        compose.onNodeWithTag("attachment-batch-upload").assertIsDisplayed()
    }
}
