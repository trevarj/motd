package io.github.trevarj.motd.data.prefs

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HistorySyncModeSettingsTest {
    private val repository: SettingsRepository =
        DataStoreSettingsRepository(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun missingAndInvalidValuesPreserveBalancedDefault() {
        assertEquals(HistorySyncMode.BALANCED, historySyncModeFromPreference(null))
        assertEquals(HistorySyncMode.BALANCED, historySyncModeFromPreference("FUTURE_MODE"))
        assertEquals(HistorySyncMode.BALANCED, Json.decodeFromString<Settings>("{}").historySyncMode)
    }

    @Test
    fun activatingCustomRetentionNeverPublishesTheOldCustomCap() =
        runTest {
            val original = repository.settings.first().historyPolicy
            val initial = HistoryPolicy(HistoryRetention.OFF, 50)
            val applied = HistoryPolicy(HistoryRetention.CUSTOM, 800)
            try {
                repository.setHistoryRetention(initial)
                val seen = mutableListOf<HistoryPolicy>()
                val observing = CompletableDeferred<Unit>()
                val beforeSave =
                    launch {
                        repository.settings
                            .map { it.historyPolicy }
                            .onEach { observing.complete(Unit) }
                            .takeWhile { it != applied }
                            .toList(seen)
                    }
                observing.await()
                repository.setHistoryRetention(applied)
                beforeSave.join()
                assertEquals(applied, repository.settings.first().historyPolicy)
                assertEquals(listOf(initial), seen)
            } finally {
                repository.setHistoryRetention(original)
            }
        }

    @Test
    fun savedModeRoundTrips() =
        runTest {
            repository.setHistorySyncMode(HistorySyncMode.AGGRESSIVE)
            assertEquals(HistorySyncMode.AGGRESSIVE, repository.settings.first().historySyncMode)
            repository.setHistorySyncMode(HistorySyncMode.BALANCED)
        }
}
