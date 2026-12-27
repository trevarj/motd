package io.github.trevarj.motd.ui.imageviewer

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.trevarj.motd.R
import io.github.trevarj.motd.attachment.HostedImageSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException

/** Main-thread owner tied to one reviewed snapshot, never saved to a Bundle. Rotation
 * can replace the dialog without losing history, duplicating a render or reopening a URI. */
internal class ImageEditorSession(
    val source: HostedImageSnapshot,
    private val scope: CoroutineScope,
) : Closeable {
    private val worker = Mutex()
    private var work: Job? = null
    var image by mutableStateOf<EditorImage?>(null)
        private set
    var document by mutableStateOf<EditDocument?>(null)
        private set
    var result by mutableStateOf<EditedImage?>(null)
        private set
    var rendering by mutableStateOf(false)
        private set
    var layers by mutableStateOf<BlurLayers?>(null)
        private set
    var error by mutableStateOf<Int?>(null)
        private set
    var effectFailed by mutableStateOf(false)
        private set

    init {
        work =
            scope.launch {
                attempt(R.string.image_edit_unavailable) {
                    val loaded = onWorker { decodeEditorImage(source) }
                    image = loaded
                    document = EditDocument(loaded.frame)
                }
            }
    }

    /** Scoped to the visible editing canvas; failed effects are never silently omitted. */
    suspend fun updateBlurs(
        input: BlurInput,
        levels: Set<Int>,
    ) {
        effectFailed = false
        if (levels.isEmpty()) {
            layers = null
            return
        }
        val loaded = image ?: return
        val prior = layers
        attempt(R.string.image_edit_failed) {
            layers = onWorker { prepareBlurs(loaded, input, levels, prior) }
        }
        effectFailed = error != null
    }

    fun review() {
        val edit = document ?: return
        val loaded = image ?: return
        if (!edit.dirty || edit.cropping || result != null || rendering) return
        val page = edit.page
        val prior = layers
        rendering = true
        error = null
        work =
            scope.launch {
                var staged: EditedImage? = null
                try {
                    attempt(R.string.image_edit_failed) {
                        onWorker {
                            val levels = page.blurLevels()
                            val effects = if (levels.isEmpty()) null else prepareBlurs(loaded, BlurInput(page.frame, page.covers), levels, prior)
                            staged = stageEditedImage(source, loaded, page, effects)
                        }
                        result = staged
                        staged = null
                    }
                } finally {
                    // withContext can discard a finished result on cancellation while switching threads.
                    staged?.close()
                    if (work === currentCoroutineContext()[Job]) rendering = false
                }
            }
    }

    fun resumeEditing() {
        if (rendering) work?.cancel()
        rendering = false
        error = null
        result?.close()
        result = null
    }

    /** Only the explicit Use Edited Copy action transfers the owner reference. */
    fun takeResult(): HostedImageSnapshot? {
        val ready = result ?: return null
        result = null
        return ready.snapshot
    }

    override fun close() {
        work?.cancel()
        result?.close()
        result = null
        layers = null
        image = null
        document = null
    }

    private suspend fun <T> onWorker(block: suspend () -> T): T =
        worker.withLock {
            val lease = source.retain() ?: throw IOException("Image review expired")
            lease.use { withContext(Dispatchers.IO) { block() } }
        }

    private suspend fun attempt(
        @StringRes failure: Int,
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: EditorImageTooLarge) {
            error = R.string.image_edit_too_large
        } catch (_: OutOfMemoryError) {
            // Some otherwise valid images exceed the available native decoder budget.
            error = R.string.image_edit_too_large
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            error = failure
        }
    }
}
