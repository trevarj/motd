package io.github.trevarj.motd.ui.settings

import android.content.Context
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.UiDispatcherResetRule
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.PrunableRoom
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.data.prefs.HistoryPolicy
import io.github.trevarj.motd.data.prefs.HistoryRetention
import io.github.trevarj.motd.data.prefs.HistorySyncMode
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.data.prefs.historyPolicy
import io.github.trevarj.motd.data.sync.DatabaseProfile
import io.github.trevarj.motd.data.sync.HistoryAction
import io.github.trevarj.motd.data.sync.HistoryMaintenance
import io.github.trevarj.motd.data.sync.HistoryMeasurement
import io.github.trevarj.motd.data.sync.HistoryPhase
import io.github.trevarj.motd.data.sync.HistoryProgress
import io.github.trevarj.motd.data.sync.HistoryPrunerImpl
import io.github.trevarj.motd.data.sync.HistoryResult
import io.github.trevarj.motd.ui.components.HistorySyncModeSheet
import io.github.trevarj.motd.ui.nav.SettingsTarget
import io.github.trevarj.motd.ui.theme.LocalLottieMotionEnabled
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class HistorySyncSettingsUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val persisted = DataStoreSettingsRepository(context)
    private var db: MotdDatabase? = null
    private var restorePolicy: HistoryPolicy? = null

    private val viewModels = ViewModelStore()
    private val job = SupervisorJob()
    private val appScope = CoroutineScope(job + Dispatchers.Default)

    private fun coordinator(settings: SettingsRepository): HistoryPrunerImpl {
        val database = Room.inMemoryDatabaseBuilder(context, MotdDatabase::class.java).allowMainThreadQueries().build()
        db = database
        return HistoryPrunerImpl(database, settings, appScope)
    }

    private fun awaitTag(tag: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun selectDraft(retention: HistoryRetention) {
        compose.onNodeWithTag("settings_history_retention_picker").performScrollTo().performClick()
        compose.onNodeWithTag("settings_history_retention_${retention.name.lowercase()}").performScrollTo().performClick()
    }

    @After
    fun tearDown() {
        viewModels.clear()
        runBlocking {
            job.cancelAndJoin()
            restorePolicy?.let { persisted.setHistoryRetention(it) }
        }
        db?.close()
    }

    @Test
    fun globalEditorUsesPersistedStateAndTargetsTheControl() {
        runBlocking { persisted.setHistorySyncMode(HistorySyncMode.BALANCED) }
        val model = HistorySettingsViewModel(persisted, coordinator(persisted))
        viewModels.put("history-sync", model)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                HistorySettingsScreen(viewModel = model, target = SettingsTarget.HISTORY_SYNC_MODE)
            }
        }

        awaitTag("settings_target_highlight_HISTORY_SYNC_MODE")
        compose.onNodeWithTag("settings_target_highlight_HISTORY_SYNC_MODE").assertIsDisplayed()
        compose.onNodeWithTag("settings_history_sync_mode").assertTextContains("Balanced").performClick()
        compose.onNodeWithTag("settings_history_sync_sheet").assertIsDisplayed()
        compose.onNodeWithTag("settings_history_sync_balanced").assertIsSelected()
        compose
            .onAllNodes(hasText(DISCLOSURE) and hasAnyAncestor(hasTestTag("settings_history_sync_sheet")))[0]
            .assertIsDisplayed()
        compose.onNodeWithTag("settings_history_sync_aggressive").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("settings_history_sync_mode") and hasText("Aggressive")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun failedGlobalWriteShowsAnErrorWithoutChangingTheSavedChoice() {
        val settings =
            FailableSettingsRepository(
                persisted,
                Settings(historySyncMode = HistorySyncMode.AGGRESSIVE),
            ).apply { failWrites = true }
        val model = HistorySettingsViewModel(settings, coordinator(settings))
        viewModels.put("history-failure", model)
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                HistorySettingsScreen(viewModel = model)
            }
        }

        awaitTag("settings_history_sync_mode")
        compose
            .onNodeWithTag("settings_history_sync_mode")
            .performScrollTo()
            .assertTextContains("Aggressive")
            .performClick()
        compose.onNodeWithTag("settings_history_sync_lazy").performClick()
        compose.onNodeWithText("Could not save history sync setting.").assertIsDisplayed()
        compose.onNodeWithTag("settings_history_sync_mode").assertTextContains("Aggressive")
    }

    @Test
    @Config(qualifiers = "en-w411dp-h891dp")
    fun measurementAndCompactionKeepTheRetentionDraftUntilItCanBeApplied() {
        val measured =
            DatabaseProfile(
                liveBytes = 12_345_000,
                totalRows = 12_345,
                rooms = listOf(PrunableRoom(type = BufferType.CHANNEL, rowCount = 12_345, presenceRowCount = 0)),
            )
        var measurement by mutableStateOf<HistoryMeasurement?>(null)
        var maintenance by mutableStateOf(HistoryMaintenance())
        var settings by mutableStateOf(Settings(historyRetention = HistoryRetention.OFF, historyRetentionCustomRows = 50))
        val applied = mutableListOf<HistoryPolicy>()
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                HistorySettingsContent(
                    settings = settings,
                    measurement = measurement,
                    maintenance = maintenance,
                    onBack = {},
                    onApply = { policy ->
                        applied += policy
                        settings = settings.copy(historyRetention = policy.retention, historyRetentionCustomRows = policy.customRows)
                        true
                    },
                    onHistorySyncMode = {},
                    onAutoCompactMb = {},
                    onCompactDatabase = {
                        maintenance = HistoryMaintenance(progress = HistoryProgress(HistoryAction.COMPACT, HistoryPhase.REWRITING))
                        true
                    },
                    onRetry = { false },
                    onDismissResult = {},
                    onRefresh = {},
                    target = SettingsTarget.HISTORY_RETENTION,
                )
            }
        }

        val rows = compose.onNodeWithTag("settings_retention_rows_field")
        val size = compose.onNodeWithTag("settings_retention_size_field")
        val apply = compose.onNodeWithTag("settings_retention_apply")
        val stored = compose.onNodeWithTag("settings_history_messages")
        val compact = compose.onNodeWithTag("settings_compact_database")
        val review = compose.onNodeWithTag("settings_history_retention")
        compose.onNodeWithTag("settings_target_highlight_HISTORY_RETENTION").assertIsDisplayed()
        stored.assertTextContains("Measuring the database…")
        compose.onNodeWithTag("settings_history_db_size").assertTextContains("Measuring the database…")
        review.performClick()
        selectDraft(HistoryRetention.COMPACT)
        apply.assertIsNotEnabled()
        compose.runOnIdle { measurement = HistoryMeasurement(12_345_000, measured) }
        apply.assertIsEnabled()
        compose.onNodeWithTag("settings_retention_draft_limits").assertTextContains("2,000", substring = true)
        compose.onNodeWithTag("settings_retention_cancel").performClick()
        review.assertTextContains("Everything")
        stored.assertTextContains("12,345")

        review.performScrollTo().performClick()
        selectDraft(HistoryRetention.CUSTOM)
        rows.performScrollTo().performTextReplacement("49")
        apply.assertIsNotEnabled()
        rows.performTextReplacement("429496730")
        apply.assertIsNotEnabled()
        size.performScrollTo().performTextReplacement("0.01")
        compose.onNodeWithTag("settings_retention_size_error").assertTextContains("0.05", substring = true)
        apply.assertIsNotEnabled()
        size.performTextReplacement("٢,٥")
        apply.assertIsEnabled()
        rows.assertTextContains("2500")
        compose.onNodeWithTag("settings_retention_over_limit").assertTextContains("9,845", substring = true)
        compose.runOnIdle {
            assertEquals(emptyList<HistoryPolicy>(), applied)
            maintenance = HistoryMaintenance(progress = HistoryProgress(HistoryAction.AUTOMATIC, HistoryPhase.REWRITING))
        }
        apply.assertIsNotEnabled()
        compose.runOnIdle {
            maintenance = HistoryMaintenance()
            measurement = null
        }
        apply.assertIsNotEnabled()
        compose.runOnIdle { measurement = HistoryMeasurement(12_345_000, measured) }
        size.assertTextContains("٢,٥")
        apply.assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(HistoryPolicy(HistoryRetention.CUSTOM, 2_500)), applied) }
        compact.performScrollTo().performClick()
        compact.assertIsNotEnabled().assertTextContains("Compacting database…")
        review.assertIsNotEnabled()
        compose.onNodeWithTag("settings_auto_compact").assertIsNotEnabled()
        compose.onNodeWithTag("settings_history_sync_mode").assertIsEnabled()
        compose.runOnIdle {
            maintenance =
                HistoryMaintenance(
                    result = HistoryResult(HistoryAction.COMPACT, 0, 12_345_000, 12_350_000, true, null, null),
                )
        }
        compose.onNodeWithText("No reduction measured").assertIsDisplayed()
        compact.assertIsEnabled()
    }

    @Test
    fun failedApplyRestoresTheDraftAcrossNavigationAndRetriesTheSamePolicy() {
        val releaseSave = CompletableDeferred<Unit>()
        val settings =
            FailableSettingsRepository(persisted).apply {
                failWrites = true
                beforeRetentionWrite = releaseSave
            }
        val saved = HistoryPolicy(HistoryRetention.OFF, 50)
        runBlocking {
            restorePolicy = persisted.settings.first().historyPolicy
            persisted.setHistoryRetention(saved)
        }
        val pruner = coordinator(settings)
        var model by mutableStateOf<HistorySettingsViewModel?>(HistorySettingsViewModel(settings, pruner))
        viewModels.put("history", requireNotNull(model))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                CompositionLocalProvider(
                    LocalLottieMotionEnabled provides false,
                    LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.6f),
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                ) {
                    model?.let { HistorySettingsScreen(viewModel = it) }
                }
            }
        }

        awaitTag("settings_history_retention")
        compose.onNodeWithTag("settings_history_retention").performScrollTo().performClick()
        selectDraft(HistoryRetention.CUSTOM)
        compose.onNodeWithTag("settings_retention_rows_field").performScrollTo().performTextReplacement("550")
        awaitTag("settings_retention_over_limit")
        compose.onNodeWithTag("settings_retention_apply").performClick()
        awaitTag("settings_history_running")
        compose.runOnIdle { model = null }
        compose.waitForIdle()
        compose.runOnIdle {
            model = HistorySettingsViewModel(settings, pruner)
            viewModels.put("history", requireNotNull(model))
        }
        awaitTag("settings_history_retention")
        compose.onNodeWithTag("settings_history_running").assertIsDisplayed()
        compose.onNodeWithTag("settings_history_retention").assertIsNotEnabled()
        compose.onNodeWithTag("settings_compact_database").assertIsNotEnabled()
        releaseSave.complete(Unit)
        awaitTag("settings_history_retry")
        assertEquals(saved, runBlocking { persisted.settings.first().historyPolicy })
        settings.failWrites = false
        compose.onNodeWithTag("settings_history_retry").performScrollTo().performClick()
        compose.onNodeWithTag("settings_retention_rows_field").assertTextContains("550")
        awaitTag("settings_retention_over_limit")
        compose.onNodeWithTag("settings_retention_apply").performClick()
        compose.waitUntil(5_000) { pruner.maintenance.value.revision == 2L }
        assertEquals(HistoryPolicy(HistoryRetention.CUSTOM, 550), runBlocking { persisted.settings.first().historyPolicy })
        compose.onNodeWithTag("settings_history_retry").assertDoesNotExist()
        compose.onNodeWithTag("settings_history_result").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-w411dp-h800dp")
    fun conversationDisclosureOpensAboveNavigationAndKeepsTheLastChoiceTouchable() {
        var selected: HistorySyncMode? = null
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                HistorySyncModeSheet(
                    selected = null,
                    global = HistorySyncMode.BALANCED,
                    includeInherit = true,
                    onSelect = { selected = it },
                    onDismiss = {},
                    tag = "chat_history_sync_sheet",
                )
            }
        }

        val lastChoice = compose.onNodeWithTag("chat_history_sync_lazy")
        val node = lastChoice.fetchSemanticsNode()
        val view = (checkNotNull(node.root) as ViewRootForTest).view
        val navigationPx = with(node.layoutInfo.density) { 48.dp.roundToPx() }
        compose.runOnIdle {
            ViewCompat.dispatchApplyWindowInsets(
                view,
                WindowInsetsCompat
                    .Builder()
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navigationPx))
                    .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                    .build(),
            )
        }
        val footer = compose.onNodeWithText(DISCLOSURE).assertIsDisplayed().fetchSemanticsNode()
        val bottom = footer.positionInRoot.y + footer.size.height
        val navigationTop = view.height - navigationPx
        assertTrue("Disclosure ends at $bottom px but navigation starts at $navigationTop px", bottom <= navigationTop)
        val choice = lastChoice.assertIsDisplayed().fetchSemanticsNode()
        assertTrue(choice.touchBoundsInRoot.height >= navigationPx - 1f)
        lastChoice.performTouchInput { click() }
        compose.runOnIdle { assertEquals(HistorySyncMode.LAZY, selected) }
    }

    @Test
    fun directMessageOverrideSurvivesGlobalChangesAndCanReturnToInheritance() {
        val database =
            Room
                .inMemoryDatabaseBuilder(context, MotdDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        db = database
        val networkId =
            runBlocking {
                database.networkDao().insert(
                    NetworkEntity(
                        name = "test",
                        role = NetworkRole.DIRECT,
                        host = "irc.example",
                        port = 6697,
                        nick = "me",
                        username = "me",
                        realname = "Me",
                    ),
                )
            }
        val roomId =
            runBlocking {
                database.bufferDao().insert(
                    BufferEntity(
                        networkId = networkId,
                        name = "alice",
                        displayName = "Alice",
                        type = BufferType.QUERY,
                        historySyncModeOverride = HistorySyncMode.BALANCED,
                    ),
                )
            }
        runBlocking { persisted.setHistorySyncMode(HistorySyncMode.AGGRESSIVE) }

        compose.setContent {
            val settings by persisted.settings.collectAsStateWithLifecycle(
                initialValue =
                    io.github.trevarj.motd.data.prefs
                        .Settings(),
            )
            val room by database.bufferDao().observe(roomId).collectAsStateWithLifecycle(initialValue = null)
            val scope = rememberCoroutineScope()
            var open by remember { mutableStateOf(true) }
            Button(onClick = { open = true }, modifier = Modifier.testTag("open_history_sync")) { Text("Open") }
            if (open) {
                HistorySyncModeSheet(
                    selected = room?.historySyncModeOverride,
                    global = settings.historySyncMode,
                    includeInherit = true,
                    onSelect = { mode -> scope.launch { database.bufferDao().setHistorySyncModeOverride(roomId, mode) } },
                    onDismiss = { open = false },
                    tag = "chat_history_sync_sheet",
                )
            }
        }

        compose.onNodeWithTag("chat_history_sync_balanced").assertIsSelected()
        runBlocking { persisted.setHistorySyncMode(HistorySyncMode.LAZY) }
        compose.onNodeWithTag("chat_history_sync_inherit").assertTextContains("Use global (Lazy)")
        compose.onNodeWithTag("chat_history_sync_balanced").assertIsSelected()
        compose.onNodeWithTag("chat_history_sync_inherit").performClick()
        compose.waitForIdle()
        assertEquals(null, runBlocking { database.bufferDao().observeById(roomId)?.historySyncModeOverride })
        compose.onNodeWithTag("open_history_sync").performClick()
        compose.onNodeWithTag("chat_history_sync_inherit").assertIsSelected().assertTextContains("Use global (Lazy)")
        assertEquals(BufferType.QUERY, runBlocking { database.bufferDao().observeById(roomId)?.type })
    }

    private class FailableSettingsRepository(
        private val delegate: SettingsRepository,
        initialSettings: Settings? = null,
    ) : SettingsRepository by delegate {
        override val settings: Flow<Settings> = initialSettings?.let(::MutableStateFlow) ?: delegate.settings
        var failWrites = false
        var beforeRetentionWrite: CompletableDeferred<Unit>? = null

        override suspend fun setFoolPreferences(
            nick: String,
            preferences: io.github.trevarj.motd.data.prefs.FoolPreferences,
            identityRules: io.github.trevarj.motd.irc.proto.IrcIdentityRules?,
        ) {
            if (failWrites) throw IOException("failed")
            delegate.setFoolPreferences(nick, preferences, identityRules)
        }

        override suspend fun setHistoryRetention(policy: HistoryPolicy) {
            beforeRetentionWrite?.await()
            if (failWrites) throw IOException("failed")
            delegate.setHistoryRetention(policy)
        }

        override suspend fun setHistorySyncMode(mode: HistorySyncMode) {
            if (failWrites) throw IOException("failed")
            try {
                delegate.setHistorySyncMode(mode)
            } catch (cancelled: CancellationException) {
                throw cancelled
            }
        }
    }

    private companion object {
        const val DISCLOSURE =
            "History sync does not change live notifications. Messages recovered only from history stay silent. Missing-history indicators remain until coverage or read state changes."
    }
}
