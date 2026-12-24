package io.github.trevarj.motd.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okio.buffer
import okio.source
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

private val Context.releaseUpdateDataStore by preferencesDataStore("release_updates")
private val latestStableVersionKey = stringPreferencesKey("latest_stable_version")
private val releaseJson = Json { ignoreUnknownKeys = true }
private const val GitHubLatestRelease = "https://api.github.com/repos/trevarj/motd/releases/latest"
private const val MaxReleaseResponse = 128L * 1024

@Singleton
internal class ReleaseUpdateRepository(
    private val cache: DataStore<Preferences>,
    private val ioDispatcher: CoroutineDispatcher,
    private val fetchRelease: () -> String,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(context.releaseUpdateDataStore, ioDispatcher, ::requestLatestRelease)

    val latest =
        cache.data
            .catch { failure ->
                if (failure !is IOException) throw failure
                emit(emptyPreferences())
            }.map { prefs -> prefs[latestStableVersionKey]?.let(StableAppVersion::parse) }
            .distinctUntilChanged()

    suspend fun checkForUpdate() {
        withContext(ioDispatcher) {
            val release =
                try {
                    releaseJson.decodeFromString<GitHubRelease>(fetchRelease())
                } catch (failure: SerializationException) {
                    throw IOException("Invalid release response", failure)
                }
            val version =
                StableAppVersion.parse(release.tag.removePrefix("v"))?.takeIf {
                    !release.draft && !release.prerelease && release.tag.startsWith('v')
                } ?: throw IOException("No stable release in response")
            ensureActive()
            cache.edit { it[latestStableVersionKey] = version.toString() }
        }
    }
}

@Serializable
private data class GitHubRelease(
    @SerialName("tag_name") val tag: String,
    val draft: Boolean,
    val prerelease: Boolean,
)

internal data class StableAppVersion private constructor(
    val major: Int,
    val minor: Int,
    val patch: Int,
) : Comparable<StableAppVersion> {
    override fun compareTo(other: StableAppVersion): Int = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val stable = Regex("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)")
        private val localBuildSuffix = Regex("-(debug|benchmark|historybench)$")

        fun parse(version: String): StableAppVersion? {
            val (major, minor, patch) = stable.matchEntire(version)?.destructured ?: return null
            return StableAppVersion(major.toIntOrNull() ?: return null, minor.toIntOrNull() ?: return null, patch.toIntOrNull() ?: return null)
        }

        fun installed(version: String): StableAppVersion? = parse(version.replace(localBuildSuffix, ""))
    }
}

private fun requestLatestRelease(): String {
    val connection =
        (URI(GitHubLatestRelease).toURL().openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 5_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "motd-android")
        }
    try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("Release lookup failed: HTTP ${connection.responseCode}")
        return connection.inputStream.source().buffer().use { source ->
            if (source.request(MaxReleaseResponse + 1)) throw IOException("Release response exceeds size limit")
            source.readUtf8()
        }
    } finally {
        connection.disconnect()
    }
}
