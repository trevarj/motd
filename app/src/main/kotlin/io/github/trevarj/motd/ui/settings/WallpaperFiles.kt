package io.github.trevarj.motd.ui.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.WALLPAPER_DESIGN_EXTENSION
import io.github.trevarj.motd.data.prefs.WallpaperDesignDocument
import io.github.trevarj.motd.data.prefs.WallpaperPatternRef
import io.github.trevarj.motd.data.prefs.WallpaperPatternRefKind
import io.github.trevarj.motd.data.prefs.WallpaperStarters
import io.github.trevarj.motd.data.prefs.decodeWallpaperDesign
import io.github.trevarj.motd.data.prefs.encodeWallpaperDesign
import io.github.trevarj.motd.data.prefs.isCanonicalWallpaperUuid
import io.github.trevarj.motd.data.prefs.readWallpaperDesignBytes
import io.github.trevarj.motd.data.prefs.wallpaperDesignDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import io.github.trevarj.motd.ui.components.EmojiText as Text

private const val DISPLAY_NAME = "design$WALLPAPER_DESIGN_EXTENSION"
private const val JSON_TYPE = "application/json"

internal class WallpaperFileActions(
    val busy: Boolean,
    private val open: () -> Unit,
    private val send: (WallpaperPatternRef, Boolean) -> Unit,
) {
    fun importDesign() = open()

    fun exportDesign(ref: WallpaperPatternRef) = send(ref, false)

    fun shareDesign(ref: WallpaperPatternRef) = send(ref, true)
}

@Composable
internal fun rememberWallpaperFileActions(
    state: WallpaperWorkshopUiState,
    onImport: (WallpaperDesignDocument) -> Unit,
): WallpaperFileActions {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var failure by rememberSaveable { mutableIntStateOf(0) }
    // Keep only an opaque token in saved state, never the SVG payload or a provider URI.
    var exporting by rememberSaveable { mutableStateOf<String?>(null) }

    fun transfer(action: suspend () -> Unit) {
        if (working) return
        working = true
        scope.launch {
            try {
                action()
            } catch (_: IllegalArgumentException) {
                failure = R.string.wallpaper_file_invalid
            } catch (_: IOException) {
                failure = R.string.wallpaper_file_unavailable
            } catch (_: SecurityException) {
                failure = R.string.wallpaper_file_unavailable
            } catch (_: ActivityNotFoundException) {
                failure = R.string.wallpaper_file_unavailable
            } finally {
                working = false
            }
        }
    }

    val loaded by rememberUpdatedState(state.loaded)
    val importer =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                transfer {
                    val document = readWallpaperFile(context, uri)
                    // The picker can return before the recreated Workshop has its library.
                    if (!loaded) snapshotFlow { loaded }.first { it }
                    onImport(document)
                }
            }
        }
    val exporter =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(JSON_TYPE)) { uri ->
            val snapshot = exporting
            exporting = null
            if (snapshot != null) transfer { finishWallpaperExport(context, snapshot, uri) }
        }
    val error = failure
    if (error != 0) {
        AlertDialog(
            onDismissRequest = { failure = 0 },
            title = { Text(stringResource(R.string.wallpaper_workshop_title)) },
            text = { Text(stringResource(error)) },
            confirmButton = {
                TextButton(onClick = { failure = 0 }, modifier = Modifier.testTag("wallpaper_file_close")) {
                    Text(stringResource(R.string.action_ok))
                }
            },
        )
    }
    val library = state.appearance.wallpaperLibrary.takeIf { state.appearance.wallpaperLibraryReadError == null }
    val busy = working || exporting != null
    return remember(context, resources, scope, importer, exporter, library, busy) {
        WallpaperFileActions(
            busy,
            open = { transfer { importer.launch(arrayOf(JSON_TYPE, "text/*", "*/*")) } },
            send = { ref, share ->
                transfer {
                    val document =
                        when (ref.kind) {
                            WallpaperPatternRefKind.STARTER -> {
                                val starter = requireNotNull(WallpaperStarters.find(ref.id))
                                WallpaperDesignDocument(resources.getString(starter.label), starter.pattern)
                            }

                            WallpaperPatternRefKind.SAVED -> {
                                requireNotNull(library).wallpaperDesignDocument(ref.id)
                            }
                        }
                    if (share) {
                        shareWallpaperFile(context, document)
                    } else {
                        val snapshot = prepareWallpaperExport(context, document)
                        exporter.launch(DISPLAY_NAME)
                        exporting = snapshot
                    }
                }
            },
        )
    }
}

internal suspend fun readWallpaperFile(
    context: Context,
    uri: Uri,
): WallpaperDesignDocument =
    withContext(Dispatchers.IO) {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT)
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException()
        decodeWallpaperDesign(input.use(::readWallpaperDesignBytes))
    }

// Snapshot the exact validated design before launching the picker. It can stay open
// across recreation, a settings restore, or deletion of the original saved design.
internal suspend fun prepareWallpaperExport(
    context: Context,
    document: WallpaperDesignDocument,
): String =
    withContext(Dispatchers.IO) {
        val bytes = encodeWallpaperDesign(document)
        val token = UUID.randomUUID().toString()
        val file = snapshotFile(context, token)
        val directory = requireNotNull(file.parentFile)
        if (!directory.mkdirs() && !directory.isDirectory) throw IOException()
        val cutoff = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(48)
        directory.listFiles()?.forEach {
            if (it.name.endsWith(WALLPAPER_DESIGN_EXTENSION) && it.lastModified() < cutoff) it.delete()
        }
        file.writeBytes(bytes)
        token
    }

internal suspend fun finishWallpaperExport(
    context: Context,
    token: String,
    uri: Uri?,
) {
    withContext(Dispatchers.IO) {
        val file = snapshotFile(context, token)
        try {
            if (uri != null) {
                require(uri.scheme == ContentResolver.SCHEME_CONTENT)
                file.inputStream().use { input ->
                    val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                    output.use { input.copyTo(it) }
                }
            }
        } finally {
            file.delete()
        }
    }
}

internal suspend fun shareWallpaperFile(
    context: Context,
    document: WallpaperDesignDocument,
) {
    val token = prepareWallpaperExport(context, document)
    val share =
        withContext(Dispatchers.IO) {
            val file = snapshotFile(context, token)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.camera", file, DISPLAY_NAME)
            Intent(Intent.ACTION_SEND).apply {
                type = JSON_TYPE
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newUri(context.contentResolver, document.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    withContext(Dispatchers.Main.immediate) {
        context.startActivity(Intent.createChooser(share, document.name))
    }
}

private fun snapshotFile(
    context: Context,
    token: String,
): File {
    require(isCanonicalWallpaperUuid(token))
    return File(context.cacheDir, "wallpaper-share/$token$WALLPAPER_DESIGN_EXTENSION")
}
