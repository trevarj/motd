package io.github.trevarj.motd.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class WhisperCatalogTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val seed by lazy {
        ApplicationProvider
            .getApplicationContext<Context>()
            .assets
            .open("whisper-catalog.json")
            .use { it.readBytes() }
    }
    private val device = WhisperDevice(listOf("arm64-v8a"), 8L shl 30, Long.MAX_VALUE)
    private val requests = mutableListOf<Request>()
    private val sha = "1".repeat(40)
    private val account = """{"id":5448324,"login":"trevarj"}"""
    private val signed =
        """[{"sha":"$sha","author":$account,"committer":$account,
           "commit":{"verification":{"verified":true,"reason":"valid","signature":"signed"}}}]"""
    private var attestation = signed
    private var catalog = seedWithNewRevision()
    private var status = 200
    private val cache get() = File(temporaryFolder.root, "catalog.json")

    private fun seedWithNewRevision(): String {
        val root = Json.parseToJsonElement(seed.decodeToString()).jsonObject
        val models = root.getValue("models").jsonArray.filterNot { it.jsonObject["file"] == JsonPrimitive("ggml-tiny-q5_1.bin") }
        return JsonObject(root + mapOf("revision" to JsonPrimitive(2), "models" to JsonArray(models))).toString()
    }

    private fun newStore(): WhisperCatalog {
        val http =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    requests += request
                    if (status == -1) throw IOException("offline")
                    val content = if (request.url.host == "api.github.com") attestation else catalog
                    Response
                        .Builder()
                        .request(request)
                        .code(status)
                        .message("fixture")
                        .protocol(Protocol.HTTP_1_1)
                        .body(content.toResponseBody())
                        .build()
                }.build()
        return WhisperCatalog(cache, { seed }, { device }, { http })
    }

    @Test
    fun explicitRefreshUsesAttestedCommitAndPersistsOnlyValidatedUpdates() =
        runTest {
            val store = newStore()
            val original = store.load(false)
            assertTrue(requests.isEmpty())
            assertTrue(original.models.any { it.file == "ggml-tiny-q5_1.bin" })
            val update = store.load(true)
            assertEquals(WhisperCatalogState.Refresh.VERIFIED, update.refresh)
            assertEquals(2, update.revision)
            assertFalse(update.models.any { it.file == "ggml-tiny-q5_1.bin" })
            assertEquals(
                listOf(
                    "https://api.github.com/repos/trevarj/motd/commits?sha=main&path=app/src/main/assets/whisper-catalog.json&per_page=1",
                    "https://raw.githubusercontent.com/trevarj/motd/$sha/app/src/main/assets/whisper-catalog.json",
                ),
                requests.map { it.url.toString() },
            )
            requests.forEach {
                assertNull(it.header("Authorization"))
                assertNull(it.header("Cookie"))
                assertEquals("motd", it.header("User-Agent"))
            }
            requests.clear()
            val restarted = newStore()
            assertEquals(update.models, restarted.load(false).models)
            assertTrue(requests.isEmpty())
            val fallback = update.copy(refresh = WhisperCatalogState.Refresh.FAILED)
            catalog = "{"
            assertEquals(fallback, restarted.load(true))
            catalog = " ".repeat(65537) + seedWithNewRevision()
            assertEquals(fallback, restarted.load(true))
            catalog = seed.decodeToString()
            assertEquals(fallback, restarted.load(true))
            attestation = "[]"
            assertEquals(fallback, restarted.load(true))
            status = -1
            assertEquals(fallback, restarted.load(true))
            assertEquals(update.models, newStore().load(false).models)
            cache.writeText("malformed")
            assertEquals(original, newStore().load(false))
        }

    @Test
    fun invalidAttestationNeverRequestsRawDataOrReplacesTheOfflineFeed() =
        runTest {
            val store = newStore()
            val fallback = store.load(false).copy(refresh = WhisperCatalogState.Refresh.FAILED)
            val invalid =
                listOf(
                    "[]",
                    " ".repeat(65537) + signed,
                    signed.replace("true", "false"),
                    signed.replace("true", "\"true\""),
                    signed.replace("valid", "unsigned"),
                    signed.replace("signed", ""),
                    signed.replace(sha, "main"),
                    signed.replaceFirst("5448324", "1"),
                    signed.replace("\"committer\":$account", "\"committer\":${account.replace("5448324", "1")}"),
                    signed.replaceFirst("trevarj", "someone"),
                    signed.replaceFirst(account, "null"),
                )
            for (bad in invalid) {
                attestation = bad
                assertEquals(fallback, store.load(true))
            }
            attestation = signed
            status = 302
            assertEquals(fallback, store.load(true))
            assertTrue(requests.all { it.url.host == "api.github.com" })
            assertFalse(cache.exists())
        }

    @Test
    fun rejectsIncompatibleOrUnpinnedModelsAndDuplicateIdentities() {
        val json = seed.decodeToString()
        val tiny = decodeWhisperCatalog(seed).models.first { it.file == "ggml-tiny-q5_1.bin" }
        val small = decodeWhisperCatalog(seed).models.first { it.file == "ggml-small-q5_1.bin" }
        val invalid =
            listOf(
                json.replace("\"version\": 1", "\"version\": 2"),
                json.replace("WHISPER_GGML", "QWEN35_GGUF"),
                json.replace("MIT", "other"),
                json.replace(tiny.file, "../${tiny.file}"),
                json.replace(tiny.file, "${tiny.file}?download=true"),
                json.replace(tiny.commit, "main"),
                json.replace(tiny.sha256, small.sha256),
                json.replace(tiny.file, small.file),
                json.replace(tiny.sha256, "bad"),
                json.replace(tiny.bytes.toString(), "-1"),
                json.replace(tiny.bytes.toString(), "\"${tiny.bytes}\""),
                json.replace(tiny.minimumRamMiB.toString(), "99999"),
                json.replace("\"models\":", "\"url\":\"https://example.org\",\"models\":"),
                " ".repeat(65537) + json,
            )
        invalid.forEach { assertThrows(IllegalArgumentException::class.java) { decodeWhisperCatalog(it.encodeToByteArray()) } }
    }

    @Test
    fun deviceFitAccountsForReserveAndSeparatesHardLimitsFromRamAdvice() {
        val model = decodeWhisperCatalog(seed).models.first { it.file == "ggml-small-q5_1.bin" }
        val exact = device.copy(availableBytes = model.bytes + FREE_SPACE_RESERVE_BYTES, totalMemory = model.minimumRamMiB.toLong() shl 20)
        assertEquals(WhisperFit.MAY_BE_SLOW, exact.fit(model))
        assertTrue(exact.fit(model).available)
        assertEquals(WhisperFit.LOW_STORAGE, exact.copy(availableBytes = exact.availableBytes - 1).fit(model))
        assertEquals(WhisperFit.LOW_MEMORY, exact.copy(totalMemory = exact.totalMemory - 1).fit(model))
        assertEquals(WhisperFit.UNSUPPORTED_ABI, device.copy(abis = listOf("armeabi-v7a")).fit(model))
        assertEquals(WhisperFit.READY, device.copy(abis = listOf("x86_64")).fit(model))
    }
}
