package io.github.trevarj.motd.ui.chat

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.attachment.AVAILABLE_ATTACHMENT_BACKENDS
import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.attachment.AttachmentPrefs
import io.github.trevarj.motd.attachment.AttachmentPrefsImpl
import io.github.trevarj.motd.attachment.AttachmentSource
import io.github.trevarj.motd.attachment.AttachmentUploadContext
import io.github.trevarj.motd.attachment.AttachmentUploader
import io.github.trevarj.motd.attachment.AttachmentUploaderImpl
import io.github.trevarj.motd.attachment.CompressedUploadVideo
import io.github.trevarj.motd.attachment.HostedImageSnapshot
import io.github.trevarj.motd.attachment.LocalUploadPreview
import io.github.trevarj.motd.attachment.MetadataNotSupportedException
import io.github.trevarj.motd.attachment.OffHostUploadException
import io.github.trevarj.motd.attachment.PasteBackendConfig
import io.github.trevarj.motd.attachment.SOJU_FILEHOST_TOKEN
import io.github.trevarj.motd.attachment.UploadMetadataSanitizer
import io.github.trevarj.motd.attachment.UploadProgress
import io.github.trevarj.motd.attachment.UploadRecord
import io.github.trevarj.motd.attachment.advertisedSojuFileHostUrl
import io.github.trevarj.motd.audio.AudioWaveform
import io.github.trevarj.motd.audio.MediaRouteResolver
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.testing.NoopConnectionManager
import io.github.trevarj.motd.ui.components.Composer
import io.github.trevarj.motd.ui.imageviewer.IMAGE_VIEWER_COPY_BUTTON_TAG
import io.github.trevarj.motd.ui.imageviewer.IMAGE_VIEWER_IMAGE_TAG
import io.github.trevarj.motd.ui.imageviewer.IMAGE_VIEWER_SAVE_BUTTON_TAG
import io.github.trevarj.motd.ui.imageviewer.ImageViewerTransformKey
import io.github.trevarj.motd.ui.settings.AttachmentSettingsViewModel
import io.github.trevarj.motd.ui.settings.UploadsSettingsContent
import io.github.trevarj.motd.ui.share.PendingShare
import io.github.trevarj.motd.ui.share.PendingShareStore
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class AttachmentConfirmationSheetUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun attachClipboardProviderForThisSandbox() {
        val authority = "${context.packageName}.camera"
        val info = requireNotNull(context.packageManager.resolveContentProvider(authority, PackageManager.GET_META_DATA))
        val provider = FileProvider()
        provider.attachInfo(context, info)
        ShadowContentResolver.registerProviderInternal(authority, provider)
    }

    private var pickerRequestCode = 0
    private val pickerRegistry =
        object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                pickerRequestCode = requestCode
            }
        }

    @Test
    fun sharedMetadataPreferenceControlsRealRequestsDespiteRememberedDestinationAndRetry() {
        val prefs = AttachmentPrefsImpl(context)
        val password = "media-test".toCharArray()
        val store = KeyStore.getInstance("PKCS12")
        javaClass.getResourceAsStream("/network-media.p12")!!.use { store.load(it, password) }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, password) }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
        val tls = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, trust.trustManagers, null) }
        val previousTls = HttpsURLConnection.getDefaultSSLSocketFactory()
        val previousVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
        val server = MockWebServer()
        server.useHttps(tls.socketFactory, false)
        HttpsURLConnection.setDefaultSSLSocketFactory(tls.socketFactory)
        HttpsURLConnection.setDefaultHostnameVerifier { _, _ -> true }
        val file =
            context.cacheDir.resolve("image-clipboard/metadata-ui-private.pdf").apply {
                parentFile!!.mkdirs()
                writeText("%PDF-1.7 /Author(private-location)")
            }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.camera", file)
        val settings = AttachmentSettingsViewModel(prefs)
        val attachments =
            AttachmentViewModel(
                prefs,
                AttachmentUploaderImpl(context, NoopConnectionManager(), MediaRouteResolver { null }, UploadMetadataSanitizer(context), prefs),
            )
        var settingsVisible by mutableStateOf(true)
        try {
            server.start()
            runBlocking {
                prefs.setConfig(PasteBackendConfig(backend = AttachmentBackend.CUSTOM_0X0, customEndpoint = server.url("/upload").toString()))
            }
            compose.setContent {
                DisposableEffect(Unit) {
                    onDispose {
                        settings.viewModelScope.cancel()
                        attachments.viewModelScope.cancel()
                    }
                }
                MotdTheme {
                    if (settingsVisible) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            UploadsSettingsContent(viewModel = settings)
                        }
                    } else {
                        AttachmentSheets(
                            open = true,
                            currentDraft = "",
                            networkId = null,
                            sojuFileHostUrl = null,
                            sharedFile = PendingShare.File(uri, "application/pdf"),
                            onDismiss = {},
                            onInsertUrl = {},
                            onReplaceDraft = {},
                            onOpenNetworkSettings = {},
                            viewModel = attachments,
                        )
                    }
                }
            }
            compose.onNodeWithText(context.getString(R.string.upload_strip_image_metadata_off_warning)).assertIsDisplayed()
            compose.onNodeWithTag("settings_upload_strip_image_metadata_row").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(context.getString(R.string.upload_strip_image_metadata_description)).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(runBlocking { prefs.config.first().stripHostedImageMetadata == true })
            compose.onNodeWithTag("settings_upload_strip_metadata_row").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(context.getString(R.string.upload_strip_metadata_off_warning)).fetchSemanticsNodes().isNotEmpty()
            }
            assertFalse(runBlocking { AttachmentPrefsImpl(context).config.first().stripMetadata })
            compose.onNodeWithText(context.getString(R.string.upload_strip_metadata_off_warning)).assertIsDisplayed()
            compose.runOnIdle { settingsVisible = false }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("attachment_strip_metadata_row").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("attachment_strip_metadata_row").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.upload_destination_change)).performScrollTo().performClick()
            compose.onNodeWithText(AttachmentBackend.CUSTOM_0X0.label).performScrollTo().performClick()
            runBlocking { prefs.updateConfig { it.copy(backend = AttachmentBackend.UGUU, stripMetadata = true) } }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(context.getString(R.string.upload_strip_metadata_description)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(AttachmentBackend.CUSTOM_0X0.label).assertIsDisplayed()
            compose.onNodeWithTag("attachment_strip_metadata_row").performScrollTo().performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(context.getString(R.string.upload_strip_metadata_off_warning)).fetchSemanticsNodes().isNotEmpty()
            }
            assertFalse(runBlocking { prefs.config.first().stripMetadata })
            assertEquals(AttachmentBackend.UGUU, runBlocking { prefs.config.first().backend })
            server.enqueue(MockResponse().setResponseCode(500).setBody("Rejected"))
            compose.onNodeWithTag("attachment_upload").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(context.getString(R.string.upload_retry)).fetchSemanticsNodes().isNotEmpty()
            }
            val request = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("/upload", request.path)
            val body = request.body.readUtf8()
            assertTrue(body.contains(file.readText()))
            assertTrue(body.contains("filename=\"${file.name}\""))
            runBlocking { prefs.updateConfig { it.copy(stripMetadata = true) } }
            compose.onNodeWithText(context.getString(R.string.upload_retry)).performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(context.getString(R.string.upload_send_original)).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(1, server.requestCount)
            server.enqueue(MockResponse().setResponseCode(500).setBody("Rejected again"))
            compose.onNodeWithText(context.getString(R.string.upload_send_original)).performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(context.getString(R.string.upload_retry)).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(
                server
                    .takeRequest(5, TimeUnit.SECONDS)!!
                    .body
                    .readUtf8()
                    .contains(file.readText()),
            )
            assertTrue(runBlocking { prefs.config.first().stripMetadata })
            compose.onNodeWithText(context.getString(R.string.upload_retry)).performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(context.getString(R.string.upload_send_original)).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(2, server.requestCount)

            val newEndpoint = server.url("/new-upload").toString()
            runBlocking { prefs.updateConfig { it.copy(customEndpoint = newEndpoint) } }
            assertEquals(newEndpoint, runBlocking { prefs.config.first().customEndpoint })
            compose.onNodeWithText(context.getString(R.string.upload_send_original)).performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText(newEndpoint).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(newEndpoint).assertIsDisplayed()
            assertEquals(2, server.requestCount)

            val uploadNode = compose.onNodeWithTag("attachment_upload").fetchSemanticsNode()
            val staleUpload = uploadNode.config[SemanticsActions.OnClick].action!!
            compose.mainClock.autoAdvance = false
            try {
                runBlocking { prefs.updateConfig { it.copy(stripMetadata = false) } }
                compose.runOnUiThread { assertTrue(staleUpload()) }
            } finally {
                compose.mainClock.autoAdvance = true
            }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(context.getString(R.string.upload_strip_metadata_off_warning)).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(2, server.requestCount)
            runBlocking { prefs.updateConfig { it.copy(stripMetadata = true) } }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(context.getString(R.string.upload_strip_metadata_description)).fetchSemanticsNodes().isNotEmpty()
            }

            compose.onNodeWithTag("attachment_upload").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(context.getString(R.string.upload_send_original)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(context.getString(R.string.upload_send_original)).assertIsDisplayed()
            assertEquals(2, server.requestCount)
            server.enqueue(MockResponse().setResponseCode(500).setBody("Rejected after renewed consent"))
            compose.onNodeWithText(context.getString(R.string.upload_send_original)).performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(context.getString(R.string.upload_retry)).fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals("/new-upload", server.takeRequest(5, TimeUnit.SECONDS)!!.path)
        } finally {
            attachments.viewModelScope.cancel()
            settings.viewModelScope.cancel()
            server.shutdown()
            HttpsURLConnection.setDefaultSSLSocketFactory(previousTls)
            HttpsURLConnection.setDefaultHostnameVerifier(previousVerifier)
            file.delete()
        }
    }

    @Test
    fun staleUploadActionRequiresConfirmationForNewEndpointStorageOrBackend() {
        val oldEndpoint = "https://old.example/upload"
        val newEndpoint = "https://new.example/upload"
        val initial = PasteBackendConfig(backend = AttachmentBackend.CUSTOM_0X0, endpoint = oldEndpoint, customEndpoint = oldEndpoint)
        val prefs = AttachmentPrefsImpl(context)
        runBlocking { prefs.setConfig(initial) }
        var uploadAttempts = 0
        showConditionalAttachments(
            currentDraft = "A text attachment",
            startWithCurrentDraft = true,
            prefs = prefs,
            uploadFailure = { IOException("Rejected") },
            onUploadAttempt = { uploadAttempts++ },
            expectedUploadBackend = AttachmentBackend.UGUU,
        )
        val upload = compose.onNodeWithTag("attachment_upload")
        compose.onNodeWithText(oldEndpoint).assertIsDisplayed()

        fun changeAndClickStaleAction(config: PasteBackendConfig) {
            val staleUpload = upload.fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
            compose.mainClock.autoAdvance = false
            try {
                runBlocking { prefs.setConfig(config) }
                assertEquals(config, runBlocking { prefs.config.first() })
                compose.runOnUiThread { assertTrue(staleUpload()) }
            } finally {
                compose.mainClock.autoAdvance = true
            }
            compose.runOnIdle { assertEquals(0, uploadAttempts) }
        }

        val newHost = initial.copy(endpoint = newEndpoint, customEndpoint = newEndpoint)
        changeAndClickStaleAction(newHost)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(newEndpoint).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(newEndpoint).assertIsDisplayed()
        val newStorage = newHost.copy(expiry = "24", secretUrl = false)
        changeAndClickStaleAction(newStorage)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Public Link").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Public Link").assertIsDisplayed()
        changeAndClickStaleAction(newStorage.copy(backend = AttachmentBackend.UGUU, endpoint = AttachmentBackend.UGUU.endpoint!!))
        compose.waitUntil(5_000) { compose.onAllNodesWithText(AttachmentBackend.UGUU.label).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(AttachmentBackend.UGUU.label).assertIsDisplayed()
        upload.assertIsEnabled().performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Rejected").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Rejected").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, uploadAttempts) }
    }

    @Test
    fun libraryRestoresSelectionQueryFilterAndScrollWithoutExposingRecentsOnNew() {
        val records =
            List(14) { index ->
                UploadRecord("https://files.example/$index", AttachmentBackend.CRAFTERBIN, "saved-$index.txt", "text/plain", favorite = index % 2 == 0)
            }
        val prefs = saveUploadRecords(records)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            val model = remember { AttachmentViewModel(prefs, batchUploader { _, _, _ -> error("Browsing must not upload") }) }
            DisposableEffect(model) { onDispose { model.viewModelScope.cancel() } }
            MotdTheme {
                AttachmentSheets(
                    open = true,
                    currentDraft = "  ",
                    networkId = null,
                    sojuFileHostUrl = null,
                    onDismiss = { error("Browsing must not dismiss the sheet") },
                    onInsertUrl = { error("Browsing must not insert a link") },
                    onReplaceDraft = { error("Browsing must not replace a draft") },
                    onOpenNetworkSettings = {},
                    viewModel = model,
                )
            }
        }
        val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        val new = compose.onNodeWithTag("attachment_source_new")
        val library = compose.onNodeWithTag("attachment_upload_library")
        val sheet = compose.onNodeWithTag("attachment_source_sheet")
        val search = compose.onNodeWithTag("attachment_upload_search")
        new.assert(tab).assertIsSelected()
        compose.onNodeWithTag("attachment_source_draft").assertIsNotEnabled()
        compose.onNodeWithTag("attachment_source_direct").assertDoesNotExist()
        search.assertDoesNotExist()
        val initialBounds = sheet.getUnclippedBoundsInRoot()
        library.assert(tab).performClick().assertIsSelected()
        search.assertIsDisplayed().assertIsNotFocused().performTextReplacement("saved-")
        showUploadControl("attachment_upload_favorites").performClick().assertIsSelected()
        val libraryBounds = sheet.getUnclippedBoundsInRoot()
        assertEquals(initialBounds.bottom - initialBounds.top, libraryBounds.bottom - libraryBounds.top)
        val anchor = records[6]
        val row = compose.onNode(uploadRow(anchor), useUnmergedTree = true)
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("attachment_recent_row").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("attachment_source_list").performScrollToKey(anchor.url)
        val top = row.assertIsDisplayed().getUnclippedBoundsInRoot().top

        new.performClick().assertIsSelected()
        compose.onNodeWithTag("attachment_recent_row").assertDoesNotExist()
        search.assertDoesNotExist()
        library.performClick()
        assertEquals(top, row.assertIsDisplayed().getUnclippedBoundsInRoot().top)
        restoration.emulateSavedInstanceStateRestore()
        library.assertIsSelected()
        compose.waitUntil(5_000) { compose.onAllNodes(uploadRow(anchor), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(top, row.assertIsDisplayed().getUnclippedBoundsInRoot().top)
        showUploadControl("attachment_upload_search")
            .assertIsNotFocused()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("saved-")))
        showUploadControl("attachment_upload_favorites").assertIsSelected()
        compose.onNode(uploadRow(records.last()), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w320dp-h480dp", fontScale = 2f)
    fun largeRtlSourcesKeepTheDirectWarningAndIndependentLibraryActionsReachable() {
        val file = UploadRecord("https://example.org/log", AttachmentBackend.X0_AT, "conversation log.txt", "text/plain", favorite = true)
        var inserted: String? = null
        awaitUploadRecords(
            showConditionalAttachments(
                directFileTransferAvailable = true,
                prefs = saveUploadRecords(listOf(file)),
                onInsertUrl = { inserted = it },
            ),
        )
        val new = showUploadControl("attachment_source_new").assertIsSelected().getUnclippedBoundsInRoot()
        val library = showUploadControl("attachment_upload_library").getUnclippedBoundsInRoot()
        assertTrue("New should lead in RTL", new.left >= library.right)
        showUploadControl("attachment_source_direct").assertIsEnabled()
        compose.onNodeWithText(context.getString(R.string.upload_source_direct_warning), useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        showUploadControl("attachment_upload_library").performClick()
        showUploadControl("attachment_upload_search").performTextReplacement("log")
        showUploadControl("attachment_upload_favorites").performClick()
        showUploadControl("attachment_recent_favorite").assertIsOn().assertHeightIsAtLeast(48.dp)
        showUploadControl("attachment_recent_more").assertHasClickAction().assertHeightIsAtLeast(48.dp)
        showUploadRow(file).performClick()
        compose.runOnIdle { assertEquals(file.url, inserted) }
    }

    @Test
    fun clearRecentsRequiresConfirmationAndPreservesFavoritesInAnActiveFilter() {
        val kept = UploadRecord("https://files.example/starred", AttachmentBackend.CRAFTERBIN, "photo.png", "image/png", deletionToken = "kept-token", favorite = true)
        val removed = UploadRecord("https://files.example/photo", AttachmentBackend.CRAFTERBIN, "photo-copy.png", "image/png", deletionToken = "removed-token")
        val hidden = UploadRecord("https://files.example/text", AttachmentBackend.X0_AT, "text.txt", "text/plain")
        val prefs = saveUploadRecords(listOf(kept, removed, hidden))
        var remoteDeletes = 0
        val model = showConditionalAttachments(prefs = prefs, onDeleteAttempt = { remoteDeletes++ })
        awaitUploadRecords(model)
        openUploadLibrary()
        showUploadControl("attachment_upload_search").performTextReplacement("  PHOTO ")
        showUploadControl("attachment_upload_favorites").performClick().assertIsSelected()
        showUploadRow(kept)
        compose.onNode(uploadRow(removed), useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("attachment_clear_history").assertDoesNotExist()
        showUploadControl("attachment_upload_more").performClick()
        compose.onNodeWithTag("attachment_clear_history").assertIsEnabled().performClick()
        compose.onNodeWithTag("attachment_clear_history_confirm").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.action_cancel)).performClick()
        compose.onNodeWithTag("attachment_clear_history_confirm").assertDoesNotExist()
        assertEquals(listOf(hidden, removed, kept), runBlocking { AttachmentPrefsImpl(context).recentUploads.first() })

        showUploadControl("attachment_upload_more").performClick()
        compose.onNodeWithTag("attachment_clear_history").performClick()
        compose.onNodeWithTag("attachment_clear_history_confirm").performClick()
        awaitUploadRecords(model) { it.singleOrNull() == kept }
        showUploadRow(kept)
        showUploadControl("attachment_upload_more").performClick()
        compose.onNodeWithTag("attachment_clear_history").assertIsNotEnabled()
        assertEquals(listOf(kept), runBlocking { AttachmentPrefsImpl(context).recentUploads.first() })
        compose.runOnIdle { assertEquals(0, remoteDeletes) }
    }

    @Test
    fun librarySearchMatchesNamesAndUrlsButNotDeletionCredentials() {
        val image =
            UploadRecord(
                url = "https://files.example/image-one",
                backend = AttachmentBackend.CUSTOM_0X0,
                displayName = "Straße.png",
                deletionToken = "private-delete-token",
                endpoint = "https://private-delete-endpoint.example/upload",
            )
        val notes = UploadRecord("https://files.example/meeting-two", AttachmentBackend.X0_AT, "notes.txt", "text/plain")
        val credentials = listOf("private-delete-token", "private-delete-endpoint")
        awaitUploadRecords(showConditionalAttachments(prefs = saveUploadRecords(listOf(image, notes))))

        openUploadLibrary()
        showUploadControl("attachment_upload_search").performTextReplacement("  STRASSE ")
        showUploadRow(image)
        compose.onNode(uploadRow(notes), useUnmergedTree = true).assertDoesNotExist()
        credentials.forEach { compose.onNodeWithText(it, substring = true).assertDoesNotExist() }

        showUploadControl("attachment_upload_search").performTextReplacement("  MEETING-TWO ")
        showUploadRow(notes)
        compose.onNode(uploadRow(image), useUnmergedTree = true).assertDoesNotExist()

        credentials.forEach { credential ->
            showUploadControl("attachment_upload_search").performTextReplacement(credential)
            showUploadControl("attachment_upload_empty").assertTextEquals(context.getString(R.string.upload_library_no_results))
            compose.onNode(uploadRow(image), useUnmergedTree = true).assertDoesNotExist()
        }
    }

    @Test
    fun selectedFavoritesFilterDropsARecordWhenUnstarredWithoutRemovingItsLink() {
        val photo = UploadRecord("https://files.example/photo", AttachmentBackend.CRAFTERBIN, "photo.png", "image/png")
        val notes = UploadRecord("https://files.example/text", AttachmentBackend.X0_AT, "notes.txt", "text/plain")
        val prefs = saveUploadRecords(listOf(photo, notes))
        awaitUploadRecords(showConditionalAttachments(prefs = prefs))
        openUploadLibrary()
        showUploadRow(photo)

        val photoLabel = context.getString(R.string.upload_library_favorite, photo.displayName)
        val star = hasTestTag("attachment_recent_favorite") and hasContentDescription(photoLabel)
        compose
            .onNode(star)
            .assertHasClickAction()
            .assertIsOff()
            .performClick()
        val checked = star and isOn()
        compose.waitUntil(5_000) {
            compose.onAllNodes(checked, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        showUploadControl("attachment_upload_favorites").performClick().assertIsSelected()
        showUploadRow(photo)
        compose.onNode(uploadRow(notes), useUnmergedTree = true).assertDoesNotExist()

        compose.onNode(star, useUnmergedTree = true).assertIsOn().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("attachment_upload_empty").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(uploadRow(photo), useUnmergedTree = true).assertDoesNotExist()
        showUploadControl("attachment_upload_favorites").performClick()
        showUploadRow(photo)
        compose.onNode(star, useUnmergedTree = true).assertIsOff()
        assertEquals(listOf(notes, photo), runBlocking { AttachmentPrefsImpl(context).recentUploads.first() })
    }

    @Test
    fun avatarSourcesKeepImageRecentsWithoutComposerLibraryControls() {
        val photo = UploadRecord("https://files.example/photo", AttachmentBackend.CRAFTERBIN, "photo.png", "image/png")
        val notes = UploadRecord("https://files.example/text", AttachmentBackend.X0_AT, "notes.txt", "text/plain")
        var selected: String? = null
        awaitUploadRecords(
            showConditionalAttachments(
                prefs = saveUploadRecords(listOf(photo, notes)),
                imageOnly = true,
                onInsertUrl = { selected = it },
            ),
        )
        compose.onNodeWithText(context.getString(R.string.avatar_image_file)).assertIsDisplayed()
        showUploadRow(photo)
        compose.onNodeWithTag("attachment_source_new").assertDoesNotExist()
        compose.onNodeWithTag("attachment_upload_library").assertDoesNotExist()
        compose.onNodeWithTag("attachment_upload_search").assertDoesNotExist()
        compose.onNodeWithTag("attachment_upload_favorites").assertDoesNotExist()
        compose.onNodeWithTag("attachment_recent_favorite").assertDoesNotExist()
        compose.onNode(uploadRow(notes), useUnmergedTree = true).assertDoesNotExist()
        showUploadRow(photo).performClick()
        compose.runOnIdle { assertEquals(photo.url, selected) }
    }

    private fun saveUploadRecords(records: List<UploadRecord>) =
        AttachmentPrefsImpl(context).also { prefs ->
            runBlocking {
                prefs.recentUploads.first().forEach { prefs.removeUpload(it.url) }
                records.forEach { prefs.addUpload(it) }
            }
        }

    private fun awaitUploadRecords(
        viewModel: AttachmentViewModel,
        ready: (List<UploadRecord>) -> Boolean = { it.isNotEmpty() },
    ) {
        compose.waitUntil(5_000) {
            compose.waitForIdle()
            ready(viewModel.recent.value)
        }
    }

    private fun openUploadLibrary() {
        compose.onNodeWithTag("attachment_upload_library").performClick().assertIsSelected()
    }

    private fun uploadRow(record: UploadRecord) = hasTestTag("attachment_recent_row") and hasAnyDescendant(hasText(record.displayName))

    private fun scrollUploadSourceTo(target: SemanticsMatcher) {
        val sheet = hasTestTag("attachment_source_sheet")
        val expand = SemanticsMatcher.keyIsDefined(SemanticsActions.Expand) and (sheet or hasAnyAncestor(sheet))
        val expandActions = compose.onAllNodes(expand, useUnmergedTree = true)
        if (expandActions.fetchSemanticsNodes().isNotEmpty()) {
            expandActions[0].performSemanticsAction(SemanticsActions.Expand)
        }
        compose.onNodeWithTag("attachment_source_list", useUnmergedTree = true).performScrollToNode(target)
    }

    private fun showUploadRow(record: UploadRecord) =
        uploadRow(record).let { row ->
            scrollUploadSourceTo(row)
            compose.onNode(row, useUnmergedTree = true).assertIsDisplayed()
        }

    private fun showUploadControl(tag: String) =
        compose.onNodeWithTag(tag).also {
            scrollUploadSourceTo(hasTestTag(tag))
            it.assertIsDisplayed()
        }

    @Test
    fun recentUploadsRenderLocalMediaTextAndLegacyMetadata() {
        val thumbnail =
            ByteArrayOutputStream().use { out ->
                Bitmap.createBitmap(24, 16, Bitmap.Config.ARGB_8888).also { bitmap ->
                    bitmap.eraseColor(Color.RED)
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    bitmap.recycle()
                }
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }

        fun upload(
            name: String,
            mime: String,
            preview: LocalUploadPreview? = null,
        ) = UploadRecord("https://preview.invalid/$name", AttachmentBackend.CRAFTERBIN, name, mime, 2048L, preview = preview)

        val image = upload("red.png", "image/png", LocalUploadPreview(thumbnailBase64 = thumbnail))
        val video = upload("clip.mp4", "video/mp4", LocalUploadPreview(thumbnailBase64 = thumbnail, durationMillis = 12_000))
        val audio = upload("voice.ogg", "audio/ogg", LocalUploadPreview(durationMillis = 65_000))
        val text = upload("paste.txt", "text/plain", LocalUploadPreview(textSnippet = "Local preview ✓"))
        val pdf = upload("notes.pdf", "application/pdf", LocalUploadPreview(thumbnailBase64 = thumbnail))
        val legacy = upload("old.zip", "application/zip")
        val records = listOf(image, video, audio, text, pdf, legacy)
        val prefs = saveUploadRecords(records)
        var insertedUrl: String? = null
        var completed: UploadRecord? = null
        awaitUploadRecords(showConditionalAttachments(prefs = prefs, onInsertUrl = { insertedUrl = it }, onUploaded = { completed = it }))
        compose.onNodeWithTag("attachment_recent_text").assertDoesNotExist()
        compose.onNodeWithTag("attachment_record_thumbnail").assertDoesNotExist()
        openUploadLibrary()

        fun descendant(
            record: UploadRecord,
            tag: String,
        ) = hasTestTag(tag) and hasAnyAncestor(uploadRow(record))

        fun view(
            record: UploadRecord,
            tag: String,
        ) = compose.onNode(descendant(record, tag), useUnmergedTree = true)

        records.forEach { record ->
            showUploadRow(record)
            val metadata = hasText("2.0 KiB · preview.invalid", substring = true) and hasAnyAncestor(uploadRow(record))
            compose.onNode(metadata, useUnmergedTree = true).assertIsDisplayed()
            when (record) {
                image, video, pdf -> {
                    val thumbnailTag = "attachment_record_thumbnail"
                    compose.waitUntil(5_000) {
                        compose.onAllNodes(descendant(record, thumbnailTag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
                    }
                    view(record, thumbnailTag).assertIsDisplayed()
                }

                else -> {
                    view(record, "attachment_record_fallback").assertIsDisplayed()
                }
            }
        }
        showUploadRow(video)
        view(video, "attachment_recent_duration").assertTextEquals("0:12")
        showUploadRow(audio)
        compose.onNodeWithText("Audio · 2.0 KiB · preview.invalid", useUnmergedTree = true).assertIsDisplayed()
        view(audio, "attachment_recent_duration").assertTextEquals("1:05")
        showUploadRow(text)
        view(text, "attachment_recent_text").assertTextEquals("Local preview ✓")
        val more = hasTestTag("attachment_recent_more") and hasContentDescription(context.getString(R.string.chatlist_views_actions, text.displayName))
        compose.onNode(more).assertHasClickAction().performClick()
        compose.onNodeWithText(context.getString(R.string.upload_copy_link)).performClick()
        compose.runOnIdle {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            val clip = requireNotNull(clipboard.primaryClip)
            assertEquals(text.url, clip.getItemAt(0).text.toString())
            assertNull(insertedUrl)
        }
        showUploadRow(pdf).performClick()
        compose.runOnIdle {
            assertEquals(pdf.url, insertedUrl)
            assertNull(completed)
        }
    }

    @Test
    fun newTextOpensEditorThenConfirmation() {
        showConditionalAttachments()
        val text = "A new text attachment"

        compose.onNodeWithText(context.getString(R.string.upload_text)).performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.upload_text_title)).assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput(text)
        compose.onNodeWithText(context.getString(R.string.action_continue)).assertIsEnabled().performClick()

        compose.onNodeWithText(context.getString(R.string.upload_text_title)).assertDoesNotExist()
        compose
            .onNodeWithText(context.resources.getQuantityString(R.plurals.upload_character_count, text.length, text.length))
            .assertIsDisplayed()
        compose.onNodeWithTag("attachment_upload").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("attachment_strip_metadata_row").assertDoesNotExist()
    }

    @Test
    fun currentDraftOpensConfirmation() {
        val draft = "The current draft becomes a text attachment"
        showConditionalAttachments(currentDraft = draft)

        compose.onNodeWithText(context.getString(R.string.upload_draft)).performScrollTo().performClick()

        compose
            .onNodeWithText(context.resources.getQuantityString(R.plurals.upload_character_count, draft.length, draft.length))
            .assertIsDisplayed()
        compose.onNodeWithTag("attachment_upload").assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun fileResultAfterPickerIdleOpensConfirmation() {
        showConditionalAttachments()
        val uri = Uri.parse("content://attachments/selected-document.txt")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(byteArrayOf(1)))

        compose.onNodeWithText(context.getString(R.string.upload_file)).performScrollTo().performClick()
        compose.onNodeWithTag("attachment_source_sheet").assertDoesNotExist()
        compose.onNodeWithTag("attachment_owner").assertExists()
        returnFromFilePicker(uri)
        awaitConfirmation()

        compose.onNodeWithText("selected-document.txt").assertIsDisplayed()
        compose.onNodeWithTag("attachment_upload").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("attachment_strip_metadata_row").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun cancelledFilePickerReturnsChooserAndCanSelectAgain() {
        showConditionalAttachments()

        compose.onNodeWithText(context.getString(R.string.upload_file)).performScrollTo().performClick()
        returnFromFilePicker(null)
        compose.onNodeWithTag("attachment_source_sheet").assertIsDisplayed()
        compose.onNodeWithTag("attachment_upload").assertDoesNotExist()

        compose.onNodeWithText(context.getString(R.string.upload_file)).performScrollTo().performClick()
        compose.onNodeWithTag("attachment_source_sheet").assertDoesNotExist()
        val uri = Uri.parse("content://attachments/reselected-document.txt")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(byteArrayOf(1)))
        returnFromFilePicker(uri)
        awaitConfirmation()

        compose.onNodeWithText("reselected-document.txt").assertIsDisplayed()
        compose.onNodeWithTag("attachment_upload").assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun directFilePickerCanCancelThenDeliverAfterIdleAndCloseOwner() {
        showConditionalAttachments(directFileTransferAvailable = true)
        val uri = Uri.parse("content://attachments/direct-document.txt")

        compose.onNodeWithText(context.getString(R.string.upload_source_direct_warning)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("attachment_source_direct").performClick()
        returnFromFilePicker(null)
        compose.onNodeWithTag("attachment_source_sheet").assertIsDisplayed()
        compose.onNodeWithTag("attachment_upload").assertDoesNotExist()

        compose.onNodeWithText(context.getString(R.string.dcc_send_file)).performScrollTo().performClick()
        compose.onNodeWithTag("attachment_source_sheet").assertDoesNotExist()
        compose.onNodeWithTag("attachment_owner").assertExists()
        returnFromFilePicker(uri)

        compose.onNodeWithText(uri.toString()).assertIsDisplayed()
        compose.onNodeWithTag("attachment_owner").assertDoesNotExist()
        compose.onNodeWithTag("attachment_upload").assertDoesNotExist()
    }

    @Test
    fun dickordPhotoUsesLateFileHostAdvertisementAndPreservesExplicitDestination() {
        val file = context.cacheDir.resolve("image-clipboard/dickord-photo.jpg")
        file.parentFile!!.mkdirs()
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).also { bitmap ->
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it) }
            bitmap.recycle()
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.camera", file)
        try {
            var connection by mutableStateOf(IrcClientState.Ready("me", emptySet(), emptyMap()))
            showConditionalAttachments(
                sojuFileHostUrl = { advertisedSojuFileHostUrl(connection.isupport) },
                preferSojuFileHost = true,
            )
            compose.onNodeWithText(context.getString(R.string.upload_photo)).performScrollTo().performClick()
            compose.onNodeWithTag("attachment_photos_browse").performClick()
            returnFromFilePicker(uri)
            awaitConfirmation()
            compose.onNodeWithText(AttachmentBackend.CRAFTERBIN.label).assertIsDisplayed()

            compose.runOnIdle {
                connection = connection.copy(isupport = mapOf(SOJU_FILEHOST_TOKEN to "https://irc.example/uploads"))
            }
            compose.onNodeWithText(AttachmentBackend.SOJU_FILEHOST.label).assertIsDisplayed()
            compose.onNodeWithTag("attachment_upload").assertIsEnabled()

            compose.onNodeWithText(context.getString(R.string.upload_destination_change)).performClick()
            compose.onNodeWithText(AttachmentBackend.CRAFTERBIN.label).performScrollTo().performClick()
            compose.runOnIdle { connection = connection.copy(isupport = emptyMap()) }
            compose.onNodeWithText(AttachmentBackend.CRAFTERBIN.label).assertIsDisplayed()
            compose.runOnIdle {
                connection = connection.copy(isupport = mapOf(SOJU_FILEHOST_TOKEN to "https://irc.example/uploads"))
            }
            compose.onNodeWithText(AttachmentBackend.CRAFTERBIN.label).assertIsDisplayed()

            compose.onNodeWithText(context.getString(R.string.upload_destination_change)).performClick()
            compose.onNodeWithText(AttachmentBackend.SOJU_FILEHOST.label).performScrollTo().performClick()
            compose.onNodeWithText(AttachmentBackend.SOJU_FILEHOST.label).assertIsDisplayed()
            compose.onNodeWithTag("attachment_upload").assertIsEnabled()
            compose.onNodeWithText(AttachmentBackend.TERMBIN.label).assertDoesNotExist()
        } finally {
            file.delete()
        }
    }

    @Test
    fun offHostUploadOffersNetworkSettingsButCannotRetryAChangedHost() {
        val networkId = 42L
        var advertisedUrl by mutableStateOf("https://old.example/uploads")
        var uploadAttempts = 0
        var failure: Throwable = IOException("Server rejected upload")
        var openedNetwork: Long? = null
        showConditionalAttachments(
            currentDraft = "A text attachment",
            networkId = networkId,
            startWithCurrentDraft = true,
            sojuFileHostUrl = { advertisedUrl },
            uploadFailure = { failure },
            onUploadAttempt = { uploadAttempts++ },
            onOpenNetworkSettings = { openedNetwork = it },
        )
        compose.onNodeWithText(context.getString(R.string.upload_destination_change)).performClick()
        compose.onNodeWithText(AttachmentBackend.SOJU_FILEHOST.label).performScrollTo().performClick()

        compose.onNodeWithTag("attachment_upload").performClick()
        compose.onNodeWithText("Server rejected upload").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.upload_soju_open_network_settings)).assertDoesNotExist()

        compose.runOnIdle {
            failure = OffHostUploadException("File host differs from network host", networkId)
        }
        compose.onNodeWithText(context.getString(R.string.upload_retry)).performClick()
        compose.onNodeWithText("File host differs from network host").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.upload_soju_off_host_override)).assertIsDisplayed()
        compose.runOnIdle { advertisedUrl = "https://new.example/uploads" }
        compose.onNodeWithText(context.getString(R.string.upload_retry)).performClick()
        compose.onNodeWithText(advertisedUrl).assertIsDisplayed()
        compose.runOnIdle { assertEquals(2, uploadAttempts) }
        compose.onNodeWithTag("attachment_upload").performClick()
        compose.onNodeWithText(context.getString(R.string.upload_soju_open_network_settings)).performClick()
        compose.runOnIdle { assertEquals(networkId, openedNetwork) }
        compose.onNodeWithTag("attachment_owner").assertDoesNotExist()
    }

    @Test
    fun voiceDestinationsOfferEveryBinaryBackendOnceAndSelectDefaultSoju() {
        val config = PasteBackendConfig()
        var selected: PasteBackendConfig? = config
        val encrypted = mutableStateOf(false)
        compose.setContent {
            MotdTheme {
                VoiceDestinationSheet(
                    staged =
                        StagedVoiceMessage(
                            file = File("voice.ogg"),
                            durationMs = 1_000,
                            mimeType = "audio/ogg",
                            extension = "ogg",
                            sizeBytes = 1,
                            encrypted = encrypted.value,
                            destination = config,
                            waveform = AudioWaveform.EMPTY,
                        ),
                    config = config,
                    onSelect = { selected = it },
                    onToggleEncryption = { encrypted.value = !encrypted.value },
                    onDismiss = {},
                )
            }
        }

        val encryptionToggle = compose.onNodeWithTag("voice_encryption_toggle")
        encryptionToggle
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsOff()
            .performClick()
        encryptionToggle.assertIsOn()
        val offered =
            compose
                .onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("voice_destination_sheet")) and !hasTestTag("voice_encryption_toggle"))
                .fetchSemanticsNodes()
                .map { it.config[SemanticsProperties.Text].first().text }
        assertEquals(
            AVAILABLE_ATTACHMENT_BACKENDS.filter { it.acceptsBinary }.associate { it.label to 1 },
            offered.groupingBy { it }.eachCount(),
        )
        compose
            .onNodeWithText(AttachmentBackend.SOJU_FILEHOST.label)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.runOnIdle { assertNull(selected) }
    }

    @Test
    fun photoKeepsUploadActionVisible() {
        val file =
            ApplicationProvider
                .getApplicationContext<Context>()
                .cacheDir
                .resolve("attachment-confirmation.png")
        Bitmap.createBitmap(800, 450, Bitmap.Config.ARGB_8888).also { bitmap ->
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }

        try {
            showConditionalAttachments()
            compose.onNodeWithText(context.getString(R.string.upload_photo)).performScrollTo().performClick()
            compose.onNodeWithTag("attachment_photos_browse").performClick()
            returnFromFilePicker(Uri.fromFile(file))
            awaitConfirmation()

            compose.onNodeWithTag("attachment_thumbnail").assertIsDisplayed()
            compose.onNodeWithTag("attachment_upload").assertIsDisplayed()
            compose.onNodeWithTag("attachment_strip_metadata_row").performScrollTo().assertIsDisplayed()
        } finally {
            file.delete()
        }
    }

    @Test
    fun localImageReviewFitsThenZoomsAndPansWithoutChangingConfirmation() {
        val file = context.cacheDir.resolve("image-clipboard/attachment-review.png")
        file.parentFile!!.mkdirs()
        Bitmap.createBitmap(800, 160, Bitmap.Config.ARGB_8888).also { bitmap ->
            bitmap.eraseColor(Color.RED)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        val prefs = AttachmentPrefsImpl(context)
        runBlocking { prefs.setConfig(PasteBackendConfig()) }
        var uploadAttempts = 0
        try {
            showConditionalAttachments(prefs = prefs, onUploadAttempt = { uploadAttempts++ })
            compose.onNodeWithText(context.getString(R.string.upload_file)).performScrollTo().performClick()
            returnFromFilePicker(FileProvider.getUriForFile(context, "${context.packageName}.camera", file))
            awaitConfirmation()
            compose.onNodeWithTag("attachment_change_destination").performScrollTo().performClick()
            compose.onNodeWithText(AttachmentBackend.X0_AT.label).performScrollTo().performClick()
            val stripMetadata = compose.onNodeWithTag("attachment_strip_metadata_row")
            stripMetadata.performScrollTo().assertIsOff().performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(context.getString(R.string.upload_strip_image_metadata_description)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("attachment_thumbnail").performScrollTo().performClick()
            compose.onNodeWithTag("attachment_review_dialog").assertIsDisplayed()
            val image = compose.onNodeWithTag(IMAGE_VIEWER_IMAGE_TAG)

            fun transform() = image.fetchSemanticsNode().config[ImageViewerTransformKey]

            compose.waitUntil(5_000) { transform().contentBounds.width > 0f }
            val fitted = transform()
            val viewport = image.fetchSemanticsNode().layoutInfo
            assertEquals(1f, fitted.scale, 0.01f)
            assertEquals(viewport.width.toFloat(), fitted.contentBounds.width, 1f)
            assertTrue(fitted.contentBounds.top > 0f)
            assertTrue(fitted.contentBounds.bottom < viewport.height)

            image.performTouchInput { doubleClick() }
            compose.waitUntil(5_000) { transform().scale > 2f }
            val zoomed = transform()
            image.performTouchInput { swipe(center, center - Offset(width / 4f, 0f), durationMillis = 400L) }
            assertTrue(transform().offset.x < zoomed.offset.x)
            compose.onNodeWithTag(IMAGE_VIEWER_SAVE_BUTTON_TAG).assertDoesNotExist()
            compose.onNodeWithTag(IMAGE_VIEWER_COPY_BUTTON_TAG).assertDoesNotExist()
            compose.onNodeWithContentDescription(context.getString(R.string.image_viewer_share)).assertDoesNotExist()
            compose.onNodeWithTag("attachment_review_close").performClick()

            compose.onNodeWithTag("attachment_review_dialog").assertDoesNotExist()
            compose.onNodeWithTag("attachment_thumbnail").assertIsDisplayed()
            compose.onNodeWithText(file.name).assertExists()
            compose.onNodeWithText(AttachmentBackend.X0_AT.label).assertExists()
            stripMetadata.performScrollTo().assertIsOn()
            compose.onNodeWithTag("attachment_upload").assertIsEnabled()
            compose.runOnIdle { assertEquals(0, uploadAttempts) }
        } finally {
            file.delete()
        }
    }

    @Test
    fun oversizedAttachmentSwitchesToLargerDestinationAndRetryChecksLiveCap() {
        val mib = 1024L * 1024
        val file = context.cacheDir.resolve("attachment-oversized.bin")
        RandomAccessFile(file, "rw").use { it.setLength(32 * mib) }
        val prefs = AttachmentPrefsImpl(context)
        runBlocking {
            prefs.setConfig(PasteBackendConfig(backend = AttachmentBackend.X0_AT, sizeLimitBytes = 64 * mib))
        }
        var uploadAttempts = 0

        fun limitError(cap: String) = context.getString(R.string.upload_over_size_limit, "32.0 MiB", cap)

        try {
            val attachments =
                showConditionalAttachments(
                    prefs = prefs,
                    uploadFailure = { IOException("Rejected") },
                    onUploadAttempt = { uploadAttempts++ },
                    expectedUploadBackend = AttachmentBackend.X0_AT,
                )
            compose.onNodeWithText(context.getString(R.string.upload_file)).performClick()
            returnFromFilePicker(Uri.fromFile(file))
            awaitConfirmation()
            compose.onNodeWithTag("attachment_change_destination").performScrollTo().performClick()
            compose.onNodeWithText(AttachmentBackend.CRAFTERBIN.label).performScrollTo().performClick()
            compose.onNodeWithTag("attachment_size_limit_error").assertIsDisplayed().assertTextEquals(limitError("25.0 MiB"))
            compose.onNodeWithTag("attachment_upload").assertIsNotEnabled()
            compose.runOnIdle { assertEquals(0, uploadAttempts) }

            compose.onNodeWithTag("attachment_change_destination").performScrollTo().performClick()
            compose.onNodeWithText(AttachmentBackend.X0_AT.label).performScrollTo().performClick()
            compose.onNodeWithTag("attachment_size_limit_error").assertDoesNotExist()
            compose.onNodeWithTag("attachment_upload").assertIsEnabled().performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Rejected").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Rejected").assertIsDisplayed()

            runBlocking { prefs.updateConfig { it.copy(sizeLimitBytes = 30 * mib) } }
            compose.waitUntil(5_000) { compose.runOnIdle { attachments.config.value.sizeLimitBytes == 30 * mib } }
            compose.onNodeWithText(context.getString(R.string.upload_retry)).performClick()
            compose.onNodeWithTag("attachment_size_limit_error").assertIsDisplayed().assertTextEquals(limitError("30.0 MiB"))
            compose.onNodeWithTag("attachment_upload").assertIsNotEnabled()
            compose.onNodeWithText(AttachmentBackend.X0_AT.label).assertIsDisplayed()
            compose.runOnIdle { assertEquals(1, uploadAttempts) }
        } finally {
            file.delete()
        }
    }

    @Test
    fun sharedVideoCompressionDiscardsStaleOutputAndUploadsOnlyTheApprovedCopy() {
        val mib = 1024L * 1024
        val original = context.cacheDir.resolve("shared-compression-original.mp4")
        RandomAccessFile(original, "rw").use { it.setLength(3 * mib) }
        val prefs = AttachmentPrefsImpl(context)
        runBlocking { prefs.setConfig(PasteBackendConfig(sizeLimitBytes = mib, stripMetadata = false)) }
        val encoded = "encoded from the selected video"
        val outputs = mutableListOf<File>()
        val uploads = mutableListOf<File>()
        val uploadedContents = mutableListOf<String>()
        val releaseStaleEncoder = CompletableDeferred<Unit>()
        var calls = 0
        var visible by mutableStateOf(true)
        val viewModel =
            AttachmentViewModel(
                prefs,
                batchUploader { source, config, _ ->
                    uploads.add(source.file)
                    uploadedContents.add(source.file.readText())
                    assertFalse(config.stripMetadata)
                    UploadRecord("https://files.example/video", config.backend, source.name)
                },
            ) { _, _, _ ->
                if (++calls == 1) withContext(NonCancellable) { releaseStaleEncoder.await() }
                File.createTempFile("review-encoded-", ".mp4", context.cacheDir).let { file ->
                    file.writeText(encoded)
                    outputs.add(file)
                    CompressedUploadVideo(AttachmentSource.LocalFile(file, original.name, "video/mp4"))
                }
            }
        try {
            compose.setContent {
                MotdTheme {
                    if (visible) {
                        AttachmentSheets(
                            open = true,
                            currentDraft = "",
                            networkId = 21L,
                            sojuFileHostUrl = null,
                            sharedFile = PendingShare.File(Uri.fromFile(original), "video/mp4"),
                            onDismiss = { visible = false },
                            onInsertUrl = {},
                            onReplaceDraft = {},
                            onOpenNetworkSettings = {},
                            viewModel = viewModel,
                        )
                    }
                }
            }
            awaitConfirmation()
            val compress = compose.onNodeWithTag("attachment_compress_to_fit")
            val upload = compose.onNodeWithTag("attachment_upload")
            val ready = compose.onNodeWithTag("attachment_compression_ready")
            awaitBatchCondition { compose.onAllNodesWithTag("attachment_compress_to_fit").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(context.getString(R.string.upload_compression_consent, context.resources.formatBytes(mib))).performScrollTo().assertIsDisplayed()
            upload.assertIsNotEnabled()
            compose.runOnIdle { assertEquals(0, calls) }

            compress.performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithTag("attachment_compression_working").performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("attachment_compression_cancel").performScrollTo().assertIsDisplayed()
            upload.assertIsNotEnabled()
            runBlocking { prefs.updateConfig { it.copy(sizeLimitBytes = 2 * mib) } }
            awaitBatchCondition { compose.onAllNodesWithTag("attachment_compress_to_fit").fetchSemanticsNodes().isNotEmpty() }
            releaseStaleEncoder.complete(Unit)
            awaitBatchCondition { outputs.size == 1 && !outputs.single().exists() }
            ready.assertDoesNotExist()

            compress.performScrollTo().performClick()
            ready
                .performScrollTo()
                .assertIsDisplayed()
                .assertTextEquals(context.getString(R.string.upload_compression_ready, 3 * mib, encoded.length.toLong(), 2 * mib))
            compose.runOnIdle { assertTrue(uploads.isEmpty()) }
            compose.onNodeWithTag("attachment_compression_keep_original").performScrollTo().performClick()
            ready.assertDoesNotExist()
            upload.assertIsNotEnabled()
            compose.runOnIdle { assertFalse(outputs.last().exists()) }

            compress.performScrollTo().performClick()
            ready.performScrollTo().assertIsDisplayed()
            compose.runOnIdle { assertTrue(uploads.isEmpty()) }
            upload.assertIsEnabled().performClick()
            awaitBatchCondition { !visible }
            awaitBatchCondition { outputs.none(File::exists) }
            compose.runOnIdle {
                assertEquals(listOf(outputs.last()), uploads)
                assertEquals(listOf(encoded), uploadedContents)
                assertTrue(outputs.none(File::exists))
                assertEquals(3 * mib, original.length())
            }
        } finally {
            releaseStaleEncoder.complete(Unit)
            viewModel.viewModelScope.cancel()
            outputs.forEach(File::delete)
            original.delete()
        }
    }

    @Test
    fun pickedVideoWithoutSizeIsProbedOnlyThroughTheSelectedLimit() {
        val mib = 1024L * 1024
        val prefs = AttachmentPrefsImpl(context)
        runBlocking { prefs.setConfig(PasteBackendConfig(sizeLimitBytes = mib)) }
        val uri = Uri.parse("content://motd.test.unmeasured/unknown-size.mp4")
        val readLengths = mutableListOf<Int>()
        val input =
            object : ByteArrayInputStream(ByteArray(2 * mib.toInt())) {
                override fun close() {
                    readLengths.add(pos)
                    reset()
                }
            }
        shadowOf(context.contentResolver).registerInputStream(uri, input)
        showConditionalAttachments(prefs = prefs)

        compose.onNodeWithText(context.getString(R.string.upload_file)).performClick()
        returnFromFilePicker(uri)
        awaitConfirmation()
        compose.onNodeWithTag("attachment_compress_to_fit").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("attachment_upload").assertIsNotEnabled()
        compose
            .onNodeWithTag("attachment_size_limit_error")
            .assertTextEquals(context.getString(R.string.upload_over_size_limit_minimum, mib + 1, context.resources.formatBytes(mib)))
        compose.runOnIdle { assertEquals(mib.toInt() + 1, readLengths.maxOrNull()) }
    }

    @Test
    fun singleCompressedUploadRetainsItsFileUntilCancelledStagingExits() {
        val file = File.createTempFile("pending-compressed-", ".mp4", context.cacheDir).apply { writeText("approved") }
        val source = AttachmentSource.LocalFile(file, "approved.mp4", "video/mp4")
        val review = UploadVideoReview.Ready(CompressedUploadVideo(source))
        val enteringStaging = CompletableDeferred<Unit>()
        val releaseStaging = CompletableDeferred<Unit>()
        val observed = CompletableDeferred<String>()
        val viewModel =
            AttachmentViewModel(
                AttachmentPrefsImpl(context),
                batchUploader { current, _, _ ->
                    enteringStaging.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        withContext(NonCancellable) {
                            releaseStaging.await()
                            observed.complete(current.file.readText())
                        }
                    }
                },
            )
        try {
            compose.setContent {}
            compose.runOnIdle { viewModel.upload(source, videoReview = review) { error("Cancelled transfer completed") } }
            awaitBatchCondition { enteringStaging.isCompleted }
            compose.runOnIdle {
                viewModel.cancel()
                review.close()
                assertTrue(file.exists())
            }
            releaseStaging.complete(Unit)
            awaitBatchCondition { observed.isCompleted && !file.exists() }
            assertEquals("approved", runBlocking { observed.await() })
        } finally {
            releaseStaging.complete(Unit)
            viewModel.viewModelScope.cancel()
            review.close()
        }
    }

    @Test
    fun singleCompressedUploadCannotRetryAfterTheDestinationChangesAndReturns() {
        val mib = 1024L * 1024
        val original = File.createTempFile("review-original-", ".mp4", context.cacheDir)
        RandomAccessFile(original, "rw").use { it.setLength(2 * mib) }
        val prefs = AttachmentPrefsImpl(context)
        runBlocking { prefs.setConfig(PasteBackendConfig(sizeLimitBytes = mib, stripMetadata = false)) }
        val outputs = mutableListOf<File>()
        val failTransfer = CompletableDeferred<Unit>()
        val rejected = "Temporary failure after staging"
        var calls = 0
        var networkId by mutableStateOf(21L)
        val viewModel =
            AttachmentViewModel(
                prefs,
                batchUploader { source, _, _ ->
                    calls++
                    failTransfer.await()
                    assertEquals("approved copy", source.file.readText())
                    throw IOException(rejected)
                },
            ) { _, _, _ ->
                val file = File.createTempFile("review-compressed-", ".mp4", context.cacheDir).apply { writeText("approved copy") }
                outputs.add(file)
                CompressedUploadVideo(AttachmentSource.LocalFile(file, original.name, "video/mp4"))
            }
        try {
            compose.setContent {
                MotdTheme {
                    AttachmentSheets(
                        open = true,
                        currentDraft = "",
                        networkId = networkId,
                        sojuFileHostUrl = null,
                        sharedFile = PendingShare.File(Uri.fromFile(original), "video/mp4"),
                        onDismiss = { error("Failed upload dismissed review") },
                        onInsertUrl = { error("Failed upload added a link") },
                        onReplaceDraft = {},
                        onOpenNetworkSettings = {},
                        viewModel = viewModel,
                    )
                }
            }
            val compress = compose.onNodeWithTag("attachment_compress_to_fit")
            val ready = compose.onNodeWithTag("attachment_compression_ready")
            val upload = compose.onNodeWithTag("attachment_upload")
            awaitBatchCondition { compose.onAllNodesWithTag("attachment_compress_to_fit").fetchSemanticsNodes().isNotEmpty() }
            compress.performScrollTo().performClick()
            ready.performScrollTo().assertIsDisplayed()
            upload.performClick()
            awaitBatchCondition { calls == 1 }

            compose.runOnIdle { networkId = 22L }
            compose.waitForIdle()
            compose.runOnIdle { networkId = 21L }
            compose.waitForIdle()
            failTransfer.complete(Unit)
            awaitBatchCondition { compose.onAllNodesWithText(rejected).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(context.getString(R.string.upload_retry)).assertDoesNotExist()
            compose.onNodeWithText(context.getString(R.string.action_ok)).performClick()
            ready.assertDoesNotExist()
            upload.assertIsNotEnabled()
            compose.runOnIdle {
                assertNull(viewModel.attempt.value)
                assertFalse(outputs.single().exists())
                assertEquals(1, calls)
            }
            compress.performScrollTo().performClick()
            ready.performScrollTo().assertIsDisplayed()
            compose.runOnIdle { assertEquals(1, calls) }
        } finally {
            failTransfer.complete(Unit)
            viewModel.viewModelScope.cancel()
            outputs.forEach(File::delete)
            original.delete()
        }
    }

    @Test
    fun imagePickedAsDocumentReviewsAndUploadsOneSnapshotEvenWhenSourceChanges() {
        val file = context.cacheDir.resolve("image-clipboard/review-document.bin")
        file.parentFile!!.mkdirs()

        fun writeImage(
            width: Int,
            height: Int,
            color: Int,
        ) {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
                bitmap.eraseColor(color)
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
            }
        }

        writeImage(800, 160, Color.RED)
        val original = file.readBytes()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.camera", file)
        val prefs = AttachmentPrefsImpl(context)
        runBlocking { prefs.setConfig(PasteBackendConfig(stripMetadata = false)) }
        val reviewDirectory = HostedImageSnapshot.reapStale(context)
        val uploader =
            object : AttachmentUploader {
                override fun upload(
                    source: AttachmentSource,
                    config: PasteBackendConfig,
                    context: AttachmentUploadContext,
                ): Flow<UploadProgress> =
                    flow {
                        val sanitizer = UploadMetadataSanitizer(this@AttachmentConfirmationSheetUiTest.context)
                        sanitizer.prepare(source, config.sizeLimitBytes, stripMetadata = true).use {
                            val stagedFiles = reviewDirectory.listFiles().orEmpty()
                            assertEquals(2, stagedFiles.size)
                            assertTrue(stagedFiles.any { file -> file.name.startsWith("upload-clean-") })
                        }
                        sanitizer.prepare(source, config.sizeLimitBytes, stripMetadata = config.stripMetadata).use { prepared ->
                            assertSame(source, prepared.source)
                            val staged = prepared.source as AttachmentSource.LocalFile
                            assertEquals("image/png", staged.mimeType)
                            assertArrayEquals(original, staged.file.readBytes())
                            assertEquals(listOf(staged.file), reviewDirectory.listFiles().orEmpty().toList())
                        }
                        emit(UploadProgress.Complete(UploadRecord("https://example.org/reviewed.png", config.backend, file.name)))
                    }

                override suspend fun delete(record: UploadRecord) = error("Unexpected upload deletion")
            }
        try {
            showConditionalAttachments(prefs = prefs, testUploader = uploader)
            compose.onNodeWithText(context.getString(R.string.upload_file)).performScrollTo().performClick()
            returnFromFilePicker(uri)
            awaitConfirmation()
            val thumbnail = compose.onNodeWithTag("attachment_thumbnail")
            thumbnail.assertIsDisplayed()
            val staged = reviewDirectory.listFiles().orEmpty().single()
            assertArrayEquals(original, staged.readBytes())
            writeImage(160, 800, Color.BLUE)

            thumbnail.performScrollTo().performClick()
            val image = compose.onNodeWithTag(IMAGE_VIEWER_IMAGE_TAG)
            compose.waitUntil(5_000) {
                val bounds = image.fetchSemanticsNode().config[ImageViewerTransformKey].contentBounds
                bounds.width > bounds.height
            }
            compose.onNodeWithTag("attachment_review_close").performClick()
            compose.onNodeWithTag("attachment_upload").assertIsEnabled().performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("attachment_owner").fetchSemanticsNodes().isEmpty() }
            assertTrue(reviewDirectory.listFiles().isNullOrEmpty())
            assertTrue(file.exists())
        } finally {
            file.delete()
        }
    }

    @Test
    fun replacingSelectionAndLeavingRoomReleaseOnlyOwnedSnapshots() {
        val first = context.cacheDir.resolve("review-first.png")
        val second = context.cacheDir.resolve("review-second.png")
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).also { bitmap ->
            first.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        first.copyTo(second, overwrite = true)

        fun shared(file: File) = PendingShare.File(Uri.fromFile(file), "image/png")

        var selection by mutableStateOf<PendingShare.File?>(shared(first))
        val prefs = AttachmentPrefsImpl(context)
        val viewModel =
            AttachmentViewModel(
                prefs,
                AttachmentUploaderImpl(context, NoopConnectionManager(), MediaRouteResolver { null }, UploadMetadataSanitizer(context), prefs),
            )
        val reviewDirectory = HostedImageSnapshot.reapStale(context)
        try {
            compose.setContent {
                MotdTheme {
                    selection?.let { file ->
                        AttachmentSheets(
                            open = true,
                            currentDraft = "",
                            networkId = null,
                            sojuFileHostUrl = null,
                            sharedFile = file,
                            onDismiss = { selection = null },
                            onInsertUrl = {},
                            onReplaceDraft = {},
                            onOpenNetworkSettings = {},
                            viewModel = viewModel,
                        )
                    }
                }
            }
            awaitConfirmation()
            val firstStage = reviewDirectory.listFiles().orEmpty().single()
            compose.runOnIdle { selection = shared(second) }
            compose.waitUntil(5_000) { compose.onAllNodesWithText(second.name).fetchSemanticsNodes().isNotEmpty() }
            val secondStage = reviewDirectory.listFiles().orEmpty().single()
            assertFalse(firstStage.exists())
            assertTrue(secondStage.exists())
            compose.runOnIdle { selection = null }
            compose.waitForIdle()
            assertFalse(secondStage.exists())
            assertTrue(first.exists() && second.exists())
        } finally {
            viewModel.viewModelScope.cancel()
            first.delete()
            second.delete()
        }
    }

    @Test
    fun nativeImagePasteOpensConfirmationAndCancelPreservesDraftWithoutUploading() {
        val file = context.cacheDir.resolve("image-clipboard/confirmation.png")
        file.parentFile!!.mkdirs()
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).also { bitmap ->
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.camera", file)
        var uploads = 0
        showConditionalAttachments(currentDraft = "keep this draft", pasteIntoComposer = true, onUploadAttempt = { uploads++ })
        compose.onNodeWithTag("attachment_upload").assertDoesNotExist()
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(5, 9, false) }
        compose.runOnIdle {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                ClipData.newUri(context.contentResolver, "Image", uri),
            )
        }
        field.performSemanticsAction(SemanticsActions.PasteText) { it() }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("attachment_upload").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("attachment_thumbnail").assertIsDisplayed()
        compose.onNodeWithTag("attachment_upload").assertIsDisplayed().assertIsEnabled()
        val reviewDirectory = HostedImageSnapshot.reapStale(context)
        val review = reviewDirectory.listFiles().orEmpty().single()
        compose.onNodeWithText(context.getString(R.string.action_cancel)).performClick()
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("keep this draft")
        assertEquals(TextRange(5, 9), compose.onNodeWithTag("chat_composer_field").fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        compose.runOnIdle { assertEquals(0, uploads) }
        assertFalse(review.exists())
        assertTrue(file.exists())
        file.delete()
    }

    @Test
    fun sharedBatchOpensWhenResolvedChatResumesWithoutARevisionChange() {
        val room = BufferEntity(id = 42, networkId = 1, name = "#one", displayName = "#one", type = BufferType.CHANNEL, joined = true)
        val pages = flowOf(PagingData.empty<MessageEntity>())
        val shares = PendingShareStore()
        var requests by mutableStateOf(ChatComposerRequests())
        val viewModel = AttachmentViewModel(AttachmentPrefsImpl(context), batchUploader { _, _, _ -> error("Review must not upload") })
        val files = listOf(batchFixture("resume-first.txt"), batchFixture("resume-second.txt"))
        try {
            compose.setContent {
                MotdTheme {
                    ChatContent(
                        state = ChatState(buffer = room, connState = IrcClientState.Ready("me", emptySet(), emptyMap())),
                        items = pages.collectAsLazyPagingItems(),
                        composerEnabled = true,
                        onBack = {},
                        onOpenChannelInfo = {},
                        onOpenSearch = {},
                        onOpenMedia = { _, _ -> },
                        onOpenPalette = { _, _ -> },
                        nickNormalizer = String::lowercase,
                        onSubmit = { _, _ -> error("Review must not send") },
                        onTyping = {},
                        onSetReply = {},
                        onReact = { _, _ -> },
                        onRetry = {},
                        loadPreview = { _, _ -> null },
                        composerRequests = requests,
                        attachmentViewModel = viewModel,
                        entryState = EntryPositionState.Settled,
                    )
                }
            }
            compose.onNodeWithTag("chat_composer_field").assertIsDisplayed()
            val batch = PendingShare.Files(files.map { PendingShare.File(Uri.fromFile(it), "text/plain") })
            check(shares.assignAttachment(room.id, batch))
            val review = compose.onNodeWithTag("attachment-batch-review")
            review.assertDoesNotExist()

            compose.runOnIdle {
                requests = ChatComposerRequests(consumeSharedAttachment = { shares.consumeAttachment(room.id) })
            }
            awaitBatch(viewModel)
            review.assertIsDisplayed()
            files.forEachIndexed { index, file ->
                compose.onNodeWithText(context.getString(R.string.upload_batch_item, index + 1, file.name)).assertExists()
            }
        } finally {
            viewModel.viewModelScope.cancel()
            files.forEach { it.delete() }
        }
    }

    @Test
    fun sharedBatchRequiresConsentAndAddsRetriedLinksInIncomingOrderOnce() {
        val first = batchFixture("batch-first.txt")
        val second = batchFixture("batch-second.txt")
        val missing = context.cacheDir.resolve("missing-batch.txt")
        val attempts = mutableListOf<String>()
        val completed = mutableListOf<List<String>>()
        var visible by mutableStateOf(true)
        var hydrated by mutableStateOf(false)
        var acceptsLinks = false
        val persistLinks = CompletableDeferred<Unit>()
        var leaseCloses = 0
        val prefs = AttachmentPrefsImpl(context)
        runBlocking { prefs.setConfig(PasteBackendConfig(stripMetadata = false)) }
        val viewModel =
            AttachmentViewModel(
                prefs,
                batchUploader { source, config, _ ->
                    attempts.add(source.name)
                    assertEquals("text/plain", source.mimeType)
                    assertFalse(config.stripMetadata)
                    if (attempts.size == 1) throw IOException("Temporary upload failure")
                    UploadRecord("https://files.example/${source.name}", config.backend, source.name)
                },
            )
        try {
            viewModel.queueBatch(
                42,
                listOf(
                    PendingShare.File(FileProvider.getUriForFile(context, "${context.packageName}.camera", first), "*/*"),
                    PendingShare.File(Uri.fromFile(second), "text/plain\r\nX-Evil: header"),
                    PendingShare.File(Uri.fromFile(missing), "text/plain"),
                ),
                lease = AutoCloseable { leaseCloses++ },
            )
            compose.setContent {
                val request by viewModel.batchRequest.collectAsStateWithLifecycle()
                MotdTheme {
                    request?.takeIf { visible }?.let {
                        AttachmentBatchSheets(
                            request = it,
                            networkId = null,
                            sojuFileHostUrl = null,
                            canAddLinks = hydrated,
                            onFinished = { links ->
                                if (acceptsLinks) {
                                    persistLinks.await()
                                    completed.add(links)
                                } else {
                                    false
                                }
                            },
                            viewModel = viewModel,
                        )
                    }
                }
            }
            awaitBatch(viewModel)
            compose.onNodeWithTag("attachment-batch-review").assertIsDisplayed()
            compose.onNodeWithText("File 1: ${first.name}").assertExists()
            compose.onNodeWithText("File 2: ${second.name}").assertExists()
            compose.onNodeWithText("File 3: ${missing.name}").assertExists()
            compose.onNodeWithText(AttachmentBackend.CRAFTERBIN.endpoint!!).assertExists()
            compose.runOnIdle { assertTrue(attempts.isEmpty() && completed.isEmpty()) }

            compose.onNodeWithTag("attachment-batch-upload").assertIsEnabled().performClick()
            val partial = awaitBatch(viewModel)
            assertTrue(partial.rows[0].status is AttachmentBatchStatus.Failed)
            assertTrue(partial.rows[1].status is AttachmentBatchStatus.Uploaded)
            assertEquals(R.string.upload_batch_file_unavailable, (partial.rows[2].status as AttachmentBatchStatus.Failed).reason)
            compose.onNodeWithTag("attachment-batch-retry-0").performScrollTo().performClick()
            val readyToAdd = awaitBatch(viewModel)
            compose.runOnIdle {
                assertEquals(listOf(first.name, second.name, first.name), attempts)
                assertTrue(completed.isEmpty())
            }

            compose.onNodeWithTag("attachment-batch-add-links").assertIsNotEnabled()
            compose.runOnIdle { hydrated = true }
            compose.onNodeWithTag("attachment-batch-add-links").assertIsEnabled().performClick()
            awaitBatchCondition { viewModel.batchReview.value?.finishError == true && viewModel.batchReview.value?.busy == false }
            compose.onNodeWithText(context.getString(R.string.upload_batch_draft_save_failed)).assertExists()
            compose.runOnIdle {
                assertEquals(readyToAdd.rows, viewModel.batchReview.value?.rows)
                assertEquals(0, leaseCloses)
                assertTrue(completed.isEmpty())
                visible = false
            }
            compose.onNodeWithTag("attachment-batch-review").assertDoesNotExist()
            compose.runOnIdle {
                assertEquals(readyToAdd.rows, viewModel.batchReview.value?.rows)
                acceptsLinks = true
                visible = true
            }
            compose.onNodeWithTag("attachment-batch-add-links").assertIsEnabled().performClick()
            compose.onNodeWithText(context.getString(R.string.upload_batch_saving_links)).assertExists()
            compose.onNodeWithTag("attachment-batch-add-links").assertDoesNotExist()
            compose.runOnIdle {
                assertFalse(viewModel.finishBatch(partial.request.id, addLinks = true) { error("Already saving") })
                assertEquals(0, leaseCloses)
                persistLinks.complete(Unit)
            }
            awaitBatchCondition { viewModel.batchRequest.value == null }
            compose.runOnIdle {
                assertEquals(listOf(listOf("https://files.example/${first.name}", "https://files.example/${second.name}")), completed)
                assertEquals(1, leaseCloses)
                assertFalse(viewModel.finishBatch(partial.request.id, addLinks = true) { error("Already accepted") })
            }
            compose.onNodeWithTag("attachment-batch-review").assertDoesNotExist()
        } finally {
            viewModel.viewModelScope.cancel()
            first.delete()
            second.delete()
        }
    }

    @Test
    fun sharedBatchDisclosesLateSojuFileHostAndWaitsForUploadConsent() {
        val file = batchFixture("late-filehost.txt")
        val endpoint = "https://irc.example/filehost/"
        var advertised by mutableStateOf<String?>(null)
        val attempts = mutableListOf<String?>()
        val prefs = AttachmentPrefsImpl(context)
        runBlocking { prefs.setConfig(PasteBackendConfig(backend = AttachmentBackend.SOJU_FILEHOST, stripMetadata = false)) }
        val viewModel =
            AttachmentViewModel(
                prefs,
                batchUploader { source, config, uploadContext ->
                    attempts.add(uploadContext.expectedSojuFileHostUrl)
                    assertEquals(12L, uploadContext.networkId)
                    assertEquals(AttachmentBackend.SOJU_FILEHOST, config.backend)
                    UploadRecord("$endpoint${source.name}", config.backend, source.name)
                },
            )
        try {
            viewModel.queueBatch(42, listOf(PendingShare.File(Uri.fromFile(file), "text/plain")))
            val request = checkNotNull(viewModel.batchRequest.value)
            compose.setContent {
                MotdTheme {
                    AttachmentBatchSheets(
                        request = request,
                        networkId = 12L,
                        sojuFileHostUrl = advertised,
                        onFinished = { false },
                        viewModel = viewModel,
                    )
                }
            }
            awaitBatch(viewModel)
            val upload = compose.onNodeWithTag("attachment-batch-upload")
            upload.assertIsNotEnabled()
            compose.runOnIdle { advertised = endpoint }
            compose.onNodeWithText(endpoint).assertExists()
            upload.assertIsEnabled()
            compose.runOnIdle { assertTrue(attempts.isEmpty()) }
            upload.performClick()
            awaitBatch(viewModel)
            assertEquals(listOf(endpoint), attempts)
        } finally {
            viewModel.viewModelScope.cancel()
            file.delete()
        }
    }

    @Test
    fun sharedBatchRevalidatesSojuAndSettingsBetweenFilesAndGuardsRapidRetry() {
        val first = batchFixture("first.txt")
        val second = batchFixture("second.txt")
        val advertised = "https://irc.example/filehost/"
        val newAdvertised = "https://elsewhere.example/new"
        val target = AttachmentBatchTarget(12, advertised, preferSojuFileHost = true)
        val originalSettings = PasteBackendConfig(stripMetadata = false)
        val settings = AttachmentPrefsImpl(context)
        runBlocking { settings.setConfig(originalSettings) }
        val firstTransfer = CompletableDeferred<Unit>()
        val firstTransferStarted = CompletableDeferred<Unit>()
        val attempts = mutableListOf<String>()
        val destinations = mutableListOf<Pair<String?, Boolean>>()
        val resolver = context.contentResolver
        val viewModel =
            AttachmentViewModel(
                settings,
                batchUploader { source, config, uploadContext ->
                    attempts.add(source.name)
                    assertEquals(AttachmentBackend.SOJU_FILEHOST, config.backend)
                    destinations.add(uploadContext.expectedSojuFileHostUrl to config.stripMetadata)
                    if (source.name == first.name) {
                        firstTransferStarted.complete(Unit)
                        firstTransfer.await()
                    }
                    if (source.name == second.name && attempts.size == 2) throw IOException("Retry this file")
                    UploadRecord("https://irc.example/${source.name}", config.backend, source.name)
                },
            )
        try {
            compose.setContent {}
            compose.runOnIdle {
                viewModel.queueBatch(42, listOf(first, second).map { PendingShare.File(Uri.fromFile(it), "text/plain") })
                viewModel.reviewBatch(viewModel.batchRequest.value!!.id, target, resolver)
            }
            val initial = awaitBatch(viewModel)
            compose.runOnIdle { viewModel.uploadBatch(initial, context) }
            awaitBatchCondition { firstTransferStarted.isCompleted }
            compose.runOnIdle {
                val active = viewModel.batchReview.value
                viewModel.reviewBatch(initial.request.id, target, resolver)
                assertSame(active, viewModel.batchReview.value)
                assertFalse(viewModel.finishBatch(initial.request.id, addLinks = true) { error("Batch still working") })
                viewModel.updateBatchTarget(initial.request.id, target.copy(sojuFileHostUrl = newAdvertised))
                firstTransfer.complete(Unit)
            }
            val partial = awaitBatch(viewModel)
            assertEquals(listOf(first.name), attempts)
            assertTrue(partial.rows[0].status is AttachmentBatchStatus.Uploaded)
            assertEquals(R.string.upload_batch_destination_changed, (partial.rows[1].status as AttachmentBatchStatus.Failed).reason)

            runBlocking { settings.setConfig(originalSettings.copy(stripMetadata = true)) }
            compose.runOnIdle {
                viewModel.retryBatch(partial, 1, context)
                assertSame(partial, viewModel.batchReview.value)
                viewModel.reviewChangedDestination(partial)
            }
            val refreshed = awaitBatch(viewModel)
            assertEquals(listOf(first.name), attempts)
            assertFalse(refreshed.started)
            assertEquals(newAdvertised, refreshed.destination?.endpoint)
            assertEquals(partial.rows[0], refreshed.rows[0])
            compose.runOnIdle { viewModel.uploadBatch(refreshed, context) }
            val failed = awaitBatch(viewModel)
            assertTrue(failed.rows[1].status is AttachmentBatchStatus.Failed)
            compose.runOnIdle {
                viewModel.retryBatch(failed, 1, context)
                viewModel.retryBatch(failed, 1, context)
            }
            val complete = awaitBatch(viewModel)
            compose.runOnIdle {
                assertEquals(listOf(first.name, second.name, second.name), attempts)
                assertEquals(listOf(advertised to false, newAdvertised to true, newAdvertised to true), destinations)
                val accepted =
                    viewModel.finishBatch(complete.request.id, addLinks = true) { urls ->
                        assertEquals(listOf("https://irc.example/${first.name}", "https://irc.example/${second.name}"), urls)
                        assertFalse(viewModel.finishBatch(complete.request.id, addLinks = true) { error("Reentrant completion") })
                        true
                    }
                assertTrue(accepted)
            }
        } finally {
            viewModel.viewModelScope.cancel()
            first.delete()
            second.delete()
        }
    }

    @Test
    fun sharedBatchStopKeepsTheCurrentReceiptAndSkipsTheRemainingFile() {
        val fixture = batchFixture("stop-upload.txt")
        val transferStarted = CompletableDeferred<Unit>()
        val finishTransfer = CompletableDeferred<Unit>()
        val viewModel =
            AttachmentViewModel(
                AttachmentPrefsImpl(context),
                batchUploader { source, config, _ ->
                    check(transferStarted.complete(Unit)) { "Stop must not start the second transfer" }
                    finishTransfer.await()
                    UploadRecord("https://files.example/finished", config.backend, source.name)
                },
            )
        val resolver = context.contentResolver
        try {
            compose.setContent {}
            compose.runOnIdle {
                val file = PendingShare.File(Uri.fromFile(fixture), "text/plain")
                viewModel.queueBatch(42, listOf(file, file))
                viewModel.reviewBatch(viewModel.batchRequest.value!!.id, AttachmentBatchTarget(null, null, false), resolver)
            }
            val initial = awaitBatch(viewModel)
            compose.runOnIdle { viewModel.uploadBatch(initial, context) }
            awaitBatchCondition { transferStarted.isCompleted }
            compose.runOnIdle {
                viewModel.stopBatch(initial.request.id)
                finishTransfer.complete(Unit)
            }
            val stopped = awaitBatch(viewModel)
            assertTrue(stopped.rows[0].status is AttachmentBatchStatus.Uploaded)
            assertEquals(AttachmentBatchStatus.Ready, stopped.rows[1].status)
            compose.runOnIdle {
                assertTrue(viewModel.finishBatch(stopped.request.id, addLinks = true) { it == listOf("https://files.example/finished") })
            }
        } finally {
            viewModel.viewModelScope.cancel()
            fixture.delete()
        }
    }

    @Test
    fun sharedBatchDetectsGenericImagesAndBindsSendOriginalToReviewedBytes() {
        val image = batchFixture("batch-image.bin")
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).also { bitmap ->
            image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        val original = image.readBytes() + byteArrayOf(1)
        val updated = original.copyOf().also { it[it.lastIndex] = 2 }
        image.writeBytes(original)
        val prefs = AttachmentPrefsImpl(context)
        runBlocking { prefs.setConfig(PasteBackendConfig(stripMetadata = false, stripHostedImageMetadata = true)) }
        val snapshots = mutableListOf<File>()
        val viewModel =
            AttachmentViewModel(
                prefs,
                batchUploader { source, config, uploadContext ->
                    snapshots.add(source.file)
                    assertEquals("image/png", source.mimeType)
                    assertTrue(config.stripMetadata)
                    if (!uploadContext.allowOriginalMetadata) throw MetadataNotSupportedException()
                    image.writeBytes(original)
                    assertArrayEquals(updated, source.file.readBytes())
                    UploadRecord("https://files.example/photo", config.backend, source.name)
                },
            )
        try {
            compose.setContent {}
            compose.runOnIdle {
                val file = PendingShare.File(Uri.fromFile(image), "application/octet-stream")
                viewModel.queueBatch(42, listOf(file))
                viewModel.reviewBatch(viewModel.batchRequest.value!!.id, AttachmentBatchTarget(null, null, false), context.contentResolver)
            }
            val initial = awaitBatch(viewModel)
            compose.runOnIdle { viewModel.uploadBatch(initial, context) }
            val detected = awaitBatch(viewModel)
            assertTrue(snapshots.isEmpty())
            assertEquals("image/png", detected.rows[0].source?.mimeType)
            assertEquals(R.string.upload_batch_file_changed, (detected.rows[0].status as AttachmentBatchStatus.Failed).reason)

            compose.runOnIdle { viewModel.retryBatch(detected, 0, context) }
            val firstWarning = awaitBatch(viewModel)
            assertTrue((firstWarning.rows[0].status as AttachmentBatchStatus.Failed).needsOriginalConsent)
            assertFalse(snapshots.single().exists())

            image.writeBytes(updated)
            compose.runOnIdle { viewModel.retryBatch(firstWarning, 0, context, allowOriginal = true) }
            val changed = awaitBatch(viewModel)
            assertEquals(1, snapshots.size)
            assertEquals(R.string.upload_batch_file_changed, (changed.rows[0].status as AttachmentBatchStatus.Failed).reason)

            compose.runOnIdle { viewModel.retryBatch(changed, 0, context) }
            val secondWarning = awaitBatch(viewModel)
            compose.runOnIdle { viewModel.retryBatch(secondWarning, 0, context, allowOriginal = true) }
            assertTrue(awaitBatch(viewModel).rows[0].status is AttachmentBatchStatus.Uploaded)
            assertEquals(3, snapshots.size)
            assertTrue(snapshots.none(File::exists))
        } finally {
            viewModel.viewModelScope.cancel()
            image.delete()
        }
    }

    @Test
    fun sharedBatchRejectsSameSizeReplacementBeforeFirstUpload() {
        val file = batchFixture("changed-before-upload.txt")
        val uploads = mutableListOf<String>()
        val viewModel =
            AttachmentViewModel(
                AttachmentPrefsImpl(context),
                batchUploader { source, config, _ ->
                    uploads.add(source.file.readText())
                    UploadRecord("https://files.example/changed", config.backend, source.name)
                },
            )
        try {
            compose.setContent {}
            compose.runOnIdle {
                viewModel.queueBatch(42, listOf(PendingShare.File(Uri.fromFile(file), "text/plain")))
                viewModel.reviewBatch(viewModel.batchRequest.value!!.id, AttachmentBatchTarget(null, null, false), context.contentResolver)
            }
            val reviewed = awaitBatch(viewModel)
            val reviewedRow = reviewed.rows.single()
            assertEquals(7L, reviewedRow.source?.size)
            assertEquals("text/plain", reviewedRow.source?.mimeType)
            assertTrue(reviewedRow.reviewedDigest != null)

            file.writeText("replace")
            compose.runOnIdle { viewModel.uploadBatch(reviewed, context) }
            val changed = awaitBatch(viewModel)
            assertTrue(uploads.isEmpty())
            assertEquals(reviewed.rows.single().source, changed.rows.single().source)
            assertEquals(R.string.upload_batch_file_changed, (changed.rows.single().status as AttachmentBatchStatus.Failed).reason)

            compose.runOnIdle { viewModel.retryBatch(changed, 0, context) }
            assertTrue(awaitBatch(viewModel).rows.single().status is AttachmentBatchStatus.Uploaded)
            assertEquals(listOf("replace"), uploads)
        } finally {
            viewModel.viewModelScope.cancel()
            file.delete()
        }
    }

    @Test
    fun sharedBatchCompressionKeepsEachOriginalAndRejectsChangedCompressedBytes() {
        val mib = 1024L * 1024
        val originals =
            listOf("batch-first-video.mp4", "batch-second-video.mp4").map { name ->
                context.cacheDir.resolve(name).also { file -> RandomAccessFile(file, "rw").use { it.setLength(2 * mib) } }
            }
        val prefs = AttachmentPrefsImpl(context)
        runBlocking { prefs.setConfig(PasteBackendConfig(sizeLimitBytes = mib, stripMetadata = false)) }
        val outputs = mutableListOf<File>()
        val uploads = mutableListOf<String>()
        var visible by mutableStateOf(true)
        val viewModel =
            AttachmentViewModel(
                prefs,
                batchUploader { source, config, _ ->
                    uploads.add(source.name)
                    assertEquals("encoded", source.file.readText())
                    UploadRecord("https://files.example/${source.name}", config.backend, source.name)
                },
            ) { _, source, _ ->
                File.createTempFile("batch-encoded-", ".mp4", context.cacheDir).let { file ->
                    file.writeText("encoded")
                    outputs.add(file)
                    CompressedUploadVideo(AttachmentSource.LocalFile(file, (source as AttachmentSource.Document).name, "video/mp4"))
                }
            }
        try {
            viewModel.queueBatch(42, originals.map { PendingShare.File(Uri.fromFile(it), "video/mp4") })
            val request = checkNotNull(viewModel.batchRequest.value)
            compose.setContent {
                MotdTheme {
                    if (visible) {
                        AttachmentBatchSheets(
                            request = request,
                            networkId = 21L,
                            sojuFileHostUrl = null,
                            onFinished = { true },
                            viewModel = viewModel,
                        )
                    }
                }
            }
            awaitBatch(viewModel)
            val upload = compose.onNodeWithTag("attachment-batch-upload")
            upload.assertIsNotEnabled()
            compose.onNodeWithTag("attachment-batch-compress-to-fit-0").performScrollTo().performClick()
            awaitBatch(viewModel)
            compose.onNodeWithTag("attachment-batch-compression-ready-0").performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("attachment-batch-compression-keep-original-0").performScrollTo().performClick()
            compose.runOnIdle { assertFalse(outputs.single().exists()) }
            upload.assertIsNotEnabled()

            compose.onNodeWithTag("attachment-batch-compress-to-fit-0").performScrollTo().performClick()
            awaitBatch(viewModel)
            compose.onNodeWithTag("attachment-batch-compress-to-fit-1").performScrollTo().performClick()
            awaitBatch(viewModel)
            compose.onNodeWithTag("attachment-batch-compression-ready-1").performScrollTo().assertIsDisplayed()
            compose.runOnIdle {
                assertTrue(uploads.isEmpty())
                outputs[1].writeText("changed")
            }
            upload.assertIsEnabled().performClick()
            val finished = awaitBatch(viewModel)
            assertEquals(R.string.upload_batch_file_changed, (finished.rows[0].status as AttachmentBatchStatus.Failed).reason)
            assertTrue(finished.rows[1].status is AttachmentBatchStatus.Uploaded)
            compose.runOnIdle {
                assertEquals(listOf(originals[1].name), uploads)
                assertTrue(outputs.none(File::exists))
            }
            compose.onNodeWithTag("attachment-batch-compress-to-fit-0").performScrollTo().performClick()
            awaitBatch(viewModel)
            compose.onNodeWithTag("attachment-batch-compression-ready-0").performScrollTo().assertIsDisplayed()
            compose.runOnIdle { visible = false }
            compose.waitForIdle()
            compose.runOnIdle {
                assertEquals(listOf(originals[1].name), uploads)
                assertTrue(outputs.none(File::exists))
                assertTrue(originals.all { it.length() == 2 * mib })
            }
        } finally {
            viewModel.viewModelScope.cancel()
            outputs.forEach(File::delete)
            originals.forEach(File::delete)
        }
    }

    @Test
    fun batchCompressionLatchesDestinationChangesWhileTheFirstReceiptIsPending() {
        val mib = 1024L * 1024
        val originals =
            List(2) {
                File.createTempFile("queued-original-", ".mp4", context.cacheDir).also { file ->
                    RandomAccessFile(file, "rw").use { it.setLength(2 * mib) }
                }
            }
        val prefs = AttachmentPrefsImpl(context)
        runBlocking { prefs.setConfig(PasteBackendConfig(sizeLimitBytes = mib, stripMetadata = false)) }
        val staged = CompletableDeferred<File>()
        val releaseFirst = CompletableDeferred<Unit>()
        val attempts = mutableListOf<String>()
        val viewModel =
            AttachmentViewModel(
                prefs,
                batchUploader { source, config, _ ->
                    attempts.add(source.name)
                    staged.complete(source.file)
                    releaseFirst.await()
                    assertEquals("approved ${originals.first().name}", source.file.readText())
                    UploadRecord("https://files.example/${source.name}", config.backend, source.name)
                },
            ) { _, source, _ ->
                val name = (source as AttachmentSource.Document).name
                val file = File.createTempFile("queued-compressed-", ".mp4", context.cacheDir).apply { writeText("approved $name") }
                CompressedUploadVideo(AttachmentSource.LocalFile(file, name, "video/mp4"))
            }
        val originalTarget = AttachmentBatchTarget(21L, null, false)
        try {
            compose.setContent {}
            viewModel.queueBatch(42, originals.map { PendingShare.File(Uri.fromFile(it), "video/mp4") })
            val request = checkNotNull(viewModel.batchRequest.value)
            compose.runOnIdle { viewModel.reviewBatch(request.id, originalTarget, context.contentResolver) }
            repeat(originals.size) { index ->
                val review = awaitBatch(viewModel)
                compose.runOnIdle { viewModel.compressBatchVideo(review, index, context) }
            }
            val reviewed = awaitBatch(viewModel)
            val copies = reviewed.rows.map { checkNotNull(it.compressedSource).file }
            compose.runOnIdle { viewModel.uploadBatch(reviewed, context) }
            awaitBatchCondition { staged.isCompleted }
            val activeSnapshot = runBlocking { staged.await() }
            compose.runOnIdle {
                viewModel.updateBatchTarget(request.id, originalTarget.copy(networkId = 22L))
                viewModel.updateBatchTarget(request.id, originalTarget)
                assertTrue(viewModel.batchReview.value?.destinationChanged == true)
                assertTrue(copies.none(File::exists))
                assertTrue(activeSnapshot.exists())
            }
            releaseFirst.complete(Unit)
            val finished = awaitBatch(viewModel)
            assertTrue(finished.rows.first().status is AttachmentBatchStatus.Uploaded)
            assertNull(finished.rows.last().compressedSource)
            assertEquals(listOf(originals.first().name), attempts)
            assertFalse(activeSnapshot.exists())
        } finally {
            releaseFirst.complete(Unit)
            compose.runOnIdle { viewModel.batchRequest.value?.let { viewModel.leaveBatchCompression(it.id) } }
            viewModel.viewModelScope.cancel()
            originals.forEach(File::delete)
        }
    }

    private fun awaitBatch(viewModel: AttachmentViewModel): AttachmentBatchReview {
        awaitBatchCondition { viewModel.batchReview.value?.busy == false }
        return checkNotNull(viewModel.batchReview.value)
    }

    private fun awaitBatchCondition(condition: () -> Boolean) {
        compose.waitUntil(5_000) {
            // waitUntil advances the Compose clock, but Robolectric also has to drain Android Main
            // to resume the ViewModel after resolver IO.
            compose.waitForIdle()
            condition()
        }
    }

    private fun batchFixture(name: String): File =
        context.cacheDir.resolve("image-clipboard/$name").also {
            it.parentFile!!.mkdirs()
            it.writeText("fixture")
        }

    private fun batchUploader(
        upload: suspend (AttachmentSource.LocalFile, PasteBackendConfig, AttachmentUploadContext) -> UploadRecord,
    ): AttachmentUploader =
        object : AttachmentUploader {
            override fun upload(
                source: AttachmentSource,
                config: PasteBackendConfig,
                context: AttachmentUploadContext,
            ) = flow {
                emit(UploadProgress.Complete(upload(source as AttachmentSource.LocalFile, config, context)))
            }

            override suspend fun delete(record: UploadRecord) = error("No deletes expected")
        }

    private fun showConditionalAttachments(
        currentDraft: String = "",
        directFileTransferAvailable: Boolean = false,
        sojuFileHostUrl: () -> String? = { null },
        preferSojuFileHost: Boolean = false,
        networkId: Long? = null,
        startWithCurrentDraft: Boolean = false,
        uploadFailure: (() -> Throwable)? = null,
        onOpenNetworkSettings: (Long) -> Unit = {},
        pasteIntoComposer: Boolean = false,
        onUploadAttempt: () -> Unit = {},
        prefs: AttachmentPrefs? = null,
        expectedUploadBackend: AttachmentBackend = AttachmentBackend.SOJU_FILEHOST,
        onInsertUrl: (String) -> Unit = {},
        onUploaded: ((UploadRecord) -> Unit)? = null,
        testUploader: AttachmentUploader? = null,
        imageOnly: Boolean = false,
        onDeleteAttempt: () -> Unit = {},
    ): AttachmentViewModel {
        val viewModel =
            AttachmentViewModel(
                prefs =
                    prefs ?: object : AttachmentPrefs {
                        override val config = flowOf(PasteBackendConfig())
                        override val recentUploads = flowOf(emptyList<UploadRecord>())

                        override suspend fun setConfig(config: PasteBackendConfig) = Unit

                        override suspend fun updateConfig(transform: (PasteBackendConfig) -> PasteBackendConfig) = Unit

                        override suspend fun addUpload(record: UploadRecord) = Unit

                        override suspend fun updateUploadPreview(
                            record: UploadRecord,
                            preview: LocalUploadPreview,
                        ) = Unit

                        override suspend fun setUploadFavorite(
                            url: String,
                            favorite: Boolean,
                        ) = Unit

                        override suspend fun removeUpload(url: String) = Unit

                        override suspend fun clearUploadHistory() = Unit
                    },
                uploader =
                    testUploader ?: object : AttachmentUploader {
                        override fun upload(
                            source: AttachmentSource,
                            config: PasteBackendConfig,
                            context: AttachmentUploadContext,
                        ): Flow<UploadProgress> {
                            onUploadAttempt()
                            return if (uploadFailure == null) {
                                error("Source selection must not upload")
                            } else {
                                flow {
                                    assertEquals(networkId, context.networkId)
                                    assertEquals(expectedUploadBackend, config.backend)
                                    throw uploadFailure()
                                }
                            }
                        }

                        override suspend fun delete(record: UploadRecord) {
                            onDeleteAttempt()
                            error("Source selection must not delete uploads")
                        }
                    },
            )
        val registryOwner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry = pickerRegistry
            }
        compose.setContent {
            DisposableEffect(viewModel) {
                onDispose { viewModel.viewModelScope.cancel() }
            }
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                MotdTheme {
                    var open by remember { mutableStateOf(!pasteIntoComposer) }
                    var pastedFile by remember { mutableStateOf<PendingShare.File?>(null) }
                    var draft by remember { mutableStateOf(TextFieldValue(currentDraft, TextRange(currentDraft.length))) }
                    if (pasteIntoComposer) {
                        Composer(
                            value = draft,
                            onValueChange = { draft = it },
                            onSend = { error("Paste must not send") },
                            enabled = true,
                            onImageContent = { uri, mime ->
                                pastedFile = PendingShare.File(uri, mime)
                                open = true
                                true
                            },
                        )
                    }
                    var directFile by remember { mutableStateOf<Uri?>(null) }
                    if (open) {
                        Box(Modifier.testTag("attachment_owner")) {
                            AttachmentSheets(
                                open = open,
                                currentDraft = currentDraft,
                                networkId = networkId,
                                sojuFileHostUrl = sojuFileHostUrl(),
                                startWithCurrentDraft = startWithCurrentDraft,
                                preferSojuFileHost = preferSojuFileHost,
                                sharedFile = pastedFile,
                                directFileTransferAvailable = directFileTransferAvailable,
                                imageOnly = imageOnly,
                                onDismiss = { open = false },
                                onInsertUrl = onInsertUrl,
                                onReplaceDraft = {},
                                onOpenNetworkSettings = onOpenNetworkSettings,
                                onDirectFile = { directFile = it },
                                viewModel = viewModel,
                                onUploaded = onUploaded,
                            )
                        }
                    }
                    directFile?.let { Text(it.toString()) }
                }
            }
        }
        return viewModel
    }

    private fun awaitConfirmation() {
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("attachment_upload").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun returnFromFilePicker(uri: Uri?) {
        compose.runOnIdle {
            pickerRegistry.dispatchResult(
                pickerRequestCode,
                if (uri == null) Activity.RESULT_CANCELED else Activity.RESULT_OK,
                uri?.let { Intent().setData(it) },
            )
        }
    }
}
