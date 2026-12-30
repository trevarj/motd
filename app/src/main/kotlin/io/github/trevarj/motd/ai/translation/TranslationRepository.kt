package io.github.trevarj.motd.ai.translation

import android.content.Context
import android.os.Build
import android.os.CancellationSignal
import android.os.Process
import android.os.storage.StorageManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.ai.AiExecutionCoordinator
import io.github.trevarj.motd.ai.AiLabsException
import io.github.trevarj.motd.ai.AiLabsFailureKind
import io.github.trevarj.motd.ai.isValidAiText
import io.github.trevarj.motd.ai.openModelDownload
import io.github.trevarj.motd.ai.translate.NativeTranslationRuntime
import io.github.trevarj.motd.di.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Optional
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.TimeSource

private val Context.translationDataStore by preferencesDataStore("local_translation")
private val ENABLED = booleanPreferencesKey("enabled")
private val INCOMING = stringPreferencesKey("incoming")
private val DRAFTS = stringPreferencesKey("drafts")
private val SHOW_TOOLS = booleanPreferencesKey("show_draft_tools")
private val GOOGLE_SELECTED = booleanPreferencesKey("google_selected")
private val GOOGLE_INCOMING = stringPreferencesKey("google_incoming")
private val GOOGLE_DRAFTS = stringPreferencesKey("google_drafts")
private const val STAGING = "pending-"
private const val WARM_REPEATS = 20

internal data class TranslationLease(
    val direction: TranslationDirection,
    val version: Long,
)

@Singleton
class TranslationRepository internal constructor(
    private val store: DataStore<Preferences>,
    private val directory: File,
    private val coordinator: AiExecutionCoordinator,
    private val scope: CoroutineScope,
    val supported: Boolean,
    private val tryAllocateBytes: (File, Long) -> Boolean,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val catalog: List<PinnedTranslationPack> = pinnedTranslationPacks,
    private val open: (String, CancellationSignal) -> InputStream = { url, signal -> openModelDownload(url, signal, mozillaAttachment = true) },
    private val infer: suspend (File, String) -> String = { file, text -> NativeTranslationRuntime.translate(file, text) },
    private val google: GoogleTranslation? = null,
) {
    @Inject
    internal constructor(
        @ApplicationContext context: Context,
        coordinator: AiExecutionCoordinator,
        @ApplicationScope scope: CoroutineScope,
        google: Optional<GoogleTranslation>,
    ) : this(
        context.translationDataStore,
        File(context.noBackupFilesDir, "translation-models"),
        coordinator,
        scope,
        Process.is64Bit() && Build.SUPPORTED_64_BIT_ABIS.any { it == "arm64-v8a" || it == "x86_64" },
        { directory, requiredBytes ->
            val storage = checkNotNull(context.getSystemService(StorageManager::class.java))
            val volume = storage.getUuidForPath(directory)
            if (requiredBytes > storage.getAllocatableBytes(volume)) {
                false
            } else {
                try {
                    storage.allocateBytes(volume, requiredBytes)
                    true
                } catch (_: IOException) {
                    false
                }
            }
        },
        google = google.orElse(null),
    )

    val packs: List<TranslationPack> = catalog.map { it.pack }
    private val mutableState = MutableStateFlow(TranslationSettings(loadState = TranslationLoadState.LOADING))
    val state: StateFlow<TranslationSettings> = mutableState.asStateFlow()
    private val mutableDownload = MutableStateFlow<TranslationDownload?>(null)
    val download: StateFlow<TranslationDownload?> = mutableDownload.asStateFlow()
    private val mutableVersion = MutableStateFlow(0L)
    internal val version: StateFlow<Long> = mutableVersion.asStateFlow()
    private val edits = Mutex()
    private val policy = Any()
    internal val googlePacks =
        google?.let { engine ->
            GoogleLanguagePacks(engine, scope, io) {
                synchronized(policy) { mutableVersion.value++ }
            }
        }
    private val initialized = scope.async(io) { loadSettings() }

    private suspend fun loadSettings() {
        val prefs =
            try {
                store.data.first()
            } catch (_: IOException) {
                publish(TranslationSettings(loadState = TranslationLoadState.FAILED))
                return
            }
        directory.listFiles { file -> file.name.startsWith(STAGING) }?.forEach { it.deleteRecursively() }
        val installed = if (supported) catalog.filter { it.isInstalled() }.mapTo(mutableSetOf()) { it.pack.direction } else emptySet()
        publish(
            TranslationSettings(
                enabled = prefs[ENABLED] == true && installed.isNotEmpty(),
                incoming = installed.firstOrNull { it.id == prefs[INCOMING] },
                drafts = installed.firstOrNull { it.id == prefs[DRAFTS] },
                installed = installed,
                showToolsAfterDictation = prefs[SHOW_TOOLS] ?: true,
                google =
                    google?.let { engine ->
                        GoogleTranslationSettings(
                            languages = engine.languages,
                            badge = engine.badge,
                            selected = prefs[GOOGLE_SELECTED] ?: (prefs[ENABLED] == null),
                            incoming = prefs[GOOGLE_INCOMING]?.takeIf { it in engine.languages },
                            drafts = prefs[GOOGLE_DRAFTS]?.takeIf { it in engine.languages },
                        )
                    },
            ),
        )
    }

    internal fun retryLoad() {
        scope.launch(io) {
            edits.withLock {
                if (state.value.loadState != TranslationLoadState.FAILED) return@withLock
                publish(TranslationSettings(loadState = TranslationLoadState.LOADING))
                loadSettings()
            }
        }
    }

    private suspend fun awaitSettings() {
        initialized.await()
        if (state.value.loadState != TranslationLoadState.READY) throw IOException("Translation settings unavailable")
    }

    suspend fun setEnabled(enabled: Boolean) {
        awaitSettings()
        edits.withLock {
            val old = state.value
            require(!enabled || supported && old.installed.isNotEmpty())
            if (old.enabled == enabled) return
            store.edit { it[ENABLED] = enabled }
            publish(old.copy(enabled = enabled))
            if (!enabled) coordinator.releaseCompactTranslation()
        }
    }

    suspend fun setScope(
        direction: TranslationDirection?,
        forDraft: Boolean,
    ) = editSettings {
        require(direction == null || direction in it.installed)
        if (forDraft) it.copy(drafts = direction) else it.copy(incoming = direction)
    }

    internal suspend fun selectGoogle(selected: Boolean) {
        editSettings { it.copy(google = requireNotNull(it.google).copy(selected = selected)) }
        if (selected) coordinator.releaseCompactTranslation()
    }

    internal suspend fun setGoogleTarget(
        target: String,
        forDraft: Boolean,
    ) = editSettings {
        val settings = requireNotNull(it.google)
        require(target in settings.languages)
        it.copy(google = if (forDraft) settings.copy(drafts = target) else settings.copy(incoming = target))
    }

    suspend fun setShowToolsAfterDictation(show: Boolean) = editSettings { it.copy(showToolsAfterDictation = show) }

    private suspend fun editSettings(transform: (TranslationSettings) -> TranslationSettings) {
        awaitSettings()
        edits.withLock {
            val old = state.value
            val next = transform(old)
            if (old == next) return
            store.edit { prefs ->
                if (old.incoming != next.incoming) prefs.setOrRemove(INCOMING, next.incoming?.id)
                if (old.drafts != next.drafts) prefs.setOrRemove(DRAFTS, next.drafts?.id)
                if (old.showToolsAfterDictation != next.showToolsAfterDictation) prefs[SHOW_TOOLS] = next.showToolsAfterDictation
                if (old.google != next.google) {
                    val settings = requireNotNull(next.google)
                    prefs[GOOGLE_SELECTED] = settings.selected
                    prefs.setOrRemove(GOOGLE_INCOMING, settings.incoming)
                    prefs.setOrRemove(GOOGLE_DRAFTS, settings.drafts)
                }
            }
            publish(next)
        }
    }

    private fun MutablePreferences.setOrRemove(
        key: Preferences.Key<String>,
        value: String?,
    ) {
        if (value == null) remove(key) else set(key, value)
    }

    private fun publish(next: TranslationSettings) =
        synchronized(policy) {
            val old = mutableState.value
            mutableState.value = next
            if (old.enabled != next.enabled || old.incoming != next.incoming || old.drafts != next.drafts ||
                old.google != next.google || !next.installed.containsAll(old.installed)
            ) {
                mutableVersion.value++
            }
        }

    suspend fun install(direction: TranslationDirection) {
        awaitSettings()
        require(supported)
        val pack = pack(direction)
        edits.withLock {
            if (direction in state.value.installed) return
            withContext(io) {
                if (!directory.exists() && !directory.mkdirs()) throw AiLabsException(AiLabsFailureKind.STORAGE_WRITE)
                val total = pack.pack.sizeBytes
                if (!tryAllocateBytes(directory, total)) throw AiLabsException(AiLabsFailureKind.INSUFFICIENT_SPACE)
                val staging = Files.createTempDirectory(directory.toPath(), STAGING).toFile()
                var received = 0L
                mutableDownload.value = TranslationDownload(direction, received, total)
                try {
                    for (asset in pack.assets) {
                        copyAsset(asset, File(staging, asset.fileName)) { bytes ->
                            mutableDownload.value = TranslationDownload(direction, received + bytes, total)
                        }
                        received += asset.sizeBytes
                    }
                    currentCoroutineContext().ensureActive()
                    val destination = packDirectory(pack)
                    if (destination.exists() && !destination.deleteRecursively()) throw AiLabsException(AiLabsFailureKind.STORAGE_WRITE)
                    Files.move(staging.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
                    val old = state.value
                    publish(old.copy(installed = old.installed + direction))
                } finally {
                    staging.deleteRecursively()
                    mutableDownload.value = null
                }
            }
        }
    }

    private suspend fun copyAsset(
        asset: TranslationAsset,
        destination: File,
        onProgress: (Long) -> Unit,
    ) = suspendCancellableCoroutine { continuation ->
        val signal = CancellationSignal()
        continuation.invokeOnCancellation { signal.cancel() }
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            open(asset.url, signal).use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (copied < asset.sizeBytes) {
                        continuation.context.ensureActive()
                        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), asset.sizeBytes - copied).toInt())
                        if (count < 0) throw AiLabsException(AiLabsFailureKind.CHECKSUM_MISMATCH)
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        copied += count
                        onProgress(copied)
                    }
                    if (input.read() != -1) throw AiLabsException(AiLabsFailureKind.CHECKSUM_MISMATCH)
                }
            }
            if (digest.digest().toHexString() != asset.sha256) throw AiLabsException(AiLabsFailureKind.CHECKSUM_MISMATCH)
            continuation.resume(Unit)
        } catch (failure: Exception) {
            continuation.resumeWithException(failure)
        }
    }

    suspend fun remove(direction: TranslationDirection) {
        awaitSettings()
        val pack = pack(direction)
        edits.withLock {
            val old = state.value
            if (direction !in old.installed) return
            val remaining = old.installed - direction
            val next =
                old.copy(
                    installed = remaining,
                    enabled = old.enabled && remaining.isNotEmpty(),
                    incoming = old.incoming.takeUnless { it == direction },
                    drafts = old.drafts.takeUnless { it == direction },
                )
            publish(next)
            try {
                coordinator.releaseCompactTranslation()
                withContext(io) {
                    if (!packDirectory(pack).deleteRecursively()) throw AiLabsException(AiLabsFailureKind.STORAGE_WRITE)
                }
            } catch (failure: Exception) {
                if (pack.isInstalled()) publish(old)
                throw failure
            }
            store.edit { prefs ->
                prefs[ENABLED] = next.enabled
                prefs.setOrRemove(INCOMING, next.incoming?.id)
                prefs.setOrRemove(DRAFTS, next.drafts?.id)
            }
        }
    }

    internal fun lease(
        forDraft: Boolean,
        requested: TranslationDirection?,
    ): TranslationLease? =
        synchronized(policy) {
            val settings = state.value
            val preferred = settings.direction(forDraft)
            val direction = requested ?: preferred
            if (settings.usesGoogle || !settings.enabled || preferred == null || direction !in settings.installed) return null
            TranslationLease(requireNotNull(direction), version.value)
        }

    internal fun isCurrent(lease: TranslationLease): Boolean =
        synchronized(policy) {
            version.value == lease.version && state.value.enabled && lease.direction in state.value.installed
        }

    internal fun applyIfCurrent(
        lease: TranslationLease,
        apply: () -> Boolean,
    ): Boolean = synchronized(policy) { isCurrent(lease) && apply() }

    internal fun applyIfVersion(
        expectedVersion: Long,
        apply: () -> Boolean,
    ): Boolean = synchronized(policy) { version.value == expectedVersion && apply() }

    internal suspend fun identifyLanguage(text: String): String? = withContext(io) { requireNotNull(google).identify(text) }

    internal suspend fun translateGoogle(
        direction: TranslationDirection,
        text: String,
    ): String = withContext(io) { requireNotNull(google).translate(direction, text) }

    internal suspend fun translate(
        lease: TranslationLease,
        text: String,
    ): String {
        require(text.isValidAiText(65_536) && text.isNotBlank())
        val model = packDirectory(pack(lease.direction))
        return coordinator.withCompactTranslation({ isCurrent(lease) }) {
            translateProse(text, lease.direction.source) { infer(model, it) }.also {
                if (!isCurrent(lease)) throw CancellationException()
            }
        }
    }

    suspend fun runBenchmark(direction: TranslationDirection): List<TranslationBenchmarkResult> {
        awaitSettings()
        val model = packDirectory(pack(direction))
        return coordinator.withCompactTranslation({ direction in state.value.installed }) {
            TranslationSampleLength.entries.map { length ->
                val sample = translationSample(direction.source, length)

                suspend fun run(): Long {
                    currentCoroutineContext().ensureActive()
                    val start = TimeSource.Monotonic.markNow()
                    check(translateProse(sample, direction.source) { infer(model, it) }.isNotBlank())
                    return start.elapsedNow().inWholeMilliseconds
                }
                NativeTranslationRuntime.trim()
                val cold = run()
                val warm = LongArray(WARM_REPEATS)
                for (i in warm.indices) warm[i] = run()
                warm.sort()
                TranslationBenchmarkResult(length, cold, (warm[9] + warm[10]) / 2, warm[18])
            }
        }
    }

    private fun pack(direction: TranslationDirection): PinnedTranslationPack = catalog.first { it.pack.direction == direction }

    private fun packDirectory(pack: PinnedTranslationPack): File = File(directory, pack.directoryName)

    private fun PinnedTranslationPack.isInstalled(): Boolean {
        val location = packDirectory(this)
        return assets.all { asset -> File(location, asset.fileName).let { it.isFile && it.length() == asset.sizeBytes } }
    }
}
