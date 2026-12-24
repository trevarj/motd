package io.github.trevarj.motd.data.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class ReleaseUpdateRepositoryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun stableVersionsCompareNumericallyAndIgnoreOnlyLocalBuildSuffixes() {
        val installed = checkNotNull(StableAppVersion.installed("0.31.6-debug"))
        assertEquals(StableAppVersion.parse("0.31.6"), installed)
        assertTrue(checkNotNull(StableAppVersion.parse("0.31.10")) > installed)
        assertTrue(checkNotNull(StableAppVersion.parse("0.30.99")) < installed)
        assertNull(StableAppVersion.installed("0.31.6-rc.1"))
        assertNull(StableAppVersion.parse("0.31.006"))
        assertNull(StableAppVersion.parse("0.31.2147483648"))
    }

    @Test
    fun onlySuccessfulManualChecksReplaceTheCachedStableRelease() =
        runTest {
            val file = folder.root.resolve("release.preferences_pb")
            val store = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
            val dispatcher = StandardTestDispatcher(testScheduler)
            var requests = 0
            var response: String? = releaseJson("v0.31.10")
            val repository =
                ReleaseUpdateRepository(store, dispatcher) {
                    requests++
                    response ?: throw IOException("Offline")
                }

            assertNull(repository.latest.first())
            assertEquals(0, requests)
            repository.checkForUpdate()
            assertEquals(StableAppVersion.parse("0.31.10"), repository.latest.first())

            for (invalid in listOf(null, "not JSON", "{}", releaseJson("v0.31.11", draft = true), releaseJson("v0.31.11", prerelease = true), releaseJson("v0.31.11-rc.1"))) {
                response = invalid
                try {
                    repository.checkForUpdate()
                    fail("An unusable result must be reported as a failed check")
                } catch (_: IOException) {
                    assertEquals(StableAppVersion.parse("0.31.10"), repository.latest.first())
                }
            }

            response = releaseJson("v0.31.6")
            repository.checkForUpdate()
            assertEquals(StableAppVersion.parse("0.31.6"), repository.latest.first())
        }

    private fun releaseJson(
        tag: String,
        draft: Boolean = false,
        prerelease: Boolean = false,
    ) = """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"assets": []}"""
}
