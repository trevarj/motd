package io.github.trevarj.motd.ui.settings

import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.prefs.WallpaperCatalog
import io.github.trevarj.motd.data.prefs.WallpaperCatalogCategory
import io.github.trevarj.motd.data.prefs.WallpaperSvg
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkshopIconLibraryTest {
    @get:Rule val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val french = context.createConfigurationContext(Configuration().apply { setLocale(Locale.FRENCH) }).resources
    private val entries = WallpaperCatalog.entries(context)

    @Test fun wordsCanMatchDifferentFieldsButMustBelongToOneMotif() {
        val library = WorkshopIconLibrary(entries, emptyList(), french)
        val all = WallpaperWorkshopIconPicker(emptySet())

        fun ids(query: String) =
            library
                .search(all.copy(query = query))
                .values
                .flatten()
                .map { it.id }

        assertEquals(listOf("builtin:arcade-claw"), ids("  CRANE_90s   rétro-claw "))
        assertEquals(listOf("builtin:home-mug"), ids("cafe MAISON"))
        assertEquals(listOf("builtin:accent-pixels"), ids("filler 8-bit pixels"))
        assertTrue(ids("boombox trophy").isEmpty())
        assertTrue(library.search(all.copy(query = "coin", category = WallpaperCatalogCategory.HOUSEHOLD)).isEmpty())
        val sections = library.search(all).keys.toList()
        assertTrue(sections.indexOf(WallpaperCatalogCategory.GEOMETRY) in 0 until sections.indexOf(WallpaperCatalogCategory.HOUSEHOLD))
    }

    @Test fun selectedAndImportsRespectTheQueryWithoutIndexingPrivateSvgData() =
        runTest {
            val source = folder.newFile("Étoile-en-papier.svg")
            source.writeText("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" stroke="black" fill="none"><path d="M4 20L12 4L20 20Z"/></svg>""")
            val imported = WallpaperSvg.import(context, Uri.fromFile(source))
            val library = WorkshopIconLibrary(entries, listOf(imported), french)
            val selected = WallpaperWorkshopIconPicker(setOf(imported.id, "builtin:home-key"), category = WallpaperCatalogCategory.SELECTED)
            val imports = selected.copy(category = WallpaperCatalogCategory.IMPORTS)

            assertEquals(
                selected.selectedIds,
                library
                    .search(selected)
                    .values
                    .flatten()
                    .map { it.id }
                    .toSet(),
            )
            assertEquals(
                imported,
                library
                    .search(selected.copy(query = "papier ETOILE"))
                    .values
                    .single()
                    .single()
                    .imported,
            )
            assertTrue(library.search(selected.copy(selectedIds = emptySet())).isEmpty())
            assertTrue(library.search(imports.copy(query = "home-key")).isEmpty())
            assertTrue(library.search(imports.copy(query = imported.id.takeLast(16))).isEmpty())
            assertTrue(library.search(imports.copy(query = "viewBox")).isEmpty())
            assertEquals(
                imported,
                library
                    .search(imports.copy(selectedIds = emptySet()))
                    .values
                    .single()
                    .single()
                    .imported,
            )
        }
}
