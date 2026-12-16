package io.github.trevarj.motd.ui.about

import android.content.Context
import android.content.ContextWrapper
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.attachment.AttachmentPrefs
import io.github.trevarj.motd.attachment.AttachmentPrefsImpl
import io.github.trevarj.motd.attachment.AttachmentSource
import io.github.trevarj.motd.attachment.AttachmentUploadContext
import io.github.trevarj.motd.attachment.AttachmentUploader
import io.github.trevarj.motd.attachment.PasteBackendConfig
import io.github.trevarj.motd.attachment.UploadProgress
import io.github.trevarj.motd.attachment.UploadRecord
import io.github.trevarj.motd.data.repo.NetworkRepository
import io.github.trevarj.motd.diagnostics.DiagnosticLogger
import io.github.trevarj.motd.gesture.FakeNetworks
import io.github.trevarj.motd.testing.NoopConnectionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.OutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@OptIn(ExperimentalCoroutinesApi::class)
class AboutDiagnosticsViewModelTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun confirmedUploadStreamsTheLogToTheReviewedProviderEvenIfSettingsChange() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val models = ViewModelStore()
            Dispatchers.setMain(dispatcher)
            try {
                val cache = temporary.newFolder()
                val context =
                    object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
                        override fun getCacheDir(): File = cache
                    }
                val log = "# motd diagnostic log\nstartup ready\n"
                var exports = 0
                val logger =
                    object : DiagnosticLogger by DiagnosticLogger.Noop {
                        override suspend fun exportTo(output: OutputStream) {
                            exports++
                            output.write(log.toByteArray())
                        }
                    }
                val reviewedConfig =
                    PasteBackendConfig(
                        backend = AttachmentBackend.CUSTOM_0X0,
                        customEndpoint = "https://files.example:8443/upload?key=private",
                        username = "upload-user",
                        password = "upload-secret",
                    )
                val selected = MutableStateFlow(reviewedConfig)
                val prefs =
                    object : AttachmentPrefs by AttachmentPrefsImpl(context) {
                        override val config = selected
                    }
                val networks =
                    object : NetworkRepository by FakeNetworks() {
                        override fun observeNetworks() = error("A non-Soju review must not query IRC networks")
                    }
                val uploadedUrl = "https://files.example/result"
                val uploader =
                    object : AttachmentUploader {
                        override fun upload(
                            source: AttachmentSource,
                            config: PasteBackendConfig,
                            context: AttachmentUploadContext,
                        ) = flow {
                            val diagnostic = source as AttachmentSource.LocalFile
                            assertEquals("text/plain", diagnostic.mimeType)
                            assertEquals(log, diagnostic.file.readText())
                            assertEquals(reviewedConfig.copy(endpoint = reviewedConfig.customEndpoint, stripMetadata = false), config)
                            emit(UploadProgress.Complete(UploadRecord(uploadedUrl, config.backend, diagnostic.name)))
                        }

                        override suspend fun delete(record: UploadRecord) = Unit
                    }
                val model = AboutViewModel(context, logger, dispatcher, prefs, uploader, networks, NoopConnectionManager())
                models.put("about", model)
                backgroundScope.launch { model.state.collect {} }

                model.prepareDiagnosticUpload()
                runCurrent()
                assertEquals(DiagnosticUploadState.Review(AttachmentBackend.CUSTOM_0X0, "files.example:8443"), model.state.value.upload)
                assertEquals(0, exports)
                assertTrue(cache.listFiles()!!.isEmpty())

                selected.value = PasteBackendConfig(backend = AttachmentBackend.CNET)
                model.confirmDiagnosticUpload(null)
                runCurrent()

                assertEquals(DiagnosticUploadState.Uploaded(uploadedUrl), model.state.value.upload)
                assertEquals(1, exports)
                assertTrue(cache.listFiles()!!.isEmpty())
            } finally {
                models.clear()
                Dispatchers.resetMain()
            }
        }
}
