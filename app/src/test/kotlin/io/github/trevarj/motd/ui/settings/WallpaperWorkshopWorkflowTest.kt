package io.github.trevarj.motd.ui.settings

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.inMemoryDb
import io.github.trevarj.motd.data.db.network
import io.github.trevarj.motd.data.fonts.CustomFontStore
import io.github.trevarj.motd.data.prefs.*
import io.github.trevarj.motd.data.sync.BufferStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WallpaperWorkshopWorkflowTest {
    @get:Rule val temporary = TemporaryFolder()
    private val context =
        object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun getCacheDir(): File = temporary.root

            override fun getFilesDir(): File = temporary.root
        }
    private val db = inMemoryDb()
    private val buffers = BufferStore(db)
    private val prefs by lazy { AppearancePrefsImpl(context) }
    private val store by lazy { WallpaperWorkshopStore(context, prefs, CustomWallpaperStore(context)) }
    private lateinit var model: WallpaperWorkshopViewModel
    private lateinit var handle: SavedStateHandle
    private val state get() = model.uiState.value
    private val draft get() = checkNotNull(state.draft)
    private val pattern = WallpaperPattern(seed = 68, icons = listOf(WallpaperPatternIcon("builtin:four-point-spark")))

    @Test fun undoRestoresRemovedSvgAfterRecreationAndCoalescesEachDragSeparately() =
        workshopTest {
            open()
            model.newDesign()
            model.openPicker()
            model.setPickerCategory(WallpaperCatalogCategory.GAMING)
            model.setPickerQuery("arcade")
            val file = svgFile()
            model.importSvg(Uri.fromFile(file))
            await { it.picker?.importing == false }
            assertEquals(WallpaperCatalogCategory.IMPORTS, state.picker?.category)
            assertEquals("", state.picker?.query)
            val icon = state.imports.single()
            model.finishPicker()
            val original = draft.pattern
            assertTrue(file.delete())

            fun drag(vararg values: Int) {
                for (value in values) model.sliderChange("size") { model.updatePattern { it.copy(size = value) } }
                model.finishSliderChange()
            }
            drag(320, original.size)
            drag(235, 315, 480)
            drag(225, 85)
            model.shuffle()
            val shuffled = draft.pattern
            assertNotEquals(original.seed, shuffled.seed)
            model.removeIcon(icon.id)
            assertTrue(draft.pattern.icons.isEmpty())
            recreate()

            model.undo()
            assertEquals(shuffled, draft.pattern)
            assertEquals(listOf(icon), state.renderSpec.imports)
            assertTrue(state.canSave)
            model.undo()
            assertEquals(original.copy(size = 85), draft.pattern)
            model.undo()
            assertEquals(original.copy(size = 480), draft.pattern)
            model.undo()
            assertEquals(original, draft.pattern)
            model.undo()
            assertTrue(draft.pattern.icons.isEmpty())
            assertFalse(state.canUndo)
            assertFalse(state.dirty)
        }

    @Test fun oldEditsExpireWithoutLosingTheOriginalForProof() =
        workshopTest {
            open()
            val ref = WallpaperPatternRef(WallpaperPatternRefKind.STARTER, "radio-club")
            model.detail(WallpaperChatChoice(WallpaperChatChoiceKind.PATTERN, ref))
            model.editDetail()
            val original = draft.pattern
            repeat(MAX_WORKSHOP_UNDO_STEPS + 3) { model.updatePattern { it.copy(seed = it.seed + 1) } }
            recreate()
            repeat(MAX_WORKSHOP_UNDO_STEPS) { model.undo() }
            assertFalse(state.canUndo)
            assertEquals(original.copy(seed = original.seed + 3), draft.pattern)
            assertEquals(original, state.originalSpec?.pattern)
            assertTrue(state.dirty)
        }

    @Test fun incomingDesignStagesOnlyUntilSaveAndEachImportGetsItsOwnIdentity() =
        workshopTest {
            val svg = WallpaperSvg.import(context, Uri.fromFile(svgFile()))
            val recipe = pattern.copy(icons = listOf(WallpaperPatternIcon(svg.id)))
            val document = WallpaperDesignDocument("Trail", recipe, listOf(svg))
            open()
            val before = prefs.config.first()
            val finished = CompletableDeferred<Boolean>()
            model.importDesign(document) { finished.complete(it) }
            assertTrue(finished.await())
            assertTrue(state.importPreview)
            assertEquals(WallpaperWorkshopPage.PREVIEW, state.page)
            assertEquals(listOf(svg), state.renderSpec.imports)
            model.setPreviewMode(WallpaperWorkshopPreviewMode.REPEAT)
            model.setPreviewTheme(WallpaperWorkshopPreviewTheme.DARK)
            recreate()
            assertTrue(state.importPreview)
            assertEquals(WallpaperWorkshopPreviewMode.REPEAT, state.previewMode)
            assertEquals(WallpaperWorkshopPreviewTheme.DARK, state.previewTheme)
            assertEquals(listOf(svg), state.renderSpec.imports)
            assertFalse(model.back())
            assertEquals(WallpaperWorkshopPage.HUB, state.page)
            assertNull(state.draft)
            assertEquals(before, prefs.config.first())

            repeat(2) {
                model.importDesign(document)
                await { it.importPreview }
                model.save()
                await { it.draft?.baseline != null }
                assertFalse(state.importPreview)
                assertEquals(recipe, draft.baseline?.pattern)
                model.back()
            }
            val after = prefs.config.first()
            val library = checkNotNull(after.wallpaperLibrary)
            assertEquals(listOf(recipe, recipe), library.designs.map { it.pattern })
            assertNotEquals(library.designs.first().id, library.designs.last().id)
            assertEquals(listOf(svg), library.imports)
            assertEquals(before.wallpaper, after.wallpaper)
        }

    @Test fun modifiedChatApplySavesOneCopyAndRetriesOnlyTheFailedAssignment() =
        workshopTest {
            val (target, other) = editSharedDesign()
            val original = checkNotNull(draft.baseline)
            assertTrue(state.usedByGlobal)
            assertEquals(setOf("#other · libera", "#target · libera"), state.chatUseNames.toSet())
            model.updatePattern { it.copy(rotation = 25) }
            assertTrue(state.applyCreatesCopy)
            val sql = db.openHelper.writableDatabase
            sql.execSQL(
                "CREATE TRIGGER reject_assignment BEFORE UPDATE OF wallpaperOverrideEncoded ON buffers " +
                    "WHEN NEW.id = $target BEGIN SELECT RAISE(IGNORE); END",
            )
            model.apply()
            await { it.error == WallpaperWorkshopError.SAVED_NOT_APPLIED }
            val saved = checkNotNull(draft.baseline)
            assertNotEquals(original.id, saved.id)
            assertEquals(original.pattern.copy(rotation = 25), saved.pattern)
            assertEquals(original.id, assignedId(target))
            recreate()
            assertEquals(WallpaperWorkshopError.SAVED_NOT_APPLIED, state.error)
            assertEquals(saved, draft.baseline)
            assertFalse(state.applyCreatesCopy)
            model.apply()
            await { it.error == WallpaperWorkshopError.SAVED_NOT_APPLIED }
            sql.execSQL("DROP TRIGGER reject_assignment")
            model.apply()
            await { it.applied }
            assertEquals(saved.id, assignedId(target))
            assertEquals(original.id, assignedId(other))
            val after = prefs.config.first()
            assertEquals(original.id, after.wallpaper.patternRef?.id)
            assertEquals(setOf(saved, original), after.wallpaperLibrary?.designs?.toSet())
        }

    @Test fun explicitUpdateChangesSharedLinksButSaveCopyLeavesThemAlone() =
        workshopTest {
            val (target, other) = editSharedDesign()
            val original = checkNotNull(draft.baseline)
            model.updatePattern { it.copy(size = 340) }
            model.save()
            await { !it.dirty }
            assertEquals(original.id, draft.id)
            assertEquals(340, resolveWallpaper(prefs.config.first()).pattern?.size)
            model.undo()
            assertTrue(state.dirty)
            assertEquals(original.pattern, draft.pattern)
            model.setName("Private copy")
            model.saveCopy()
            await { !it.dirty }
            assertNotEquals(original.id, draft.id)
            assertEquals("Private copy", draft.name)
            val after = prefs.config.first()
            assertEquals(340, resolveWallpaper(after).pattern?.size)
            assertEquals(original.id, assignedId(other))
            assertEquals(original.id, assignedId(target))
            assertEquals(
                original.pattern,
                after.wallpaperLibrary
                    ?.designs
                    ?.single { it.id == draft.id }
                    ?.pattern,
            )
        }

    @Test fun replacingTheGlobalPhotoRequiresConfirmationForThatExactImageBeforeSaving() =
        workshopTest {
            val source = temporary.newFile("photo.png")
            val image = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            try {
                source.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                image.recycle()
            }
            val first = store.importWallpaper(Uri.fromFile(source))
            open()
            model.importDesign(WallpaperDesignDocument("Sky", pattern))
            model.apply()
            assertTrue(state.replacePhotoConfirm)
            model.cancelReplacePhoto()
            assertEquals(first, prefs.config.first().wallpaper)
            assertNotNull(CustomWallpaperStore.resolve(context, first.localImageName))
            model.apply()
            val next = store.importWallpaper(Uri.fromFile(source))
            await { it.appearance.wallpaper == next }
            model.confirmReplacePhoto()
            await { it.replacePhotoConfirm }
            assertNotNull(CustomWallpaperStore.resolve(context, next.localImageName))
            assertTrue(
                prefs.config
                    .first()
                    .wallpaperLibrary
                    ?.designs
                    .isNullOrEmpty(),
            )
            model.confirmReplacePhoto()
            await { it.applied }
            assertNull(CustomWallpaperStore.resolve(context, next.localImageName))
            assertEquals(pattern, resolveWallpaper(prefs.config.first()).pattern)
        }

    private fun workshopTest(block: suspend () -> Unit) =
        runTest {
            val before = context.appearanceDataStore.data.first()
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
                context.appearanceDataStore.edit { it.clear() }
                block()
            } finally {
                if (::model.isInitialized) {
                    model.viewModelScope.coroutineContext.job
                        .cancelAndJoin()
                }
                Dispatchers.resetMain()
                context.appearanceDataStore.updateData { before }
                db.close()
            }
        }

    private suspend fun editSharedDesign(): Pair<Long, Long> {
        val networkId = db.networkDao().insert(network())
        val target = buffers.getOrCreate(networkId, "#target", "#target", BufferType.CHANNEL).id
        val other = buffers.getOrCreate(networkId, "#other", "#other", BufferType.CHANNEL).id
        val original = SavedWallpaperDesign(UUID.randomUUID().toString(), "Shared", pattern)
        store.saveDesign(original, null, emptyList(), applyGlobally = true)
        val choice = WallpaperChatChoice(WallpaperChatChoiceKind.PATTERN, WallpaperPatternRef(WallpaperPatternRefKind.SAVED, original.id))
        buffers.setWallpaperOverride(target, choice)
        buffers.setWallpaperOverride(other, choice)
        open(SavedStateHandle(mapOf("bufferId" to target)))
        model.detail(choice)
        model.editDetail()
        await { it.chatUses == 2 }
        return target to other
    }

    private suspend fun assignedId(id: Long) = decodeWallpaperChatChoice(db.bufferDao().observeById(id)?.wallpaperOverrideEncoded)?.pattern?.id

    private suspend fun open(restored: SavedStateHandle = SavedStateHandle()) {
        handle = restored
        model = WallpaperWorkshopViewModel(handle, context, prefs, DataStoreSettingsRepository(context), store, buffers, CustomFontStore(context))
        await { it.loaded }
    }

    private suspend fun recreate() {
        val metadata = handle.keys().associateWith { handle.get<Any?>(it) }
        assertTrue(metadata.values.none { it.toString().contains("<svg") })
        model.viewModelScope.coroutineContext.job
            .cancelAndJoin()
        open(SavedStateHandle(metadata))
    }

    private suspend fun await(predicate: (WallpaperWorkshopUiState) -> Boolean) {
        model.uiState.first { !it.busy && predicate(it) }
    }

    private fun svgFile(): File =
        temporary.newFile("trail.svg").apply {
            writeText(
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M3 9 A7 7 0 0 1 17 9"/><line x1="6" y1="13" x2="17" y2="18"/></svg>""",
            )
        }
}
