package io.github.trevarj.motd.ui.share

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.toRoute
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.DirectShareRoomRow
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.data.prefs.MAX_WALLPAPER_DESIGN_BYTES
import io.github.trevarj.motd.data.prefs.PALETTE_MAX_BYTES
import io.github.trevarj.motd.data.prefs.PaletteException
import io.github.trevarj.motd.data.prefs.WALLPAPER_DESIGN_EXTENSION
import io.github.trevarj.motd.data.prefs.WALLPAPER_DESIGN_FORMAT
import io.github.trevarj.motd.data.prefs.WallpaperDesignDocument
import io.github.trevarj.motd.data.prefs.decodePaletteTree
import io.github.trevarj.motd.data.prefs.decodeWallpaperDesign
import io.github.trevarj.motd.data.prefs.encodePalette
import io.github.trevarj.motd.data.prefs.parsePaletteJson
import io.github.trevarj.motd.data.prefs.readPaletteBytes
import io.github.trevarj.motd.data.prefs.readWallpaperDesignBytes
import io.github.trevarj.motd.irc.format.plainIrcText
import io.github.trevarj.motd.parseJoinInvitePayload
import io.github.trevarj.motd.ui.components.Composer
import io.github.trevarj.motd.ui.nav.ChatRoute
import io.github.trevarj.motd.ui.nav.JoinInviteRoute
import io.github.trevarj.motd.ui.nav.PalettePreviewRoute
import io.github.trevarj.motd.ui.nav.SharePickerRoute
import io.github.trevarj.motd.ui.nav.WallpaperWorkshopRoute
import io.github.trevarj.motd.ui.nav.completeShareNavigation
import io.github.trevarj.motd.ui.theme.readableTextButtonColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest
import io.github.trevarj.motd.ui.components.EmojiText as Text

sealed interface IncomingContent {
    data class Palette(
        val json: String,
    ) : IncomingContent

    data class Share(
        val share: PendingShare,
    ) : IncomingContent

    data class Invite(
        val payload: String,
    ) : IncomingContent

    data class Error(
        val message: String,
        @StringRes val titleRes: Int? = null,
    ) : IncomingContent
}

internal data class IncomingWallpaper(
    val document: WallpaperDesignDocument,
) : IncomingContent

private enum class SharedDesign(
    val suffix: String,
    val mime: String,
) {
    PALETTE(".motd-palette.json", "application/vnd.motd.palette+json"),
    WALLPAPER(WALLPAPER_DESIGN_EXTENSION, "application/vnd.motd.wallpaper+json"),
}

private fun designNamed(name: String): SharedDesign? = SharedDesign.entries.firstOrNull { name.endsWith(it.suffix, ignoreCase = true) }

internal const val WALLPAPER_INTAKE_FINISHED = "wallpaper_intake_finished"
private const val MAX_SHARED_FILES = 16

private fun Context.readSharedFiles(intent: Intent): IncomingContent {
    fun error(
        @StringRes messageRes: Int,
    ) = IncomingContent.Error(getString(messageRes), R.string.share_batch_error_title)

    // An invalid EXTRA_STREAM is not permission to fall back. IntentCompat uses the typed
    // getter on API 34+ and the legacy getter on earlier releases.
    val streams: List<*>? =
        try {
            if (intent.hasExtra(Intent.EXTRA_STREAM)) {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: return error(R.string.share_batch_error_invalid)
            } else {
                null
            }
        } catch (_: RuntimeException) {
            // Untrusted extras may fail to unparcel before Android can check their type.
            return error(R.string.share_batch_error_invalid)
        }
    val clip = if (streams == null) intent.clipData else null
    val count = streams?.size ?: clip?.itemCount ?: 0
    if (count == 0) return error(R.string.share_batch_error_invalid)
    if (count > MAX_SHARED_FILES) {
        return IncomingContent.Error(getString(R.string.share_batch_error_limit, MAX_SHARED_FILES), R.string.share_batch_error_title)
    }

    val files = ArrayList<PendingShare.File>(count)
    val mimeType = intent.type
    for (index in 0 until count) {
        val uri =
            if (streams != null) {
                streams[index] as? Uri
            } else {
                clip?.getItemAt(index)?.takeIf { it.intent == null }?.uri
            } ?: return error(R.string.share_batch_error_invalid)
        if (!uri.isSharedContentUri()) {
            return error(R.string.share_batch_error_unsupported)
        }
        files.add(PendingShare.File(uri, mimeType))
    }
    return IncomingContent.Share(PendingShare.Files(files))
}

private fun IncomingContent?.sharedFiles(): PendingShare.Files? = (this as? IncomingContent.Share)?.share as? PendingShare.Files

private fun Uri.isSharedContentUri(): Boolean = scheme == ContentResolver.SCHEME_CONTENT && !isOpaque && !authority.isNullOrEmpty()

// An exported activity's own provider permissions must never authorize a sender's URI.
private fun Context.hasShareGrant(uri: Uri): Boolean =
    try {
        checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
    } catch (_: SecurityException) {
        false
    }

private fun Context.authorizeSharedFiles(batch: IncomingContent): IncomingContent {
    val files = batch.sharedFiles()?.files ?: return batch
    return if (files.all { hasShareGrant(it.uri) }) {
        batch
    } else {
        IncomingContent.Error(getString(R.string.share_batch_error_permission), R.string.share_batch_error_title)
    }
}

internal suspend fun classifyIncomingContent(
    context: Context,
    intent: Intent,
): IncomingContent? =
    withContext(Dispatchers.IO) {
        if (intent.action == Intent.ACTION_SEND_MULTIPLE) return@withContext context.authorizeSharedFiles(context.readSharedFiles(intent))
        parseJoinInvitePayload(intent)?.let { return@withContext IncomingContent.Invite(it) }
        val share = parseSharedContent(intent)
        if (share is PendingShare.Text) return@withContext IncomingContent.Share(share)
        val view = intent.action == Intent.ACTION_VIEW && intent.data?.scheme in setOf("content", "file")
        if (intent.action != Intent.ACTION_SEND && !view) return@withContext null
        val uri = (share as? PendingShare.File)?.uri ?: if (view) intent.data else null
        if (uri == null) return@withContext null
        if (intent.action == Intent.ACTION_SEND && intent.hasExtra(Intent.EXTRA_SHORTCUT_ID)) {
            val failure =
                when {
                    !uri.isSharedContentUri() -> R.string.share_batch_error_unsupported
                    !context.hasShareGrant(uri) -> R.string.share_batch_error_permission
                    else -> null
                }
            if (failure != null) return@withContext IncomingContent.Error(context.getString(failure), R.string.share_batch_error_title)
        }
        val mime = intent.type?.substringBefore(';')?.lowercase()
        val json = mime == "application/json" || mime == "text/json" || mime?.endsWith("+json") == true
        var hinted = SharedDesign.entries.firstOrNull { it.mime == mime } ?: designNamed(uri.lastPathSegment.orEmpty())
        val contentUri = uri.isSharedContentUri()
        if (hinted == null && contentUri) {
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (column >= 0) hinted = designNamed(cursor.getString(column).orEmpty())
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
            }
        }
        val fallback = share?.let(IncomingContent::Share)
        if (hinted == null && !json) return@withContext fallback

        fun wallpaperError(
            @StringRes res: Int,
        ) = IncomingContent.Error(context.getString(res))

        if (hinted == SharedDesign.WALLPAPER && !contentUri) return@withContext wallpaperError(R.string.wallpaper_file_unavailable)
        val probeWallpaper = contentUri && hinted != SharedDesign.PALETTE
        var marked = hinted
        try {
            val bytes =
                context.contentResolver.openInputStream(uri)?.use {
                    if (probeWallpaper) readWallpaperDesignBytes(it) else readPaletteBytes(it)
                } ?: return@withContext when {
                    hinted == SharedDesign.WALLPAPER -> wallpaperError(R.string.wallpaper_file_unavailable)
                    hinted == SharedDesign.PALETTE || view -> IncomingContent.Error("Could not read palette")
                    else -> fallback
                }
            ensureActive()
            if (hinted == SharedDesign.WALLPAPER) return@withContext IncomingWallpaper(decodeWallpaperDesign(bytes))
            val tree = parsePaletteJson(bytes, if (probeWallpaper) MAX_WALLPAPER_DESIGN_BYTES else PALETTE_MAX_BYTES)
            val marker = ((tree as? JsonObject)?.get("format") as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (probeWallpaper && marker == WALLPAPER_DESIGN_FORMAT) {
                marked = SharedDesign.WALLPAPER
                return@withContext IncomingWallpaper(decodeWallpaperDesign(bytes))
            }
            if ((marker != "motd-palette" && hinted == null) || bytes.size > PALETTE_MAX_BYTES) {
                return@withContext if (view) IncomingContent.Error("Not a MOTD palette") else fallback
            }
            marked = SharedDesign.PALETTE
            IncomingContent.Palette(encodePalette(decodePaletteTree(tree)).decodeToString())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            when {
                marked == SharedDesign.WALLPAPER -> {
                    wallpaperError(R.string.wallpaper_file_invalid)
                }

                marked == SharedDesign.PALETTE || view -> {
                    IncomingContent.Error(if (error is PaletteException) error.message ?: "Invalid palette" else "Could not read palette")
                }

                else -> {
                    fallback
                }
            }
        }
    }

class PaletteIntentIntake(
    application: Application,
    private val savedState: SavedStateHandle,
) : AndroidViewModel(application) {
    data class Pending(
        val token: Long,
        val source: Intent,
        val content: IncomingContent,
        val targetRoomId: Long?,
    )

    init {
        for (key in savedState.keys()) {
            if (key != "deliveryCounter" && key != "consumedSource") savedState.remove<Any?>(key)
        }
        savedState["deliveryCounter"] = (savedState.get<Any?>("deliveryCounter") as? Long)
            ?.takeIf { it >= 0L && it < Long.MAX_VALUE } ?: 0L
        savedState["consumedSource"] =
            (savedState.get<Any?>("consumedSource") as? String)
                ?.takeIf { it.length == 44 }
    }

    private val mutablePending = MutableStateFlow<Pending?>(null)
    val pending = mutablePending.asStateFlow()
    private val mutableActive = MutableStateFlow(false)
    val active = mutableActive.asStateFlow()
    private var generation = savedState.get<Long>("deliveryCounter") ?: 0L
    private val mutableDelivery = MutableStateFlow(generation)
    val delivery = mutableDelivery.asStateFlow()
    private var job: Job? = null
    private var initializedSource: String? = null

    fun receive(
        intent: Intent,
        restoring: Boolean = false,
    ) {
        val batch = if (intent.action == Intent.ACTION_SEND_MULTIPLE) getApplication<Application>().readSharedFiles(intent) else null
        val shortcut =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE)
            ) {
                intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID)
            } else {
                null
            }
        val source = intent.deliveryFingerprint(batch.sharedFiles(), shortcut)
        val targetRoomId = directShareRoomId(shortcut)
        if (restoring && (initializedSource == source || savedState.get<String>("consumedSource") == source)) return
        initializedSource = source
        savedState["consumedSource"] = null
        val token = ++generation
        savedState["deliveryCounter"] = token
        mutableDelivery.value = token
        mutableActive.value = true
        job?.cancel()
        mutablePending.value = null
        job =
            viewModelScope.launch {
                val context = getApplication<Application>()
                val content =
                    if (batch == null) {
                        classifyIncomingContent(context, intent)
                    } else {
                        withContext(Dispatchers.IO) { context.authorizeSharedFiles(batch) }
                    }
                if (generation == token) {
                    mutablePending.value = content?.let { Pending(token, intent, it, targetRoomId) }
                    if (content == null) mutableActive.value = false
                }
            }
    }

    fun isCurrent(token: Long): Boolean = mutablePending.value?.token == token && generation == token

    fun consume(token: Long): Intent? {
        if (!isCurrent(token)) return null
        val source = mutablePending.value!!.source
        mutablePending.value = null
        savedState["consumedSource"] = initializedSource
        mutableActive.value = false
        return source
    }
}

private fun Intent.deliveryFingerprint(
    orderedFiles: PendingShare.Files?,
    shortcut: String?,
): String {
    val digest = MessageDigest.getInstance("SHA-256")

    fun number(value: Int) {
        for (shift in 24 downTo 0 step 8) digest.update((value ushr shift).toByte())
    }

    fun text(value: CharSequence?) {
        number(value?.length ?: -1)
        if (value != null) {
            for (character in value) {
                digest.update((character.code ushr 8).toByte())
                digest.update(character.code.toByte())
            }
        }
    }
    text(action)
    text(dataString)
    text(type)
    if (shortcut != null) text(shortcut)
    if (action == Intent.ACTION_SEND_MULTIPLE) {
        val files = orderedFiles?.files
        number(files?.size ?: -1)
        files?.forEach { text(it.uri.toString()) }
        return Base64.encodeToString(digest.digest(), Base64.NO_WRAP)
    }
    text(streamExtra()?.toString())
    text(getStringExtra(Intent.EXTRA_TEXT))
    val clip = clipData
    number(clip?.itemCount ?: -1)
    if (clip != null) {
        number(clip.description.mimeTypeCount)
        for (index in 0 until clip.description.mimeTypeCount) text(clip.description.getMimeType(index))
        for (index in 0 until clip.itemCount) {
            val item = clip.getItemAt(index)
            text(item.uri?.toString())
            text(item.text)
            text(item.htmlText)
        }
    }
    return Base64.encodeToString(digest.digest(), Base64.NO_WRAP)
}

internal class DirectShareTextReview(
    val token: Long,
    val room: DirectShareRoomRow,
    val text: String,
    val callInvitesEnabled: Boolean,
    val dismiss: () -> Unit,
    val addToDraft: () -> Unit,
    val submit: (String, () -> Boolean) -> Unit,
    val canSubmitCallInvite: suspend (String) -> Boolean,
)

@Composable
internal fun incomingContentNavigation(
    intake: PaletteIntentIntake,
    navController: NavHostController,
    shares: PendingShareStore,
    onConsumed: (Intent) -> Unit,
    destinations: ShareDestinations? = null,
): DirectShareTextReview? {
    val expiredMessage by rememberUpdatedState(stringResource(R.string.share_batch_error_expired))
    val reviewActiveMessage by rememberUpdatedState(stringResource(R.string.share_batch_error_review_active))
    val backStackEntry by navController.currentBackStackEntryAsState()
    val active by intake.active.collectAsStateWithLifecycle()
    val pending by intake.pending.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var review by remember(pending?.token) { mutableStateOf<DirectShareRoomRow?>(null) }

    fun openPicker(share: PendingShare) {
        shares.set(share)
        // A replacement needs a fresh picker claim, even when the picker is already open.
        if (navController.currentDestination?.hasRoute<SharePickerRoute>() == true) navController.popBackStack()
        navController.navigate(SharePickerRoute) { launchSingleTop = true }
    }

    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var errorTitle by rememberSaveable { mutableStateOf<Int?>(null) }
    val delivery by intake.delivery.collectAsStateWithLifecycle()
    var shownDelivery by rememberSaveable { mutableLongStateOf(delivery) }
    LaunchedEffect(delivery) {
        if (shownDelivery != delivery) {
            error = null
            shownDelivery = delivery
        }
    }
    LaunchedEffect(backStackEntry, active) {
        val entry = backStackEntry ?: return@LaunchedEffect
        if (!active && entry == navController.currentBackStackEntry &&
            entry.destination.hasRoute<SharePickerRoute>() && shares.peek() == null
        ) {
            // Navigation can survive process death, but the claim and its URI grants cannot.
            if (navController.popBackStack() && error == null) {
                errorTitle = R.string.share_batch_error_title
                error = expiredMessage
            }
        }
    }
    LaunchedEffect(pending?.token) {
        val next = pending ?: return@LaunchedEffect
        if (!intake.isCurrent(next.token)) return@LaunchedEffect
        error = null
        when (val content = next.content) {
            is IncomingContent.Palette -> {
                if (navController.currentDestination?.hasRoute<PalettePreviewRoute>() == true) {
                    navController.popBackStack()
                }
                navController.navigate(PalettePreviewRoute(content.json))
            }

            is IncomingWallpaper -> {
                val current = navController.currentBackStackEntry
                if (current != null && current.destination.hasRoute<WallpaperWorkshopRoute>()) {
                    val previousToken = current.toRoute<WallpaperWorkshopRoute>().deliveryToken
                    if (previousToken == next.token) return@LaunchedEffect
                    if (previousToken != null && current.savedStateHandle.get<Boolean>(WALLPAPER_INTAKE_FINISHED) != true) {
                        navController.popBackStack()
                    }
                }
                navController.navigate(WallpaperWorkshopRoute(deliveryToken = next.token))
                return@LaunchedEffect
            }

            is IncomingContent.Invite -> {
                navController.navigate(JoinInviteRoute(content.payload)) { launchSingleTop = true }
            }

            is IncomingContent.Share -> {
                val target = next.targetRoomId?.let { destinations?.directTarget(it) }
                if (!intake.isCurrent(next.token)) return@LaunchedEffect
                if (shares.hasActiveBatchReview) {
                    errorTitle = R.string.share_batch_error_title
                    error = reviewActiveMessage
                } else if (target != null && destinations != null) {
                    if (content.share is PendingShare.Text) {
                        navController.completeShareNavigation(target.id, shares)
                        review = target
                        return@LaunchedEffect
                    }
                    shares.set(content.share)
                    if (destinations.pick(target.id, content.share)) {
                        navController.completeShareNavigation(target.id, shares)
                    } else {
                        shares.consumeIfUnchanged(content.share)
                        errorTitle = R.string.share_batch_error_title
                        error = reviewActiveMessage
                    }
                } else {
                    openPicker(content.share)
                }
            }

            is IncomingContent.Error -> {
                error = content.message
                errorTitle = content.titleRes
            }
        }
        intake.consume(next.token)?.let(onConsumed)
    }
    val next = pending
    val text = (next?.content as? IncomingContent.Share)?.share as? PendingShare.Text
    val room = review
    val request =
        if (room != null && next != null && text != null && destinations != null) {
            val entry = backStackEntry
            val inRoom = entry?.destination?.hasRoute<ChatRoute>() == true && entry.toRoute<ChatRoute>().bufferId == room.id

            fun dismiss() {
                intake.consume(next.token)?.let(onConsumed)
            }

            suspend fun ensureEligible(edited: PendingShare.Text): Boolean {
                val stillEligible = destinations.directTarget(room.id) == room
                if (!intake.isCurrent(next.token) || navController.currentBackStackEntry !== entry) return false
                if (!stillEligible) {
                    openPicker(edited)
                    dismiss()
                }
                return stillEligible
            }

            fun apply(
                edited: PendingShare.Text,
                action: () -> Boolean,
            ) {
                scope.launch {
                    if (ensureEligible(edited) && action()) dismiss()
                }
            }
            if (inRoom) {
                val callInvitesEnabled by destinations.callInvitesEnabled.collectAsStateWithLifecycle<Boolean?>(initialValue = null)
                callInvitesEnabled?.let { enabled ->
                    DirectShareTextReview(
                        token = next.token,
                        room = room,
                        text = text.text,
                        callInvitesEnabled = enabled,
                        dismiss = ::dismiss,
                        addToDraft = {
                            apply(text) {
                                shares.set(text)
                                destinations.pick(room.id, text)
                            }
                        },
                        submit = { edited, action -> apply(PendingShare.Text(edited), action) },
                        canSubmitCallInvite = { edited ->
                            destinations.callInvitesEnabled.first() && ensureEligible(PendingShare.Text(edited))
                        },
                    )
                }
            } else {
                LaunchedEffect(room, entry) {
                    if (navController.currentBackStackEntry === entry) dismiss()
                }
                null
            }
        } else {
            null
        }
    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text(stringResource(errorTitle ?: R.string.palette_action_failed)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(colors = readableTextButtonColors(), onClick = { error = null }) { Text(stringResource(R.string.action_ok)) }
            },
        )
    }
    return request
}

@Composable
internal fun DirectShareDraftConfirmation(review: DirectShareTextReview) {
    AlertDialog(
        onDismissRequest = review.dismiss,
        title = {
            val label = stringResource(R.string.notification_projection_shortcut_on_network, review.room.title, review.room.network)
            Text(stringResource(R.string.direct_share_confirm_title, label))
        },
        text = { Text(review.text, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(
                modifier = Modifier.testTag("direct_share_add_to_draft"),
                colors = readableTextButtonColors(),
                onClick = review.addToDraft,
            ) { Text(stringResource(R.string.direct_share_add_to_draft)) }
        },
        dismissButton = {
            TextButton(colors = readableTextButtonColors(), onClick = review.dismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DirectShareTextComposer(
    review: DirectShareTextReview,
    enabled: Boolean,
    style: ComposerStyle,
    onSend: (String) -> Boolean,
) {
    key(review.token) {
        var value by remember { mutableStateOf(TextFieldValue(review.text, TextRange(review.text.length))) }
        val keyboard = LocalSoftwareKeyboardController.current

        fun cancel() {
            keyboard?.hide()
            review.dismiss()
        }

        BackHandler(enabled = !WindowInsets.isImeVisible, onBack = ::cancel)
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.direct_share_temporary_label),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
            )
            TextButton(
                modifier = Modifier.testTag("direct_share_cancel_prefill"),
                colors = readableTextButtonColors(),
                onClick = ::cancel,
            ) { Text(stringResource(R.string.action_cancel)) }
        }
        Composer(
            value = value,
            onValueChange = { value = it },
            onSend = {
                val text = value.text
                if (plainIrcText(text).isBlank()) return@Composer
                review.submit(text) { onSend(text) }
            },
            enabled = enabled,
            sendEnabled = plainIrcText(value.text).isNotBlank(),
            composerStyle = style,
            focusOnEnter = true,
        )
    }
}
