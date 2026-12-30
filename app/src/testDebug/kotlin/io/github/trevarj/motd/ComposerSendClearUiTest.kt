package io.github.trevarj.motd

import android.app.Activity
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.text.SpannableString
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.room.Room
import coil.Coil
import coil.ImageLoader
import io.github.trevarj.motd.ai.AiCustomStyle
import io.github.trevarj.motd.ai.AiRuntimeFailure
import io.github.trevarj.motd.ai.AiTranslationTarget
import io.github.trevarj.motd.ai.text.TextOperation
import io.github.trevarj.motd.ai.text.TextTermination
import io.github.trevarj.motd.ai.text.TextTransformResult
import io.github.trevarj.motd.audio.AudioPlaybackRequest
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.ComposerDelivery
import io.github.trevarj.motd.data.db.DccAddressKind
import io.github.trevarj.motd.data.db.DccDirection
import io.github.trevarj.motd.data.db.DccTransferEntity
import io.github.trevarj.motd.data.db.DccTransferProtocol
import io.github.trevarj.motd.data.db.DccTransferState
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.TimelineAnchor
import io.github.trevarj.motd.data.prefs.AppearanceConfig
import io.github.trevarj.motd.data.prefs.ChatWallpaperPreset
import io.github.trevarj.motd.data.prefs.ComposerStyle
import io.github.trevarj.motd.data.prefs.CustomWallpaperStore
import io.github.trevarj.motd.data.prefs.EffectSurface
import io.github.trevarj.motd.data.prefs.LayoutDensity
import io.github.trevarj.motd.data.prefs.NickMentionStyle
import io.github.trevarj.motd.data.prefs.NicknameTapAction
import io.github.trevarj.motd.data.prefs.SurfaceEffect
import io.github.trevarj.motd.data.prefs.SurfaceEffects
import io.github.trevarj.motd.data.prefs.WallpaperPattern
import io.github.trevarj.motd.data.prefs.WallpaperPatternRef
import io.github.trevarj.motd.data.prefs.WallpaperPatternRefKind
import io.github.trevarj.motd.data.prefs.WallpaperRenderSpec
import io.github.trevarj.motd.data.prefs.WallpaperSelection
import io.github.trevarj.motd.data.prefs.resolveWallpaper
import io.github.trevarj.motd.data.repo.ViewportRefreshAnchor
import io.github.trevarj.motd.dcc.EbooksResultCache
import io.github.trevarj.motd.dickord.LocalDickordLabsEnabled
import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.service.HistorySyncStatus
import io.github.trevarj.motd.service.ImmediateWireAcceptance
import io.github.trevarj.motd.service.SendRejectionReason
import io.github.trevarj.motd.ui.ai.AiComposerDraftSnapshot
import io.github.trevarj.motd.ui.ai.AiCustomStylesSheet
import io.github.trevarj.motd.ui.ai.AiTextAction
import io.github.trevarj.motd.ui.ai.AiTextSheet
import io.github.trevarj.motd.ui.ai.AiTextSource
import io.github.trevarj.motd.ui.ai.AiTextUiState
import io.github.trevarj.motd.ui.ai.source
import io.github.trevarj.motd.ui.chat.CHAT_ENTRY_VEIL_TAG
import io.github.trevarj.motd.ui.chat.CHAT_HISTORY_SYNC_RETRY_TAG
import io.github.trevarj.motd.ui.chat.CHAT_TITLE_SYNC_SPINNER_TAG
import io.github.trevarj.motd.ui.chat.ChatContent
import io.github.trevarj.motd.ui.chat.ChatPositionTarget
import io.github.trevarj.motd.ui.chat.ChatReturnAnchor
import io.github.trevarj.motd.ui.chat.ChatSendHandoff
import io.github.trevarj.motd.ui.chat.ChatState
import io.github.trevarj.motd.ui.chat.ChatViewModel
import io.github.trevarj.motd.ui.chat.ChatViewModelTest
import io.github.trevarj.motd.ui.chat.ChatVisitActions
import io.github.trevarj.motd.ui.chat.ComposerDraftState
import io.github.trevarj.motd.ui.chat.ComposerDraftStore
import io.github.trevarj.motd.ui.chat.ConversationLayoutState
import io.github.trevarj.motd.ui.chat.ENTRY_VEIL_TIMEOUT_MS
import io.github.trevarj.motd.ui.chat.EntryPositionState
import io.github.trevarj.motd.ui.chat.ExternalTranslationRequest
import io.github.trevarj.motd.ui.chat.LocalChatVisitActions
import io.github.trevarj.motd.ui.chat.MessageForwardError
import io.github.trevarj.motd.ui.chat.MessageList
import io.github.trevarj.motd.ui.chat.MessageUrlCache
import io.github.trevarj.motd.ui.chat.NickActionSheet
import io.github.trevarj.motd.ui.chat.ReplyTarget
import io.github.trevarj.motd.ui.chat.UnreadEntrySnapshot
import io.github.trevarj.motd.ui.chat.VoiceMessageUiState
import io.github.trevarj.motd.ui.chat.VoiceRecordingUi
import io.github.trevarj.motd.ui.chat.clickEmoji
import io.github.trevarj.motd.ui.chat.externalTranslationText
import io.github.trevarj.motd.ui.chat.findEmoji
import io.github.trevarj.motd.ui.chat.messageUrls
import io.github.trevarj.motd.ui.chat.pickEmojiVariant
import io.github.trevarj.motd.ui.chat.swipeEmojiBody
import io.github.trevarj.motd.ui.chat.tapEmojiCategory
import io.github.trevarj.motd.ui.chat.timelineMessageTag
import io.github.trevarj.motd.ui.components.ComposerAiTools
import io.github.trevarj.motd.ui.components.ReactionChip
import io.github.trevarj.motd.ui.components.ReplyPreviewData
import io.github.trevarj.motd.ui.components.ReplyPreviewState
import io.github.trevarj.motd.ui.nav.ChatKeyboardAction
import io.github.trevarj.motd.ui.nav.ChatKeyboardNavigate
import io.github.trevarj.motd.ui.share.PendingShare
import io.github.trevarj.motd.ui.share.PendingShareStore
import io.github.trevarj.motd.ui.theme.MotdTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The composer must empty on the frame the send is tapped, and must get its text back when the
 * ViewModel republishes a draft the send never consumed.
 *
 * Both halves were unasserted while the field's only path to empty was an accepted send winning a
 * Room write and a wire round-trip, which is how a send that silently failed could leave the text
 * sitting in the box with nothing reported.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class ComposerSendClearUiTest {
    @get:Rule(order = 1)
    val uiDispatcher = UiDispatcherResetRule()

    // v2 queues composition on the UI thread; the legacy unconfined rule can resume on an IO worker.
    @get:Rule
    val compose = createComposeRule()

    private var backDispatcher: OnBackPressedDispatcher? = null

    private val buffer =
        BufferEntity(
            id = 1,
            networkId = 1,
            name = "#kotlin",
            displayName = "#kotlin",
            type = BufferType.CHANNEL,
            joined = true,
        )
    private val ebooksBuffer = buffer.copy(name = "#ebooks", displayName = "#ebooks")

    private var pickerRequestCode = -1
    private val pickerLaunchedIntents = mutableListOf<Intent>()
    private var pickerLaunchFailure: RuntimeException? = null
    private val pickerRegistry =
        object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                pickerRequestCode = requestCode
                if (input is Intent) pickerLaunchedIntents += input
                pickerLaunchFailure?.let { throw it }
            }
        }
    private val pickerOwner =
        object : ActivityResultRegistryOwner {
            override val activityResultRegistry = pickerRegistry
        }

    private fun registerTranslationHandler(
        packageName: String = "com.deepl.mobiletranslator",
        action: String = Intent.ACTION_PROCESS_TEXT,
        label: String = "Installed translator",
        activityName: String = "TranslationActivity",
    ): ComponentName {
        val shadow = shadowOf(RuntimeEnvironment.getApplication().packageManager)
        val component = ComponentName(packageName, "$packageName.$activityName")
        shadow.addActivityIfNotPresent(component)
        val appInfo =
            shadow.getInternalMutablePackageInfo(packageName).applicationInfo!!.apply {
                nonLocalizedLabel = label
                enabled = true
            }
        shadow.addOrUpdateActivity(
            ActivityInfo().apply {
                this.packageName = packageName
                name = component.className
                applicationInfo = appInfo
                enabled = true
                exported = true
            },
        )
        shadow.addIntentFilterForActivity(
            component,
            IntentFilter(action).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataType("text/plain")
            },
        )
        return component
    }

    private fun translationMessage() =
        MessageEntity(
            id = 88,
            bufferId = buffer.id,
            serverTime = 1,
            sender = "alice",
            kind = MessageKind.PRIVMSG,
            text = "\u0002Bonjour\u0002 👋\nSalut",
            ircFormattedText = "Protocol-only text is not exported",
            dedupKey = "translation-parent",
        )

    /** Native dispatch fixture only; it neither echoes output nor simulates result acceptance. */
    private fun translationRequest(source: MessageEntity) = ExternalTranslationRequest(1, 0, source.bufferId, source.id, source.text, requireNotNull(externalTranslationText(source)))

    private fun holdMessageBubble(message: MessageEntity) {
        val tag = timelineMessageTag(message.msgid, message.id)
        compose.waitForIdle()
        compose.onNodeWithTag("chat_timeline", useUnmergedTree = true).performScrollToNode(hasTestTag(tag))
        compose.waitForIdle()
        val row = compose.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed()
        val messageActionsLabel = RuntimeEnvironment.getApplication().getString(R.string.chat_bubble_actions)
        val longPressSurface =
            SemanticsMatcher("message long-press surface") {
                it.config.contains(SemanticsActions.OnLongClick) &&
                    it.config[SemanticsActions.OnLongClick].label == messageActionsLabel
            }
        val bubble = compose.onNode(hasAnyAncestor(hasTestTag(tag)) and longPressSurface, useUnmergedTree = true).assertIsDisplayed()
        val rowBounds = row.fetchSemanticsNode().boundsInRoot
        val bubbleBounds = bubble.fetchSemanticsNode().boundsInRoot
        // Hold the source surface's bottom padding, not its independently interactive text child.
        val pressPosition = Offset(bubbleBounds.center.x, bubbleBounds.bottom - 1f) - rowBounds.topLeft
        row.performTouchInput { longClick(pressPosition) }
    }

    private fun openTranslationPicker() {
        holdMessageBubble(translationMessage())
        compose.onNodeWithTag("message_action_translate").performClick()
        compose.onNodeWithTag("message_translation_picker").assertIsDisplayed()
    }

    private fun withTranslationOwner(
        replyToParent: Boolean = true,
        sourceText: String = "Bonjour",
        prepare: suspend (MotdDatabase, MessageEntity) -> Unit = { _, _ -> },
        createOwner: (MotdDatabase, CoroutineScope) -> ChatViewModel = { db, scope ->
            ChatViewModelTest.externalTranslationFixture(db, buffer, scope)
        },
        block: (MotdDatabase, ChatViewModel, MessageEntity) -> Unit,
    ) {
        val db =
            Room
                .inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MotdDatabase::class.java)
                .allowMainThreadQueries()
                .setQueryExecutor { it.run() }
                .setTransactionExecutor { it.run() }
                .build()
        val parent = translationMessage().copy(text = sourceText, ircFormattedText = null)
        runBlocking {
            db.networkDao().insert(NetworkEntity(id = buffer.networkId, name = "test", role = NetworkRole.DIRECT, host = "irc.example", port = 6697, nick = "me", username = "me", realname = "Me"))
            db.bufferDao().insert(buffer)
            db.messageDao().insertAll(listOf(parent))
            ComposerDraftStore(db).saveDraft(buffer.id, "Unsent draft", parent.id.takeIf { replyToParent })
            prepare(db, parent)
        }
        val store = ViewModelStore()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        lateinit var owner: ChatViewModel
        compose.runOnIdle {
            owner = createOwner(db, scope)
            store.put("chat", owner)
        }
        val ownerJob = owner.viewModelScope.coroutineContext[Job]
        try {
            block(db, owner, parent)
        } finally {
            compose.runOnIdle {
                store.clear()
                scope.cancel()
            }
            compose.waitForIdle()
            runBlocking {
                ownerJob?.join()
                scope.coroutineContext[Job]?.join()
            }
            db.close()
        }
    }

    private fun waitForForward(
        owner: ChatViewModel,
        condition: () -> Boolean,
    ) {
        try {
            compose.waitUntil(5_000) {
                // Fresh Room/settings collectors in confirmForward need the paused main looper.
                compose.waitForIdle()
                condition()
            }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError("Forward state=${owner.forwardState.value}; targets=${owner.forwardTargets.value}", timeout)
        }
    }

    private fun selectedZip(vararg lines: String): File =
        File.createTempFile("ebook-results-", ".zip", RuntimeEnvironment.getApplication().cacheDir).also { file ->
            ZipOutputStream(file.outputStream()).use { output ->
                output.putNextEntry(ZipEntry("results.txt"))
                output.write(lines.joinToString("\n").toByteArray())
                output.closeEntry()
            }
        }

    private fun incomingOffer(
        id: Long = 7,
        networkId: Long = ebooksBuffer.networkId,
        filename: String = "results.zip",
        state: DccTransferState = DccTransferState.OFFERED,
        destinationUri: String? = null,
        address: String = "8.8.8.8",
    ) = DccTransferEntity(
        id = id,
        networkId = networkId,
        timelineEventId = null,
        offerKey = "offer-$id",
        direction = DccDirection.INCOMING,
        protocol = DccTransferProtocol.SEND,
        peerNick = "books_bot",
        normalizedPeer = "books_bot",
        filename = filename,
        displayFilename = filename,
        address = address,
        addressKind = DccAddressKind.IPV4_DOTTED,
        port = 9000,
        sizeBytes = 100,
        token = null,
        state = state,
        bytesTransferred = if (state == DccTransferState.COMPLETED) 100 else 0,
        destinationUri = destinationUri,
        createdAt = 1,
        expiresAt = null,
        updatedAt = 1,
    )

    private fun chooseResults(file: File) {
        compose.onNodeWithTag("chat_ebooks_open_results").performClick()
        compose.runOnIdle {
            pickerRegistry.dispatchResult(pickerRequestCode, Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("chat_ebooks_results").fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithTag("chat_ebooks_results_error").fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Renders the real chat surface with the draft and optional Paging timeline under test control. */
    private fun setContent(
        liveConnection: (() -> IrcClientState?)? = null,
        draft: () -> ComposerDraftState,
        pages: Flow<PagingData<MessageEntity>> = flowOf(PagingData.from(emptyList())),
        onRetry: (MessageEntity) -> Unit = {},
        onDelete: (MessageEntity) -> Unit = {},
        chatBuffer: () -> BufferEntity = { buffer },
        connectionState: IrcClientState? = IrcClientState.Ready("me", emptySet(), emptyMap()),
        memberCount: Int? = null,
        fontScale: Float? = null,
        layoutDirection: LayoutDirection? = null,
        onBack: () -> Unit = {},
        showBack: Boolean = true,
        onOpenConversationList: (() -> Unit)? = null,
        onKeyboardNavigate: ChatKeyboardNavigate? = null,
        historySyncStatus: HistorySyncStatus = HistorySyncStatus.Idle,
        onOpenChannelInfo: (Long) -> Unit = {},
        onSenderClick: (String) -> Unit = {},
        nicknameTapAction: NicknameTapAction = NicknameTapAction.MENTION,
        mentionPrefill: () -> Pair<Long, String>? = { null },
        nickSheet: @Composable () -> Unit = {},
        onOpenSearch: (Long) -> Unit = {},
        onOpenConversationLinks: (() -> Unit)? = null,
        onOpenAsBubble: (suspend (Long) -> Boolean)? = null,
        onOpenUserProfile: ((Long) -> Unit)? = null,
        parted: Boolean = false,
        onInviteUser: () -> Unit = {},
        replyTo: () -> MessageEntity? = { null },
        replyPreview: (ReplyTarget) -> StateFlow<ReplyPreviewState> = { MutableStateFlow(ReplyPreviewState.Unavailable) },
        onSetReply: (MessageEntity?) -> Unit = {},
        onReact: (MessageEntity, String) -> Unit = { _, _ -> },
        reactionChips: (String) -> List<ReactionChip> = { emptyList() },
        ebooksHelperRoomId: () -> Long? = { null },
        ebooksDccOffers: () -> List<DccTransferEntity> = { emptyList() },
        onAcceptDccTransfer: (Long, Uri, Boolean) -> Unit = { _, _, _ -> },
        onRejectDccTransfer: (Long) -> Unit = {},
        onRemoveDccTransfer: (Long) -> Unit = {},
        onSaveDccToDownloads: (suspend (Long) -> Unit)? = null,
        activityResults: ActivityResultRegistryOwner? = null,
        onDraftChanged: (String) -> Unit = {},
        aiEnabled: () -> Boolean = { false },
        aiState: () -> AiTextUiState = { AiTextUiState.Closed },
        onAi: () -> Unit = {},
        aiSheet: @Composable () -> Unit = {},
        dickordEnabled: () -> Boolean = { false },
        layoutDensity: () -> LayoutDensity = { LayoutDensity.COMFORTABLE },
        conversationLayout: ConversationLayoutState = ConversationLayoutState(),
        chatWallpaper: WallpaperRenderSpec = resolveWallpaper(AppearanceConfig()),
        collapseTitleBar: () -> Boolean = { true },
        onAudioToggle: (AudioPlaybackRequest) -> Unit = {},
        initialTarget: () -> ChatPositionTarget? = { null },
        visit: ChatVisitActions? = null,
        jumpTarget: () -> ChatPositionTarget? = { null },
        onJumpHandled: (Long) -> Unit = {},
        hasPendingJump: () -> Boolean = { false },
        entryState: () -> EntryPositionState = { EntryPositionState.Settled },
        unreadEntrySnapshot: UnreadEntrySnapshot? = null,
        onInitialPositionHandled: () -> Unit = {},
        rawNewestAnchor: TimelineAnchor? = null,
        onMarkRead: (TimelineAnchor) -> Unit = {},
        showImages: Boolean = true,
        showLinkPreviews: Boolean = true,
        onTranslateMessage: ((MessageEntity) -> Unit)? = null,
        onBeginExternalTranslation: (suspend (MessageEntity) -> ExternalTranslationRequest?)? = null,
        onCompleteExternalTranslation: ((String?) -> Unit)? = null,
        onAbortExternalTranslationLaunch: (() -> Unit)? = null,
        externalTranslationInFlight: () -> Boolean = { false },
        composerStyle: () -> ComposerStyle = { ComposerStyle.COMFORTABLE },
        memberNicks: List<String> = emptyList(),
        knownNicks: Set<String> = emptySet(),
        channelSenderPrefixes: () -> Map<String, Char> = { emptyMap() },
        identityRules: IrcIdentityRules = IrcIdentityRules(),
        nickMentionStyle: NickMentionStyle = NickMentionStyle.BOLD,
        nickColorsEnabled: Boolean = true,
        contentHeight: () -> Dp? = { null },
        contentWidth: () -> Dp? = { null },
        voiceState: () -> VoiceMessageUiState = { VoiceMessageUiState() },
        voiceEnabled: () -> Boolean = { true },
        onViewportRefreshAnchor: (ViewportRefreshAnchor?) -> Unit = {},
        chatViewModel: ChatViewModel? = null,
        forwardEnabled: Boolean = false,
        surfaceEffects: SurfaceEffects = SurfaceEffects(),
        onSubmitWithTravel: ((String, String) -> Unit)? = null,
        sendHandoff: ChatSendHandoff? = null,
        canSubmitText: (String) -> Boolean = { true },
        onSubmit: (String, Boolean) -> Unit,
    ) {
        compose.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            val items = pages.collectAsLazyPagingItems()
            val ownerState = chatViewModel?.state?.collectAsState()?.value
            val ownerDraft = chatViewModel?.composerDraft?.collectAsState()?.value
            val ownerTranslations = chatViewModel?.externalTranslations?.collectAsState()?.value
            val ownerInFlight = chatViewModel?.externalTranslationInFlight?.collectAsState()?.value
            val ownerSenderPrefixes = chatViewModel?.channelSenderPrefixes?.collectAsState()?.value
            val forwardingOwner = chatViewModel.takeIf { forwardEnabled }
            val ownerForward = forwardingOwner?.forwardState?.collectAsState()?.value
            val ownerForwardTargets = forwardingOwner?.forwardTargets?.collectAsState()?.value
            CompositionLocalProvider(
                LocalChatVisitActions provides visit,
                LocalActivityResultRegistryOwner provides (activityResults ?: checkNotNull(LocalActivityResultRegistryOwner.current)),
                LocalDensity provides (fontScale?.let { Density(LocalDensity.current.density, it) } ?: LocalDensity.current),
                LocalLayoutDirection provides (layoutDirection ?: LocalLayoutDirection.current),
                LocalDickordLabsEnabled provides dickordEnabled(),
            ) {
                MotdTheme(
                    layoutDensity = layoutDensity(),
                    nickMentionStyle = nickMentionStyle,
                    nickColorsEnabled = nickColorsEnabled,
                    surfaceEffects = surfaceEffects,
                ) {
                    Box(
                        Modifier
                            .then(contentWidth()?.let { Modifier.width(it) } ?: Modifier.fillMaxWidth())
                            .then(contentHeight()?.let { Modifier.height(it) } ?: Modifier.fillMaxSize())
                            .testTag("chat_surface_root"),
                    ) {
                        ChatContent(
                            state =
                                ownerState ?: ChatState(
                                    buffer = chatBuffer(),
                                    connState = liveConnection?.invoke() ?: connectionState,
                                    memberCount = memberCount,
                                    replyTo = replyTo(),
                                    parted = parted,
                                ),
                            items = items,
                            composerEnabled = true,
                            onBack = onBack,
                            showBack = showBack,
                            onOpenConversationList = onOpenConversationList,
                            onKeyboardNavigate = onKeyboardNavigate,
                            historySyncStatus = historySyncStatus,
                            onOpenChannelInfo = onOpenChannelInfo,
                            onSenderClick = onSenderClick,
                            nicknameTapAction = nicknameTapAction,
                            mentionPrefill = mentionPrefill(),
                            ebooksHelperRoomId = ebooksHelperRoomId(),
                            ebooksDccOffers = ebooksDccOffers(),
                            onAcceptDccTransfer = onAcceptDccTransfer,
                            onRejectDccTransfer = onRejectDccTransfer,
                            onRemoveDccTransfer = onRemoveDccTransfer,
                            onSaveDccToDownloads = onSaveDccToDownloads,
                            onOpenSearch = onOpenSearch,
                            onOpenConversationLinks = onOpenConversationLinks,
                            onOpenAsBubble = onOpenAsBubble,
                            onOpenUserProfile = onOpenUserProfile,
                            onOpenMedia = { _, _ -> },
                            onOpenPalette = { _, _ -> },
                            onInviteUser = onInviteUser,
                            nickNormalizer = { it.lowercase() },
                            canSubmitText = canSubmitText,
                            onSubmit = onSubmit,
                            sendHandoff = sendHandoff ?: onSubmitWithTravel?.let { ChatSendHandoff(it) },
                            onTyping = {},
                            onSetReply = {
                                onSetReply(it)
                                chatViewModel?.setReply(it)
                            },
                            onReact = onReact,
                            reactionChips = reactionChips,
                            replyPreview = replyPreview,
                            onRetry = onRetry,
                            onDelete = onDelete,
                            loadPreview = { _, _ -> null },
                            onAudioToggle = onAudioToggle,
                            composerDraft = ownerDraft ?: draft().copy(replyTo = replyTo()),
                            aiTextState = aiState(),
                            composerAiTools = if (aiEnabled()) ComposerAiTools(fix = onAi) else null,
                            onTranslateMessage = onTranslateMessage,
                            onBeginExternalTranslation = chatViewModel?.let { it::beginExternalTranslation } ?: onBeginExternalTranslation,
                            onCompleteExternalTranslation = chatViewModel?.let { it::completeExternalTranslation } ?: onCompleteExternalTranslation,
                            onAbortExternalTranslationLaunch = chatViewModel?.let { it::abortExternalTranslationLaunch } ?: onAbortExternalTranslationLaunch,
                            externalTranslationInFlight = ownerInFlight ?: externalTranslationInFlight(),
                            externalTranslations = ownerTranslations ?: emptyMap(),
                            onDismissExternalTranslation = { chatViewModel?.dismissExternalTranslation(it) },
                            forwardState = ownerForward,
                            forwardTargets = ownerForwardTargets ?: emptyList(),
                            onOpenForward = forwardingOwner?.let { it::openForward },
                            onSelectForwardDestination = { forwardingOwner?.selectForwardDestination(it) },
                            onChangeForwardDestination = { forwardingOwner?.changeForwardDestination() },
                            onForwardIncludeSenderChanged = { forwardingOwner?.setForwardIncludeSender(it) },
                            onConfirmForward = { forwardingOwner?.confirmForward() },
                            onDismissForward = { forwardingOwner?.dismissForward() },
                            onDraftChanged = onDraftChanged,
                            initialTarget = initialTarget(),
                            jumpTarget = jumpTarget(),
                            onJumpHandled = onJumpHandled,
                            hasPendingJump = hasPendingJump,
                            entryState = entryState(),
                            unreadEntrySnapshot = unreadEntrySnapshot,
                            onInitialPositionHandled = onInitialPositionHandled,
                            rawNewestAnchor = rawNewestAnchor,
                            onMarkRead = onMarkRead,
                            showImages = showImages,
                            showLinkPreviews = showLinkPreviews,
                            composerStyle = composerStyle(),
                            chatWallpaper = chatWallpaper,
                            conversationLayout = conversationLayout,
                            collapseTitleBar = collapseTitleBar(),
                            memberNicks = memberNicks,
                            knownNicks = knownNicks,
                            channelSenderPrefixes = ownerSenderPrefixes ?: channelSenderPrefixes(),
                            identityRules = identityRules,
                            voiceState = voiceState(),
                            voiceEnabled = voiceEnabled(),
                            onViewportRefreshAnchor = onViewportRefreshAnchor,
                        )
                        aiSheet()
                        nickSheet()
                    }
                }
            }
        }
    }

    @Test
    @Config(sdk = [26], qualifiers = "en-w411dp-h891dp")
    fun quoteConsumesOnlyTheNativeRangeAndLeavesTheLongDraftSendGateInCharge() {
        val application = RuntimeEnvironment.getApplication()
        shadowOf(application).grantPermissions("${application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        val selection = "/join #other\n  println(42)"
        val source = translationMessage().copy(text = "Before\n$selection\nAfter", ircFormattedText = null)
        val submitted = mutableListOf<String>()
        val saved = mutableListOf<String>()
        setContent(
            draft = { ComposerDraftState("Draft", hydrated = true, revision = 1) },
            pages = flowOf(PagingData.from(listOf(source))),
            onDraftChanged = { saved += it },
            onSubmit = { text, _ -> submitted += text },
        )
        holdMessageBubble(source)
        compose.onNodeWithTag("message_action_sheet").assertIsDisplayed()
        compose.onNodeWithTag("message_action_select_text").performScrollTo().performClick()
        val native = compose.onNodeWithTag("message_selection_text", useUnmergedTree = true)
        native.assertIsDisplayed().assertTextEquals(source.text)
        val handles = SemanticsMatcher("native selection handle") { node -> node.config.any { it.key.name == "SelectionHandleInfo" } }
        compose.waitUntil(5_000) { compose.onAllNodes(handles, useUnmergedTree = true).fetchSemanticsNodes().size == 2 }
        val start = source.text.indexOf(selection)
        native.performSemanticsAction(SemanticsActions.SetSelection) { assertTrue(it(start, start + selection.length, false)) }
        val field = compose.onNodeWithTag("chat_composer_field")
        val editorId = field.fetchSemanticsNode().id
        val controller = compose.onNodeWithTag("message_selection", useUnmergedTree = true)
        val quote = controller.fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == application.getString(R.string.chat_action_quote) }
        compose.runOnIdle {
            assertTrue(quote.action())
            assertFalse("The native selection was already consumed", quote.action())
        }
        controller.assertDoesNotExist()
        compose.onAllNodes(handles, useUnmergedTree = true).assertCountEquals(0)
        val expected = "Draft\n> /join #other\n>   println(42)\n"
        // Native selection may hand focus back to the editor on dismissal. The reveal must
        // preserve that editor and its installed caret, not create another input session.
        assertEquals(editorId, field.assertTextEquals(expected).fetchSemanticsNode().id)
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(expected.length)))
        compose.runOnIdle {
            assertEquals(expected, saved.last())
            assertTrue(submitted.isEmpty())
        }
        compose.onNodeWithTag("chat_composer_send").performClick()
        val confirm = compose.onNodeWithText("Send as messages").assertIsDisplayed()
        compose.runOnIdle { assertTrue(submitted.isEmpty()) }
        confirm.performClick()
        compose.runOnIdle { assertEquals(listOf(expected), submitted) }
    }

    @Test
    fun postingRefusalLeavesEditorIntactUntilAnExplicitRetry() {
        val text = "Keep this draft"
        val sends = mutableListOf<String>()
        var allowed = false
        setContent(
            draft = { ComposerDraftState(text, hydrated = true, revision = 1) },
            canSubmitText = { allowed },
            onSubmit = { submitted, _ -> sends += submitted },
        )
        val field = compose.onNodeWithTag("chat_composer_field")
        val send = compose.onNodeWithTag("chat_composer_send")

        send.performClick()
        field.assertTextEquals(text)
        compose.onNodeWithTag("chat_composer_error").assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(sends.isEmpty())
            allowed = true
        }
        field.assertTextEquals(text)
        send.performClick()
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        compose.runOnIdle { assertEquals(listOf(text), sends) }
    }

    @Test
    fun secondSheetActionDuringQuoteDismissalCannotAlsoStartAReply() {
        val source = translationMessage().copy(text = "An ordinary message", ircFormattedText = null)
        var reply by mutableStateOf<MessageEntity?>(null)
        val edits = mutableListOf<String>()
        setContent(
            draft = { ComposerDraftState("Draft", hydrated = true, revision = 1) },
            pages = flowOf(PagingData.from(listOf(source))),
            onDraftChanged = { edits += it },
            replyTo = { reply },
            onSetReply = { reply = it },
            onSubmit = { _, _ -> error("Quoting must not submit") },
        )
        holdMessageBubble(source)
        val quote = compose.onNodeWithTag("message_action_quote").performScrollTo()
        val secondAction = compose.onNodeWithTag("message_action_reply")
        compose.mainClock.autoAdvance = false
        quote.performClick()
        compose.mainClock.advanceTimeBy(48)
        // Deliver the second action even if the sheet has slid out from under a pointer.
        secondAction.performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
        val expected = "Draft\n> An ordinary message\n"
        compose.onNodeWithTag("chat_composer_field").assertTextEquals(expected)
        compose.runOnIdle {
            assertNull(reply)
            assertEquals(listOf(expected), edits)
        }
    }

    @Test
    fun nicknameTapInEmptyComposerAddsAddressPrefix() = assertNicknameTapInsertion("", 0, 0, "alice: ", 7)

    @Test
    fun nicknameTapAtStartPreservesExistingText() = assertNicknameTapInsertion("hello", 0, 0, "alice: hello", 7)

    @Test
    fun nicknameTapAtMiddleCursorPreservesSuffix() = assertNicknameTapInsertion("hello world", 6, 6, "hello alice world", 12)

    @Test
    fun nicknameTapReplacesSelectionAndPreservesPunctuation() = assertNicknameTapInsertion("hey bob!", 4, 7, "hey alice!", 9)

    @Test
    fun nicknameTapReplacesReversedSelection() = assertNicknameTapInsertion("hey bob!", 7, 4, "hey alice!", 9)

    @Test
    fun nicknameTapBeforePunctuationAddsWordBoundary() = assertNicknameTapInsertion("hi!", 2, 2, "hi alice!", 8)

    @Test
    fun nicknameTapAfterNewlineInNonemptyMessageDoesNotAddColon() = assertNicknameTapInsertion("hi\n", 3, 3, "hi\nalice ", 9)

    @Test
    fun nicknameTapAfterOnlyNewlineAddsAddressPrefix() = assertNicknameTapInsertion("\n", 1, 1, "\nalice: ", 8)

    private fun assertNicknameTapInsertion(
        initial: String,
        selectionStart: Int,
        selectionEnd: Int,
        expected: String,
        expectedCursor: Int,
    ) {
        val row = translationMessage().copy(text = "An ordinary message")
        val saved = mutableListOf<String>()
        val menus = mutableListOf<String>()
        setContent(
            draft = { ComposerDraftState(initial, hydrated = true, revision = 1) },
            pages = flowOf(PagingData.from(listOf(row))),
            onDraftChanged = { saved += it },
            onSenderClick = { menus += it },
            onSubmit = { _, _ -> },
        )
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(selectionStart, selectionEnd, false) }
        val sender =
            compose.onNode(
                hasText("alice") and hasAnyAncestor(hasTestTag(timelineMessageTag(row.msgid, row.id))),
                useUnmergedTree = true,
            )
        val layouts = mutableListOf<TextLayoutResult>()
        sender.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        sender.performTouchInput { click(layouts.single().getBoundingBox(2).center) }
        field.assertTextEquals(expected)
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(expectedCursor)))
        compose.runOnIdle {
            assertEquals(expected, saved.last())
            assertTrue("Default nickname taps must insert, not open a menu", menus.isEmpty())
        }
        compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
    }

    @Test
    fun nicknameHoldOpensUserMenuAndMentionInsertsAtSelection() {
        val row = translationMessage().copy(text = "An ordinary message")
        var menuNick by mutableStateOf<String?>(null)
        var mention by mutableStateOf<Pair<Long, String>?>(null)
        val saved = mutableListOf<String>()
        setContent(
            draft = { ComposerDraftState("hey bob!", hydrated = true, revision = 1) },
            pages = flowOf(PagingData.from(listOf(row))),
            onSenderClick = { menuNick = it },
            mentionPrefill = { mention },
            onDraftChanged = { saved += it },
            nickSheet = {
                menuNick?.let { nick ->
                    NickActionSheet(
                        nick = nick,
                        isSelf = false,
                        isFriend = false,
                        fool = null,
                        canModerate = false,
                        whois = null,
                        onDismiss = { menuNick = null },
                        onMessage = {},
                        onMention = {
                            mention = System.nanoTime() to nick
                            menuNick = null
                        },
                        onToggleFriend = {},
                        onToggleFool = {},
                        onOpenFoolSettings = {},
                        onUpdateFoolPreferences = { _, _ -> },
                        onOp = {},
                        onVoice = {},
                        onKick = {},
                        onBan = { _, _ -> },
                    )
                }
            },
            onSubmit = { _, _ -> },
        )
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(4, 7, false) }
        val sender =
            compose.onNode(
                hasText("alice") and hasAnyAncestor(hasTestTag(timelineMessageTag(row.msgid, row.id))),
                useUnmergedTree = true,
            )
        val layouts = mutableListOf<TextLayoutResult>()
        sender.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        sender.performTouchInput { longClick(layouts.single().getBoundingBox(2).center) }
        compose.onNodeWithTag("nick_sheet").assertIsDisplayed()
        compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
        field.assertTextEquals("hey bob!")
        compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.nick_sheet_mention)).performScrollTo().performClick()
        compose.onNodeWithTag("nick_sheet").assertDoesNotExist()
        field.assertTextEquals("hey alice!")
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(9)))
        compose.runOnIdle { assertEquals("hey alice!", saved.last()) }
        holdMessageBubble(row)
        compose.onNodeWithTag("message_action_sheet").assertIsDisplayed()
        compose.onNodeWithTag("nick_sheet").assertDoesNotExist()
    }

    @Test
    fun voiceDisabledEmptyComposerExposesDisabledSendAndNoRecordingAction() {
        var enabled by mutableStateOf(false)
        val sent = mutableListOf<String>()
        setContent(
            draft = { ComposerDraftState("", hydrated = true, revision = 1) },
            voiceEnabled = { enabled },
            onSubmit = { text, _ -> sent += text },
        )
        val send = compose.onNodeWithTag("chat_composer_send")
        send.assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(R.string.chat_composer_send)).assertIsNotEnabled()
        compose.onNodeWithTag("chat_composer_voice").assertDoesNotExist()
        compose.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(R.string.voice_record)).assertDoesNotExist()
        send.performTouchInput { click() }
        compose.runOnIdle {
            assertTrue(sent.isEmpty())
            enabled = true
        }
        compose.onNodeWithTag("chat_composer_voice").assertIsDisplayed().assertIsEnabled()
        compose.runOnIdle { enabled = false }
        compose.onNodeWithTag("chat_composer_send").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("chat_composer_field").performTextInput("hello")
        compose.onNodeWithTag("chat_composer_send").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("hello"), sent) }
    }

    @Test
    fun comfortableSenderPrefixesToggleAndUpdateWithoutChangingClickIdentity() = assertLiveSenderPrefixes(LayoutDensity.COMFORTABLE)

    @Test
    fun compactSenderPrefixesToggleAndUpdateWithoutChangingClickIdentity() = assertLiveSenderPrefixes(LayoutDensity.COMPACT)

    @Test
    fun ircSenderPrefixesToggleAndUpdateWithoutChangingClickIdentity() = assertLiveSenderPrefixes(LayoutDensity.TWO_LINE)

    private fun assertLiveSenderPrefixes(density: LayoutDensity) {
        val rules = IrcIdentityRules()
        val rows =
            listOf(
                translationMessage().copy(id = 801, serverTime = 500_000, sender = "Peer[", text = "Ordinary message", dedupKey = "prefix-peer"),
                translationMessage().copy(id = 802, serverTime = 400_000, sender = "Peer[", kind = MessageKind.ACTION, text = "waves hello", dedupKey = "prefix-action"),
                translationMessage().copy(id = 803, serverTime = 300_000, sender = "me", isSelf = true, text = "Own message", dedupKey = "prefix-self"),
                translationMessage().copy(id = 804, serverTime = 200_000, sender = "me", isSelf = true, kind = MessageKind.ACTION, text = "waves back", dedupKey = "prefix-self-action"),
                translationMessage().copy(id = 805, serverTime = 100_000, sender = "Unknown", text = "Not in the roster", dedupKey = "prefix-unknown"),
            )
        var prefixes by mutableStateOf<Map<String, Char>>(emptyMap())
        val senderClicks = mutableListOf<String>()
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = flowOf(PagingData.from(rows)),
            layoutDensity = { density },
            channelSenderPrefixes = { prefixes },
            identityRules = rules,
            nicknameTapAction = NicknameTapAction.USER_MENU,
            onSenderClick = { senderClicks += it },
            onSubmit = { _, _ -> },
        )

        fun senderNode(
            row: MessageEntity,
            label: String,
        ) = compose.onNode(
            hasText(label, substring = true) and hasAnyAncestor(hasTestTag(timelineMessageTag(row.msgid, row.id))),
            useUnmergedTree = true,
        )

        fun assertLabels(prefix: Char?) {
            for (row in rows) {
                compose
                    .onNodeWithTag("chat_timeline", useUnmergedTree = true)
                    .performScrollToNode(hasTestTag(timelineMessageTag(row.msgid, row.id)))
                val label = if (prefix != null && row.sender != "Unknown") "$prefix${row.sender}" else row.sender
                senderNode(row, label).assertIsDisplayed()
                for (other in listOf('@', '+').filter { it != prefix || row.sender == "Unknown" }) {
                    senderNode(row, "$other${row.sender}").assertDoesNotExist()
                }
            }
        }

        fun clickSender(
            row: MessageEntity,
            label: String,
        ) {
            compose
                .onNodeWithTag("chat_timeline", useUnmergedTree = true)
                .performScrollToNode(hasTestTag(timelineMessageTag(row.msgid, row.id)))
            val sender = senderNode(row, label)
            val layouts = mutableListOf<TextLayoutResult>()
            sender.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            val point =
                layout
                    .getBoundingBox(
                        layout.layoutInput.text.text
                            .indexOf(label) + 1,
                    ).center
            sender.performTouchInput { click(point) }
        }

        assertLabels(null)
        compose.runOnIdle { prefixes = mapOf(rules.normalize("PEER{") to '@', rules.normalize("me") to '@') }
        assertLabels('@')
        clickSender(rows[1], "@Peer[")
        if (density == LayoutDensity.COMFORTABLE) clickSender(rows[0], "@Peer[")
        clickSender(rows[3], "@me")
        compose.runOnIdle {
            assertEquals(List(if (density == LayoutDensity.COMFORTABLE) 2 else 1) { "Peer[" }, senderClicks)
            prefixes = mapOf(rules.normalize("PEER{") to '+', rules.normalize("me") to '+')
        }
        assertLabels('+')
        clickSender(rows[1], "+Peer[")
        compose.runOnIdle {
            assertEquals("Peer[", senderClicks.last())
            assertEquals(if (density == LayoutDensity.COMFORTABLE) 3 else 2, senderClicks.size)
            prefixes = emptyMap()
        }
        assertLabels(null)
        clickSender(rows[1], "Peer[")
        compose.runOnIdle {
            assertEquals("Peer[", senderClicks.last())
            assertEquals(if (density == LayoutDensity.COMFORTABLE) 4 else 3, senderClicks.size)
        }
    }

    @Test
    fun dickordAudioUsesRawIdentityInsteadOfCleanOrPendingChatTitle() {
        val url = "https://files.example/voice.ogg?ex=abc&is=def&hm=123"
        var currentBuffer by mutableStateOf(
            buffer.copy(
                name = "#discord.me.chat.alice",
                displayName = "#discord.me.chat.alice",
                dickordChannelJson = """{"v":1,"guild_id":null,"guild_name":null,"channel_id":"456","channel_type":1,"parent_id":null,"channel_name":"Alice Smith"}""",
            ),
        )
        var enabled by mutableStateOf(true)
        val row = MessageEntity(id = 91, bufferId = buffer.id, serverTime = 100, sender = "Alice/discord", kind = MessageKind.PRIVMSG, text = url, dedupKey = "audio")
        val pages = MutableStateFlow(PagingData.from(listOf(row)))
        var played: AudioPlaybackRequest? = null
        setContent(
            draft = { ComposerDraftState("", hydrated = true, revision = 1) },
            pages = pages,
            chatBuffer = { currentBuffer },
            dickordEnabled = { enabled },
            onAudioToggle = { played = it },
        ) { _, _ -> }

        compose.onNodeWithText("Alice Smith", useUnmergedTree = true).assertIsDisplayed()
        for (body in listOf(url, "<$url>")) {
            compose.runOnIdle { pages.value = PagingData.from(listOf(row.copy(text = body))) }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("audio_player", useUnmergedTree = true).fetchSemanticsNodes().size == 1
            }
            compose.onAllNodesWithTag("audio_player", useUnmergedTree = true).assertCountEquals(1)
            compose.onNodeWithText(url, substring = true, useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithText("<>", useUnmergedTree = true).assertDoesNotExist()
        }
        compose.onNodeWithTag("audio_player_toggle", useUnmergedTree = true).performClick()
        compose.runOnIdle {
            assertEquals("Alice Smith", played?.origin?.conversation)
            assertEquals(url, played?.attachment?.url)
            assertEquals(url, played?.attachment?.displayUrl)
            assertEquals(false, played?.attachment?.voice)
        }

        compose.runOnIdle { currentBuffer = currentBuffer.copy(dickordChannelJson = null) }
        compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.dickord_portal_conversation_pending, buffer.id), useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText(url, substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.onAllNodesWithTag("audio_player", useUnmergedTree = true).assertCountEquals(1)

        compose.runOnIdle { enabled = false }
        compose.onNodeWithText("<$url>", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle {
            enabled = true
            currentBuffer = buffer
        }
        compose.onNodeWithText("<$url>", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithTag("audio_player", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun dickordAudioRetainsStyledCaptionAndOtherLinksAcrossChatDensities() {
        val url = "https://files.example/voice.ogg?ex=abc&is=def&hm=123"
        val literal = "https://literal.example/code"
        val other = "https://other.example/page"
        val body = "caption <$url> `$literal` then $other"
        val row =
            MessageEntity(
                id = 92,
                bufferId = buffer.id,
                serverTime = 100,
                sender = "Alice/discord",
                kind = MessageKind.PRIVMSG,
                text = body,
                ircFormattedText = "\u0002caption\u0002 <$url> `$literal` then $other",
                dedupKey = "caption-audio",
            )
        var density by mutableStateOf(LayoutDensity.COMFORTABLE)
        setContent(
            draft = { ComposerDraftState("", hydrated = true, revision = 1) },
            pages = flowOf(PagingData.from(listOf(row))),
            chatBuffer = {
                buffer.copy(
                    name = "#discord.me.chat.alice",
                    displayName = "#discord.me.chat.alice",
                    dickordChannelJson = """{"v":1,"guild_id":null,"guild_name":null,"channel_id":"456","channel_type":1,"parent_id":null,"channel_name":"Alice Smith"}""",
                )
            },
            dickordEnabled = { true },
            layoutDensity = { density },
        ) { _, _ -> }

        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("audio_player", useUnmergedTree = true).fetchSemanticsNodes().size == 1
        }
        for (layout in LayoutDensity.entries) {
            compose.runOnIdle { density = layout }
            val caption = compose.onNodeWithText("caption $literal then $other", substring = true, useUnmergedTree = true)
            caption.assertIsDisplayed()
            val annotated = caption.fetchSemanticsNode().config[SemanticsProperties.Text].single()
            assertTrue(annotated.spanStyles.any { it.item.fontWeight == FontWeight.Bold && annotated.text.substring(it.start, it.end) == "caption" })
            compose.onNodeWithText(url, substring = true, useUnmergedTree = true).assertDoesNotExist()
            compose.onAllNodesWithTag("audio_player", useUnmergedTree = true).assertCountEquals(1)
        }
        compose.onNodeWithTag("audio_player_time", useUnmergedTree = true).performTouchInput { longClick() }
        compose.onNodeWithText(url, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Conversation", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("message_action_reply", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("audio_details_message_actions", useUnmergedTree = true).performScrollTo().performClick()
        compose.onNodeWithTag("audio_details_message_actions", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("message_action_reply", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun dickordAudioLoadsAfterEntryVeilTimeoutWithoutSettling() {
        assertDickordAudioOnUnsettledEntry(EntryPositionState.Pending)
    }

    @Test
    fun dickordAudioLoadsWhenEntryIsDurablyUnresolved() {
        assertDickordAudioOnUnsettledEntry(EntryPositionState.Unresolved(messageUnavailable = false))
    }

    private fun assertDickordAudioOnUnsettledEntry(entryState: EntryPositionState) {
        MessageUrlCache.clearForTest()
        val url = "https://cdn.discordapp.com/attachments/123/777/voice-message.ogg?ex=feed&is=bead&hm=fixture"
        val standalone =
            MessageEntity(
                id = 101,
                bufferId = buffer.id,
                serverTime = 101_000,
                sender = "UiDickordFixture",
                kind = MessageKind.PRIVMSG,
                text = "<$url>",
                dedupKey = "unsettled-audio",
            )
        val caption =
            standalone.copy(
                id = 102,
                serverTime = 102_000,
                text = "Caption retained <$url>",
                ircFormattedText = "\u0002Caption retained\u0002 <$url>",
                dedupKey = "unsettled-caption",
            )
        var positionsHandled = 0
        var marksRead = 0
        setContent(
            draft = { ComposerDraftState("", hydrated = true, revision = 1) },
            pages = flowOf(PagingData.from(listOf(caption, standalone) + headerHistory())),
            chatBuffer = {
                buffer.copy(
                    name = "#discord.fixture.chat.777",
                    displayName = "#discord.fixture.chat.777",
                    dickordChannelJson = """{"v":1,"guild_id":null,"guild_name":null,"channel_id":"777","channel_type":1,"parent_id":null,"channel_name":"Audio fixture"}""",
                )
            },
            dickordEnabled = { true },
            entryState = { entryState },
            onInitialPositionHandled = { positionsHandled++ },
            rawNewestAnchor = TimelineAnchor(caption.serverTime, caption.id),
            onMarkRead = { marksRead++ },
            showImages = false,
            showLinkPreviews = false,
        ) { _, _ -> }

        // Direct audio URLs are parsed during composition, even beneath the entry veil. Only the
        // merged timeline signals that rows are visible and input has been released.
        val timeline = compose.onNodeWithTag("chat_timeline")
        val veil = compose.onNodeWithTag(CHAT_ENTRY_VEIL_TAG)
        if (entryState is EntryPositionState.Pending) {
            veil.assertIsDisplayed()
            timeline.assertDoesNotExist()
            compose.mainClock.advanceTimeBy(ENTRY_VEIL_TIMEOUT_MS)
        }
        compose.waitForIdle()
        veil.assertDoesNotExist()
        timeline.assertIsDisplayed()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("audio_player", useUnmergedTree = true).fetchSemanticsNodes().size == 2
        }
        compose.onAllNodesWithTag("audio_player", useUnmergedTree = true).assertCountEquals(2)
        val body = compose.onNodeWithText("Caption retained", useUnmergedTree = true)
        body.assertIsDisplayed()
        val annotated = body.fetchSemanticsNode().config[SemanticsProperties.Text].single()
        assertTrue(annotated.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        compose.onNodeWithText(url, substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("<>", useUnmergedTree = true).assertDoesNotExist()
        compose
            .onAllNodes(
                hasTestTag("audio_player") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick),
                useUnmergedTree = true,
            ).assertCountEquals(2)
        val title = compose.onNodeWithTag("chat_title")
        title.assertHeightIsAtLeast(48.dp)
        timeline.performScrollToIndex(50)
        title.assertHeightIsEqualTo(48.dp).assertHasNoClickAction()
        assertHistoryHeaderControls()
        assertJumpBesideComposer()
        timeline.performScrollToIndex(0)
        title.assertHeightIsAtLeast(48.dp)
        assertHistoryHeaderControls()
        compose.onNodeWithTag("chat_scroll_to_bottom_fab").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(0, positionsHandled)
            assertEquals(0, marksRead)
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-w320dp-h360dp", fontScale = 2f)
    fun compactMessageActionsFitActualDialogViewportWithoutMutatingComposer() {
        // This geometry fixture leaves the short timeline visible; reply preservation has separate coverage.
        withTranslationOwner(replyToParent = false) { db, owner, source ->
            val draftChanges = mutableListOf<String>()
            val persistedDraft = runBlocking { db.composerDraftDao().byRoom(buffer.id) }
            val actions =
                listOf(
                    "message_action_reply" to R.string.chat_action_reply,
                    "message_action_translate" to R.string.chat_action_translate,
                    "message_action_copy" to R.string.chat_action_copy,
                    "message_action_share" to R.string.chat_action_share,
                    "message_action_quote" to R.string.chat_action_quote,
                )
            setContent(
                draft = { owner.composerDraft.value },
                chatViewModel = owner,
                pages = flowOf(PagingData.from(listOf(source))),
                onTranslateMessage = { error("Holding or canceling must not translate") },
                onDraftChanged = {
                    draftChanges += it
                    owner.saveDraft(it)
                },
                onSetReply = { error("Holding or canceling must not change the reply") },
                onSubmit = { _, _ -> error("Holding or canceling must not submit the composer") },
            )
            waitForForward(owner) {
                owner.composerDraft.value.hydrated && owner.state.value.buffer
                    ?.id == buffer.id &&
                    owner.state.value.replyTo == null
            }
            compose.onNodeWithTag("chat_composer_field").assertTextEquals("Unsent draft")
            val draft = owner.composerDraft.value
            // Hydration may report the initial cursor; only the following popup interaction is under test.
            val startupChanges = draftChanges.toList()
            compose.runOnIdle {
                assertEquals(persistedDraft, runBlocking { db.composerDraftDao().byRoom(buffer.id) })
                assertNull(owner.state.value.replyTo)
            }
            holdMessageBubble(source)
            compose.onNodeWithTag("message_action_sheet").assertIsDisplayed()
            val configuration = RuntimeEnvironment.getApplication().resources.configuration
            assertEquals("Use the real narrow native window", 320, configuration.screenWidthDp)
            assertEquals("Use the real short native window", 360, configuration.screenHeightDp)
            assertEquals("Use native 2x fonts, not a fixture-only density override", 2f, configuration.fontScale, 0f)
            val bounds = actions.map { (tag, _) -> compose.onNodeWithTag(tag).getUnclippedBoundsInRoot() }
            bounds.forEachIndexed { index, first ->
                bounds.drop(index + 1).forEach { second ->
                    assertTrue(
                        "Action touch targets must not overlap",
                        first.right <= second.left || second.right <= first.left ||
                            first.bottom <= second.top || second.bottom <= first.top,
                    )
                }
            }
            actions.forEach { (tag, resource) ->
                assertMessageActionFitsNativeViewport(tag, RuntimeEnvironment.getApplication().getString(resource))
            }
            compose
                .onNode(
                    SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss),
                    useUnmergedTree = true,
                ).performSemanticsAction(SemanticsActions.Dismiss) { it() }
            compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
            compose.onNodeWithTag("chat_composer_field").assertTextEquals(draft.text)
            compose.onNodeWithText("Replying to alice").assertDoesNotExist()
            compose.runOnIdle {
                assertEquals("The popup must not emit another draft callback", startupChanges, draftChanges)
                assertEquals(draft, owner.composerDraft.value)
                assertNull(owner.state.value.replyTo)
                assertEquals(source, runBlocking { db.messageDao().byCanonicalId(source.id) })
                assertEquals(persistedDraft, runBlocking { db.composerDraftDao().byRoom(buffer.id) })
            }
        }
    }

    private fun assertMessageActionFitsNativeViewport(
        tag: String,
        label: String,
    ) {
        val action = compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        val text = compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(
            "The dialog label inherits the native font scale",
            RuntimeEnvironment
                .getApplication()
                .resources.configuration.fontScale,
            layout.layoutInput.density.fontScale,
            0f,
        )
        assertEquals("The entire localized label is laid out", label, layout.layoutInput.text.text)
        val lineBounds =
            (0 until layout.lineCount).map { line ->
                Rect(layout.getLineLeft(line), layout.getLineTop(line), layout.getLineRight(line), layout.getLineBottom(line))
            }
        val diagnostic =
            "$label: didOverflowWidth=${layout.didOverflowWidth}, didOverflowHeight=${layout.didOverflowHeight}, " +
                "size=${layout.size}, paragraph=${layout.multiParagraph.width}x${layout.multiParagraph.height}, " +
                "lineCount=${layout.lineCount}, lineBounds=$lineBounds"
        if (layout.hasVisualOverflow) println("Native popup text layout: $diagnostic")
        // Line bounds are paragraph-local, even when centered text has a smaller wrap-content layout size.
        // Check complete lines in that coordinate frame; native label/touch containment is checked below.
        assertFalse("The $label layout must not omit lines: $diagnostic", layout.multiParagraph.didExceedMaxLines)
        assertTrue("The $label label must not ellipsize: $diagnostic", (0 until layout.lineCount).none { layout.isLineEllipsized(it) })
        assertEquals("The $label layout includes its final visible character: $diagnostic", label.trimEnd().length, layout.getLineEnd(layout.lineCount - 1, visibleEnd = true))
        lineBounds.forEach { bounds ->
            assertTrue(
                "The complete line must fit the paragraph's painted area: $diagnostic",
                bounds.left >= -1f && bounds.top >= -1f &&
                    bounds.right <= layout.multiParagraph.width + 1f && bounds.bottom <= layout.multiParagraph.height + 1f,
            )
        }
        val node = action.fetchSemanticsNode()
        val touch = action.getUnclippedBoundsInRoot()
        val density = layout.layoutInput.density.density
        val origin = node.positionOnScreen - node.positionInRoot
        val touchOnScreen =
            Rect(
                origin.x + touch.left.value * density,
                origin.y + touch.top.value * density,
                origin.x + touch.right.value * density,
                origin.y + touch.bottom.value * density,
            )
        val textNode = text.fetchSemanticsNode()
        val labelOnScreen =
            Rect(
                textNode.positionOnScreen.x,
                textNode.positionOnScreen.y,
                textNode.positionOnScreen.x + textNode.size.width,
                textNode.positionOnScreen.y + textNode.size.height,
            )
        assertTrue("The $label touch target is at least 48dp wide", touchOnScreen.width + 1f >= 48f * density)
        assertTrue("The $label touch target is at least 48dp tall", touchOnScreen.height + 1f >= 48f * density)
        compose.runOnIdle {
            val view = (checkNotNull(node.root) as ViewRootForTest).view
            val visible = android.graphics.Rect()
            val screen = android.graphics.Rect()
            assertTrue("Use the actual attached dialog viewport", view.isAttachedToWindow && view.getLocalVisibleRect(visible))
            val position = IntArray(2)
            view.getLocationOnScreen(position)
            visible.offset(position[0], position[1])
            view.getWindowVisibleDisplayFrame(screen)
            assertTrue("The dialog intersects the visible native screen", visible.intersect(screen))
            listOf("touch target" to touchOnScreen, "complete label" to labelOnScreen).forEach { (part, bounds) ->
                assertTrue(
                    "The $label $part $bounds must fit entirely inside the native viewport $visible",
                    bounds.left >= visible.left - 1f && bounds.top >= visible.top - 1f &&
                        bounds.right <= visible.right + 1f && bounds.bottom <= visible.bottom + 1f,
                )
            }
        }
    }

    @Test
    fun forwardPreviewToggleCancelAndConfirmPreserveComposer() {
        val destination = buffer.copy(id = 2, networkId = 2, name = "alice", displayName = "alice", type = BufferType.QUERY)
        val sameNamed = destination.copy(id = 3, networkId = buffer.networkId)
        val shares = PendingShareStore()
        val pending = PendingShare.Text("Untouched payload")
        shares.set(pending)
        val sends = mutableListOf<List<Any?>>()
        withTranslationOwner(
            sourceText = "Hello\nworld",
            prepare = { db, parent ->
                db.networkDao().insert(NetworkEntity(id = 2, name = "Other network", role = NetworkRole.DIRECT, host = "irc.other", port = 6697, nick = "otherMe", username = "me", realname = "Me"))
                db.networkDao().insert(NetworkEntity(id = 3, name = "Offline network", role = NetworkRole.DIRECT, host = "irc.offline", port = 6697, nick = "offlineMe", username = "me", realname = "Me"))
                db.bufferDao().insert(destination)
                db.bufferDao().insert(sameNamed)
                db.bufferDao().insert(destination.copy(id = 4, networkId = 3))
                db.bufferDao().insert(destination.copy(id = 5, name = "archived", displayName = "archived", archived = true))
                val destinationReply = parent.copy(id = 99, bufferId = destination.id, text = "Destination reply", dedupKey = "destination-reply")
                db.messageDao().insertAll(listOf(destinationReply))
                ComposerDraftStore(db).saveDraft(destination.id, "Destination draft\nstill unsent", destinationReply.id)
            },
            createOwner = { db, scope ->
                ChatViewModelTest.externalTranslationFixture(
                    db,
                    buffer,
                    scope,
                    buffers = ChatViewModelTest.roomBuffers(db),
                    connectionStates =
                        mapOf(
                            buffer.networkId to IrcClientState.Ready("me", emptySet(), emptyMap()),
                            2L to IrcClientState.Ready("otherMe", emptySet(), emptyMap()),
                        ),
                    pendingShares = shares,
                    onSendMessage = { id, text, reply, context -> sends += listOf(id, text, reply, context) },
                )
            },
        ) { db, owner, parent ->
            var draftChanges = 0
            var submits = 0
            var replies = 0
            setContent(
                draft = { owner.composerDraft.value },
                chatViewModel = owner,
                forwardEnabled = true,
                pages = flowOf(PagingData.from(listOf(parent))),
                onDraftChanged = {
                    ++draftChanges
                    owner.saveDraft(it)
                },
                onSetReply = { ++replies },
                onSubmit = { _, _ -> ++submits },
            )
            waitForForward(owner) {
                owner.composerDraft.value.hydrated && owner.state.value.replyTo
                    ?.id == parent.id
            }
            val originalDraft = owner.composerDraft.value
            val sourceDraft = runBlocking { db.composerDraftDao().byRoom(buffer.id) }
            val destinationDraft = runBlocking { db.composerDraftDao().byRoom(destination.id) }

            holdMessageBubble(parent)
            compose.onNodeWithTag("message_action_forward").assertIsDisplayed().performClick()
            waitForForward(owner) {
                owner.forwardTargets.value
                    .map { it.bufferId }
                    .toSet() == setOf(destination.id, sameNamed.id)
            }
            compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
            compose.onNodeWithTag("message_forward_sheet").assertIsDisplayed()
            compose.onNodeWithTag("message_forward_target_${buffer.id}").assertDoesNotExist()
            compose.onNodeWithTag("message_forward_target_4").assertDoesNotExist()
            compose.onNodeWithTag("message_forward_target_5").assertDoesNotExist()
            compose.onNode(hasText("Other network") and hasAnyAncestor(hasTestTag("message_forward_target_${destination.id}")), useUnmergedTree = true).assertIsDisplayed()
            compose.onNode(hasText("test") and hasAnyAncestor(hasTestTag("message_forward_target_${sameNamed.id}")), useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithTag("message_forward_search").performTextReplacement("missing")
            compose.onNodeWithText("No available chats").assertIsDisplayed()
            compose.onNodeWithTag("message_forward_target_${destination.id}").assertDoesNotExist()
            compose.onNodeWithTag("message_forward_search").performTextReplacement("ALIce")
            compose.onNodeWithTag("message_forward_target_${sameNamed.id}").assertIsDisplayed()
            compose.onNodeWithTag("message_forward_target_${destination.id}").assertIsDisplayed().performClick()
            compose.onNodeWithText("Other network").assertIsDisplayed()
            compose.onNodeWithTag("message_forward_preview").assertTextEquals("> alice: Hello\n> alice: world")
            val toggle = compose.onNodeWithTag("message_forward_include_sender")
            toggle.assertIsOn().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Checkbox))
            compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("message_forward_include_sender")), useUnmergedTree = true).assertCountEquals(0)
            toggle.performClick().assertIsOff()
            compose.onNodeWithTag("message_forward_preview").assertTextEquals("> Hello\n> world")
            compose.runOnIdle {
                assertEquals(
                    destination.id,
                    owner.forwardState.value
                        ?.destination
                        ?.bufferId,
                )
                assertTrue(sends.isEmpty())
            }
            compose.onNodeWithTag("message_forward_change_destination").performClick()
            compose.onNodeWithTag("message_forward_preview").assertDoesNotExist()
            compose.onNodeWithTag("message_forward_target_${destination.id}").performClick()
            compose.onNodeWithTag("message_forward_include_sender").assertIsOff()
            compose.onNodeWithTag("message_forward_preview").assertTextEquals("> Hello\n> world")
            compose.onNodeWithTag("message_forward_cancel").performClick()
            compose.onNodeWithTag("message_forward_sheet").assertDoesNotExist()
            compose.onNodeWithTag("chat_composer_field").assertTextEquals(originalDraft.text)
            compose.onNodeWithText("Replying to alice").assertIsDisplayed()
            compose.runOnIdle {
                assertTrue(sends.isEmpty())
                assertNull(owner.forwardState.value)
                assertEquals(originalDraft, owner.composerDraft.value)
                assertEquals(parent, owner.state.value.replyTo)
                assertEquals(sourceDraft, runBlocking { db.composerDraftDao().byRoom(buffer.id) })
                assertEquals(destinationDraft, runBlocking { db.composerDraftDao().byRoom(destination.id) })
                assertEquals(pending, shares.peek())
                assertEquals(0, draftChanges)
                assertEquals(0, submits)
                assertEquals(0, replies)
            }

            holdMessageBubble(parent)
            compose.onNodeWithTag("message_action_forward").performClick()
            waitForForward(owner) {
                owner.forwardTargets.value
                    .map { it.bufferId }
                    .toSet() == setOf(destination.id, sameNamed.id)
            }
            compose.onNodeWithTag("message_forward_search").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
            compose.onNodeWithTag("message_forward_target_${destination.id}").performClick()
            compose.onNodeWithTag("message_forward_include_sender").assertIsOn()
            compose.onNodeWithTag("message_forward_preview").assertTextEquals("> alice: Hello\n> alice: world")
            compose.onNodeWithTag("message_forward_include_sender").performClick()
            compose.onNodeWithTag("message_forward_preview").assertTextEquals("> Hello\n> world")
            compose.onNodeWithTag("message_forward_confirm").assertIsEnabled().performClick()
            waitForForward(owner) { owner.forwardState.value == null && sends.size == 1 }
            compose.onNodeWithTag("message_forward_sheet").assertDoesNotExist()
            compose.onNodeWithTag("chat_composer_field").assertTextEquals(originalDraft.text)
            compose.onNodeWithText("Replying to alice").assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(listOf(listOf(destination.id, "> Hello\n> world", null, null)), sends)
                assertEquals(originalDraft, owner.composerDraft.value)
                assertEquals(parent, owner.state.value.replyTo)
                assertEquals(parent, runBlocking { db.messageDao().byCanonicalId(parent.id) })
                assertEquals(sourceDraft, runBlocking { db.composerDraftDao().byRoom(buffer.id) })
                assertEquals(destinationDraft, runBlocking { db.composerDraftDao().byRoom(destination.id) })
                assertEquals(pending, shares.peek())
                assertEquals(0, draftChanges)
                assertEquals(0, submits)
                assertEquals(0, replies)
            }
        }
    }

    @Test
    fun forwardSendingLocksSheetUntilDurableAcceptanceThenCloses() {
        val destination = buffer.copy(id = 2, name = "alice", displayName = "alice", type = BufferType.QUERY)
        val gate = CompletableDeferred<Unit>()
        val sends = mutableListOf<String>()
        withTranslationOwner(
            prepare = { db, _ -> db.bufferDao().insert(destination) },
            createOwner = { db, scope ->
                ChatViewModelTest.externalTranslationFixture(
                    db,
                    buffer,
                    scope,
                    buffers = ChatViewModelTest.roomBuffers(db),
                    sendGate = gate,
                    immediateWireAcceptance = ImmediateWireAcceptance.DISCONNECTED,
                    onSendMessage = { _, text, _, _ -> sends += text },
                )
            },
        ) { _, owner, parent ->
            setContent(
                draft = { owner.composerDraft.value },
                chatViewModel = owner,
                forwardEnabled = true,
                pages = flowOf(PagingData.from(listOf(parent))),
                onDraftChanged = { error("forward changed draft") },
                onSubmit = { _, _ -> error("forward submitted composer") },
            )
            waitForForward(owner) { owner.composerDraft.value.hydrated }
            holdMessageBubble(parent)
            compose.onNodeWithTag("message_action_forward").performClick()
            waitForForward(owner) {
                owner.forwardTargets.value
                    .singleOrNull()
                    ?.bufferId == destination.id
            }
            compose.onNodeWithTag("message_forward_target_${destination.id}").performClick()
            compose.onNodeWithTag("message_forward_confirm").performClick()
            waitForForward(owner) { owner.forwardState.value?.sending == true && sends.size == 1 }
            compose.onNodeWithTag("message_forward_include_sender").assertIsNotEnabled().assertIsOn()
            compose.onNodeWithTag("message_forward_change_destination").assertIsNotEnabled()
            compose.onNodeWithTag("message_forward_confirm").assertIsNotEnabled()
            compose.onNodeWithTag("message_forward_cancel").assertIsNotEnabled()
            compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo), useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithTag("message_forward_sheet").performTouchInput {
                swipe(Offset(centerX, height * 0.15f), Offset(centerX, height * 0.95f), durationMillis = 400)
            }
            compose.waitForIdle()
            compose.onNodeWithTag("message_forward_sheet").assertIsDisplayed()
            compose.runOnIdle {
                assertTrue(requireNotNull(owner.forwardState.value).sending)
                assertEquals(1, sends.size)
                gate.complete(Unit)
            }
            waitForForward(owner) { owner.forwardState.value == null }
            compose.runOnIdle {
                assertEquals(listOf("> alice: Bonjour"), sends)
                owner.confirmForward()
                assertEquals(1, sends.size)
            }
            compose.onNodeWithTag("message_forward_sheet").assertDoesNotExist()
            compose.onNodeWithTag("chat_composer_field").assertTextEquals("Unsent draft")
            compose.onNodeWithText("Replying to alice").assertIsDisplayed()
        }
    }

    @Test
    fun forwardChangedSourceDisablesPreviewEditsAndConfirmationWithoutSending() {
        val destination = buffer.copy(id = 2, name = "alice", displayName = "alice", type = BufferType.QUERY)
        withTranslationOwner(
            prepare = { db, _ -> db.bufferDao().insert(destination) },
            createOwner = { db, scope ->
                ChatViewModelTest.externalTranslationFixture(
                    db,
                    buffer,
                    scope,
                    buffers = ChatViewModelTest.roomBuffers(db),
                    onSendMessage = { _, _, _, _ -> error("changed source was sent") },
                )
            },
        ) { db, owner, parent ->
            setContent(
                draft = { owner.composerDraft.value },
                chatViewModel = owner,
                forwardEnabled = true,
                pages = flowOf(PagingData.from(listOf(parent))),
                onDraftChanged = { error("forward changed draft") },
                onSubmit = { _, _ -> error("forward submitted composer") },
            )
            waitForForward(owner) { owner.composerDraft.value.hydrated }
            holdMessageBubble(parent)
            compose.onNodeWithTag("message_action_forward").performClick()
            waitForForward(owner) {
                owner.forwardTargets.value
                    .singleOrNull()
                    ?.bufferId == destination.id
            }
            compose.onNodeWithTag("message_forward_target_${destination.id}").performClick()
            compose.runOnIdle { runBlocking { db.messageDao().update(parent.copy(text = "Changed")) } }
            compose.onNodeWithTag("message_forward_confirm").performClick()
            waitForForward(owner) { owner.forwardState.value?.error == MessageForwardError.SOURCE_UNAVAILABLE }
            compose.onNodeWithTag("message_forward_error").assertTextEquals("This message changed or is no longer available. Reopen Forward.")
            compose.onNodeWithTag("message_forward_preview").assertTextEquals("> alice: Bonjour")
            compose.onNodeWithTag("message_forward_include_sender").assertIsNotEnabled()
            compose.onNodeWithTag("message_forward_change_destination").assertIsNotEnabled()
            compose.onNodeWithTag("message_forward_confirm").assertIsNotEnabled()
            compose
                .onNodeWithTag("message_forward_cancel")
                .assertIsEnabled()
                .assertTextEquals("Close")
                .performClick()
            compose.onNodeWithTag("message_forward_sheet").assertDoesNotExist()
            compose.onNodeWithTag("chat_composer_field").assertTextEquals("Unsent draft")
        }
    }

    @Test
    fun forwardChangedDestinationReturnsToPickerForExplicitReview() {
        val destination = buffer.copy(id = 2, name = "alice", displayName = "alice", type = BufferType.QUERY)
        val sends = mutableListOf<String>()
        withTranslationOwner(
            prepare = { db, _ -> db.bufferDao().insert(destination) },
            createOwner = { db, scope ->
                ChatViewModelTest.externalTranslationFixture(
                    db,
                    buffer,
                    scope,
                    buffers = ChatViewModelTest.roomBuffers(db),
                    onSendMessage = { _, text, _, _ -> sends += text },
                )
            },
        ) { db, owner, parent ->
            setContent(
                draft = { owner.composerDraft.value },
                chatViewModel = owner,
                forwardEnabled = true,
                pages = flowOf(PagingData.from(listOf(parent))),
                onDraftChanged = { error("forward changed draft") },
                onSubmit = { _, _ -> error("forward submitted composer") },
            )
            waitForForward(owner) { owner.composerDraft.value.hydrated }
            holdMessageBubble(parent)
            compose.onNodeWithTag("message_action_forward").performClick()
            waitForForward(owner) {
                owner.forwardTargets.value
                    .singleOrNull()
                    ?.bufferId == destination.id
            }
            compose.onNodeWithTag("message_forward_target_${destination.id}").performClick()
            compose.runOnIdle {
                runBlocking {
                    db.networkDao().update(requireNotNull(db.networkDao().byId(buffer.networkId)).copy(name = "Renamed network"))
                }
            }
            compose.onNodeWithTag("message_forward_confirm").performClick()
            waitForForward(owner) {
                owner.forwardState.value?.error == MessageForwardError.TARGET_UNAVAILABLE &&
                    owner.forwardState.value?.destination == null
            }
            compose.onNodeWithTag("message_forward_error").assertTextEquals("This chat is no longer available for forwarding. Choose another chat.")
            compose.onNodeWithTag("message_forward_preview").assertDoesNotExist()
            compose.onNodeWithTag("message_forward_confirm").assertDoesNotExist()
            compose.runOnIdle {
                assertNull(owner.forwardState.value?.destination)
                assertTrue(sends.isEmpty())
            }
            waitForForward(owner) {
                owner.forwardTargets.value
                    .singleOrNull()
                    ?.networkName == "Renamed network"
            }
            compose.onNodeWithTag("message_forward_target_${destination.id}").performClick()
            compose.onNodeWithText("Renamed network").assertIsDisplayed()
            compose.onNodeWithTag("message_forward_error").assertDoesNotExist()
            compose.onNodeWithTag("message_forward_preview").assertTextEquals("> alice: Bonjour")
            compose.onNodeWithTag("message_forward_confirm").assertIsEnabled()
            compose.runOnIdle { assertTrue(sends.isEmpty()) }
            compose.onNodeWithTag("message_forward_confirm").performClick()
            waitForForward(owner) { owner.forwardState.value == null && sends.size == 1 }
            compose.runOnIdle { assertEquals(listOf("> alice: Bonjour"), sends) }
            compose.onNodeWithTag("chat_composer_field").assertTextEquals("Unsent draft")
        }
    }

    @Test
    fun forwardRejectedSendRetainsReviewAndRetriesOnlyAfterExplicitConfirmation() {
        val destination = buffer.copy(id = 2, name = "alice", displayName = "alice", type = BufferType.QUERY)
        val attempts = mutableListOf<String>()
        withTranslationOwner(
            prepare = { db, _ -> db.bufferDao().insert(destination) },
            createOwner = { db, scope ->
                ChatViewModelTest.externalTranslationFixture(
                    db,
                    buffer,
                    scope,
                    buffers = ChatViewModelTest.roomBuffers(db),
                    sendRejection = SendRejectionReason.PERSISTENCE_FAILED,
                    onSendMessage = { _, text, _, _ -> attempts += text },
                )
            },
        ) { _, owner, parent ->
            setContent(
                draft = { owner.composerDraft.value },
                chatViewModel = owner,
                forwardEnabled = true,
                pages = flowOf(PagingData.from(listOf(parent))),
                onDraftChanged = { error("forward changed draft") },
                onSubmit = { _, _ -> error("forward submitted composer") },
            )
            waitForForward(owner) { owner.composerDraft.value.hydrated }
            holdMessageBubble(parent)
            compose.onNodeWithTag("message_action_forward").performClick()
            waitForForward(owner) {
                owner.forwardTargets.value
                    .singleOrNull()
                    ?.bufferId == destination.id
            }
            compose.onNodeWithTag("message_forward_target_${destination.id}").performClick()
            compose.onNodeWithTag("message_forward_confirm").performClick()
            waitForForward(owner) { owner.forwardState.value?.error == MessageForwardError.SEND_REJECTED && attempts.size == 1 }
            compose.onNodeWithTag("message_forward_error").assertTextEquals("Couldn't save this message")
            compose.onNodeWithTag("message_forward_preview").assertTextEquals("> alice: Bonjour")
            compose.onNodeWithTag("message_forward_include_sender").assertIsEnabled().performClick()
            compose.onNodeWithTag("message_forward_preview").assertTextEquals("> Bonjour")
            compose.onNodeWithTag("message_forward_change_destination").assertIsEnabled().performClick()
            compose.onNodeWithTag("message_forward_error").assertDoesNotExist()
            compose.onNodeWithTag("message_forward_target_${destination.id}").performClick()
            compose.onNodeWithTag("message_forward_confirm").assertIsEnabled()
            compose.runOnIdle { assertEquals(listOf("> alice: Bonjour"), attempts) }
            compose.onNodeWithTag("message_forward_confirm").performClick()
            waitForForward(owner) { owner.forwardState.value?.error == MessageForwardError.SEND_REJECTED && attempts.size == 2 }
            compose.runOnIdle {
                assertEquals(listOf("> alice: Bonjour", "> Bonjour"), attempts)
            }
            compose
                .onNodeWithTag("message_forward_cancel")
                .assertIsEnabled()
                .assertTextEquals("Cancel")
                .performClick()
            compose.onNodeWithTag("message_forward_sheet").assertDoesNotExist()
            compose.onNodeWithTag("chat_composer_field").assertTextEquals("Unsent draft")
        }
    }

    @Test
    fun forwardUncertainSendFailureDisablesFurtherSendingFromTheRequest() {
        val destination = buffer.copy(id = 2, name = "alice", displayName = "alice", type = BufferType.QUERY)
        var attempts = 0
        withTranslationOwner(
            prepare = { db, _ -> db.bufferDao().insert(destination) },
            createOwner = { db, scope ->
                ChatViewModelTest.externalTranslationFixture(
                    db,
                    buffer,
                    scope,
                    buffers = ChatViewModelTest.roomBuffers(db),
                    onSendMessage = { _, _, _, _ ->
                        ++attempts
                        error("uncertain send")
                    },
                )
            },
        ) { _, owner, parent ->
            setContent(
                draft = { owner.composerDraft.value },
                chatViewModel = owner,
                forwardEnabled = true,
                pages = flowOf(PagingData.from(listOf(parent))),
                onDraftChanged = { error("forward changed draft") },
                onSubmit = { _, _ -> error("forward submitted composer") },
            )
            waitForForward(owner) { owner.composerDraft.value.hydrated }
            holdMessageBubble(parent)
            compose.onNodeWithTag("message_action_forward").performClick()
            waitForForward(owner) {
                owner.forwardTargets.value
                    .singleOrNull()
                    ?.bufferId == destination.id
            }
            compose.onNodeWithTag("message_forward_target_${destination.id}").performClick()
            compose.onNodeWithTag("message_forward_confirm").performClick()
            waitForForward(owner) { owner.forwardState.value?.error == MessageForwardError.SEND_FAILED && attempts == 1 }
            compose.onNodeWithTag("message_forward_error").assertTextEquals("Forwarding could not be confirmed. Check the destination before trying again.")
            compose.onNodeWithTag("message_forward_preview").assertTextEquals("> alice: Bonjour")
            compose.onNodeWithTag("message_forward_include_sender").assertIsNotEnabled()
            compose.onNodeWithTag("message_forward_change_destination").assertIsNotEnabled()
            compose.onNodeWithTag("message_forward_confirm").assertIsNotEnabled()
            compose.runOnIdle {
                owner.confirmForward()
                assertEquals(1, attempts)
            }
            compose
                .onNodeWithTag("message_forward_cancel")
                .assertIsEnabled()
                .assertTextEquals("Close")
                .performClick()
            compose.onNodeWithTag("message_forward_sheet").assertDoesNotExist()
            compose.onNodeWithTag("chat_composer_field").assertTextEquals("Unsent draft")
        }
    }

    @Test
    fun forwardWithoutWiredOwnerStaysHiddenInExistingFixtures() {
        val parent = translationMessage()
        setContent(
            draft = { ComposerDraftState("Unsent draft", hydrated = true, revision = 17) },
            pages = flowOf(PagingData.from(listOf(parent))),
            onSubmit = { _, _ -> error("forward submitted composer") },
        )
        holdMessageBubble(parent)
        compose.onNodeWithTag("message_action_sheet").assertIsDisplayed()
        compose.onNodeWithTag("message_action_forward").assertDoesNotExist()
    }

    @Test
    fun externalTranslationReturnsInlineWithoutMutatingDraftReplyOrHistory() {
        registerTranslationHandler()
        withTranslationOwner { db, owner, parent ->
            var submits = 0
            var draftChanges = 0
            var replies = 0
            setContent(
                draft = { owner.composerDraft.value },
                chatViewModel = owner,
                pages = flowOf(PagingData.from(listOf(parent))),
                activityResults = pickerOwner,
                onSetReply = { ++replies },
                onDraftChanged = {
                    ++draftChanges
                    owner.saveDraft(it)
                },
                onSubmit = { _, _ -> ++submits },
            )
            compose.waitUntil(5_000) {
                owner.composerDraft.value.hydrated &&
                    owner.state.value.replyTo
                        ?.id == parent.id
            }
            val originalDraft = owner.composerDraft.value
            val originalPersistedDraft = runBlocking { db.composerDraftDao().byRoom(buffer.id) }
            openTranslationPicker()
            compose.onNodeWithTag("message_translation_local").assertDoesNotExist()
            compose.runOnIdle { assertTrue(pickerLaunchedIntents.isEmpty()) }
            compose.onNodeWithTag("message_translation_app_com.deepl.mobiletranslator").performClick()
            compose.waitUntil(5_000) { pickerLaunchedIntents.isNotEmpty() }
            compose.runOnIdle {
                assertEquals("Bonjour", pickerLaunchedIntents.single().getStringExtra(Intent.EXTRA_PROCESS_TEXT))
                assertTrue(owner.externalTranslationInFlight.value)
                pickerRegistry.dispatchResult(pickerRequestCode, Activity.RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, "Hello"))
            }
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("message_translation_88").fetchSemanticsNodes().isNotEmpty() }
            val original = compose.onNodeWithTag("chat_message_88", useUnmergedTree = true)
            val translated = compose.onNodeWithTag("message_translation_88", useUnmergedTree = true)
            original.assertIsDisplayed()
            translated.assertIsDisplayed()
            compose.onNode(hasText("Bonjour") and hasAnyAncestor(hasTestTag("chat_message_88")), useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("Hello", useUnmergedTree = true).assertIsDisplayed()
            assertTrue(original.fetchSemanticsNode().boundsInRoot.bottom <= translated.fetchSemanticsNode().boundsInRoot.top)
            val returnedText = compose.onNodeWithText("Hello", useUnmergedTree = true)
            assertFalse(returnedText.fetchSemanticsNode().config.contains(androidx.compose.ui.semantics.SemanticsActions.CustomActions))
            returnedText.performTouchInput {
                swipe(Offset(width * 0.15f, centerY), Offset(width * 0.85f, centerY), durationMillis = 400)
            }
            compose.runOnIdle {
                assertEquals(0, replies)
                assertEquals(0, submits)
                assertEquals(0, draftChanges)
                assertEquals(originalDraft, owner.composerDraft.value)
                assertEquals(
                    parent.id,
                    owner.state.value.replyTo
                        ?.id,
                )
                assertEquals(parent, runBlocking { db.messageDao().byCanonicalId(parent.id) })
                assertEquals(originalPersistedDraft, runBlocking { db.composerDraftDao().byRoom(buffer.id) })
            }
            compose.onNodeWithTag("message_translation_dismiss_88").performClick()
            compose.onNodeWithTag("message_translation_88").assertDoesNotExist()
            compose.runOnIdle {
                assertTrue(owner.externalTranslations.value.isEmpty())
                assertEquals(originalDraft, owner.composerDraft.value)
                assertEquals(
                    parent.id,
                    owner.state.value.replyTo
                        ?.id,
                )
                assertEquals(originalPersistedDraft, runBlocking { db.composerDraftDao().byRoom(buffer.id) })
            }
        }
    }

    @Test
    fun externalTranslationOriginalSourceSwipeStillSetsReplyInFreshOwner() {
        withTranslationOwner(replyToParent = false) { _, owner, parent ->
            var replies = 0
            setContent(
                draft = { owner.composerDraft.value },
                chatViewModel = owner,
                pages = flowOf(PagingData.from(listOf(parent))),
                onSetReply = { ++replies },
                onDraftChanged = owner::saveDraft,
                onSubmit = { _, _ -> error("reply swipe sent") },
            )
            compose.waitUntil(5_000) { owner.composerDraft.value.hydrated && owner.state.value.buffer != null }
            compose.runOnIdle { assertNull(owner.state.value.replyTo) }
            compose.onNodeWithTag("chat_message_88", useUnmergedTree = true).performTouchInput {
                swipe(Offset(width * 0.15f, centerY), Offset(width * 0.85f, centerY), durationMillis = 400)
            }
            compose.waitUntil(5_000) {
                owner.state.value.replyTo
                    ?.id == parent.id
            }
            compose.runOnIdle { assertEquals(1, replies) }
        }
    }

    @Test
    fun externalTranslationCanceledOrMissingOutputPreservesRealOwnersPreviousInlineResult() {
        registerTranslationHandler()
        withTranslationOwner { db, owner, parent ->
            setContent(
                draft = { owner.composerDraft.value },
                chatViewModel = owner,
                pages = flowOf(PagingData.from(listOf(parent))),
                activityResults = pickerOwner,
                onDraftChanged = { error("external result changed draft") },
                onSubmit = { _, _ -> error("external result sent") },
            )
            compose.waitUntil(5_000) {
                owner.composerDraft.value.hydrated &&
                    owner.state.value.replyTo
                        ?.id == parent.id
            }
            val draft = owner.composerDraft.value
            val persistedDraft = runBlocking { db.composerDraftDao().byRoom(buffer.id) }
            openTranslationPicker()
            compose.onNodeWithTag("message_translation_app_com.deepl.mobiletranslator").performClick()
            compose.waitUntil(5_000) { pickerLaunchedIntents.size == 1 }
            compose.runOnIdle {
                pickerRegistry.dispatchResult(pickerRequestCode, Activity.RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, "Hello"))
            }
            compose.onNodeWithTag("message_translation_88").assertIsDisplayed()
            val canceledResults =
                listOf(
                    Activity.RESULT_CANCELED to Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, "Ignored"),
                    Activity.RESULT_OK to Intent(),
                    Activity.RESULT_OK to Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, " \n"),
                )
            for ((index, result) in canceledResults.withIndex()) {
                openTranslationPicker()
                compose.onNodeWithTag("message_translation_app_com.deepl.mobiletranslator").performClick()
                compose.waitUntil(5_000) { pickerLaunchedIntents.size == index + 2 }
                compose.runOnIdle { pickerRegistry.dispatchResult(pickerRequestCode, result.first, result.second) }
                compose.waitUntil(5_000) { !owner.externalTranslationInFlight.value }
                compose.onNodeWithText("Hello", useUnmergedTree = true).assertIsDisplayed()
                compose.runOnIdle {
                    assertEquals("Hello", owner.externalTranslations.value[parent.id]?.text)
                    assertEquals(draft, owner.composerDraft.value)
                    assertEquals(
                        parent.id,
                        owner.state.value.replyTo
                            ?.id,
                    )
                    assertEquals(parent, runBlocking { db.messageDao().byCanonicalId(parent.id) })
                    assertEquals(persistedDraft, runBlocking { db.composerDraftDao().byRoom(buffer.id) })
                }
            }
        }
    }

    @Test
    fun externalTranslationSendOnlyRealOwnerCreatesNoInlinePlaceholder() {
        registerTranslationHandler(packageName = "ru.yandex.translate", action = Intent.ACTION_SEND)
        withTranslationOwner { db, owner, parent ->
            setContent(
                draft = { owner.composerDraft.value },
                chatViewModel = owner,
                pages = flowOf(PagingData.from(listOf(parent))),
                activityResults = pickerOwner,
                onDraftChanged = { error("external handoff changed draft") },
                onSubmit = { _, _ -> error("external handoff sent") },
            )
            compose.waitUntil(5_000) {
                owner.composerDraft.value.hydrated &&
                    owner.state.value.replyTo
                        ?.id == parent.id
            }
            val draft = owner.composerDraft.value
            val persistedDraft = runBlocking { db.composerDraftDao().byRoom(buffer.id) }
            compose.runOnIdle { shadowOf(RuntimeEnvironment.getApplication()).clearNextStartedActivities() }
            openTranslationPicker()
            compose.onNodeWithText("Opens externally").assertIsDisplayed()
            compose.onNodeWithTag("message_translation_app_ru.yandex.translate").performClick()
            compose.waitUntil(5_000) { shadowOf(RuntimeEnvironment.getApplication()).peekNextStartedActivity() != null }
            compose.onNodeWithTag("message_translation_88").assertDoesNotExist()
            compose.runOnIdle {
                assertFalse(owner.externalTranslationInFlight.value)
                assertTrue(owner.externalTranslations.value.isEmpty())
                assertTrue(pickerLaunchedIntents.isEmpty())
                assertEquals(draft, owner.composerDraft.value)
                assertEquals(
                    parent.id,
                    owner.state.value.replyTo
                        ?.id,
                )
                assertEquals(parent, runBlocking { db.messageDao().byCanonicalId(parent.id) })
                assertEquals(persistedDraft, runBlocking { db.composerDraftDao().byRoom(buffer.id) })
            }
        }
    }

    @Test
    fun externalTranslationNativePickerReturnsPlainTextWithoutMutatingDraft() {
        registerTranslationHandler()
        val parent = translationMessage()
        val draft = ComposerDraftState("Unsent draft", hydrated = true, revision = 17)
        val returned = mutableListOf<String?>()
        val selected = mutableListOf<Long>()
        val db =
            Room
                .inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MotdDatabase::class.java)
                .allowMainThreadQueries()
                .setQueryExecutor { it.run() }
                .setTransactionExecutor { it.run() }
                .build()
        val store = ComposerDraftStore(db)
        runBlocking {
            db.networkDao().insert(NetworkEntity(id = buffer.networkId, name = "test", role = NetworkRole.DIRECT, host = "irc.example", port = 6697, nick = "me", username = "me", realname = "Me"))
            db.bufferDao().insert(buffer)
            db.messageDao().insertAll(listOf(parent))
            store.saveDraft(buffer.id, draft.text, parent.id)
        }
        try {
            setContent(
                draft = { draft },
                replyTo = { parent },
                pages = flowOf(PagingData.from(listOf(parent))),
                activityResults = pickerOwner,
                onBeginExternalTranslation = { source ->
                    selected += source.id
                    val canonical = requireNotNull(db.messageDao().byCanonicalId(source.id))
                    assertEquals(source.text, canonical.text)
                    translationRequest(canonical)
                },
                onCompleteExternalTranslation = { returned += it },
                onAbortExternalTranslationLaunch = { error("unexpected launch abort") },
                onDraftChanged = { error("translation changed draft") },
                onSubmit = { _, _ -> error("translation sent") },
            )
            openTranslationPicker()
            compose.onNodeWithTag("message_translation_local").assertDoesNotExist()
            compose.onNodeWithTag("message_translation_app_com.deepl.mobiletranslator").assertHeightIsAtLeast(48.dp)
            compose.runOnIdle {
                assertTrue(pickerLaunchedIntents.isEmpty())
                assertTrue(selected.isEmpty())
            }
            compose.onNodeWithTag("message_translation_app_com.deepl.mobiletranslator").performClick()
            compose.waitUntil(5_000) { pickerLaunchedIntents.isNotEmpty() }
            compose.runOnIdle {
                val intent = pickerLaunchedIntents.single()
                assertEquals(Intent.ACTION_PROCESS_TEXT, intent.action)
                assertEquals("com.deepl.mobiletranslator", intent.`package`)
                assertEquals("text/plain", intent.type)
                assertEquals("Bonjour 👋\nSalut", intent.getStringExtra(Intent.EXTRA_PROCESS_TEXT))
                assertFalse(intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true))
                assertEquals(setOf(Intent.EXTRA_PROCESS_TEXT, Intent.EXTRA_PROCESS_TEXT_READONLY), intent.extras!!.keySet())
                assertNull(intent.component)
                assertEquals(0, intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
                pickerRegistry.dispatchResult(
                    pickerRequestCode,
                    Activity.RESULT_OK,
                    Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, SpannableString("Hello 👋\nWorld") as CharSequence),
                )
            }
            compose.runOnIdle {
                assertEquals(listOf(88L), selected)
                assertEquals(listOf("Hello 👋\nWorld"), returned)
                assertEquals("Unsent draft", draft.text)
                assertEquals(17L, draft.revision)
                assertEquals(parent.text, runBlocking { db.messageDao().byCanonicalId(parent.id) }?.text)
                val stored = runBlocking { store.loadDraft(buffer.id) }
                assertEquals(draft.text, stored?.text)
                assertEquals(parent.id, stored?.replyToEventId)
            }
            compose.onNodeWithTag("message_translation_picker").assertDoesNotExist()
            compose.onNodeWithTag("chat_message_88", useUnmergedTree = true).assertIsDisplayed()
        } finally {
            db.close()
        }
    }

    @Test
    fun externalTranslationOtherUsesProcessChooserAndCanceledMissingBlankOrMalformedReturnsAreQuiet() {
        registerTranslationHandler(packageName = "example.textprocessor")
        val parent = translationMessage()
        val returned = mutableListOf<String?>()
        setContent(
            draft = { ComposerDraftState("Unsent draft", hydrated = true, revision = 17) },
            pages = flowOf(PagingData.from(listOf(parent))),
            activityResults = pickerOwner,
            onBeginExternalTranslation = { translationRequest(it) },
            onCompleteExternalTranslation = { returned += it },
            onAbortExternalTranslationLaunch = { error("unexpected launch abort") },
            onDraftChanged = { error("translation changed draft") },
            onSubmit = { _, _ -> error("translation sent") },
        )
        val results =
            listOf(
                Activity.RESULT_CANCELED to Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, "Ignored"),
                Activity.RESULT_OK to Intent(),
                Activity.RESULT_OK to Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, " \n"),
                Activity.RESULT_OK to Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, 42),
            )
        for ((index, result) in results.withIndex()) {
            openTranslationPicker()
            compose.onNodeWithText("No supported translation apps installed.").assertIsDisplayed()
            compose.onNodeWithTag("message_translation_app_example.textprocessor").assertDoesNotExist()
            compose
                .onNodeWithTag("message_translation_other")
                .assertIsEnabled()
                .performClick()
            compose.waitUntil(5_000) { pickerLaunchedIntents.size == index + 1 }
            compose.runOnIdle {
                val chooser = pickerLaunchedIntents.last()
                assertEquals(Intent.ACTION_CHOOSER, chooser.action)
                assertEquals("Translate Message", chooser.getCharSequenceExtra(Intent.EXTRA_TITLE))
                val process = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
                assertEquals(Intent.ACTION_PROCESS_TEXT, process.action)
                assertNull(process.`package`)
                assertEquals("text/plain", process.type)
                assertEquals("Bonjour 👋\nSalut", process.getStringExtra(Intent.EXTRA_PROCESS_TEXT))
                assertFalse(process.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true))
                pickerRegistry.dispatchResult(pickerRequestCode, result.first, result.second)
            }
        }
        compose.runOnIdle { assertEquals(listOf(null, null, null, null), returned) }
        compose.onNodeWithTag("chat_message_88", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun externalTranslationSendOnlyOpensDedicatedAppAndReleasesReservationWithoutReturnLauncher() {
        registerTranslationHandler(packageName = "ru.yandex.translate", action = Intent.ACTION_SEND)
        val parent = translationMessage()
        var reservationsReleased = 0
        setContent(
            draft = { ComposerDraftState("Unsent draft", hydrated = true, revision = 17) },
            pages = flowOf(PagingData.from(listOf(parent))),
            activityResults = pickerOwner,
            onBeginExternalTranslation = { translationRequest(it) },
            onCompleteExternalTranslation = { error("SEND promised a returned result") },
            onAbortExternalTranslationLaunch = { ++reservationsReleased },
            onDraftChanged = { error("translation changed draft") },
            onSubmit = { _, _ -> error("translation sent") },
        )
        compose.runOnIdle { shadowOf(RuntimeEnvironment.getApplication()).clearNextStartedActivities() }
        openTranslationPicker()
        compose.onNodeWithText("Opens externally").assertIsDisplayed()
        compose.onNodeWithTag("message_translation_other").assertIsNotEnabled()
        compose.onNodeWithText("No text-processing apps installed.").assertIsDisplayed()
        compose.onNodeWithTag("message_translation_app_ru.yandex.translate").performClick()
        compose.waitUntil(5_000) { shadowOf(RuntimeEnvironment.getApplication()).peekNextStartedActivity() != null }
        compose.runOnIdle {
            val intent = requireNotNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity)
            assertEquals(Intent.ACTION_SEND, intent.action)
            assertEquals("ru.yandex.translate", intent.`package`)
            assertEquals("text/plain", intent.type)
            assertEquals("Bonjour 👋\nSalut", intent.getStringExtra(Intent.EXTRA_TEXT))
            assertEquals(setOf(Intent.EXTRA_TEXT), intent.extras!!.keySet())
            assertEquals(1, reservationsReleased)
            assertTrue(pickerLaunchedIntents.isEmpty())
        }
        compose.onNodeWithTag("message_translation_88").assertDoesNotExist()
        compose.onNodeWithTag("chat_message_88", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun externalTranslationOpeningAndCancelingPickerSharesNothingAndRequeriesInstalledApps() {
        val parent = translationMessage()
        setContent(
            draft = { ComposerDraftState("Unsent draft", hydrated = true, revision = 17) },
            pages = flowOf(PagingData.from(listOf(parent))),
            activityResults = pickerOwner,
            onBeginExternalTranslation = { error("canceling picker reserved a request") },
            onCompleteExternalTranslation = { error("canceling picker completed a request") },
            onAbortExternalTranslationLaunch = { error("canceling picker aborted a request") },
            onDraftChanged = { error("translation changed draft") },
            onSubmit = { _, _ -> error("translation sent") },
        )
        compose.runOnIdle { shadowOf(RuntimeEnvironment.getApplication()).clearNextStartedActivities() }
        openTranslationPicker()
        compose.onNodeWithText("No supported translation apps installed.").assertIsDisplayed()
        compose.onNodeWithTag("message_translation_other").assertIsNotEnabled()
        compose.onNodeWithTag("message_translation_cancel").performClick()
        compose.onNodeWithTag("message_translation_picker").assertDoesNotExist()
        compose.runOnIdle { registerTranslationHandler(label = "Newly installed translator") }
        openTranslationPicker()
        compose.onNodeWithText("Newly installed translator").assertIsDisplayed()
        compose.onNodeWithTag("message_translation_other").assertIsEnabled()
        compose.runOnIdle {
            assertTrue(pickerLaunchedIntents.isEmpty())
            assertNull(shadowOf(RuntimeEnvironment.getApplication()).peekNextStartedActivity())
        }
        compose.onNodeWithTag("message_translation_cancel").performClick()
    }

    @Test
    fun externalTranslationServerMessageOffersPickerWithLabsOffAndNoLocalEntry() {
        val parent = translationMessage()
        setContent(
            draft = { ComposerDraftState("", hydrated = true, revision = 1) },
            pages = flowOf(PagingData.from(listOf(parent))),
            chatBuffer = { buffer.copy(type = BufferType.SERVER) },
            activityResults = pickerOwner,
            onSubmit = { _, _ -> error("translation sent") },
        )
        openTranslationPicker()
        compose.onNodeWithTag("message_translation_local").assertDoesNotExist()
        compose.onNodeWithTag("message_translation_other").assertIsDisplayed()
        compose.onNodeWithTag("message_translation_cancel").performClick()
        compose.runOnIdle { assertTrue(pickerLaunchedIntents.isEmpty()) }
    }

    @Test
    fun standaloneJoinHoldShowsMessageInfoAndTranslatesOnlyOnExplicitActionWithLabsOff() {
        registerTranslationHandler()
        val event = translationMessage().copy(kind = MessageKind.JOIN, text = "alice joined", msgid = "join-event-id")
        setContent(
            draft = { ComposerDraftState("", hydrated = true, revision = 1) },
            pages = flowOf(PagingData.from(listOf(event))),
            reactionChips = { listOf(ReactionChip("👍", 1, mine = false, reactorDisplayNames = listOf("bob"))) },
            activityResults = pickerOwner,
            onBeginExternalTranslation = { error("Opening or canceling the picker must not launch translation") },
            onSubmit = { _, _ -> error("translation sent") },
        )
        val pill = compose.onNodeWithTag("chat_system_pill")
        pill.performTouchInput { longClick() }
        compose.onNodeWithTag("message_action_sheet").assertIsDisplayed()
        compose.onNodeWithTag("message_event_info").assertIsDisplayed()
        val inInfo = hasAnyAncestor(hasTestTag("message_event_info"))
        compose.onNode(hasText("Message Info") and inInfo, useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText(event.text) and inInfo, useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("Sender: ${event.sender}") and inInfo, useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("Message ID: ${event.msgid}") and inInfo, useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("Time: ", substring = true) and inInfo, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("message_action_reply").assertDoesNotExist()
        compose.onNodeWithTag("message_more_reactions").assertDoesNotExist()
        compose.onNodeWithTag("message_action_tab_reactions").assertDoesNotExist()
        compose.onNode(hasText("👍") and hasAnyAncestor(hasTestTag("message_action_sheet"))).assertDoesNotExist()
        compose.onNodeWithTag("message_action_select_text").assertDoesNotExist()
        compose.onNodeWithTag("message_translation_picker").assertDoesNotExist()
        compose.onNodeWithTag("message_action_copy").performScrollTo().performClick()
        compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
        compose.onNodeWithTag("message_translation_picker").assertDoesNotExist()
        compose.runOnIdle {
            val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
            assertEquals(
                event.text,
                clipboard.primaryClip
                    ?.getItemAt(0)
                    ?.text
                    ?.toString(),
            )
        }

        pill.performTouchInput { longClick() }
        compose.onNodeWithTag("message_translation_picker").assertDoesNotExist()
        compose.onNodeWithTag("message_action_translate").performScrollTo().performClick()
        compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
        compose.onNodeWithTag("message_translation_picker").assertIsDisplayed()
        compose.onNodeWithTag("message_translation_local").assertDoesNotExist()
        compose.onNodeWithTag("message_translation_app_com.deepl.mobiletranslator").assertIsDisplayed()
        compose.onNodeWithTag("message_translation_cancel").performClick()
        compose.runOnIdle { assertTrue(pickerLaunchedIntents.isEmpty()) }
    }

    @Test
    fun externalTranslationUnavailableSourceShowsSourceSnackbar() = assertExternalTranslationRefusal(busy = false)

    @Test
    fun externalTranslationBusyRequestShowsBusySnackbar() = assertExternalTranslationRefusal(busy = true)

    private fun assertExternalTranslationRefusal(busy: Boolean) {
        registerTranslationHandler()
        val parent = translationMessage()
        setContent(
            draft = { ComposerDraftState("Unsent draft", hydrated = true, revision = 17) },
            pages = flowOf(PagingData.from(listOf(parent))),
            activityResults = pickerOwner,
            onBeginExternalTranslation = { null },
            onCompleteExternalTranslation = {},
            onAbortExternalTranslationLaunch = { error("unreserved request aborted") },
            externalTranslationInFlight = { busy },
            onDraftChanged = { error("translation changed draft") },
            onSubmit = { _, _ -> error("translation sent") },
        )
        openTranslationPicker()
        compose.onNodeWithTag("message_translation_app_com.deepl.mobiletranslator").performClick()
        compose
            .onNodeWithText(
                if (busy) "Finish the current translation first." else "This message is no longer available for translation.",
            ).assertIsDisplayed()
        compose.runOnIdle { assertTrue(pickerLaunchedIntents.isEmpty()) }
    }

    @Test
    fun externalTranslationMissingCallbacksCannotLaunchFromStatelessPreview() {
        registerTranslationHandler()
        setContent(
            draft = { ComposerDraftState("", hydrated = true, revision = 1) },
            pages = flowOf(PagingData.from(listOf(translationMessage()))),
            activityResults = pickerOwner,
            onSubmit = { _, _ -> error("translation sent") },
        )
        openTranslationPicker()
        compose.onNodeWithTag("message_translation_app_com.deepl.mobiletranslator").performClick()
        compose.onNodeWithText("This message is no longer available for translation.").assertIsDisplayed()
        compose.runOnIdle { assertTrue(pickerLaunchedIntents.isEmpty()) }
    }

    @Test
    fun externalTranslationUnavailableProcessHandlerNeverFallsBackToSend() {
        val process = registerTranslationHandler(activityName = "Process")
        registerTranslationHandler(action = Intent.ACTION_SEND, activityName = "Share")
        setContent(
            draft = { ComposerDraftState("Unsent draft", hydrated = true, revision = 17) },
            pages = flowOf(PagingData.from(listOf(translationMessage()))),
            activityResults = pickerOwner,
            onBeginExternalTranslation = { error("unavailable handler reserved a request") },
            onCompleteExternalTranslation = {},
            onAbortExternalTranslationLaunch = { error("unavailable handler aborted a request") },
            onDraftChanged = { error("translation changed draft") },
            onSubmit = { _, _ -> error("translation sent") },
        )
        compose.runOnIdle { shadowOf(RuntimeEnvironment.getApplication()).clearNextStartedActivities() }
        openTranslationPicker()
        compose.runOnIdle { shadowOf(RuntimeEnvironment.getApplication().packageManager).removeActivity(process) }
        compose.onNodeWithTag("message_translation_app_com.deepl.mobiletranslator").performClick()
        compose.onNodeWithText("Couldn’t open the translation app.").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(pickerLaunchedIntents.isEmpty())
            assertNull(shadowOf(RuntimeEnvironment.getApplication()).peekNextStartedActivity())
        }
        compose.onNodeWithTag("chat_message_88", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun externalTranslationNativeLaunchExceptionsReleaseReservationsWithoutChangingSource() {
        registerTranslationHandler()
        var aborted = 0
        setContent(
            draft = { ComposerDraftState("Unsent draft", hydrated = true, revision = 17) },
            pages = flowOf(PagingData.from(listOf(translationMessage()))),
            activityResults = pickerOwner,
            onBeginExternalTranslation = { translationRequest(it) },
            onCompleteExternalTranslation = { error("failed launch returned a result") },
            onAbortExternalTranslationLaunch = { ++aborted },
            onDraftChanged = { error("translation changed draft") },
            onSubmit = { _, _ -> error("translation sent") },
        )
        for ((index, failure) in listOf(ActivityNotFoundException("Removed after query"), SecurityException("Permission changed")).withIndex()) {
            compose.runOnIdle { pickerLaunchFailure = failure }
            openTranslationPicker()
            compose.onNodeWithTag("message_translation_app_com.deepl.mobiletranslator").performClick()
            compose.onNodeWithText("Couldn’t open the translation app.").assertIsDisplayed()
            compose.runOnIdle { assertEquals(index + 1, aborted) }
        }
        compose.onNodeWithTag("chat_message_88", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun messageTranslationNeverMutatesDraftReplyOrHistory() {
        val draft = ComposerDraftState("Unsent draft", hydrated = true, revision = 17)
        val parent = MessageEntity(id = 88, bufferId = buffer.id, serverTime = 1, sender = "alice", kind = MessageKind.PRIVMSG, text = "The report is ready.", dedupKey = "parent")
        var ai by mutableStateOf<AiTextUiState>(AiTextUiState.Closed)
        val db =
            Room
                .inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MotdDatabase::class.java)
                .allowMainThreadQueries()
                .setQueryExecutor { it.run() }
                .setTransactionExecutor { it.run() }
                .build()
        val store = ComposerDraftStore(db)
        runBlocking {
            db.networkDao().insert(NetworkEntity(id = buffer.networkId, name = "test", role = NetworkRole.DIRECT, host = "irc.example", port = 6697, nick = "me", username = "me", realname = "Me"))
            db.bufferDao().insert(buffer)
            db.messageDao().insertAll(listOf(parent))
            store.saveDraft(buffer.id, draft.text, parent.id)
        }
        try {
            setContent(
                draft = { draft },
                replyTo = { parent },
                pages = flowOf(PagingData.from(listOf(parent))),
                onDraftChanged = { error("translation changed draft") },
                onSubmit = { _, _ -> error("translation sent") },
                onTranslateMessage = { ai = AiTextUiState.Choosing(AiTextSource.StoredMessage(it.bufferId, it.id, it.msgid, it.text)) },
                aiSheet = {
                    AiTextSheet(ai, null, onGenerate = {
                        val source = (ai as AiTextUiState.Choosing).source
                        ai = AiTextUiState.Result(1, source, parent.text, TextTransformResult("Le rapport est prêt.", TextTermination.EOG), 1, it)
                    }, onChange = { ai = AiTextUiState.Choosing(checkNotNull(ai.source())) }, onDismiss = { ai = AiTextUiState.Closed }, onOpenSetup = {})
                },
            )
            compose
                .onNodeWithTag("chat_message_88", useUnmergedTree = true)
                .performTouchInput { longClick() }
            compose.onNodeWithTag("message_action_translate").performClick()
            compose.onNodeWithTag("message_translation_picker").assertIsDisplayed()
            compose.onNodeWithTag("message_translation_local").performClick()
            compose.onNodeWithTag("ai_text_source").assertIsDisplayed()
            compose.onNodeWithTag("ai_text_translate").performClick()
            compose.onNodeWithText("Le rapport est prêt.").assertIsDisplayed()
            compose.onNodeWithTag("ai_text_apply").assertDoesNotExist()
            compose.onNodeWithTag("ai_text_copy").performClick()
            compose.onNodeWithTag("ai_text_close").performClick()
            compose.runOnIdle {
                assertEquals("Unsent draft", draft.text)
                assertEquals(17L, draft.revision)
                val stored = runBlocking { store.loadDraft(buffer.id) }
                assertEquals(draft.text, stored?.text)
                assertEquals(parent.id, stored?.replyToEventId)
                assertEquals(parent.text, runBlocking { db.messageDao().byId(parent.id) }?.text)
            }
        } finally {
            db.close()
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-w411dp-h891dp")
    fun messageBubbleMoreUsesComposePickerForPendingMessageWithoutChangingComposer() {
        val draft = ComposerDraftState("Unsent draft", hydrated = true, revision = 17)
        val parent = translationMessage().copy(sender = "me", text = "Pending message", pendingLabel = "pending", msgid = null)
        val picked = mutableListOf<Pair<MessageEntity, String>>()
        setContent(
            draft = { draft },
            replyTo = { parent },
            pages = flowOf(PagingData.from(listOf(parent))),
            connectionState = IrcClientState.Ready("me", setOf("message-tags"), emptyMap()),
            onReact = { source, emoji -> picked += source to emoji },
            onSetReply = { error("reaction changed reply") },
            onDraftChanged = { error("reaction changed draft") },
            onSubmit = { _, _ -> error("reaction submitted the composer") },
        )
        holdMessageBubble(parent)
        compose.onNodeWithTag("message_more_reactions").performClick()
        compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
        compose.onNodeWithTag("message_reaction_picker").assertIsDisplayed()
        compose.tapEmojiCategory("food_drink")
        compose.swipeEmojiBody(upward = true)
        compose.swipeEmojiBody(upward = false)
        compose.onNodeWithTag("message_reaction_picker").assertIsDisplayed()
        compose.runOnIdle { assertTrue("Bubble → More cell swipes never send/pick a reaction", picked.isEmpty()) }
        compose.onNodeWithTag("chat_composer_field").assertTextEquals(draft.text)
        compose.findEmoji("animals_nature", "🦑").performTouchInput { click() }
        compose.onNodeWithTag("message_reaction_picker").assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_field").assertTextEquals(draft.text)
        compose.onNodeWithText("Replying to me").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(parent to "🦑"), picked)
            assertNull(picked.single().first.msgid)
        }

        holdMessageBubble(parent)
        compose.onNodeWithTag("message_more_reactions").performClick()
        compose
            .onNode(
                androidx.compose.ui.test.SemanticsMatcher
                    .keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.Dismiss),
                useUnmergedTree = true,
            ).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.Dismiss) { it() }
        compose.onNodeWithTag("message_reaction_picker").assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_field").assertTextEquals(draft.text)
        compose.onNodeWithText("Replying to me").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, picked.size)
            assertEquals(17L, draft.revision)
        }
    }

    @Test
    fun reactionOverflowShowsReactorNamesAndTogglesExactNonPickerValues() {
        val message = translationMessage().copy(text = "React to this", msgid = "overflow-message")
        val initialChips =
            listOf(
                ReactionChip("👍", 3, mine = false, reactorDisplayNames = listOf("Alice", "Bob", "Carol")),
                ReactionChip("❤️", 1, mine = false, reactorDisplayNames = listOf("Dan")),
                ReactionChip("😂", 1, mine = false, reactorDisplayNames = listOf("Eve")),
            )
        val ownedValue = ":Party:"
        val unownedValue = ":party:"
        val hiddenChips =
            listOf(
                ReactionChip(ownedValue, 2, mine = true, reactorDisplayNames = listOf("Frank", "me")),
                ReactionChip(unownedValue, 1, mine = false, reactorDisplayNames = listOf("Helen")),
            )
        var chips by mutableStateOf(initialChips)
        var connection by mutableStateOf<IrcClientState>(IrcClientState.Disconnected)
        val picked = mutableListOf<Pair<MessageEntity, String>>()
        setContent(
            draft = { ComposerDraftState("", hydrated = true) },
            pages = flowOf(PagingData.from(listOf(message))),
            liveConnection = { connection },
            reactionChips = { msgid -> chips.takeIf { msgid == message.msgid }.orEmpty() },
            onReact = { source, value -> picked += source to value },
            onSubmit = { _, _ -> error("Opening reaction details must not submit the composer") },
        )

        compose
            .onNodeWithTag("chat_timeline", useUnmergedTree = true)
            .performScrollToNode(hasTestTag(timelineMessageTag(message.msgid, message.id)))
        val overflow = compose.onNodeWithTag("chat_reaction_overflow", useUnmergedTree = true)
        compose.onNodeWithTag("chat_reaction_chip_😂", useUnmergedTree = true).assertIsDisplayed()
        overflow.assertDoesNotExist()
        compose.runOnIdle { chips = initialChips + hiddenChips.first() }
        overflow.assertContentDescriptionEquals("Show 1 more reaction type")
        compose.runOnIdle { chips = initialChips + hiddenChips }
        overflow.assertContentDescriptionEquals("Show 2 more reaction types").assertHasClickAction()
        initialChips.forEach { chip ->
            compose.onNodeWithTag("chat_reaction_chip_${chip.emoji}", useUnmergedTree = true).assertIsDisplayed()
        }
        hiddenChips.forEach { chip ->
            compose.onNodeWithTag("chat_reaction_chip_${chip.emoji}", useUnmergedTree = true).assertDoesNotExist()
        }

        overflow.performClick()
        compose.onNodeWithTag("message_action_tab_reactions").assertIsSelected()
        chips.forEach { chip ->
            compose.onNodeWithTag("message_reaction_reactors_${chip.emoji}").assertIsDisplayed()
        }
        val owned = compose.onNodeWithContentDescription("$ownedValue reacted: Frank, me").assertIsDisplayed()
        val unowned = compose.onNodeWithContentDescription("$unownedValue reacted: Helen").assertIsDisplayed()
        owned.assertIsNotEnabled()
        unowned.assertIsNotEnabled()

        compose.runOnIdle {
            assertTrue(picked.isEmpty())
            connection = IrcClientState.Ready("me", setOf("message-tags"), mapOf("CLIENTTAGDENY" to "draft/unreact"))
        }
        owned.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertTrue(picked.isEmpty()) }
        unowned.assertIsEnabled().performClick()
        compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(message to unownedValue), picked)
            connection = IrcClientState.Ready("me", setOf("message-tags"), mapOf("CLIENTTAGDENY" to "draft/react"))
        }

        overflow.performClick()
        unowned.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf(message to unownedValue), picked) }
        owned.assertIsEnabled().performClick()
        compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(message to unownedValue, message to ownedValue), picked) }

        val actionLabel = RuntimeEnvironment.getApplication().getString(R.string.chat_bubble_actions)
        val bubbleAction =
            SemanticsMatcher("message actions long press") { node ->
                node.config.contains(SemanticsActions.OnLongClick) && node.config[SemanticsActions.OnLongClick].label == actionLabel
            }
        compose
            .onNode(hasAnyAncestor(hasTestTag(timelineMessageTag(message.msgid, message.id))) and bubbleAction, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.OnLongClick) { it() }
        compose.onNodeWithTag("message_action_tab_actions").assertIsSelected()
    }

    @Test
    fun messageQuickReactionsUseExactOwnershipAndAddRemovePolicy() {
        val parent = translationMessage().copy(text = "React to this", msgid = "source-message")
        var connection by mutableStateOf<IrcClientState>(
            IrcClientState.Ready("me", setOf("message-tags"), mapOf("CLIENTTAGDENY" to "draft/react")),
        )
        val picked = mutableListOf<Pair<MessageEntity, String>>()
        setContent(
            draft = { ComposerDraftState("Unsent draft", hydrated = true) },
            pages = flowOf(PagingData.from(listOf(parent))),
            liveConnection = { connection },
            reactionChips = {
                listOf(
                    ReactionChip("👍🏽", 1, mine = true, reactorDisplayNames = listOf("me")),
                    ReactionChip("❤️", 1, mine = true, reactorDisplayNames = listOf("me")),
                )
            },
            onReact = { source, emoji -> picked += source to emoji },
            onDraftChanged = { error("reaction changed draft") },
            onSubmit = { _, _ -> error("reaction submitted the composer") },
        )
        holdMessageBubble(parent)
        val thumb = compose.onNode(hasText("👍") and hasAnyAncestor(hasTestTag("message_action_sheet")))
        val heart = compose.onNode(hasText("❤️") and hasAnyAncestor(hasTestTag("message_action_sheet")))
        thumb.assertIsNotEnabled()
        heart.assertIsEnabled()
        compose.runOnIdle {
            connection = IrcClientState.Ready("me", setOf("message-tags"), mapOf("CLIENTTAGDENY" to "draft/unreact"))
        }
        thumb.assertIsEnabled()
        heart.assertIsNotEnabled()
        compose.runOnIdle { connection = IrcClientState.Disconnected }
        thumb.assertIsNotEnabled()
        heart.assertIsNotEnabled()
        compose.runOnIdle {
            assertTrue(picked.isEmpty())
            connection = IrcClientState.Ready("me", setOf("message-tags"), mapOf("CLIENTTAGDENY" to "draft/react"))
        }
        heart.assertIsEnabled().performClick()
        compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(parent to "❤️"), picked) }
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-w411dp-h891dp")
    fun messageReactionPickerDeniesAddButAllowsOwnedRemoval() {
        val parent = translationMessage().copy(text = "React to this", msgid = "source-message")
        val picked = mutableListOf<Pair<MessageEntity, String>>()
        setContent(
            draft = { ComposerDraftState("Unsent draft", hydrated = true) },
            pages = flowOf(PagingData.from(listOf(parent))),
            connectionState = IrcClientState.Ready("me", setOf("message-tags"), mapOf("CLIENTTAGDENY" to "draft/react")),
            reactionChips = {
                listOf(
                    ReactionChip("👍🏽", 1, mine = true, reactorDisplayNames = listOf("me")),
                    ReactionChip("❤️", 1, mine = true, reactorDisplayNames = listOf("me")),
                )
            },
            onReact = { source, emoji -> picked += source to emoji },
            onDraftChanged = { error("reaction changed draft") },
            onSubmit = { _, _ -> error("reaction submitted the composer") },
        )
        holdMessageBubble(parent)
        compose.onNode(hasText("👍") and hasAnyAncestor(hasTestTag("message_action_sheet"))).assertIsNotEnabled()
        compose.onNode(hasText("❤️") and hasAnyAncestor(hasTestTag("message_action_sheet"))).assertIsEnabled()
        compose.onNodeWithTag("message_more_reactions").performClick()
        compose.clickEmoji("animals_nature", "🦑")
        compose.onNodeWithTag("message_reaction_picker").assertIsDisplayed()
        compose.onNodeWithTag("message_reaction_unavailable").assertIsDisplayed()
        compose.runOnIdle { assertTrue(picked.isEmpty()) }
        compose.pickEmojiVariant("people_body", "👍", "👍🏽")
        compose.onNodeWithTag("message_reaction_picker").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(parent to "👍🏽"), picked) }
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-w411dp-h891dp")
    fun messageReactionPickerDeniesRemoveAndUsesCurrentConnectionPolicy() {
        val parent = translationMessage().copy(text = "React to this", msgid = "source-message")
        var connection by mutableStateOf<IrcClientState>(
            IrcClientState.Ready("me", setOf("message-tags"), mapOf("CLIENTTAGDENY" to "draft/unreact")),
        )
        val picked = mutableListOf<Pair<MessageEntity, String>>()
        setContent(
            draft = { ComposerDraftState("Unsent draft", hydrated = true) },
            pages = flowOf(PagingData.from(listOf(parent))),
            liveConnection = { connection },
            reactionChips = { listOf(ReactionChip("🦑", 1, mine = true, reactorDisplayNames = listOf("me"))) },
            onReact = { source, emoji -> picked += source to emoji },
            onDraftChanged = { error("reaction changed draft") },
            onSubmit = { _, _ -> error("reaction submitted the composer") },
        )
        holdMessageBubble(parent)
        compose.onNodeWithTag("message_more_reactions").performClick()
        compose.clickEmoji("animals_nature", "🦑")
        compose.onNodeWithTag("message_reaction_picker").assertIsDisplayed()
        compose.onNodeWithTag("message_reaction_unavailable").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(picked.isEmpty())
            connection = IrcClientState.Disconnected
        }
        compose.clickEmoji("animals_nature", "🦑")
        compose.onNodeWithTag("message_reaction_picker").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(picked.isEmpty())
            connection = IrcClientState.Ready("me", setOf("message-tags"), mapOf("CLIENTTAGDENY" to "draft/react"))
        }
        compose.clickEmoji("animals_nature", "🦑")
        compose.onNodeWithTag("message_reaction_picker").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(parent to "🦑"), picked) }
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-w411dp-h891dp")
    fun composerAndReactionPickersShareRecentsVariantsAndSendUnicodeUnchanged() {
        val parent = translationMessage().copy(text = "React to this", msgid = "source-message")
        var draft by mutableStateOf(ComposerDraftState("", hydrated = true, revision = 1))
        val picked = mutableListOf<String>()
        val submissions = mutableListOf<String>()
        setContent(
            draft = { draft },
            pages = flowOf(PagingData.from(listOf(parent))),
            connectionState = IrcClientState.Ready("me", setOf("message-tags"), emptyMap()),
            onReact = { source, emoji ->
                assertEquals(parent, source)
                picked += emoji
            },
            onDraftChanged = { draft = draft.copy(text = it, revision = draft.revision + 1) },
            onSubmit = { text, _ -> submissions += text },
        )
        holdMessageBubble(parent)
        compose.onNodeWithTag("message_more_reactions").performClick()
        compose.pickEmojiVariant("people_body", "👍", "👍🏽")
        compose.runOnIdle {
            assertEquals(listOf("👍🏽"), picked)
            assertEquals("", draft.text)
        }

        // A newly opened composer reads the preferred variant and recents from the reaction picker.
        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_emoji").performClick()
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsDisplayed()
        compose.tapEmojiCategory("food_drink", tagPrefix = "chat_composer")
        compose.swipeEmojiBody(upward = true, tagPrefix = "chat_composer")
        compose.swipeEmojiBody(upward = false, tagPrefix = "chat_composer")
        compose.clickEmoji("recents", "👍🏽", tagPrefix = "chat_composer")
        compose.clickEmoji("people_body", "👍🏽", tagPrefix = "chat_composer")
        compose.clickEmoji("flags", "🇬🇧", tagPrefix = "chat_composer")
        compose.clickEmoji("people_body", "👩‍💻", tagPrefix = "chat_composer")
        compose.clickEmoji("smileys_emotion", "❤️", tagPrefix = "chat_composer")
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("👍🏽👍🏽🇬🇧👩‍💻❤️")
        compose.onNodeWithTag("chat_composer_field").performTouchInput { click(center) }

        holdMessageBubble(parent)
        compose.onNodeWithTag("message_more_reactions").performClick()
        compose.clickEmoji("recents", "👍🏽")
        compose.runOnIdle {
            assertEquals(listOf("👍🏽", "👍🏽"), picked)
            assertEquals("👍🏽👍🏽🇬🇧👩‍💻❤️", draft.text)
            assertTrue("Scrolling, picking, and reacting never submit the composer", submissions.isEmpty())
        }
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.runOnIdle {
            assertEquals(1, submissions.size)
            assertEquals("👍🏽👍🏽🇬🇧👩‍💻❤️", submissions.single())
        }
    }

    @Test
    fun aiPreviewApplyCancelAndSendKeepAuthoritativeDraft() {
        var draft by mutableStateOf(ComposerDraftState("I has a report.", hydrated = true, revision = 1))
        val parent = MessageEntity(id = 88, bufferId = buffer.id, serverTime = 1, sender = "alice", kind = MessageKind.PRIVMSG, text = "parent", dedupKey = "parent")
        var reply by mutableStateOf<MessageEntity?>(parent)
        var enabled by mutableStateOf(true)
        var connection by mutableStateOf<IrcClientState>(IrcClientState.Disconnected)
        var ai by mutableStateOf<AiTextUiState>(AiTextUiState.Closed)
        val sends = mutableListOf<String>()
        val db =
            Room
                .inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MotdDatabase::class.java)
                .allowMainThreadQueries()
                .setQueryExecutor { it.run() }
                .setTransactionExecutor { it.run() }
                .build()
        val store = ComposerDraftStore(db)
        runBlocking {
            db.networkDao().insert(NetworkEntity(id = buffer.networkId, name = "test", role = NetworkRole.DIRECT, host = "irc.example", port = 6697, nick = "me", username = "me", realname = "Me"))
            db.bufferDao().insert(buffer)
            db.messageDao().insertAll(listOf(parent))
            store.saveDraft(buffer.id, draft.text, parent.id)
        }
        try {
            setContent(
                draft = { draft },
                liveConnection = { connection },
                replyTo = { reply },
                aiEnabled = { enabled },
                aiState = { ai },
                onDraftChanged = {
                    draft = draft.copy(text = it, revision = draft.revision + 1)
                    runBlocking { store.saveDraft(buffer.id, draft.text, reply?.id) }
                },
                onAi = { ai = AiTextUiState.Choosing(AiTextSource.Composer(AiComposerDraftSnapshot(1, buffer.id, draft.revision, draft.text, reply?.id))) },
                aiSheet = {
                    AiTextSheet(
                        ai,
                        null,
                        onGenerate = {
                            val source = (ai as AiTextUiState.Choosing).source
                            ai = AiTextUiState.Result(1, source, draft.text, TextTransformResult("I have a report.", TextTermination.EOG), 1, it)
                        },
                        onChange = { ai = AiTextUiState.Choosing(checkNotNull(ai.source())) },
                        onDismiss = { ai = AiTextUiState.Closed },
                        onOpenSetup = {},
                        onManageStyles = {},
                        onApply = {
                            val result = ai as AiTextUiState.Result
                            draft = draft.copy(text = result.result.text, revision = draft.revision + 1)
                            runBlocking { store.saveDraft(buffer.id, draft.text, reply?.id) }
                            ai = AiTextUiState.Closed
                        },
                    )
                },
                onSubmit = { text, _ ->
                    sends += text
                    draft = draft.copy(text = "", revision = draft.revision + 1)
                    reply = null
                    runBlocking { store.saveDraft(buffer.id, "", null) }
                },
            )

            val plus = compose.onNodeWithTag("chat_composer_tools")
            val aiTools = compose.onNodeWithTag("chat_composer_toolbar_ai")
            val fix = compose.onNodeWithTag("chat_composer_ai_fix")

            fun openFix() {
                aiTools.assertIsDisplayed().performClick()
                fix.assertIsDisplayed().performClick()
            }

            plus.performClick()
            openFix()
            compose.onNodeWithTag("ai_text_correct").performClick()
            compose.onNodeWithTag("ai_text_result").assertTextEquals("I have a report.")
            compose.runOnIdle {
                assertEquals("I has a report.", draft.text)
                assertEquals(parent, reply)
                assertEquals(emptyList<String>(), sends)
            }
            compose.runOnIdle {
                runBlocking {
                    assertEquals("I has a report.", store.loadDraft(buffer.id)?.text)
                    assertEquals(parent.id, store.loadDraft(buffer.id)?.replyToEventId)
                }
            }
            compose.onNodeWithTag("ai_text_close").performClick()
            compose.onNodeWithTag("chat_composer_field").assertTextEquals("I has a report.")
            openFix()
            compose.onNodeWithTag("ai_text_correct").performClick()
            compose.runOnIdle {
                val result = ai as AiTextUiState.Result
                ai = result.copy(result = result.result.copy(termination = TextTermination.OUTPUT_LIMIT))
            }
            compose.onNodeWithTag("ai_text_apply").assertIsNotEnabled()
            compose.onNodeWithTag("ai_text_copy").assertIsNotEnabled()
            compose.runOnIdle { assertEquals("I has a report.", draft.text) }
            compose.runOnIdle {
                val result = ai as AiTextUiState.Result
                ai = result.copy(result = result.result.copy(termination = TextTermination.EOG))
            }
            compose.onNodeWithTag("ai_text_apply").performClick()
            compose.onNodeWithTag("chat_composer_field").assertTextEquals("I have a report.")
            compose.runOnIdle {
                assertEquals(parent, reply)
                assertEquals(2L, draft.revision)
            }
            compose.runOnIdle {
                runBlocking {
                    assertEquals("I have a report.", store.loadDraft(buffer.id)?.text)
                    assertEquals(parent.id, store.loadDraft(buffer.id)?.replyToEventId)
                }
            }
            compose.onNodeWithTag("chat_composer_field").performTextInput(" More")
            compose.runOnIdle { assertEquals("I have a report. More", draft.text) }
            openFix()
            compose.runOnIdle { ai = AiTextUiState.Running(2, (ai as AiTextUiState.Choosing).source, AiTextAction(TextOperation.CORRECT)) }
            compose.onNodeWithTag("ai_text_apply").assertDoesNotExist()
            compose.runOnIdle {
                enabled = false
                ai = AiTextUiState.Closed
            }
            aiTools.assertDoesNotExist()
            compose.runOnIdle { connection = IrcClientState.Ready("me", emptySet(), emptyMap()) }
            compose.onNodeWithTag("chat_composer_send").performClick()
            compose.runOnIdle {
                assertEquals(listOf("I have a report. More"), sends)
                assertEquals("", draft.text)
                assertEquals(null, reply)
            }
            compose.runOnIdle { runBlocking { assertEquals("parent", db.messageDao().byId(parent.id)?.text) } }
        } finally {
            db.close()
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h480dp")
    fun longSourceAndSavedStylesKeepActionsAndCancelReachable() {
        val original = (1..200).joinToString("\n") { "Paragraph $it: please review the report before tomorrow." }
        val draft = ComposerDraftState(original, hydrated = true, revision = 12)
        val source = AiTextSource.Composer(AiComposerDraftSnapshot(7, buffer.id, draft.revision, original, 88))
        val styles = (1..20).map { AiCustomStyle("00000000-0000-4000-8000-${it.toString().padStart(12, '0')}", "Saved style", "Use a friendly tone.", favorite = it == 20) }
        var ai by mutableStateOf<AiTextUiState>(AiTextUiState.Choosing(source))
        val target = AiTranslationTarget("ja", "Japanese")
        val actions = mutableListOf<AiTextAction>()
        setContent(
            draft = { draft },
            aiEnabled = { true },
            aiState = { ai },
            onDraftChanged = { error("tools changed the original draft") },
            onSubmit = { _, _ -> error("tools sent the original draft") },
            aiSheet = {
                AiTextSheet(
                    ai,
                    target,
                    styles = styles,
                    onGenerate = {
                        actions += it
                        ai = AiTextUiState.Running(actions.size.toLong(), checkNotNull(ai.source()), it)
                    },
                    onChange = { ai = AiTextUiState.Choosing(checkNotNull(ai.source())) },
                    onDismiss = { ai = AiTextUiState.Closed },
                    onOpenSetup = {},
                    onManageStyles = {},
                    onApply = { error("no completed result") },
                )
            },
        )

        fun assertPreviewStartsAtTop(tag: String) {
            val root = compose.onNode(isRoot() and hasAnyDescendant(hasTestTag("ai_text_sheet")), useUnmergedTree = true).getUnclippedBoundsInRoot()
            val preview = compose.onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
            val footer = compose.onNodeWithTag("ai_text_close").getUnclippedBoundsInRoot()
            assertTrue("$tag must start inside the fresh viewport", preview.top >= root.top && preview.top < footer.top)
        }
        compose.onNodeWithTag("ai_text_correct").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("ai_text_formal").assertDoesNotExist()
        compose.onNodeWithTag("ai_text_source").assertDoesNotExist()
        compose.onNodeWithTag("ai_text_favorite_${styles.last().id}").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(styles.last().id, actions.single().customStyleId)
            ai = AiTextUiState.Choosing(source)
        }
        compose.onNodeWithTag("ai_text_rewrite").performScrollTo().performClick()
        // Duplicate names must still select the exact saved ID at every scroll position.
        styles.forEach { style ->
            compose
                .onNodeWithTag("ai_text_style_${style.id}")
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()
            compose.onNodeWithTag("ai_text_close").assertIsDisplayed()
            compose
                .onNode(
                    SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate) and
                        hasAnyAncestor(hasTestTag("ai_text_sheet")),
                ).assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(style.id, actions.last().customStyleId)
                assertEquals(source, (ai as AiTextUiState.Running).source)
                ai = AiTextUiState.Choosing(source)
            }
        }
        compose.onNodeWithTag("ai_text_back").performClick()
        compose.onNodeWithTag("ai_text_translate_menu").performScrollTo().performClick()
        compose.onNodeWithTag("ai_text_source").assertTextEquals(original)
        compose
            .onNodeWithTag("ai_text_target")
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.onNodeWithTag("ai_language_search").performTextInput("French")
        compose.onNodeWithTag("ai_language_ja").assertDoesNotExist()
        compose.onNodeWithTag("ai_language_fr").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(styles.size + 1, actions.size) // Picking a target must not start inference.
            assertEquals(source, (ai as AiTextUiState.Choosing).source)
        }
        compose
            .onNodeWithTag("ai_text_translate")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose.runOnIdle {
            assertEquals(TextOperation.TRANSLATE, actions.last().operation)
            assertEquals(AiTranslationTarget("fr", "French"), actions.last().translationTarget)
            assertEquals(source, (ai as AiTextUiState.Running).source)
        }
        compose
            .onNode(
                SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate) and
                    hasAnyAncestor(hasTestTag("ai_text_sheet")),
            ).assertIsDisplayed()
        compose.runOnIdle {
            ai = AiTextUiState.Result(22, source, original, TextTransformResult((1..120).joinToString("\n") { "Reviewed paragraph $it." }, TextTermination.EOG), 1, actions.last())
        }
        assertPreviewStartsAtTop("ai_text_result")
        compose.onNodeWithTag("ai_text_source").performScrollTo()
        compose.runOnIdle {
            ai = AiTextUiState.Failed(source, AiRuntimeFailure.INVALID_OUTPUT)
        }
        assertPreviewStartsAtTop("ai_text_error")
        compose.onNodeWithTag("ai_text_manage_styles").assertDoesNotExist()
        compose.onNodeWithTag("ai_text_back").performClick()
        compose.onNodeWithTag("ai_text_back").performClick()
        compose.onNodeWithTag("ai_text_rewrite").performScrollTo().performClick()
        compose.onNodeWithTag("ai_text_style_${styles.last().id}").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("ai_text_formal").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(TextOperation.FORMAL, actions.last().operation)
            assertEquals(source, (ai as AiTextUiState.Running).source)
            assertEquals(original, draft.text)
            assertEquals(12L, draft.revision)
        }
        compose.onNodeWithTag("ai_text_close").assertIsDisplayed().performClick()
        compose.onNodeWithTag("ai_text_sheet").assertDoesNotExist()
        compose.runOnIdle { assertEquals(original, draft.text) }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h480dp")
    fun smallScreenResultFooterRestrictsIncompleteAndMessageActions() {
        val original = (1..80).joinToString("\n") { "Source paragraph $it." }
        val composerSource = AiTextSource.Composer(AiComposerDraftSnapshot(9, buffer.id, 1, original, null))
        val messageSource = AiTextSource.StoredMessage(buffer.id, 88, null, original)
        var ai by mutableStateOf<AiTextUiState>(
            AiTextUiState.Result(9, composerSource, original, TextTransformResult("A reviewed report.", TextTermination.EOG), 1, AiTextAction(TextOperation.CORRECT)),
        )
        var applied = false
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AiTextSheet(
                    ai,
                    null,
                    onGenerate = { error("results cannot regenerate") },
                    onChange = { ai = AiTextUiState.Choosing(checkNotNull(ai.source())) },
                    onDismiss = { ai = AiTextUiState.Closed },
                    onOpenSetup = {},
                    onManageStyles = {},
                    onApply = { applied = true },
                )
            }
        }
        compose.onNodeWithTag("ai_text_source").performScrollTo()
        compose.onNodeWithTag("ai_text_close").assertIsDisplayed()
        compose.onNodeWithTag("ai_text_apply").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("ai_text_copy").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("ai_text_literals_changed").performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            val result = ai as AiTextUiState.Result
            ai = result.copy(result = result.result.copy(text = original))
        }
        compose.onNodeWithTag("ai_text_no_changes").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("ai_text_apply").assertDoesNotExist()
        compose.runOnIdle {
            val result = ai as AiTextUiState.Result
            ai = result.copy(result = result.result.copy(text = "/raw QUIT"))
        }
        compose.onNodeWithTag("ai_text_preview_only").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("ai_text_apply").assertIsNotEnabled()
        compose.runOnIdle {
            val result = ai as AiTextUiState.Result
            ai = result.copy(result = result.result.copy(termination = TextTermination.OUTPUT_LIMIT))
        }
        compose.onNodeWithTag("ai_text_incomplete").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("ai_text_apply").assertIsNotEnabled().performClick()
        compose.onNodeWithTag("ai_text_copy").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(false, applied)
            ai = (ai as AiTextUiState.Result).copy(source = messageSource)
        }
        compose.onNodeWithTag("ai_text_apply").assertDoesNotExist()
        compose.onNodeWithTag("ai_text_copy").assertIsNotEnabled()
        compose.onNodeWithTag("ai_text_close").assertIsDisplayed()
        compose.runOnIdle {
            val result = ai as AiTextUiState.Result
            ai = result.copy(result = result.result.copy(termination = TextTermination.EOG))
        }
        compose.onNodeWithTag("ai_text_apply").assertDoesNotExist()
        compose.onNodeWithTag("ai_text_copy").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("ai_text_correct").assertDoesNotExist()
        compose.onNodeWithTag("ai_text_translate").assertDoesNotExist()
        compose.onNodeWithTag("ai_text_close").performClick()
        compose.runOnIdle { assertEquals(false, applied) }
    }

    @Test
    fun savedStyleUndoRestoresTheSameFavoriteAndInstruction() {
        val style = AiCustomStyle("00000000-0000-4000-8000-000000000001", "Warm", "Be friendly.")
        var styles by mutableStateOf(listOf(style))
        compose.setContent {
            MotdTheme(dynamicColor = false) {
                AiCustomStylesSheet(
                    styles,
                    onSave = { updated -> styles = styles.filterNot { it.id == updated.id } + updated },
                    onDelete = { id -> styles = styles.filterNot { it.id == id } },
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithTag("ai_style_favorite_${style.id}").performClick().assertIsOn()
        compose.onNodeWithTag("ai_style_delete_${style.id}").performClick()
        compose.onNodeWithTag("ai_style_edit_${style.id}").assertDoesNotExist()
        compose.onNodeWithTag("ai_style_undo").performClick()
        compose.runOnIdle {
            assertEquals(style.copy(favorite = true), styles.single())
        }
    }

    private fun headerHistory(): List<MessageEntity> =
        (100L downTo 1L).map { id ->
            MessageEntity(
                id = id,
                bufferId = buffer.id,
                msgid = "header-$id",
                serverTime = id * 1_000,
                sender = "alice",
                kind = MessageKind.PRIVMSG,
                text = "History message $id",
                dedupKey = "header-$id",
                timelineOrder = id,
            )
        }

    private val DpRect.width
        get() = right - left

    private val DpRect.height
        get() = bottom - top

    private fun assertInside(
        label: String,
        outer: DpRect,
        inner: DpRect,
    ) {
        assertTrue(
            "$label must stay inside its host: control=$inner host=$outer",
            inner.left >= outer.left && inner.right <= outer.right && inner.top >= outer.top && inner.bottom <= outer.bottom,
        )
    }

    private fun assertHistoryHeaderControls(showBack: Boolean = true) {
        val header = compose.onNodeWithTag("chat_top_app_bar", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val title = compose.onNodeWithTag("chat_title").getUnclippedBoundsInRoot()
        val overflow =
            compose
                .onNodeWithTag("chat_overflow")
                .assertIsDisplayed()
                .assertTouchHeightIsEqualTo(48.dp)
                .assertTouchWidthIsEqualTo(48.dp)
        val more = overflow.getUnclippedBoundsInRoot()
        assertInside("More", header, more)
        assertTrue("More must not overlap the title", title.right <= more.left)
        val back = compose.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(R.string.chat_back))
        if (showBack) {
            val bounds =
                back
                    .assertIsDisplayed()
                    .assertTouchHeightIsEqualTo(48.dp)
                    .assertTouchWidthIsEqualTo(48.dp)
                    .getUnclippedBoundsInRoot()
            assertInside("Back", header, bounds)
            assertTrue("Back must not overlap the title", bounds.right <= title.left)
        } else {
            back.assertDoesNotExist()
        }
    }

    private fun assertJumpInsideHeader() {
        val header = compose.onNodeWithTag("chat_top_app_bar", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val title = compose.onNodeWithTag("chat_title").getUnclippedBoundsInRoot()
        val more = compose.onNodeWithTag("chat_overflow").getUnclippedBoundsInRoot()
        val jump = jumpBounds()
        val slot = compose.onNodeWithTag("chat_header_jump", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertInside("Jump", slot, jump)
        assertInside("Jump slot", header, slot)
        assertTrue("Jump must not overlap the title or More", title.right <= jump.left && jump.right <= more.left)
    }

    private fun assertJumpBesideComposer() {
        val row = compose.onNodeWithTag("chat_composer_input_row").getUnclippedBoundsInRoot()
        val host = compose.onNodeWithTag("chat_bottom_host").getUnclippedBoundsInRoot()
        val slot = compose.onNodeWithTag("chat_composer_jump_dock", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
        val jump = jumpBounds()
        assertInside("Jump", slot, jump)
        assertInside("Dock", host, slot)
        assertTrue("Jump must sit beside, not above or over, the input row", row.right <= jump.left && jump.top < row.bottom && jump.bottom > row.top)
    }

    private fun jumpBounds(): DpRect =
        compose
            .onNodeWithTag("chat_scroll_to_bottom_fab")
            .assertIsDisplayed()
            .assertTouchHeightIsEqualTo(48.dp)
            .assertTouchWidthIsEqualTo(48.dp)
            .getUnclippedBoundsInRoot()

    @Test
    fun historyJumpUsesSafePaneWidthAtTheDockThreshold() {
        var width by mutableStateOf(359.dp)
        var collapse by mutableStateOf(true)
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = flowOf(PagingData.from(headerHistory())),
            contentWidth = { width },
            collapseTitleBar = { collapse },
            onSubmit = { _, _ -> },
        )
        val timeline = compose.onNodeWithTag("chat_timeline")
        val field = compose.onNodeWithTag("chat_composer_field")
        val bar = compose.onNodeWithTag("chat_top_app_bar")
        val expandedHeight = bar.getUnclippedBoundsInRoot().height
        val narrowWidth = field.getUnclippedBoundsInRoot().width

        timeline.performScrollToIndex(50)
        assertHistoryHeaderControls()
        assertJumpInsideHeader()
        assertEquals(narrowWidth, field.getUnclippedBoundsInRoot().width)
        compose.runOnIdle { collapse = false }
        assertHistoryHeaderControls()
        assertJumpInsideHeader()
        assertEquals(expandedHeight, bar.getUnclippedBoundsInRoot().height)
        assertEquals(narrowWidth, field.getUnclippedBoundsInRoot().width)

        timeline.performScrollToIndex(0)
        compose.runOnIdle {
            width = 360.dp
            collapse = true
        }
        val wideWidth = field.getUnclippedBoundsInRoot().width
        timeline.performScrollToIndex(50)
        assertHistoryHeaderControls()
        assertJumpBesideComposer()
        assertEquals("The dock must reserve exactly one action and gap", 56f, (wideWidth - field.getUnclippedBoundsInRoot().width).value, 1f)

        compose.onNodeWithTag("chat_scroll_to_bottom_fab").performTouchInput { click() }
        compose.onNodeWithTag("chat_message_header-100", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("chat_scroll_to_bottom_fab").assertDoesNotExist()
        assertEquals(wideWidth, field.getUnclippedBoundsInRoot().width)
    }

    @Test
    fun historyJumpSlidesInAndOutAsTheComposerChangesWidth() {
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = flowOf(PagingData.from(headerHistory())),
            onSubmit = { _, _ -> },
        )
        val timeline = compose.onNodeWithTag("chat_timeline")
        val row = compose.onNodeWithTag("chat_composer_input_row")
        val jump = compose.onNodeWithTag("chat_scroll_to_bottom_fab")
        val full = row.getUnclippedBoundsInRoot()

        compose.mainClock.autoAdvance = false
        timeline.performScrollToIndex(50)
        compose.mainClock.advanceTimeBy(80)
        val opening = row.getUnclippedBoundsInRoot()
        val enteringJump = jump.getUnclippedBoundsInRoot()

        compose.mainClock.advanceTimeBy(240)
        val docked = row.getUnclippedBoundsInRoot()
        val dockedJump = jumpBounds()
        assertTrue(opening.width > docked.width && opening.width < full.width)
        assertTrue(enteringJump.left > dockedJump.left && enteringJump.left >= opening.right)
        assertEquals(full.bottom, opening.bottom)

        timeline.performScrollToIndex(0)
        compose.mainClock.advanceTimeBy(80)
        val closing = row.getUnclippedBoundsInRoot()
        val exitingJump = jump.getUnclippedBoundsInRoot()
        assertTrue(closing.width > docked.width && closing.width < full.width)
        assertTrue(exitingJump.left > dockedJump.left && exitingJump.left >= closing.right)
        assertEquals(full.bottom, closing.bottom)

        compose.mainClock.advanceTimeBy(240)
        jump.assertDoesNotExist()
        assertEquals(full, row.getUnclippedBoundsInRoot())
    }

    @Test
    fun focusedDraftStartingAtLatestKeepsFullWidthWhenReturningToHistory() {
        var draft by mutableStateOf(ComposerDraftState(hydrated = true, revision = 1))
        lateinit var clearFocus: () -> Unit
        setContent(
            draft = { draft },
            pages = flowOf(PagingData.from(headerHistory())),
            onDraftChanged = { draft = draft.copy(text = it, revision = draft.revision + 1) },
            aiSheet = {
                val focusManager = LocalFocusManager.current
                SideEffect { clearFocus = { focusManager.clearFocus() } }
            },
            onSubmit = { _, _ -> },
        )
        val timeline = compose.onNodeWithTag("chat_timeline")
        val input = compose.onNodeWithTag("chat_composer_input_row")
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        field.performTextInput("preserve this draft")
        val fullWidth = input.getUnclippedBoundsInRoot().width

        timeline.performScrollToIndex(50)
        assertJumpInsideHeader()
        field.assertIsFocused().assertTextEquals("preserve this draft")
        assertEquals(fullWidth, input.getUnclippedBoundsInRoot().width)
        field.performTextReplacement("")
        assertJumpInsideHeader()
        field.assertIsFocused()
        assertEquals(fullWidth, input.getUnclippedBoundsInRoot().width)

        compose.runOnIdle { clearFocus() }
        assertJumpBesideComposer()
        assertEquals(56f, (fullWidth - input.getUnclippedBoundsInRoot().width).value, 1f)
    }

    @Test
    fun draftStartedBesideTheDockReclaimsWidthAtLatestWithoutLosingFocus() {
        var draft by mutableStateOf(ComposerDraftState(hydrated = true, revision = 1))
        lateinit var clearFocus: () -> Unit
        setContent(
            draft = { draft },
            pages = flowOf(PagingData.from(headerHistory())),
            onDraftChanged = { draft = draft.copy(text = it, revision = draft.revision + 1) },
            aiSheet = {
                val focusManager = LocalFocusManager.current
                SideEffect { clearFocus = { focusManager.clearFocus() } }
            },
            onSubmit = { _, _ -> },
        )
        val timeline = compose.onNodeWithTag("chat_timeline")
        val input = compose.onNodeWithTag("chat_composer_input_row")
        val field = compose.onNodeWithTag("chat_composer_field")
        val fullWidth = input.getUnclippedBoundsInRoot().width
        timeline.performScrollToIndex(50)
        assertJumpBesideComposer()
        val dockedWidth = input.getUnclippedBoundsInRoot().width

        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        field.performTextInput("keep the wrapping width")
        val draftWidth = field.getUnclippedBoundsInRoot().width
        assertEquals(dockedWidth, input.getUnclippedBoundsInRoot().width)
        timeline.performScrollToIndex(0)
        compose.onNodeWithTag("chat_scroll_to_bottom_fab").assertDoesNotExist()
        field.assertIsFocused().assertTextEquals("keep the wrapping width")
        assertEquals(fullWidth, input.getUnclippedBoundsInRoot().width)
        val expandedWidth = field.getUnclippedBoundsInRoot().width
        assertEquals(56f, (expandedWidth - draftWidth).value, 1f)

        compose.runOnIdle { clearFocus() }
        field.assertTextEquals("keep the wrapping width")
        assertEquals(expandedWidth, field.getUnclippedBoundsInRoot().width)
        compose.runOnIdle { draft = draft.copy(text = "", revision = draft.revision + 1) }
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        assertEquals(fullWidth, input.getUnclippedBoundsInRoot().width)
    }

    @Test
    @Config(sdk = [35])
    fun focusedReplyFollowsTheRealJumpThroughScrollAndIme() = assertReplyLane(LayoutDirection.Ltr)

    @Test
    @Config(sdk = [35])
    fun focusedRtlReplyReclaimsTheLogicalEndAfterScroll() = assertReplyLane(LayoutDirection.Rtl)

    private fun assertReplyLane(direction: LayoutDirection) {
        val history = headerHistory()
        var reply by mutableStateOf<MessageEntity?>(null)
        var draft by mutableStateOf(ComposerDraftState(hydrated = true, revision = 1))
        setContent(
            draft = { draft },
            pages = flowOf(PagingData.from(history)),
            layoutDirection = direction,
            replyTo = { reply },
            onSetReply = { reply = it },
            onDraftChanged = { draft = draft.copy(text = it, revision = draft.revision + 1) },
            onSubmit = { _, _ -> error("Scrolling must not submit the reply") },
        )
        val timeline = compose.onNodeWithTag("chat_timeline")
        val view = checkNotNull(timeline.fetchSemanticsNode().root as? ViewRootForTest).view
        val pill = compose.onNodeWithTag("chat_composer_pill", useUnmergedTree = true)
        val banner = compose.onNodeWithTag("chat_composer_reply_bar", useUnmergedTree = true)
        val field = compose.onNodeWithTag("chat_composer_field")
        val full = pill.getUnclippedBoundsInRoot()
        val text = "alice: documented\nsomewhere?"
        val caret = TextRange(9)

        fun assertAligned(
            lane: Dp,
            imeVisible: Boolean = true,
        ) {
            val input = pill.getUnclippedBoundsInRoot()
            val bar = banner.assertIsDisplayed().getUnclippedBoundsInRoot()
            val start = if (direction == LayoutDirection.Rtl) full.right - input.right else input.left - full.left
            val end = if (direction == LayoutDirection.Rtl) input.left - full.left else full.right - input.right
            assertEquals(0f, start.value, 1f)
            assertEquals(lane.value, end.value, 1f)
            assertEquals(input.left, bar.left)
            assertEquals(input.right, bar.right)
            if (imeVisible) field.assertIsFocused() else field.assertIsNotFocused()
            field.assertTextEquals(text)
            field.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, caret))
            compose.runOnIdle { assertEquals(history[53].id, reply?.id) }
        }

        timeline.performScrollToIndex(50)
        compose.onNodeWithText(history[53].text, useUnmergedTree = true).performTouchInput { longClick(center) }
        compose.onNodeWithTag("message_action_reply").performScrollTo().performClick()
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        field.performTextReplacement(text)
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(caret.start, caret.end, false) }
        setIme(view, 240)
        compose.onNodeWithTag("chat_composer_jump_dock", useUnmergedTree = true).assertIsDisplayed()
        assertAligned(56.dp)

        compose.mainClock.autoAdvance = false
        timeline.performScrollToIndex(0)
        compose.mainClock.advanceTimeBy(80)
        val remaining = full.width - pill.getUnclippedBoundsInRoot().width
        assertTrue("The focused card and field reclaim the lane together", remaining > 0.dp && remaining < 56.dp)
        assertAligned(remaining)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("chat_scroll_to_bottom_fab").assertDoesNotExist()
        assertAligned(0.dp)
        timeline.performScrollToIndex(50)
        compose.onNodeWithTag("chat_header_jump", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_jump_dock", useUnmergedTree = true).assertDoesNotExist()
        assertAligned(0.dp)
        setIme(view, 120)
        assertAligned(0.dp)
        timeline.performScrollToIndex(0)
        assertAligned(0.dp)
        setIme(view, 0)
        assertAligned(0.dp, imeVisible = false)
        compose.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(R.string.chat_composer_cancel_reply)).performClick()
        banner.assertDoesNotExist()
        assertEquals(full.width, pill.getUnclippedBoundsInRoot().width)
        field.assertTextEquals(text)
    }

    @Test
    fun timelineDrawsBehindComposerAndKeepsNewestAboveHost() {
        var style by mutableStateOf(ComposerStyle.COMFORTABLE)
        var draft by mutableStateOf(ComposerDraftState("hello", hydrated = true, revision = 1))
        val submitted = mutableListOf<String>()
        val read = mutableListOf<TimelineAnchor>()
        val viewportAnchors = mutableListOf<ViewportRefreshAnchor?>()
        setContent(
            draft = { draft },
            composerStyle = { style },
            pages = flowOf(PagingData.from(headerHistory())),
            rawNewestAnchor = TimelineAnchor(100_000, 100, 100),
            onMarkRead = { read += it },
            onViewportRefreshAnchor = { viewportAnchors += it },
            onDraftChanged = { draft = draft.copy(text = it, revision = draft.revision + 1) },
            onSubmit = { text, _ -> submitted += text },
        )
        val timeline = compose.onNodeWithTag("chat_timeline")

        for (selectedStyle in ComposerStyle.entries) {
            compose.runOnIdle {
                style = selectedStyle
                draft = draft.copy(text = "", revision = draft.revision + 1)
            }
            timeline.performScrollToIndex(0)
            compose.waitForIdle()
            compose.runOnIdle { draft = draft.copy(text = "hello", revision = draft.revision + 1) }
            val viewport = timeline.getUnclippedBoundsInRoot()
            val host = compose.onNodeWithTag("chat_bottom_host").getUnclippedBoundsInRoot()
            val pill = compose.onNodeWithTag("chat_composer_pill").getUnclippedBoundsInRoot()
            val newest = compose.onNodeWithTag("chat_message_header-100", useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertEquals(host.bottom.value, viewport.bottom.value, 0.5f)
            assertTrue("$selectedStyle: actual viewport $viewport must continue behind pill $pill", viewport.bottom > pill.top)
            assertTrue("$selectedStyle: newest $newest must rest above occupied host $host", newest.bottom <= host.top)
            assertEquals("$selectedStyle: retain the timeline's ordinary bottom breathing room", 8f, (host.top - newest.bottom).value, 1f)
            if (selectedStyle != ComposerStyle.LARGE) compose.onNodeWithTag("chat_composer_tools").performClick()
            val toolbar = compose.onNodeWithTag("chat_composer_format_toolbar").fetchSemanticsNode()
            assertTrue("$selectedStyle exposes one native scrolling tools row", toolbar.config.contains(SemanticsActions.ScrollBy))
            val toolsHost = compose.onNodeWithTag("chat_bottom_host").getUnclippedBoundsInRoot()
            val toolsNewest = compose.onNodeWithTag("chat_message_header-100", useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertEquals("$selectedStyle: floating tools must not resize the host", host, toolsHost)
            assertEquals("$selectedStyle: opening tools must not move the newest message", newest, toolsNewest)
            if (selectedStyle != ComposerStyle.LARGE) {
                compose.onNodeWithTag("chat_composer_tools").performClick()
                compose.onNodeWithTag("chat_composer_format_toolbar").assertDoesNotExist()
            }

            timeline.performScrollToIndex(50)
            compose.waitForIdle()
            val marksBeforeScroll = compose.runOnIdle { read.size }
            val crossingRow = compose.onNodeWithTag("chat_message_header-50", useUnmergedTree = true)
            val beforeRow = crossingRow.getUnclippedBoundsInRoot()
            val beforePill = compose.onNodeWithTag("chat_composer_pill").getUnclippedBoundsInRoot()
            // Center the real row under this style's pill, rather than assuming a toolbar height.
            val dragDp = ((beforePill.top.value + beforePill.bottom.value) - (beforeRow.top.value + beforeRow.bottom.value)) / 2f
            val touchSlopPx =
                android.view.ViewConfiguration
                    .get(RuntimeEnvironment.getApplication())
                    .scaledTouchSlop
                    .toFloat()
            timeline.performTouchInput {
                down(center)
                moveBy(Offset(0f, dragDp.dp.toPx() + touchSlopPx))
                advanceEventTime(200)
                up()
            }
            compose.waitForIdle()
            val crossed = crossingRow.getUnclippedBoundsInRoot()
            val floatingPill = compose.onNodeWithTag("chat_composer_pill").getUnclippedBoundsInRoot()
            val crossedViewport = timeline.getUnclippedBoundsInRoot()
            val crossedHost = compose.onNodeWithTag("chat_bottom_host").getUnclippedBoundsInRoot()
            val geometry = "style=$selectedStyle beforeRow=$beforeRow row=$crossed timeline=$crossedViewport pill=$floatingPill host=$crossedHost dragDp=$dragDp touchSlopPx=$touchSlopPx"
            assertTrue("An older row must scroll through the bar's actual bounds: $geometry", crossed.bottom > floatingPill.top && crossed.top < floatingPill.bottom)
            assertTrue("The crossed row must remain within the full timeline viewport: $geometry", crossed.top < crossedViewport.bottom)
            compose.runOnIdle { assertEquals("Scrolling behind the host must not mark history read", marksBeforeScroll, read.size) }
            val parked = compose.runOnIdle { viewportAnchors.last() as ViewportRefreshAnchor.Parked }
            val parkedRow = compose.onNodeWithTag("chat_message_header-${parked.id}", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val occupiedHost = compose.onNodeWithTag("chat_bottom_host").getUnclippedBoundsInRoot()
            assertTrue("Refresh/read viewport must name a row visible above the host: parked=$parked row=$parkedRow host=$occupiedHost; $geometry", parkedRow.top < occupiedHost.top)
            assertHistoryHeaderControls()
            assertJumpInsideHeader()
            assertEquals("A nonempty draft must keep the full composer width", pill.width, floatingPill.width)
            // Physical hit testing, not the semantics click action: the composer wins over the row below.
            compose.onNodeWithTag("chat_composer_send").assertIsEnabled().performTouchInput { click(Offset(1.dp.toPx(), center.y)) }
            compose.runOnIdle { assertEquals("hello", submitted.last()) }
            compose
                .onNodeWithTag("chat_composer_field")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        }
        compose.runOnIdle { assertEquals(3, submitted.size) }
    }

    @Test
    @Config(sdk = [35])
    fun nativeTimelineScrollsUnderNavigationHandleWithoutDoublePaddingIme() {
        var sendColor = 0
        var fabColor = 0
        var draft by mutableStateOf(ComposerDraftState(hydrated = true, revision = 1))
        setContent(
            draft = { draft },
            pages = flowOf(PagingData.from(headerHistory())),
            chatWallpaper = WallpaperRenderSpec(WallpaperSelection(ChatWallpaperPreset.NONE), null),
            aiSheet = {
                val primary = MaterialTheme.colorScheme.primary.toArgb()
                val fab = FloatingActionButtonDefaults.containerColor.toArgb()
                SideEffect {
                    sendColor = primary
                    fabColor = fab
                }
            },
            onSubmit = { _, _ -> },
        )
        val root = compose.onNodeWithTag("chat_surface_root")
        val timeline = compose.onNodeWithTag("chat_timeline")
        val host = compose.onNodeWithTag("chat_bottom_host")
        val pill = compose.onNodeWithTag("chat_composer_pill")
        val rootNode = root.fetchSemanticsNode()
        val view = (checkNotNull(rootNode.root) as ViewRootForTest).view
        val rootBounds = root.getUnclippedBoundsInRoot()
        val density = rootNode.boundsInRoot.width / (rootBounds.right - rootBounds.left).value
        val navigationDp = 24f
        val navigationPx = (navigationDp * density).toInt()

        fun dispatchInsets(
            imeDp: Int,
            navPx: Int = navigationPx,
        ) {
            compose.runOnIdle {
                ViewCompat.dispatchApplyWindowInsets(
                    view,
                    WindowInsetsCompat
                        .Builder()
                        .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navPx))
                        .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                        .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, (imeDp * density).toInt()))
                        .setVisible(WindowInsetsCompat.Type.ime(), imeDp > 0)
                        .build(),
                )
            }
            compose.waitForIdle()
        }
        dispatchInsets(0, navPx = 0)
        val originalPill = pill.getUnclippedBoundsInRoot()
        dispatchInsets(0)
        timeline.performScrollToIndex(0)
        compose.waitForIdle()
        val restingHost = host.getUnclippedBoundsInRoot()
        val restingPill = pill.getUnclippedBoundsInRoot()
        assertEquals("The actual timeline must reach the window bottom", rootBounds.bottom.value, timeline.getUnclippedBoundsInRoot().bottom.value, 0.5f)
        assertEquals("The measured host includes the navigation band", rootBounds.bottom.value, restingHost.bottom.value, 0.5f)
        assertEquals("Only the composer moves above navigation", navigationDp, (originalPill.bottom - restingPill.bottom).value, 1f)
        assertTrue("Composer touch targets stay above navigation", compose.onNodeWithTag("chat_composer_input_row").getUnclippedBoundsInRoot().bottom <= rootBounds.bottom - navigationDp.dp)

        fun assertNewestClearsHost() {
            val newest = compose.onNodeWithTag("chat_message_header-100", useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertEquals("Newest retains ordinary breathing room above the measured host", 8f, (host.getUnclippedBoundsInRoot().top - newest.bottom).value, 1f)
        }
        assertNewestClearsHost()

        timeline.performScrollToIndex(50)
        assertJumpBesideComposer()
        compose.runOnIdle { draft = draft.copy(text = "hello", revision = draft.revision + 1) }
        assertJumpBesideComposer()
        val crossingRow = compose.onNodeWithTag("chat_message_header-50", useUnmergedTree = true)

        fun moveRowTo(centerDp: Float) {
            val row = crossingRow.getUnclippedBoundsInRoot()
            val delta = centerDp - (row.top.value + row.bottom.value) / 2f
            val slop =
                android.view.ViewConfiguration
                    .get(view.context)
                    .scaledTouchSlop
                    .toFloat()
            timeline.performTouchInput {
                down(center)
                moveBy(Offset(0f, delta.dp.toPx() + if (delta > 0) slop else -slop))
                advanceEventTime(200)
                up()
            }
            compose.waitForIdle()
        }

        fun rowInk(
            screen: Bitmap,
            minimumYDp: Float = rootBounds.top.value,
        ): Int {
            val row = crossingRow.getUnclippedBoundsInRoot()
            val x0 = ((row.left - rootBounds.left).value * density).toInt().coerceAtLeast(0)
            val x1 = ((row.right - rootBounds.left).value * density).toInt().coerceAtMost(screen.width)
            val y0 = ((maxOf(row.top.value, minimumYDp) - rootBounds.top.value) * density).toInt().coerceAtLeast(0)
            val y1 = ((row.bottom - rootBounds.top).value * density).toInt().coerceAtMost(screen.height)
            var ink = 0
            for (y in y0 until y1) {
                val background = screen.getPixel(screen.width - 1, y)
                for (x in x0 until minOf(x1, screen.width / 2)) {
                    val pixel = screen.getPixel(x, y)
                    val contrast =
                        kotlin.math.abs(android.graphics.Color.red(pixel) - android.graphics.Color.red(background)) +
                            kotlin.math.abs(android.graphics.Color.green(pixel) - android.graphics.Color.green(background)) +
                            kotlin.math.abs(android.graphics.Color.blue(pixel) - android.graphics.Color.blue(background))
                    ink = maxOf(ink, contrast)
                }
            }
            return ink
        }

        fun assertOpaqueControl(
            screen: Bitmap,
            tag: String,
            color: Int,
        ) {
            val bounds = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()
            val left = ((bounds.left - rootBounds.left).value * density).toInt().coerceAtLeast(0)
            val right = ((bounds.right - rootBounds.left).value * density).toInt().coerceAtMost(screen.width)
            val top = ((bounds.top - rootBounds.top).value * density).toInt().coerceAtLeast(0)
            val bottom = ((bounds.bottom - rootBounds.top).value * density).toInt().coerceAtMost(screen.height)
            var opaquePixels = 0
            for (y in top until bottom) {
                for (x in left until right) {
                    if (screen.getPixel(x, y) == color) opaquePixels++
                }
            }
            assertTrue("$tag must retain its opaque native container color", opaquePixels > (right - left) * (bottom - top) / 8)
        }

        moveRowTo((rootBounds.top.value + rootBounds.bottom.value) / 2f)
        val center = root.captureToImage().asAndroidBitmap()
        val centerInk = rowInk(center)
        assertTrue("Center messages must retain visible ink", centerInk > 128)
        val centerBackground = center.getPixel(center.width - 1, center.height / 2)
        assertOpaqueControl(center, "chat_composer_send", sendColor)
        assertOpaqueControl(center, "chat_scroll_to_bottom_fab", fabColor)
        val header = compose.onNodeWithTag("chat_top_app_bar").getUnclippedBoundsInRoot()
        val centeredRow = crossingRow.getUnclippedBoundsInRoot()
        val rowHeight = (centeredRow.bottom - centeredRow.top).value
        val belowHeaderCenter = header.bottom.value + rowHeight / 2f + 8f
        moveRowTo(belowHeaderCenter)
        val readableRow = crossingRow.getUnclippedBoundsInRoot()
        assertTrue("The row must clear the measured title bar", readableRow.top >= compose.onNodeWithTag("chat_top_app_bar").getUnclippedBoundsInRoot().bottom)
        val belowHeader = root.captureToImage().asAndroidBitmap()
        val belowHeaderInk = rowInk(belowHeader)
        assertTrue("Messages below the title bar must remain fully opaque: top=$belowHeaderInk center=$centerInk", kotlin.math.abs(centerInk - belowHeaderInk) <= 2)
        assertEquals("The message mask must not erase the backing surface", centerBackground, belowHeader.getPixel(belowHeader.width - 1, ((belowHeaderCenter - rootBounds.top.value) * density).toInt()))
        center.recycle()
        belowHeader.recycle()
        moveRowTo((rootBounds.top.value + rootBounds.bottom.value) / 2f)
        val before = root.captureToImage().asAndroidBitmap()
        assertTrue("Scrolling back to the center must restore unchanged message ink", kotlin.math.abs(centerInk - rowInk(before)) <= 2)
        moveRowTo(rootBounds.bottom.value - navigationDp / 2f)
        val crossed = crossingRow.getUnclippedBoundsInRoot()
        val navigationTop = rootBounds.bottom - navigationDp.dp
        assertTrue("A real older row must cross the navigation band: $crossed", crossed.bottom > navigationTop && crossed.top < rootBounds.bottom)
        val after = root.captureToImage().asAndroidBitmap()
        val bottomInk = rowInk(after, navigationTop.value)
        assertTrue("Real scrolling message ink must attenuate at the bottom: bottom=$bottomInk center=$centerInk", bottomInk in 1 until centerInk / 2)
        assertEquals("The bottom mask must preserve the backing surface", centerBackground, after.getPixel(after.width - 1, after.height - 2))
        assertOpaqueControl(after, "chat_composer_send", sendColor)
        assertOpaqueControl(after, "chat_scroll_to_bottom_fab", fabColor)
        assertJumpBesideComposer()
        assertTrue("Jump must clear the navigation band", jumpBounds().bottom <= navigationTop)
        val left = ((crossed.left - rootBounds.left).value * density).toInt().coerceIn(0, after.width - 1)
        val right = ((crossed.right - rootBounds.left).value * density).toInt().coerceIn(left + 1, after.width)
        val top = ((maxOf(crossed.top, navigationTop) - rootBounds.top).value * density).toInt().coerceIn(0, after.height - 1)
        val bottom = ((minOf(crossed.bottom, rootBounds.bottom) - rootBounds.top).value * density).toInt().coerceIn(top + 1, after.height)
        var paintedPixels = 0
        for (y in top until bottom) {
            for (x in left until right) {
                if (before.getPixel(x, y) != after.getPixel(x, y)) paintedPixels++
            }
        }
        assertTrue("The real row must paint pixels beneath the gesture handle, not merely report unclipped bounds", paintedPixels > 16)
        val proof = File("build/reports/ui/gesture-navigation-scroll.png")
        requireNotNull(proof.parentFile).mkdirs()
        proof.outputStream().use { after.compress(Bitmap.CompressFormat.PNG, 100, it) }
        before.recycle()
        after.recycle()

        val input = compose.onNodeWithTag("chat_composer_input_row")
        val dockedWidth = input.getUnclippedBoundsInRoot().width
        timeline.performScrollToIndex(0)
        val latestWidth = input.getUnclippedBoundsInRoot().width
        assertEquals(56f, (latestWidth - dockedWidth).value, 1f)
        for (imeDp in listOf(120, 240, 120, 0)) {
            dispatchInsets(imeDp)
            val keyboardHost = host.getUnclippedBoundsInRoot()
            val expectedBottom = rootBounds.bottom.value - imeDp
            assertEquals("Timeline follows only the IME inset", expectedBottom, timeline.getUnclippedBoundsInRoot().bottom.value, 1f)
            assertEquals("Host follows the same IME viewport", expectedBottom, keyboardHost.bottom.value, 1f)
            assertEquals("Consumed IME must not leave extra navigation padding", (restingHost.bottom - restingHost.top).value - if (imeDp > 0) navigationDp else 0f, (keyboardHost.bottom - keyboardHost.top).value, 1f)
            assertEquals("Composer window position subtracts keyboard but never both keyboard and navigation", restingPill.bottom.value - if (imeDp > 0) imeDp - navigationDp else 0f, pill.getUnclippedBoundsInRoot().bottom.value, 1f)
            assertNewestClearsHost()
            assertEquals("IME changes must not resize the held draft horizontally", latestWidth, input.getUnclippedBoundsInRoot().width)
        }
    }

    @Test
    fun nativeBottomPaddingTracksEachMeasuredPaneAndHostChange() {
        val paneHeight = mutableStateOf(800.dp)
        val hostHeight = mutableStateOf(368.dp)
        var pixelsPerDp = 0f
        lateinit var timeline: LazyListState
        compose.setContent {
            val density = LocalDensity.current
            pixelsPerDp = density.density
            val items = remember { flowOf(PagingData.from(headerHistory())) }.collectAsLazyPagingItems()
            val listState = rememberLazyListState()
            SideEffect { timeline = listState }
            MotdTheme(dynamicColor = false) {
                Scaffold(
                    modifier = Modifier.height(paneHeight.value).fillMaxWidth(),
                    contentWindowInsets = WindowInsets(0),
                    bottomBar = { Box(Modifier.height(hostHeight.value).fillMaxWidth()) },
                ) { padding ->
                    MessageList(
                        items = items,
                        listState = listState,
                        networkId = buffer.networkId,
                        readMarkerTime = null,
                        bottomContentPadding = padding,
                        onLongPress = {},
                        onReply = {},
                        onReact = { _, _ -> },
                        onOpenMedia = { _, _ -> },
                        onRetry = {},
                        loadPreview = { _, _ -> null },
                        richContentReady = false,
                        showImages = false,
                        showLinkPreviews = false,
                        onOpenLink = {},
                        onOpenPalette = { _, _ -> },
                        modifier =
                            Modifier.drawWithContent {
                                val layout = listState.layoutInfo
                                val expectedPane = with(density) { paneHeight.value.roundToPx() }
                                val expectedPadding = with(density) { (hostHeight.value + 8.dp).roundToPx() }
                                // Native layout may place a cached child before remeasuring it in the
                                // same traversal; only the final geometry reaching paint is user-visible.
                                assertEquals("The viewport must retain the entire measured pane", expectedPane, layout.viewportSize.height)
                                assertEquals("The list must use this measure's host height, not the previous frame", expectedPadding, layout.beforeContentPadding)
                                drawContent()
                            },
                    )
                }
            }
        }
        compose.waitForIdle()
        val restingNewestFoot = compose.runOnIdle { timeline.layoutInfo.viewportSize.height - timeline.layoutInfo.beforeContentPadding }
        // Complementary keyboard/picker travel must keep the newest foot still on every paint.
        for ((pane, host) in listOf(780 to 348, 740 to 308, 700 to 268, 740 to 308, 780 to 348, 800 to 368)) {
            compose.runOnIdle {
                paneHeight.value = pane.dp
                hostHeight.value = host.dp
            }
            // Native placement requires Android traversal, not only advancing the Compose clock.
            compose.waitForIdle()
            compose.runOnIdle {
                assertEquals(Math.round(pane * pixelsPerDp), timeline.layoutInfo.viewportSize.height)
                assertEquals(Math.round((host + 8) * pixelsPerDp), timeline.layoutInfo.beforeContentPadding)
                assertEquals(restingNewestFoot, timeline.layoutInfo.viewportSize.height - timeline.layoutInfo.beforeContentPadding)
            }
        }
        // A multiline clear changes only host height; the same native getter must still remeasure.
        compose.runOnIdle { hostHeight.value = 148.dp }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(Math.round(156 * pixelsPerDp), timeline.layoutInfo.beforeContentPadding)
        }
    }

    @Test
    fun measuredBottomHostTracksDraftReplyToolsPickerAndLowerPanels() {
        var draft by mutableStateOf(ComposerDraftState(hydrated = true, revision = 1))
        var reply by mutableStateOf<MessageEntity?>(null)
        var ebooksRoom by mutableStateOf<Long?>(null)
        var voice by mutableStateOf(VoiceMessageUiState())
        var contentHeight by mutableStateOf<Dp?>(null)
        setContent(
            draft = { draft },
            pages = flowOf(PagingData.from(headerHistory())),
            chatBuffer = { ebooksBuffer },
            replyTo = { reply },
            parted = true,
            ebooksHelperRoomId = { ebooksRoom },
            voiceState = { voice },
            contentHeight = { contentHeight },
            memberNicks = listOf("alice", "alex"),
            onDraftChanged = { draft = draft.copy(text = it, revision = draft.revision + 1) },
            onSubmit = { _, _ -> },
        )
        val timeline = compose.onNodeWithTag("chat_timeline")

        fun assertNewestAboveHost(): Float {
            timeline.performScrollToIndex(0)
            compose.waitForIdle()
            val viewport = timeline.getUnclippedBoundsInRoot()
            val host = compose.onNodeWithTag("chat_bottom_host").getUnclippedBoundsInRoot()
            val newest = compose.onNodeWithTag("chat_message_header-100", useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertEquals(host.bottom.value, viewport.bottom.value, 0.5f)
            assertTrue("Measured content padding must clear every occupied lower panel", newest.bottom <= host.top)
            return (host.bottom - host.top).value
        }

        fun assertPanelCleared(tag: String) {
            val panel = compose.onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
            val host = compose.onNodeWithTag("chat_bottom_host").getUnclippedBoundsInRoot()
            val newest = compose.onNodeWithTag("chat_message_header-100", useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue("$tag must be included in the measured bottom host", panel.top >= host.top && panel.bottom <= host.bottom)
            assertTrue("$tag must not cover the resting newest message", newest.bottom <= host.top)
        }
        val collapsed = assertNewestAboveHost()
        assertPanelCleared("chat_parted_banner")
        compose.runOnIdle { draft = draft.copy(text = "first\nsecond\nthird", revision = draft.revision + 1) }
        val multiline = assertNewestAboveHost()
        assertTrue("A multiline draft must increase the occupied host", multiline > collapsed)
        compose.runOnIdle { reply = headerHistory().first().copy(text = "Reply context") }
        val withReply = assertNewestAboveHost()
        assertTrue("The reply banner must increase the occupied host", withReply > multiline)
        val pill = compose.onNodeWithTag("chat_composer_pill").assertIsDisplayed().getUnclippedBoundsInRoot()
        compose.onNodeWithTag("chat_composer_tools").performClick()
        assertEquals("The shoulder does not change the chat inset", withReply, assertNewestAboveHost(), 0.5f)
        val tools = compose.onNodeWithTag("chat_composer_format_toolbar").getUnclippedBoundsInRoot()
        val context = compose.onNodeWithText("Reply context").assertIsDisplayed().getUnclippedBoundsInRoot()
        val parted = compose.onNodeWithTag("chat_parted_banner").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Both the reply and the rejoin controls clear the shoulder", parted.bottom <= context.top && context.bottom <= tools.top)
        assertEquals(8f, (pill.top - tools.bottom).value, 1f)
        assertEquals(pill, compose.onNodeWithTag("chat_composer_pill").getUnclippedBoundsInRoot())
        compose.onNodeWithTag("chat_composer_emoji").performTouchInput { click() }
        compose.onNodeWithTag("chat_composer_emoji_picker").assertIsDisplayed()
        val withPicker = assertNewestAboveHost()
        assertTrue("The picker replacement must increase the occupied host", withPicker > withReply)
        val row = compose.onNodeWithTag("chat_composer_input_row").getUnclippedBoundsInRoot()
        val picker = compose.onNodeWithTag("chat_composer_emoji_panel").getUnclippedBoundsInRoot()
        assertEquals((row.bottom + 6.dp).value, picker.top.value, 0.5f)
        compose.onNodeWithTag("chat_composer_field").performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(withReply, assertNewestAboveHost(), 1f)
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("first\nsecond\nthird")
        compose.runOnIdle { ebooksRoom = buffer.id }
        val withEbooks = assertNewestAboveHost()
        assertPanelCleared("chat_ebooks_help")
        assertPanelCleared("chat_ebooks_open_results")
        assertPanelCleared("chat_ebooks_dcc_offers")
        assertTrue("Eligible ebooks controls must increase the occupied host", withEbooks > withReply)
        compose.runOnIdle { voice = VoiceMessageUiState(recording = VoiceRecordingUi(elapsedMs = 1_000, locked = true)) }
        compose.onNodeWithTag("voice_recording_panel").assertIsDisplayed()
        assertEquals("Pinning a recording must not resize the timeline", withEbooks, assertNewestAboveHost(), 1f)
        compose.runOnIdle {
            voice = VoiceMessageUiState()
            ebooksRoom = null
            reply = null
            draft = draft.copy(text = "al", revision = draft.revision + 1)
        }
        // Autocomplete is a Popup above the host, not part of its measured content inset.
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("autocomplete_panel").fetchSemanticsNodes().isNotEmpty() }
        val hostBeforePopup = assertNewestAboveHost()
        val popup = compose.onNodeWithTag("autocomplete_panel").getUnclippedBoundsInRoot()
        val inputRow = compose.onNodeWithTag("chat_composer_input_row").getUnclippedBoundsInRoot()
        assertTrue(popup.bottom <= inputRow.top)
        assertEquals(collapsed, hostBeforePopup, 1f)
        // This is the same available-height change that consumed IME insets impose on ChatContent.
        compose.runOnIdle { contentHeight = 580.dp }
        assertEquals(collapsed, assertNewestAboveHost(), 1f)
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("al")
    }

    @Test
    fun entryProgressYieldsToFailureAndTerminalEmpty() {
        val terminal = LoadState.NotLoading(endOfPaginationReached = true)

        fun page(refresh: LoadState) = PagingData.from(emptyList<MessageEntity>(), sourceLoadStates = LoadStates(refresh, terminal, terminal))

        val pages = MutableStateFlow(page(LoadState.Loading))
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = pages,
            entryState = { EntryPositionState.Pending },
            onSubmit = { _, _ -> },
        )
        val progress = compose.onNodeWithTag("chat_entry_progress")
        val retry = compose.onNodeWithTag(CHAT_HISTORY_SYNC_RETRY_TAG)
        val empty = compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.chat_empty_title))
        progress.assertIsDisplayed()
        empty.assertDoesNotExist()
        compose.runOnIdle { pages.value = page(LoadState.Error(IllegalStateException("fixture"))) }
        retry.assertIsDisplayed()
        progress.assertDoesNotExist()
        compose.runOnIdle { pages.value = page(terminal) }
        empty.assertIsDisplayed()
        progress.assertDoesNotExist()
        retry.assertDoesNotExist()
        compose.onNodeWithTag("chat_scroll_to_bottom_fab").assertDoesNotExist()
    }

    @Test
    @Config(sdk = [35])
    fun entryReadinessPaintsFullyAndRoutesBodyMentionTouchOnTheNextFrame() {
        val row =
            MessageEntity(
                id = 701,
                bufferId = buffer.id,
                serverTime = 100,
                sender = "entry-peer",
                kind = MessageKind.PRIVMSG,
                text = "Hello body-peer",
                dedupKey = "entry-paint",
            )
        var target by mutableStateOf<ChatPositionTarget?>(null)
        var entry by mutableStateOf<EntryPositionState>(EntryPositionState.Pending)
        var positionsHandled = 0
        val senderClicks = mutableListOf<String>()
        val wallpaperColor = Color.GREEN

        fun page(
            messages: List<MessageEntity>,
            refresh: LoadState,
        ) = PagingData.from(
            messages,
            sourceLoadStates =
                LoadStates(
                    refresh = refresh,
                    prepend = LoadState.NotLoading(endOfPaginationReached = messages.isNotEmpty()),
                    append = LoadState.NotLoading(endOfPaginationReached = messages.isNotEmpty()),
                ),
        )

        val pages = MutableStateFlow(page(listOf(row), LoadState.NotLoading(endOfPaginationReached = false)))
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = pages,
            chatWallpaper =
                WallpaperRenderSpec(
                    WallpaperSelection(ChatWallpaperPreset.PATTERN),
                    WallpaperPattern(seed = 0, background = wallpaperColor, icons = emptyList()),
                ),
            surfaceEffects = SurfaceEffects(surfaces = mapOf(EffectSurface.CHAT_HEADER to SurfaceEffect(opacityPercent = 10, blurPercent = 100))),
            knownNicks = setOf("body-peer"),
            initialTarget = { target },
            entryState = { entry },
            onInitialPositionHandled = {
                positionsHandled++
                target = null
                entry = EntryPositionState.Settled
            },
            onSenderClick = { senderClicks += it },
            nicknameTapAction = NicknameTapAction.USER_MENU,
            onSubmit = { _, _ -> },
        )
        compose.mainClock.autoAdvance = false
        val root = compose.onNodeWithTag("chat_surface_root")
        val message = compose.onNodeWithTag("chat_message_701", useUnmergedTree = true)
        val body = compose.onNodeWithText(row.text, useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        body.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val mentionCenter = layouts.single().getBoundingBox(row.text.indexOf("body-peer") + 2).center
        val bounds = message.fetchSemanticsNode().boundsInRoot
        val rootBounds = root.fetchSemanticsNode().boundsInRoot
        val header = compose.onNodeWithTag("chat_top_app_bar", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val headerY = (header.top - rootBounds.top).toInt()

        fun paintedRow(screen: Bitmap): Bitmap =
            Bitmap.createBitmap(
                screen,
                (bounds.left - rootBounds.left).toInt(),
                (bounds.top - rootBounds.top).toInt(),
                bounds.width.toInt(),
                bounds.height.toInt(),
            )

        fun timelinePixel(screen: Bitmap): Int = screen.getPixel(screen.width * 3 / 4, screen.height / 2)

        fun headerGreenSignal(screen: Bitmap): Int {
            val pixel = screen.getPixel(screen.width * 2 / 3, headerY)
            return Color.green(pixel) - maxOf(Color.red(pixel), Color.blue(pixel))
        }

        fun Bitmap.onlyContains(color: Int): Boolean {
            val pixels = IntArray(width * height)
            getPixels(pixels, 0, width, 0, 0, width, height)
            return pixels.all { it == color }
        }

        compose.onNodeWithTag(CHAT_ENTRY_VEIL_TAG).assertExists()
        val progress = compose.onNodeWithTag("chat_entry_progress")
        progress.assertIsDisplayed().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        // Capture the root, not the row's layer: parent alpha must affect these real pixels.
        val pending = root.captureToImage().asAndroidBitmap()
        val neutral = timelinePixel(pending)
        val pendingHeaderSignal = headerGreenSignal(pending)
        assertFalse("Pending timeline must not paint wallpaper", neutral == wallpaperColor)
        assertTrue("Pending rows must not paint over the neutral timeline", paintedRow(pending).onlyContains(neutral))
        assertTrue("Pending wallpaper must not bleed through the blurred header", pendingHeaderSignal < 8)
        body.performTouchInput { click(mentionCenter) }
        body.performTouchInput { longClick(mentionCenter) }
        compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
        compose.runOnIdle {
            assertTrue("Hidden timeline input must still be blocked", senderClicks.isEmpty())
            target = ChatPositionTarget(index = 0, expectedEventId = row.id, forceScrollOnEntry = true)
        }
        // Observe actual materialization/identity/placement completion, never the overlay's removal
        // (which used to wait another 210ms and would make a fade regression pass).
        // MainTestClock.advanceTimeUntil runs its loop on the UI thread without draining Android
        // measure/layout. Drive one frame at a time and drain the paused looper as the other entry
        // regressions do; otherwise the exact row's requested placement can never complete.
        val placementDeadline = compose.mainClock.currentTime + 1_000
        while (positionsHandled == 0 && compose.mainClock.currentTime < placementDeadline) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        assertEquals("The real exact-row placement must settle before reveal", 1, positionsHandled)
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        val firstReady = root.captureToImage().asAndroidBitmap()
        val ready = paintedRow(firstReady)
        assertEquals("Wallpaper must paint on the first ready frame", wallpaperColor, timelinePixel(firstReady))
        assertFalse("Readiness must paint messages, not just expose semantics", ready.onlyContains(wallpaperColor))
        progress.assertDoesNotExist()
        compose.onNodeWithTag(CHAT_ENTRY_VEIL_TAG).assertDoesNotExist()
        val readyFrame = compose.mainClock.currentTime
        // The click helper advances gesture time by one frame; inject the ready-frame touch directly.
        body.performTouchInput {
            down(mentionCenter)
            up()
        }
        compose.runOnIdle { assertEquals(listOf("body-peer"), senderClicks) }
        assertEquals("Touch must be accepted without advancing the animation clock", readyFrame, compose.mainClock.currentTime)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(bounds, message.fetchSemanticsNode().boundsInRoot)
        val settled = root.captureToImage().asAndroidBitmap()
        assertTrue("The first ready frame must already have full opacity", ready.sameAs(paintedRow(settled)))
        assertTrue("Wallpaper must reach the actual header blur, even at the top edge faded to canvas", headerGreenSignal(settled) > pendingHeaderSignal + 8)

        compose.mainClock.autoAdvance = true
        compose.runOnIdle { pages.value = page(emptyList(), LoadState.Loading) }
        message.assertDoesNotExist()
        assertEquals("A later refresh must not hide the already-revealed wallpaper", wallpaperColor, timelinePixel(root.captureToImage().asAndroidBitmap()))
        progress.assertDoesNotExist()
    }

    @Test
    @Config(sdk = [26])
    fun selfContinuationBodyMentionRoutesWithoutHeaderStyleOrColorsAndNotWhileSelecting() = assertSelfContinuationMentionSelection(NickMentionStyle.NONE)

    @Test
    @Config(sdk = [26])
    fun paddedSelfContinuationMentionDismissesSelectionBeforeRoutingProfile() = assertSelfContinuationMentionSelection(NickMentionStyle.CHIP)

    private fun assertSelfContinuationMentionSelection(style: NickMentionStyle) {
        val application = RuntimeEnvironment.getApplication()
        shadowOf(application).grantPermissions("${application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")

        val row =
            MessageEntity(
                id = 702,
                bufferId = buffer.id,
                serverTime = 101,
                sender = "me",
                isSelf = true,
                kind = MessageKind.PRIVMSG,
                text = "Hello @body-peer",
                dedupKey = "self-mention",
            )
        val older = row.copy(id = 703, serverTime = 100, text = "Previous @other-peer https://example.org/profile", dedupKey = "self-older")
        val profileClicks = mutableListOf<String>()
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = flowOf(PagingData.from(listOf(row, older))),
            knownNicks = setOf("body-peer", "other-peer"),
            nickMentionStyle = style,
            nickColorsEnabled = false,
            onSenderClick = { profileClicks += it },
            nicknameTapAction = NicknameTapAction.USER_MENU,
            onSubmit = { _, _ -> },
        )
        val body = compose.onNodeWithText(row.text, useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        body.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val mentionCenter =
            if (style == NickMentionStyle.CHIP) {
                layouts
                    .single()
                    .placeholderRects
                    .single()!!
                    .center
            } else {
                layouts.single().getBoundingBox(row.text.indexOf("body-peer") + 2).center
            }
        compose
            .onNode(
                hasText("me") and hasAnyAncestor(hasTestTag("chat_message_702")),
                useUnmergedTree = true,
            ).assertDoesNotExist()
        body.performTouchInput { click(mentionCenter) }
        compose.runOnIdle { assertEquals(listOf("body-peer"), profileClicks) }
        val olderBody = compose.onNodeWithText(older.text, useUnmergedTree = true)
        val olderLayouts = mutableListOf<TextLayoutResult>()
        olderBody.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(olderLayouts) }
        val olderMentionCenter =
            if (style == NickMentionStyle.CHIP) {
                olderLayouts
                    .single()
                    .placeholderRects
                    .single()!!
                    .center
            } else {
                olderLayouts.single().getBoundingBox(older.text.indexOf("other-peer") + 2).center
            }
        val urlCenter = olderLayouts.single().getBoundingBox(older.text.indexOf("https://") + 2).center
        olderBody.performTouchInput { longClick(urlCenter) }
        compose.onNodeWithTag("link_action_sheet").assertIsDisplayed()
        compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("body-peer"), profileClicks) }
        compose
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.Dismiss) { it() }
        compose.onNodeWithTag("link_action_sheet").assertDoesNotExist()
        olderBody.performTouchInput { longClick(olderMentionCenter) }
        compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("body-peer", "other-peer"), profileClicks) }
        val plainCenter = olderLayouts.single().getBoundingBox(older.text.indexOf("Previous") + 2).center
        olderBody.performTouchInput { longClick(plainCenter) }
        compose.onNodeWithTag("message_action_sheet").assertIsDisplayed()
        compose.onNodeWithTag("message_action_select_text").performScrollTo().performClick()
        compose.onNodeWithTag("message_selection_text").assertTextEquals(older.text)
        val selectedLayouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("message_selection_text").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(selectedLayouts) }
        assertTrue("Selected body uses plain native text", selectedLayouts.single().placeholderRects.isEmpty())
        val selectedText = selectedLayouts.single().layoutInput.text
        assertTrue("Selected body does not expose clickable links", selectedText.getLinkAnnotations(0, selectedText.length).isEmpty())
        val nativeHandles =
            SemanticsMatcher("native selection handle") { node ->
                node.config.any { it.key.name == "SelectionHandleInfo" }
            }
        compose.waitUntil(5_000) {
            compose.onAllNodes(nativeHandles, useUnmergedTree = true).fetchSemanticsNodes().size == 2
        }
        body.performTouchInput { click(mentionCenter) }
        compose.runOnIdle { assertEquals(listOf("body-peer", "other-peer"), profileClicks) }
        compose.onNodeWithTag("message_selection").assertDoesNotExist()
        compose.onNodeWithTag("message_selection_text").assertDoesNotExist()
        compose.onAllNodes(nativeHandles, useUnmergedTree = true).assertCountEquals(0)
        body.performTouchInput { click(mentionCenter) }
        compose.runOnIdle { assertEquals(listOf("body-peer", "other-peer", "body-peer"), profileClicks) }
    }

    @Test
    fun unreadEntryUsesFinalHistoryViewportBeforeTargetClears() {
        assertUnreadEntryUsesFinalViewport(firstUnreadIndex = 50, clampedAtBottom = false)
    }

    @Test
    fun shallowUnreadEntryUsesExpandedViewportBeforeTargetClears() {
        assertUnreadEntryUsesFinalViewport(firstUnreadIndex = 1, clampedAtBottom = true)
    }

    @Test
    fun unreadEntryKeepsExpandedViewportWhenTitleBarCollapseIsDisabled() {
        assertUnreadEntryUsesFinalViewport(firstUnreadIndex = 50, clampedAtBottom = false, collapseTitleBar = false)
    }

    @Test
    fun unreadEntryUsesUpdatedTitleBarPreferenceWhileWaitingForHistory() {
        assertUnreadEntryUsesFinalViewport(firstUnreadIndex = 50, clampedAtBottom = false, collapseTitleBar = false, changeCollapseWhileLoading = true)
    }

    private fun assertUnreadEntryUsesFinalViewport(
        firstUnreadIndex: Int,
        clampedAtBottom: Boolean,
        collapseTitleBar: Boolean = true,
        changeCollapseWhileLoading: Boolean = false,
    ) {
        val history = headerHistory()
        val firstUnread = history[firstUnreadIndex]
        val marker = history[firstUnreadIndex + 1]
        var target by mutableStateOf<ChatPositionTarget?>(null)
        var entry by mutableStateOf<EntryPositionState>(EntryPositionState.Pending)
        var positionsHandled = 0
        var collapse by mutableStateOf(if (changeCollapseWhileLoading) true else collapseTitleBar)

        fun page(refresh: LoadState) =
            PagingData.from(
                history,
                sourceLoadStates =
                    LoadStates(
                        refresh = refresh,
                        prepend = LoadState.NotLoading(endOfPaginationReached = true),
                        append = LoadState.NotLoading(endOfPaginationReached = true),
                    ),
            )

        val pages = MutableStateFlow(page(if (changeCollapseWhileLoading) LoadState.Loading else LoadState.NotLoading(endOfPaginationReached = false)))
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            collapseTitleBar = { collapse },
            pages = pages,
            initialTarget = { target },
            entryState = { entry },
            unreadEntrySnapshot =
                UnreadEntrySnapshot(
                    marker = TimelineAnchor(marker.serverTime, marker.id, marker.timelineOrder),
                    loadedCount = firstUnreadIndex + 1,
                    lowerBound = false,
                ),
            // Keep the target until the test observes the completed placement, then consume it
            // together with Settled as the ViewModel does.
            onInitialPositionHandled = { positionsHandled++ },
            onSubmit = { _, _ -> },
        )
        compose.onNodeWithTag("chat_message_header-100", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag(CHAT_ENTRY_VEIL_TAG).assertExists()
        val bar = compose.onNodeWithTag("chat_top_app_bar", useUnmergedTree = true)
        val expandedHeight = bar.fetchSemanticsNode().boundsInRoot.height
        compose.runOnIdle {
            target =
                ChatPositionTarget(
                    index = firstUnreadIndex,
                    expectedEventId = firstUnread.id,
                    expectedMsgid = firstUnread.msgid,
                    serverTime = firstUnread.serverTime,
                    forceScrollOnEntry = true,
                    placeAtTop = true,
                )
        }
        // Robolectric's paused main looper is drained by waitForIdle, not waitUntil.
        compose.waitForIdle()
        if (changeCollapseWhileLoading) {
            compose.runOnIdle {
                assertEquals(0, positionsHandled)
                collapse = collapseTitleBar
            }
            compose.waitForIdle()
            compose.runOnIdle { pages.value = page(LoadState.NotLoading(endOfPaginationReached = false)) }
            compose.waitForIdle()
        }
        compose.waitUntil(5_000) { positionsHandled == 1 }
        compose.waitForIdle()
        val timeline = compose.onNodeWithTag("chat_timeline")
        val divider = compose.onNodeWithTag("chat_read_marker_divider", useUnmergedTree = true)
        val first = compose.onNodeWithTag("chat_message_${firstUnread.msgid}", useUnmergedTree = true)
        val second = compose.onNodeWithTag("chat_message_${history[firstUnreadIndex - 1].msgid}", useUnmergedTree = true)
        divider.assertIsDisplayed()
        first.assertIsDisplayed()
        second.assertIsDisplayed()
        val placedHeight = bar.fetchSemanticsNode().boundsInRoot.height
        val firstTop = first.fetchSemanticsNode().boundsInRoot.top
        val secondTop = second.fetchSemanticsNode().boundsInRoot.top
        val viewportTop = timeline.fetchSemanticsNode().boundsInRoot.top
        val dividerTop = divider.fetchSemanticsNode().boundsInRoot.top
        if (clampedAtBottom) {
            assertEquals("A shallow positive target must settle with expanded chrome", expandedHeight, placedHeight, 1f)
            assertTrue("The short unread run must remain clamped below the viewport top", dividerTop > viewportTop + 1f)
            compose.onNodeWithTag("chat_scroll_to_bottom_fab").assertDoesNotExist()
        } else {
            if (collapseTitleBar) {
                assertTrue("Unread placement must already use history chrome", placedHeight < expandedHeight)
            } else {
                assertEquals("Disabled title collapse keeps the expanded viewport", expandedHeight, placedHeight, 1f)
            }
            assertEquals("The unread boundary must top the unobscured viewport", bar.fetchSemanticsNode().boundsInRoot.bottom, dividerTop, 1f)
        }
        assertTrue(firstTop >= divider.fetchSemanticsNode().boundsInRoot.bottom)
        assertTrue(firstTop < secondTop)

        fun assertPlacementUnchanged() {
            first.assertIsDisplayed()
            second.assertIsDisplayed()
            assertEquals("Clearing the entry target must not resize the header", placedHeight, bar.fetchSemanticsNode().boundsInRoot.height, 1f)
            assertEquals("Settlement must not move the final viewport", viewportTop, timeline.fetchSemanticsNode().boundsInRoot.top, 1f)
            assertEquals("Settlement must not move the unread boundary", dividerTop, divider.fetchSemanticsNode().boundsInRoot.top, 1f)
            assertEquals("Settlement must not displace the first unread row", firstTop, first.fetchSemanticsNode().boundsInRoot.top, 1f)
            assertEquals("Settlement must not displace the next canonical row", secondTop, second.fetchSemanticsNode().boundsInRoot.top, 1f)
        }

        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            target = null
            entry = EntryPositionState.Settled
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        assertPlacementUnchanged()
        compose.mainClock.advanceTimeBy(64)
        compose.waitForIdle()
        assertPlacementUnchanged()
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        compose.onNodeWithTag(CHAT_ENTRY_VEIL_TAG).assertDoesNotExist()
        assertPlacementUnchanged()
        compose.runOnIdle {
            assertEquals(1, positionsHandled)
            assertEquals(null, target)
            assertEquals(EntryPositionState.Settled, entry)
        }
    }

    @Test
    fun nativePatternWallpaperStaysFixedWhileHistoryHeaderResizes() {
        val ref = WallpaperPatternRef(WallpaperPatternRefKind.STARTER, "motd")
        val wallpaper = resolveWallpaper(AppearanceConfig(wallpaper = WallpaperSelection(ChatWallpaperPreset.PATTERN, patternRef = ref)))
        val pattern = requireNotNull(wallpaper.pattern).copy(intensity = 100, ink = 0xff000000.toInt(), background = 0xffffffff.toInt())
        assertWallpaperAnchoredDuringHeaderResize(wallpaper.copy(pattern = pattern))
    }

    @Test
    fun nativeCroppedImageWallpaperStaysFixedWhileHistoryHeaderResizes() {
        val context = RuntimeEnvironment.getApplication()
        val directory = File(context.filesDir, CustomWallpaperStore.DIRECTORY).apply { mkdirs() }
        val file = File(directory, "${UUID.randomUUID()}.image")
        val bitmap = Bitmap.createBitmap(128, 256, Bitmap.Config.ARGB_8888)
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                bitmap.setPixel(x, y, android.graphics.Color.rgb(x * 255 / 127, y, 255 - y))
            }
        }
        try {
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
        val originalLoader = Coil.imageLoader(context)
        val loader = ImageLoader.Builder(context).allowHardware(false).build()
        Coil.setImageLoader(loader)
        try {
            assertWallpaperAnchoredDuringHeaderResize(WallpaperRenderSpec(WallpaperSelection(ChatWallpaperPreset.NONE, 100, file.name), null))
        } finally {
            Coil.setImageLoader(originalLoader)
            loader.shutdown()
            file.delete()
        }
    }

    private fun assertWallpaperAnchoredDuringHeaderResize(wallpaper: WallpaperRenderSpec) {
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = flowOf(PagingData.from(headerHistory())),
            chatWallpaper = wallpaper,
            onSubmit = { _, _ -> },
        )
        val root = compose.onNodeWithTag("chat_surface_root")
        val rootBounds = root.fetchSemanticsNode().boundsInRoot
        val bar = compose.onNodeWithTag("chat_top_app_bar", useUnmergedTree = true)
        val timeline = compose.onNodeWithTag("chat_timeline")

        fun headerHeight(): Float {
            val bounds = bar.getUnclippedBoundsInRoot()
            return (bounds.bottom - bounds.top).value
        }

        fun wallpaperPixels(): IntArray {
            assertEquals("The screen capture origin must not follow the header", rootBounds, root.fetchSemanticsNode().boundsInRoot)
            val screen = root.captureToImage().asAndroidBitmap()
            // Short fixture bubbles stay left; this fixed screen patch avoids chrome and messages.
            val width = screen.width / 8
            val height = screen.height / 4
            return IntArray(width * height).also {
                screen.getPixels(it, 0, width, screen.width * 3 / 4, screen.height / 4, width, height)
            }
        }

        // Wait for the real asynchronous tile/image, not a flat loading background or gradient.
        compose.waitUntil(10_000) {
            val pixels = wallpaperPixels()
            pixels.maxOf { it and 255 } - pixels.minOf { it and 255 } > 32
        }
        val expandedPixels = wallpaperPixels()
        val expandedHeight = headerHeight()
        compose.mainClock.autoAdvance = false
        timeline.performScrollToIndex(50)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(64)
        compose.waitForIdle()
        val intermediateHeight = headerHeight()
        assertTrue("The real titlebar must be partway through collapse", intermediateHeight < expandedHeight - 1f && intermediateHeight > expandedHeight - 15f)
        assertArrayEquals("Wallpaper moved during titlebar collapse", expandedPixels, wallpaperPixels())
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        val collapsedHeight = headerHeight()
        assertEquals("The real titlebar must finish collapsing", 16f, expandedHeight - collapsedHeight, 1f)
        assertArrayEquals("Wallpaper moved with the collapsed titlebar", expandedPixels, wallpaperPixels())
        timeline.performScrollToIndex(0)
        compose.mainClock.advanceTimeBy(64)
        compose.waitForIdle()
        val expandingHeight = headerHeight()
        assertTrue("Returning to latest must resize the real titlebar", expandingHeight > collapsedHeight + 1f && expandingHeight < expandedHeight - 1f)
        assertArrayEquals("Wallpaper moved during titlebar reexpansion", expandedPixels, wallpaperPixels())
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals("Latest must restore the expanded titlebar", expandedHeight, headerHeight(), 0.5f)
        assertArrayEquals("Wallpaper moved after titlebar reexpansion", expandedPixels, wallpaperPixels())
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun conversationLinksAreReachableFromBothHeadersButNotServerBuffers() {
        var currentBuffer by mutableStateOf(buffer)
        var linksOpened = 0
        var searches = 0
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = flowOf(PagingData.from(headerHistory())),
            chatBuffer = { currentBuffer },
            onOpenSearch = { searches++ },
            onOpenConversationLinks = { linksOpened++ },
            onSubmit = { _, _ -> },
        )
        val search = compose.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(R.string.chat_search))
        val overflow = compose.onNodeWithTag("chat_overflow")
        val links = compose.onNodeWithTag("chat_open_links")
        val compactSearch = compose.onNodeWithTag("chat_compact_search")
        val timeline = compose.onNodeWithTag("chat_timeline")

        search.performClick()
        overflow.performClick()
        links.assertIsDisplayed().performClick()
        timeline.performScrollToIndex(50)
        overflow.performClick()
        compactSearch.performClick()
        overflow.performClick()
        links.assertIsDisplayed().performClick()
        timeline.performScrollToIndex(0)

        compose.runOnIdle { currentBuffer = buffer.copy(type = BufferType.QUERY, displayName = "peer") }
        overflow.performClick()
        links.assertIsDisplayed().performClick()
        compose.runOnIdle { currentBuffer = buffer.copy(type = BufferType.SERVER, displayName = "server") }
        overflow.performClick()
        links.assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(3, linksOpened)
            assertEquals(2, searches)
        }
    }

    @Test
    @Config(sdk = [30, 34], shadows = [BubbleSettingsNotificationManager::class])
    fun chatOverflowOffersBubbleOnlyWhenAndroidAndAppAllowIt() {
        val application = RuntimeEnvironment.getApplication()
        shadowOf(application).grantPermissions("${application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        val manager = application.getSystemService(NotificationManager::class.java)
        val system = Shadow.extract<BubbleSettingsNotificationManager>(manager)
        val opened = mutableListOf<Long>()
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            onOpenConversationLinks = {},
            onOpenAsBubble = {
                opened += it
                false
            },
            onSubmit = { _, _ -> },
        )
        val overflow = compose.onNodeWithTag("chat_overflow")
        val bubble = compose.onNodeWithTag("chat_open_as_bubble")
        val links = compose.onNodeWithTag("chat_open_links")

        overflow.performClick()
        bubble.assertDoesNotExist()
        links.performClick()
        compose.runOnIdle {
            system.featureEnabled = true
            system.preference = NotificationManager.BUBBLE_PREFERENCE_NONE
        }
        overflow.performClick()
        bubble.assertDoesNotExist()
        links.performClick()
        compose.runOnIdle { system.preference = NotificationManager.BUBBLE_PREFERENCE_SELECTED }
        overflow.performClick()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            bubble.assertIsDisplayed().performClick()
            compose.onNodeWithText(application.getString(R.string.chat_bubble_unavailable)).assertIsDisplayed()
            compose.runOnIdle { assertEquals(listOf(buffer.id), opened) }
        } else {
            bubble.assertDoesNotExist()
            compose.runOnIdle { assertTrue(opened.isEmpty()) }
        }
    }

    @Implements(NotificationManager::class)
    class BubbleSettingsNotificationManager : ShadowNotificationManager() {
        var featureEnabled = false
        var preference = NotificationManager.BUBBLE_PREFERENCE_ALL

        @Implementation
        protected fun areBubblesEnabled(): Boolean = featureEnabled

        @Implementation
        protected fun getBubblePreference(): Int = preference
    }

    @Test
    fun disablingTitleBarCollapseKeepsToolbarActionsWhileReadingHistory() {
        var collapse by mutableStateOf(false)
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = flowOf(PagingData.from(headerHistory())),
            collapseTitleBar = { collapse },
            memberCount = 42,
            onSubmit = { _, _ -> },
        )
        val bar = compose.onNodeWithTag("chat_top_app_bar", useUnmergedTree = true)
        val title = compose.onNodeWithTag("chat_title")
        val expandedHeight = bar.getUnclippedBoundsInRoot().height
        val timeline = compose.onNodeWithTag("chat_timeline")
        timeline.performScrollToIndex(50)
        title.assertHasClickAction()
        assertHistoryHeaderControls()
        assertJumpBesideComposer()
        assertEquals(expandedHeight, bar.getUnclippedBoundsInRoot().height)

        compose.runOnIdle { collapse = true }
        title.assertHasNoClickAction()
        assertHistoryHeaderControls()
        assertJumpBesideComposer()
        assertEquals(16f, (expandedHeight - bar.getUnclippedBoundsInRoot().height).value, 1f)
        compose.runOnIdle { collapse = false }
        title.assertHasClickAction()
        assertHistoryHeaderControls()
        assertEquals(expandedHeight, bar.getUnclippedBoundsInRoot().height)
        timeline.performScrollToIndex(0)
        compose.onNodeWithTag("chat_scroll_to_bottom_fab").assertDoesNotExist()
        compose.onNodeWithTag("chat_overflow").assertIsDisplayed().performClick()
        compose.onAllNodesWithTag("chat_overflow_menu").assertCountEquals(1)
    }

    @Test
    fun historyHeaderAnimatesPreservesItsAnchorAndRestoresOnlyAtLatest() {
        val history = headerHistory()
        val pages = MutableStateFlow(PagingData.from(history))
        var connection by mutableStateOf<IrcClientState>(IrcClientState.Ready("me", emptySet(), emptyMap()))
        var headerBuffer by mutableStateOf(buffer)
        var backs = 0
        var details = 0
        var searches = 0
        var invites = 0
        setContent(
            liveConnection = { connection },
            draft = { ComposerDraftState(hydrated = true) },
            pages = pages,
            memberCount = 42,
            chatBuffer = { headerBuffer },
            onBack = { backs++ },
            onOpenChannelInfo = {
                assertEquals(buffer.id, it)
                details++
            },
            onOpenSearch = {
                assertEquals(buffer.id, it)
                searches++
            },
            onInviteUser = { invites++ },
            onSubmit = { _, _ -> },
        )
        val bar = compose.onNodeWithTag("chat_top_app_bar", useUnmergedTree = true)

        fun headerHeight(): Float {
            val bounds = bar.getUnclippedBoundsInRoot()
            return (bounds.bottom - bounds.top).value
        }

        fun assertMemberLayout(inline: Boolean) {
            val titleText = compose.onNodeWithText(headerBuffer.displayName, useUnmergedTree = true).assertIsDisplayed()
            val memberText = compose.onNodeWithText("42 members", useUnmergedTree = true).assertIsDisplayed()
            val titleBounds = titleText.getUnclippedBoundsInRoot()
            val memberBounds = memberText.getUnclippedBoundsInRoot()
            if (inline) {
                assertEquals("Compact members must sit beside the title with a readable gap", 8f, (memberBounds.left - titleBounds.right).value, 0.5f)
                val baselines =
                    listOf(titleText, memberText).map { node ->
                        val layouts = mutableListOf<TextLayoutResult>()
                        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                        node.fetchSemanticsNode().boundsInRoot.top + layouts.single().firstBaseline
                    }
                assertEquals("Compact title and count must share the same baseline", baselines.first(), baselines.last(), 1f)
            } else {
                assertTrue("Expanded members must remain below the title", memberBounds.top >= titleBounds.bottom)
                assertEquals("Expanded members must align with the title", titleBounds.left.value, memberBounds.left.value, 0.5f)
            }
            val barBounds = bar.getUnclippedBoundsInRoot()
            assertTrue("The complete member count must stay inside the bar", memberBounds.left >= barBounds.left && memberBounds.right <= barBounds.right && memberBounds.top >= barBounds.top && memberBounds.bottom <= barBounds.bottom)
        }
        val title = compose.onNodeWithTag("chat_title")
        val timeline = compose.onNodeWithTag("chat_timeline")
        val resources = RuntimeEnvironment.getApplication().resources
        val back = compose.onNodeWithContentDescription(resources.getString(R.string.chat_back))
        val search = compose.onNodeWithContentDescription(resources.getString(R.string.chat_search))
        val overflow = compose.onNodeWithTag("chat_overflow")
        val expandedHeight = headerHeight()
        title.assertHeightIsAtLeast(48.dp)
        assertHistoryHeaderControls()
        back.performClick()
        search.assertHeightIsAtLeast(48.dp)
        assertMemberLayout(inline = false)
        compose.mainClock.autoAdvance = false
        timeline.performScrollToIndex(50)
        compose.waitForIdle()
        val anchor = compose.onNodeWithTag("chat_message_header-50", useUnmergedTree = true)
        anchor.assertIsDisplayed()
        val anchorBottom = anchor.getUnclippedBoundsInRoot().bottom.value
        compose.mainClock.advanceTimeBy(64)
        compose.waitForIdle()
        val intermediateHeight = headerHeight()
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        val compactHeight = headerHeight()
        assertTrue("The actual bar must have an intermediate layout height", intermediateHeight < expandedHeight - 1f && intermediateHeight > compactHeight + 1f)
        assertEquals(16f, expandedHeight - compactHeight, 1f)
        assertEquals("Header resizing moved the canonical history row", anchorBottom, anchor.getUnclippedBoundsInRoot().bottom.value, 0.5f)
        compose.mainClock.autoAdvance = true
        title.assertHeightIsEqualTo(48.dp).assertHasNoClickAction()
        assertMemberLayout(inline = true)
        val longTitle = "#a-long-conversation-title-that-must-ellipsize-without-hiding-the-member-count"
        compose.runOnIdle { headerBuffer = buffer.copy(displayName = longTitle) }
        assertMemberLayout(inline = true)
        val titleLayouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(longTitle, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(titleLayouts) }
        assertTrue("A long compact title must ellipsize to leave room for members", titleLayouts.single().isLineEllipsized(0))
        val memberLayouts = mutableListOf<TextLayoutResult>()
        val memberText = compose.onNodeWithText("42 members", useUnmergedTree = true)
        memberText.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(memberLayouts) }
        val memberLayout = memberLayouts.single()
        val memberSize = memberText.fetchSemanticsNode().size
        val memberLine = Rect(memberLayout.getLineLeft(0), memberLayout.getLineTop(0), memberLayout.getLineRight(0), memberLayout.getLineBottom(0))
        val memberDiagnostic =
            "node=$memberSize, layout=${memberLayout.size}, paragraph=${memberLayout.multiParagraph.width}x${memberLayout.multiParagraph.height}, " +
                "line=$memberLine, constraints=${memberLayout.layoutInput.constraints}"
        // String Text semantics reconstruct a wider paragraph; test its painted line against the real node.
        assertFalse("The member count must not omit lines: $memberDiagnostic", memberLayout.multiParagraph.didExceedMaxLines)
        assertFalse("The member count must not ellipsize: $memberDiagnostic", memberLayout.isLineEllipsized(0))
        assertEquals("The complete member count must be laid out: $memberDiagnostic", "42 members".length, memberLayout.getLineEnd(0, visibleEnd = true))
        assertTrue(
            "A long compact title must not clip any of the member count: $memberDiagnostic",
            memberLine.left >= 0f && memberLine.top >= 0f && memberLine.right <= memberSize.width && memberLine.bottom <= memberSize.height,
        )
        compose.runOnIdle { headerBuffer = buffer }
        val avatarBounds = compose.onNodeWithTag("chat_header_avatar", useUnmergedTree = true).assertHeightIsEqualTo(20.dp).getUnclippedBoundsInRoot()
        val titleBounds = compose.onNodeWithText(buffer.displayName, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals("Compact identity must stay close to its avatar", 8f, (titleBounds.left - avatarBounds.right).value, 0.5f)
        assertEquals(
            "The compact avatar must be centered below the status-bar inset",
            bar.getUnclippedBoundsInRoot().bottom.value - 24f,
            (avatarBounds.top.value + avatarBounds.bottom.value) / 2f,
            0.5f,
        )
        assertHistoryHeaderControls()
        assertJumpBesideComposer()
        search.assertDoesNotExist()
        back.performClick()
        compose.onNodeWithTag("chat_overflow_menu").assertDoesNotExist()
        overflow.performClick()
        compose.onAllNodesWithTag("chat_overflow_menu").assertCountEquals(1)
        compose.onNodeWithText(resources.getString(R.string.chat_back)).assertDoesNotExist()
        compose.onNodeWithTag("chat_compact_details").assertHeightIsAtLeast(48.dp).performClick()
        overflow.performClick()
        compose.onNodeWithTag("chat_compact_search").assertHeightIsAtLeast(48.dp).performClick()
        overflow.performClick()
        compose.onNodeWithTag("chat_invite_user").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(2, backs)
            assertEquals(1, details)
            assertEquals(1, searches)
            assertEquals(1, invites)
        }

        // A real drag retires auto-follow before the live presentation; no test-only follow state.
        timeline.performTouchInput {
            down(center)
            moveBy(Offset(0f, 80f))
            advanceEventTime(200)
            up()
        }
        compose.waitForIdle()
        val parkedRow = compose.onNodeWithTag("chat_message_header-45", useUnmergedTree = true)
        parkedRow.assertIsDisplayed()
        val parkedBottom = parkedRow.getUnclippedBoundsInRoot().bottom.value
        compose.runOnIdle {
            pages.value =
                PagingData.from(
                    listOf(history.first().copy(id = 101, msgid = "header-101", serverTime = 101_000, dedupKey = "header-101", timelineOrder = 101)) + history,
                )
        }
        compose.waitForIdle()
        parkedRow.assertIsDisplayed()
        assertEquals("Live arrival moved the parked canonical row", parkedBottom, parkedRow.getUnclippedBoundsInRoot().bottom.value, 0.5f)
        assertEquals("A live arrival must not expand parked history", compactHeight, headerHeight(), 0.5f)
        compose.runOnIdle { connection = IrcClientState.Failed("SASL authentication failed", fatal = true) }
        compose.onNodeWithText("SASL authentication failed", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(compactHeight, headerHeight(), 0.5f)
        val failureBounds = compose.onNodeWithText("SASL authentication failed", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val failureTitleBounds = compose.onNodeWithText("#kotlin", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Failure subtitles must stay below the compact title", failureBounds.top >= failureTitleBounds.bottom)
        compose.runOnIdle { connection = IrcClientState.Ready("me", emptySet(), emptyMap()) }
        assertMemberLayout(inline = true)

        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("chat_scroll_to_bottom_fab").performClick()
        compose.waitForIdle()
        assertEquals("Arming follow must not expand before reaching latest", compactHeight, headerHeight(), 0.5f)
        compose.mainClock.advanceTimeBy(5_000)
        compose.waitForIdle()
        compose.onNodeWithTag("chat_message_header-101", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("chat_scroll_to_bottom_fab").assertDoesNotExist()
        assertEquals(expandedHeight, headerHeight(), 0.5f)
        assertMemberLayout(inline = false)
        title.assertHeightIsAtLeast(48.dp)
        search.assertHeightIsAtLeast(48.dp)
        assertHistoryHeaderControls()
        compose.mainClock.autoAdvance = true
        timeline.performScrollToIndex(50)
        assertEquals(compactHeight, headerHeight(), 0.5f)
        compose.mainClock.autoAdvance = false
        timeline.performScrollToIndex(0)
        compose.mainClock.advanceTimeBy(64)
        compose.waitForIdle()
        val expandingHeight = headerHeight()
        assertTrue("Returning to latest must animate the actual bar", expandingHeight > compactHeight + 1f && expandingHeight < expandedHeight - 1f)
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals("Manual return must restore the same expanded bar", expandedHeight, headerHeight(), 0.5f)
        assertMemberLayout(inline = false)
    }

    @Test
    fun compactHeaderGrowsForLargeTextAndKeepsHeaderActionsAccessible() {
        val longTitle = "#a-long-conversation-title-that-must-remain-readable-to-accessibility"
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = flowOf(PagingData.from(headerHistory())),
            chatBuffer = { buffer.copy(displayName = longTitle) },
            connectionState = IrcClientState.Failed("SASL authentication failed", fatal = true),
            fontScale = 2f,
            onSubmit = { _, _ -> },
        )
        compose.onNodeWithTag("chat_timeline").performScrollToIndex(50)
        assertHistoryHeaderControls()
        assertJumpInsideHeader()
        val bar = compose.onNodeWithTag("chat_top_app_bar", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val title =
            compose
                .onNodeWithTag("chat_title")
                .assertHeightIsAtLeast(64.dp)
                .assertHasNoClickAction()
                .getUnclippedBoundsInRoot()
        assertTrue("Accessibility text must grow the bar instead of being clipped", title.top >= bar.top && title.bottom <= bar.bottom)
        val avatarBounds = compose.onNodeWithTag("chat_header_avatar", useUnmergedTree = true).assertHeightIsEqualTo(20.dp).getUnclippedBoundsInRoot()
        assertEquals(
            "The avatar must remain centered when accessibility text grows the content bar",
            bar.bottom.value - (title.bottom - title.top).value / 2f,
            (avatarBounds.top.value + avatarBounds.bottom.value) / 2f,
            0.5f,
        )
        val glyphBounds = compose.onNodeWithText("#", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("The glyph must not inherit the header's oversized line height", glyphBounds.bottom - glyphBounds.top < avatarBounds.bottom - avatarBounds.top)
        assertEquals("The glyph must be centered in its tile", (avatarBounds.top.value + avatarBounds.bottom.value) / 2f, (glyphBounds.top.value + glyphBounds.bottom.value) / 2f, 0.5f)
        compose.onNodeWithText(longTitle, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("SASL authentication failed", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("chat_overflow").performClick()
        compose.onAllNodesWithTag("chat_overflow_menu").assertCountEquals(1)
        compose.onNodeWithTag("chat_compact_details").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose
            .onNodeWithTag("chat_compact_search")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("chat_invite_user").performScrollTo().assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun compactPortalActionsRetainConversationListAndExistingOverflowInOneMenu() {
        var conversationLists = 0
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = flowOf(PagingData.from(headerHistory())),
            showBack = false,
            onOpenConversationList = { conversationLists++ },
            historySyncStatus = HistorySyncStatus.Syncing,
            onSubmit = { _, _ -> },
        )
        compose.onNodeWithTag("chat_open_conversation_list").assertIsDisplayed()
        compose.onNodeWithTag("chat_timeline").performScrollToIndex(50)
        val title =
            compose
                .onNodeWithTag("chat_title")
                .assertHeightIsEqualTo(48.dp)
                .assertHasNoClickAction()
                .getUnclippedBoundsInRoot()
        val spinner = compose.onNodeWithTag(CHAT_TITLE_SYNC_SPINNER_TAG).assertIsDisplayed().getUnclippedBoundsInRoot()
        val avatar = compose.onNodeWithTag("chat_header_avatar", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertInside("Progress cue", title, spinner)
        assertTrue("The progress cue must not cover the avatar", avatar.right <= spinner.left)
        assertHistoryHeaderControls(showBack = false)
        assertJumpInsideHeader()
        compose.onNodeWithTag("chat_open_conversation_list").assertDoesNotExist()
        val overflow = compose.onNodeWithTag("chat_overflow")
        overflow.performClick()
        compose.onAllNodesWithTag("chat_overflow_menu").assertCountEquals(1)
        compose.onNodeWithTag("chat_open_conversation_list").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(1, conversationLists) }
        compose.onNodeWithTag("chat_overflow_menu").assertDoesNotExist()
        overflow.performClick()
        val menuOrder =
            listOf(
                "chat_open_conversation_list",
                "chat_compact_search",
                "chat_invite_user",
                "chat_overflow_actions_divider",
                "chat_read_aloud_toggle",
                "chat_read_aloud_options",
                "chat_overflow_settings_divider",
                "chat_watch",
                "chat_layout_menu",
                "chat_history_sync_menu",
                "chat_presence_menu",
                "chat_mode_changes_menu",
            )
        val bounds = menuOrder.map { compose.onNodeWithTag(it).getUnclippedBoundsInRoot() }
        bounds.zipWithNext().forEachIndexed { index, (above, below) ->
            assertTrue("${menuOrder[index]} must precede ${menuOrder[index + 1]}", above.bottom <= below.top)
        }
        menuOrder.forEach { tag ->
            compose.onAllNodesWithTag(tag).assertCountEquals(1)
            compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun compactQueryDetailsKeepTheirRouteAndServerTitlesRemainInformational() {
        var currentBuffer by mutableStateOf(buffer.copy(name = "alice", displayName = "alice", type = BufferType.QUERY))
        var details = 0
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = flowOf(PagingData.from(headerHistory())),
            chatBuffer = { currentBuffer },
            onOpenChannelInfo = {
                assertEquals(buffer.id, it)
                details++
            },
            onSubmit = { _, _ -> },
        )
        compose.onNodeWithTag("chat_timeline").performScrollToIndex(50)
        val overflow = compose.onNodeWithTag("chat_overflow")
        overflow.performClick()
        compose.onNodeWithTag("chat_invite_user").assertDoesNotExist()
        compose
            .onNodeWithTag("chat_compact_details")
            .assertTextEquals(RuntimeEnvironment.getApplication().getString(R.string.chat_open_nick_details))
            .performClick()
        compose.runOnIdle {
            assertEquals(1, details)
            currentBuffer = buffer.copy(name = "server", displayName = "server", type = BufferType.SERVER)
        }
        compose.onNodeWithTag("chat_title").assertHeightIsEqualTo(48.dp).assertHasNoClickAction()
        overflow.performClick()
        compose.onAllNodesWithTag("chat_overflow_menu").assertCountEquals(1)
        compose.onNodeWithTag("chat_compact_details").assertDoesNotExist()
        compose.onNodeWithTag("chat_invite_user").assertDoesNotExist()
        compose.onNodeWithTag("chat_read_aloud_toggle").assertDoesNotExist()
        compose.onNodeWithTag("chat_history_sync_menu").assertDoesNotExist()
        compose.onNodeWithTag("chat_compact_search").assertIsDisplayed()
        compose.onNodeWithTag("chat_overflow_settings_divider").assertDoesNotExist()
        val search = compose.onNodeWithTag("chat_compact_search").getUnclippedBoundsInRoot()
        val divider = compose.onNodeWithTag("chat_overflow_actions_divider").getUnclippedBoundsInRoot()
        val layout = compose.onNodeWithTag("chat_layout_menu").getUnclippedBoundsInRoot()
        assertTrue("The server action divider must separate Search and Layout", search.bottom <= divider.top && divider.bottom <= layout.top)
    }

    @Test
    fun overflowExposesInviteOnlyForChannels() {
        var invites = 0
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            onInviteUser = { invites++ },
            onSubmit = { _, _ -> },
        )

        compose.onNodeWithTag("chat_overflow").performClick()
        compose.onNodeWithTag("chat_invite_user").performClick()
        compose.runOnIdle { assertEquals(1, invites) }
    }

    @Test
    fun overflowOmitsInviteForQueries() {
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            chatBuffer = { buffer.copy(name = "alice", displayName = "alice", type = BufferType.QUERY) },
            onSubmit = { _, _ -> },
        )

        compose.onNodeWithTag("chat_overflow").performClick()
        compose.onNodeWithTag("chat_invite_user").assertDoesNotExist()
        compose.onNodeWithTag("chat_mode_changes_menu").assertDoesNotExist()
    }

    @Test
    fun overflowDisablesInviteWhileDisconnected() {
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            connectionState = IrcClientState.Disconnected,
            onSubmit = { _, _ -> },
        )

        compose.onNodeWithTag("chat_overflow").performClick()
        compose.onNodeWithTag("chat_invite_user").assertIsNotEnabled()
    }

    @Test
    fun overflowOmitsInviteForPartedChannels() {
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            chatBuffer = { buffer.copy(joined = false) },
            onSubmit = { _, _ -> },
        )

        compose.onNodeWithTag("chat_overflow").performClick()
        compose.onNodeWithTag("chat_invite_user").assertDoesNotExist()
    }

    @Test
    fun ebooksSearch_waitsForHydrationAndAcceptedClearBeforeOfferingNextSearch() {
        var draft by mutableStateOf(ComposerDraftState())
        val changed = mutableListOf<String>()
        val submitted = mutableListOf<String>()
        setContent(
            chatBuffer = { ebooksBuffer },
            draft = { draft },
            ebooksHelperRoomId = { ebooksBuffer.id },
            onDraftChanged = {
                changed += it
                draft = draft.copy(text = it, revision = draft.revision + 1)
            },
            onSubmit = { text, _ -> submitted += text },
        )

        compose
            .onNodeWithTag("chat_composer_field")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        compose.runOnIdle { assertEquals(emptyList<String>(), changed) }
        compose.runOnIdle { draft = draft.copy(hydrated = true, revision = draft.revision + 1) }
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("@Search ")
        compose.onNodeWithTag("chat_composer_send").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(listOf("@Search "), changed)
            assertEquals(emptyList<String>(), submitted)
        }

        compose.onNodeWithTag("chat_ebooks_help").assertIsDisplayed().performClick()
        compose.onNodeWithTag("chat_ebooks_dialog").assertIsDisplayed()
        compose.onNodeWithText("@Searchook", substring = true).assertExists()
        compose.onNodeWithText("@TEXTBOOKS", substring = true).assertExists()
        compose.onNodeWithText("@Oatmeal", substring = true).assertExists()
        compose.onNodeWithText("@sbclient is mIRC help. DCC is required for files.", substring = true).assertExists()
        compose.onNodeWithText("Read the current topic by tapping #ebooks above.", substring = true).assertExists()
        compose.onNodeWithText("Tap DCC offers here to review incoming network offers", substring = true).assertExists()
        compose.onNodeWithText("Close").performClick()

        compose.onNodeWithTag("chat_composer_field").performTextInput("city of brass")
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("@Search city of brass")
        compose.onNodeWithTag("chat_composer_send").assertIsEnabled()
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.runOnIdle {
            assertEquals(listOf("@Search city of brass"), submitted)
            assertEquals("@Search city of brass", draft.text)
        }
        compose
            .onNodeWithTag("chat_composer_field")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        // The optimistic clear is not an accepted send: wait for the VM's new empty revision.
        compose.runOnIdle { draft = draft.copy(text = "", revision = draft.revision + 1) }
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("@Search ")
        compose.onNodeWithTag("chat_composer_send").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(listOf("@Search ", "@Search city of brass", "@Search "), changed)
            assertEquals(listOf("@Search city of brass"), submitted)
        }
    }

    @Test
    fun ebooksSearch_preservesExistingDraftWhitespaceAndReplyContext() {
        var draft by mutableStateOf(ComposerDraftState("unfinished", hydrated = true, revision = 1))
        var reply by mutableStateOf<MessageEntity?>(null)
        val changed = mutableListOf<String>()
        setContent(
            chatBuffer = { ebooksBuffer },
            draft = { draft },
            replyTo = { reply },
            ebooksHelperRoomId = { ebooksBuffer.id },
            onDraftChanged = { changed += it },
            onSubmit = { _, _ -> },
        )

        compose.onNodeWithTag("chat_composer_field").assertTextEquals("unfinished")
        compose.onNodeWithTag("chat_ebooks_help").performClick()
        compose.onNodeWithText("Close").performClick()
        compose.runOnIdle { draft = ComposerDraftState("  ", hydrated = true, revision = 2) }
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("  ")
        compose.runOnIdle {
            reply =
                MessageEntity(
                    id = 42,
                    bufferId = ebooksBuffer.id,
                    serverTime = 1,
                    sender = "alice",
                    kind = MessageKind.PRIVMSG,
                    text = "original",
                    dedupKey = "original-42",
                )
            draft = ComposerDraftState(hydrated = true, revision = 3)
        }
        compose
            .onNodeWithTag("chat_composer_field")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        compose.runOnIdle { assertEquals(emptyList<String>(), changed) }
        compose.runOnIdle { reply = null }
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("@Search ")
        compose.runOnIdle { assertEquals(listOf("@Search "), changed) }
    }

    @Test
    fun ebooksHelp_keepsGuidanceReadableBeforeHydration() {
        setContent(
            draft = { ComposerDraftState() },
            chatBuffer = { ebooksBuffer },
            ebooksHelperRoomId = { buffer.id },
            onSubmit = { _, _ -> },
        )
        compose.onNodeWithTag("chat_ebooks_help").performClick()
        compose.onNodeWithText("@Searchook", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose
            .onNodeWithTag("chat_composer_field")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }

    @Test
    fun ebooksHelp_staysReadableWhilePartedAndPrefillsDraft() {
        val changed = mutableListOf<String>()
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            chatBuffer = { ebooksBuffer.copy(joined = false) },
            parted = true,
            ebooksHelperRoomId = { buffer.id },
            onDraftChanged = { changed += it },
            onSubmit = { _, _ -> },
        )
        compose.onNodeWithTag("chat_ebooks_help").assertIsDisplayed().performClick()
        compose.onNodeWithTag("chat_ebooks_dialog").assertIsDisplayed()
        compose.onNodeWithText("Read the current topic by tapping #ebooks above.", substring = true).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf("@Search "), changed) }
    }

    @Test
    fun ebooksHelp_staysReadableWhileOfflineAndPrefillsDraft() {
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            chatBuffer = { ebooksBuffer },
            connectionState = IrcClientState.Disconnected,
            ebooksHelperRoomId = { buffer.id },
            onSubmit = { _, _ -> },
        )
        compose.onNodeWithTag("chat_ebooks_help").assertIsDisplayed().performClick()
        compose.onNodeWithTag("chat_ebooks_dialog").assertIsDisplayed()
        compose.onNodeWithText("Read the current topic by tapping #ebooks above.", substring = true).assertExists()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("@Search ")
    }

    @Test
    fun ebooksHelp_onlyShowsForTheEligibleRoomAndClosesOnEligibilityLoss() {
        var room by mutableStateOf(ebooksBuffer)
        var eligible by mutableStateOf<Long?>(null)
        val changed = mutableListOf<String>()
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            chatBuffer = { room },
            ebooksHelperRoomId = { eligible },
            onDraftChanged = { changed += it },
            onSubmit = { _, _ -> },
        )
        compose.onNodeWithTag("chat_ebooks_help").assertDoesNotExist()
        compose.runOnIdle { eligible = buffer.id + 1 }
        compose.onNodeWithTag("chat_ebooks_help").assertDoesNotExist()

        compose.runOnIdle { eligible = buffer.id }
        compose.onNodeWithTag("chat_ebooks_help").performClick()
        compose.onNodeWithTag("chat_ebooks_dialog").assertIsDisplayed()
        compose.runOnIdle { room = ebooksBuffer.copy(id = ebooksBuffer.id + 1) }
        compose.onNodeWithTag("chat_ebooks_dialog").assertDoesNotExist()
        compose.onNodeWithTag("chat_ebooks_help").assertDoesNotExist()

        compose.runOnIdle { room = ebooksBuffer }
        compose.onNodeWithTag("chat_ebooks_help").assertIsDisplayed()
        compose.onNodeWithTag("chat_ebooks_dialog").assertDoesNotExist()
        compose.onNodeWithTag("chat_ebooks_help").performClick()
        compose.runOnIdle { eligible = null }
        compose.onNodeWithTag("chat_ebooks_dialog").assertDoesNotExist()
        compose.onNodeWithTag("chat_ebooks_help").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("@Search ", "@Search "), changed) }
    }

    @Test
    fun ebooksDcc_channelRoundtripReceivesPrivatelyViewsRequestsAndSavesBook() {
        val zip = selectedZip("!books_bot token | The City of Brass.epub ::INFO:: 2MB")
        val cache = EbooksResultCache(RuntimeEnvironment.getApplication())
        try {
            var draft by mutableStateOf(ComposerDraftState(hydrated = true))
            var offers by mutableStateOf(emptyList<DccTransferEntity>())
            val accepted = mutableListOf<Triple<Long, Uri, Boolean>>()
            val submitted = mutableListOf<String>()
            val exported = mutableListOf<Long>()
            setContent(
                chatBuffer = { ebooksBuffer },
                ebooksHelperRoomId = { ebooksBuffer.id },
                ebooksDccOffers = { offers },
                activityResults = pickerOwner,
                draft = { draft },
                onDraftChanged = { draft = draft.copy(text = it, revision = draft.revision + 1) },
                onAcceptDccTransfer = { id, uri, allowPrivate -> accepted += Triple(id, uri, allowPrivate) },
                onSaveDccToDownloads = { exported += it },
                onSubmit = { text, _ -> submitted += text },
            )

            compose.onNodeWithTag("chat_ebooks_dcc_offers").assertIsDisplayed()
            compose.onNodeWithText("DCC Offers (0) · No offers yet").assertExists()
            compose.onNodeWithTag("chat_ebooks_dcc_offers").performClick()
            compose.onNodeWithTag("chat_ebooks_dcc_empty").assertIsDisplayed()
            compose.runOnIdle { offers = listOf(incomingOffer()) }
            compose.onNodeWithTag("chat_ebooks_dcc_offers").assertTextEquals("DCC Offers (1)")
            compose.onNodeWithText("From books_bot").assertIsDisplayed()
            compose.onNodeWithTag("chat_dcc_accept_7").assertDoesNotExist()
            compose.onNodeWithTag("chat_ebooks_receive_results_7").assertIsDisplayed().performClick()
            compose.onNodeWithTag("dcc_download_menu_7").assertDoesNotExist()
            compose.runOnIdle {
                val destination = accepted.single()
                assertEquals(7L, destination.first)
                assertEquals(false, destination.third)
                assertEquals(-1, pickerRequestCode)
                assertEquals(true, cache.isOwned(destination.second, 7))
                RuntimeEnvironment.getApplication().contentResolver.openOutputStream(destination.second, "wt")!!.use { output ->
                    zip.inputStream().use { input -> input.copyTo(output) }
                }
            }

            compose.runOnIdle { offers = listOf(incomingOffer(state = DccTransferState.ACTIVE).copy(bytesTransferred = 50)) }
            compose.onNodeWithTag("chat_dcc_progress_7").assertExists()
            compose.onNodeWithTag("chat_ebooks_receive_results_7").assertDoesNotExist()
            compose.onNodeWithText("100 B · Plain DCC SEND · Transferring").assertExists()
            compose.onNodeWithTag("chat_ebooks_view_results_7").assertDoesNotExist()
            compose.onNodeWithTag("dcc_download_menu_7").assertDoesNotExist()
            compose.runOnIdle {
                offers = listOf(incomingOffer(state = DccTransferState.COMPLETED, destinationUri = accepted.single().second.toString()))
            }
            compose.onNodeWithText("100 B · Plain DCC SEND · Complete").assertExists()
            compose.onNodeWithTag("chat_ebooks_receive_results_7").assertDoesNotExist()
            compose.onNodeWithTag("dcc_download_menu_7").assertIsDisplayed().performClick()
            compose.onNodeWithTag("dcc_save_to_downloads_7").assertIsDisplayed().performClick()
            compose.runOnIdle {
                assertEquals(listOf(7L), exported)
                assertEquals(-1, pickerRequestCode)
                assertTrue(File(requireNotNull(accepted.single().second.path)).exists())
            }
            compose.onNodeWithTag("chat_ebooks_view_results_7").assertIsDisplayed().performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("chat_ebooks_results").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("The City of Brass.epub").assertIsDisplayed()
            compose.onNodeWithTag("chat_ebooks_request").assertIsEnabled().performClick()
            val request = "!books_bot token | The City of Brass.epub"
            compose.onNodeWithTag("chat_ebooks_results").assertDoesNotExist()
            compose.onNodeWithTag("chat_composer_field").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
            compose.runOnIdle { assertEquals(listOf(request), submitted) }

            compose.runOnIdle { offers = listOf(incomingOffer(id = 8, filename = "The City of Brass.epub"), offers.single()) }
            compose.onNodeWithTag("chat_ebooks_dcc_offers").performClick()
            compose.onNodeWithTag("chat_dcc_accept_8").assertIsDisplayed().performClick()
            compose.runOnIdle {
                pickerRegistry.dispatchResult(pickerRequestCode, Activity.RESULT_OK, Intent().setData(Uri.parse("content://saved/book")))
            }
            compose.runOnIdle {
                assertEquals(listOf(7L, 8L), accepted.map { it.first })
                assertEquals(Uri.parse("content://saved/book"), accepted.last().second)
                assertEquals(false, cache.isOwned(accepted.last().second))
            }
        } finally {
            zip.delete()
            cache.discard(cache.uriFor(7), 7)
        }
    }

    @Test
    fun ebooksDcc_filtersNetworkAndEligibilityAndRequiresCompletedZip() {
        var room by mutableStateOf(ebooksBuffer)
        var eligible by mutableStateOf<Long?>(ebooksBuffer.id)
        var offers by mutableStateOf(listOf(incomingOffer(address = "127.0.0.1")))
        val accepted = mutableListOf<Triple<Long, Uri, Boolean>>()
        setContent(
            chatBuffer = { room },
            ebooksHelperRoomId = { eligible },
            ebooksDccOffers = { offers },
            activityResults = pickerOwner,
            draft = { ComposerDraftState(hydrated = true) },
            onAcceptDccTransfer = { id, uri, allowPrivate -> accepted += Triple(id, uri, allowPrivate) },
            onSubmit = { _, _ -> },
        )
        compose.onNodeWithTag("chat_ebooks_dcc_offers").performClick()
        compose.onNodeWithTag("chat_dcc_accept_7").assertDoesNotExist()
        compose.onNodeWithText("Private or local endpoint", substring = true).assertExists()
        compose.onNodeWithTag("chat_dcc_transfer_7").performTouchInput { swipeUp() }
        compose.onNodeWithTag("chat_ebooks_receive_results_7").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(listOf(Triple(7L, EbooksResultCache(RuntimeEnvironment.getApplication()).uriFor(7), true)), accepted)
            assertEquals(-1, pickerRequestCode)
        }
        compose.runOnIdle { offers = listOf(incomingOffer(state = DccTransferState.COMPLETED)) }
        compose.onNodeWithTag("chat_ebooks_view_results_7").assertDoesNotExist()
        val unsupported = selectedZip("not a book result")
        try {
            compose.runOnIdle {
                offers = listOf(incomingOffer(state = DccTransferState.ACTIVE, destinationUri = Uri.fromFile(unsupported).toString()))
            }
            compose.onNodeWithTag("chat_ebooks_view_results_7").assertDoesNotExist()
            compose.runOnIdle {
                offers = listOf(incomingOffer(state = DccTransferState.COMPLETED, destinationUri = Uri.fromFile(unsupported).toString()))
            }
            compose.onNodeWithTag("chat_ebooks_view_results_7").assertIsDisplayed().performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithTag("chat_ebooks_results_error").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("No valid book results in ZIP .txt entries").assertIsDisplayed()
            compose.onNodeWithText("Close").performClick()
        } finally {
            unsupported.delete()
        }
        compose.onNodeWithTag("chat_ebooks_dcc_offers").performClick()
        compose.runOnIdle { offers = listOf(incomingOffer(networkId = 2)) }
        compose.onNodeWithTag("chat_ebooks_receive_results_7").assertDoesNotExist()
        compose.runOnIdle { room = ebooksBuffer.copy(id = ebooksBuffer.id + 1, networkId = 2) }
        compose.onNodeWithTag("chat_ebooks_dcc_sheet").assertDoesNotExist()
        compose.runOnIdle { eligible = null }
        compose.onNodeWithTag("chat_ebooks_dcc_sheet").assertDoesNotExist()
        compose.onNodeWithTag("chat_ebooks_dcc_offers").assertDoesNotExist()
    }

    @Test
    fun ebooksResults_selectedZipRequestsOnOneTapWithoutComposerSend() {
        val file = selectedZip("!artemis_serv 16d6770d2ba9 | 27 - The Last Hero - Graphic Novel.pdf ::INFO:: 49.78MB")
        try {
            var draft by mutableStateOf(ComposerDraftState(hydrated = true))
            val changed = mutableListOf<String>()
            val submitted = mutableListOf<String>()
            setContent(
                chatBuffer = { ebooksBuffer },
                ebooksHelperRoomId = { ebooksBuffer.id },
                activityResults = pickerOwner,
                draft = { draft },
                onDraftChanged = {
                    changed += it
                    draft = draft.copy(text = it, revision = draft.revision + 1)
                },
                onSubmit = { text, _ -> submitted += text },
            )
            compose.onNodeWithTag("chat_composer_field").assertTextEquals("@Search ")
            chooseResults(file)
            compose.onNodeWithTag("chat_ebooks_results").assertIsDisplayed()
            compose.onNodeWithText("27 - The Last Hero - Graphic Novel.pdf").assertIsDisplayed()
            compose.onNodeWithText("49.78MB").assertIsDisplayed()
            compose.onNodeWithText("Request sends this channel message immediately.", substring = true).assertIsDisplayed()
            compose.onNodeWithTag("chat_ebooks_request").assertIsEnabled().performTouchInput {
                click()
                click()
            }
            val request = "!artemis_serv 16d6770d2ba9 | 27 - The Last Hero - Graphic Novel.pdf"
            compose.onNodeWithTag("chat_ebooks_results").assertDoesNotExist()
            compose.onNodeWithTag("chat_composer_field").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
            compose.runOnIdle {
                assertEquals(listOf("@Search ", request), changed)
                assertEquals(listOf(request), submitted)
            }
            chooseResults(file)
            compose.onNodeWithTag("chat_ebooks_request").assertIsNotEnabled()
            compose.runOnIdle { assertEquals(listOf(request), submitted) }
            compose.onNodeWithText("Close").performClick()
            compose.runOnIdle { draft = draft.copy(text = "", revision = draft.revision + 1) }
            compose.onNodeWithTag("chat_composer_field").assertTextEquals("@Search ")
        } finally {
            file.delete()
        }
    }

    @Test
    fun ebooksResults_rejectedRequestRestoresDurableDraft() {
        val file = selectedZip("!bot token | My book.pdf ::INFO:: 2MB")
        try {
            var draft by mutableStateOf(ComposerDraftState(hydrated = true))
            val submitted = mutableListOf<String>()
            setContent(
                draft = { draft },
                chatBuffer = { ebooksBuffer },
                ebooksHelperRoomId = { ebooksBuffer.id },
                activityResults = pickerOwner,
                onDraftChanged = { draft = draft.copy(text = it, revision = draft.revision + 1) },
                onSubmit = { text, _ -> submitted += text },
            )
            chooseResults(file)
            compose.onNodeWithTag("chat_ebooks_request").performClick()
            val request = "!bot token | My book.pdf"
            compose.onNodeWithTag("chat_composer_field").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
            compose.runOnIdle {
                assertEquals(request, draft.text)
                assertEquals(listOf(request), submitted)
                // The ViewModel republishes a rejected send under a newer draft revision.
                draft = draft.copy(revision = draft.revision + 1)
            }
            compose.onNodeWithTag("chat_composer_field").assertTextEquals(request)
            compose.runOnIdle { assertEquals(listOf(request), submitted) }
        } finally {
            file.delete()
        }
    }

    @Test
    fun ebooksResults_cannotReplaceOtherDraftReplyOrPartedChannel() {
        val file = selectedZip("!bot token | My book.pdf ::INFO:: 2MB")
        try {
            var draft by mutableStateOf(ComposerDraftState("another draft", hydrated = true, revision = 1))
            var room by mutableStateOf(ebooksBuffer)
            var joined by mutableStateOf(true)
            var eligible by mutableStateOf<Long?>(ebooksBuffer.id)
            var reply by mutableStateOf<MessageEntity?>(null)
            val changed = mutableListOf<String>()
            val submitted = mutableListOf<String>()
            setContent(
                draft = { draft },
                chatBuffer = { room.copy(joined = joined) },
                replyTo = { reply },
                ebooksHelperRoomId = { eligible },
                activityResults = pickerOwner,
                onDraftChanged = {
                    changed += it
                    draft = draft.copy(text = it, revision = draft.revision + 1)
                },
                onSubmit = { text, _ -> submitted += text },
            )
            chooseResults(file)
            compose.onNodeWithTag("chat_ebooks_request").assertIsNotEnabled()
            compose.onNodeWithTag("chat_composer_field").assertTextEquals("another draft")
            compose.runOnIdle { draft = draft.copy(text = "@Search ", revision = draft.revision + 1) }
            compose.onNodeWithTag("chat_ebooks_request").assertIsEnabled()
            compose.runOnIdle {
                reply =
                    MessageEntity(
                        id = 55,
                        bufferId = ebooksBuffer.id,
                        serverTime = 1,
                        sender = "reader",
                        kind = MessageKind.PRIVMSG,
                        text = "reply",
                        dedupKey = "reply-55",
                    )
            }
            compose.onNodeWithTag("chat_ebooks_request").assertIsNotEnabled()
            compose.onNodeWithTag("chat_composer_field").assertTextEquals("@Search ")
            compose.runOnIdle { assertEquals(emptyList<String>(), submitted) }
            compose.runOnIdle {
                reply = null
                joined = false
            }
            compose.onNodeWithTag("chat_ebooks_request").assertIsNotEnabled()
            compose.runOnIdle { room = ebooksBuffer.copy(id = ebooksBuffer.id + 1) }
            compose.onNodeWithTag("chat_ebooks_results").assertDoesNotExist()
            compose.runOnIdle { eligible = null }
            compose.runOnIdle {
                assertEquals(emptyList<String>(), changed)
                assertEquals(emptyList<String>(), submitted)
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun ebooksResults_reportsUnsupportedZip() {
        val file = selectedZip("not a supported result")
        try {
            setContent(
                draft = { ComposerDraftState(hydrated = true) },
                chatBuffer = { ebooksBuffer },
                ebooksHelperRoomId = { ebooksBuffer.id },
                activityResults = pickerOwner,
                onSubmit = { _, _ -> },
            )
            chooseResults(file)
            compose.onNodeWithTag("chat_ebooks_results_error").assertIsDisplayed()
            compose.onNodeWithText("No valid book results in ZIP .txt entries").assertIsDisplayed()
        } finally {
            file.delete()
        }
    }

    @Test
    fun ebooksResults_offlineRequestStaysDisabled() {
        val file = selectedZip("!bot token | Book.pdf ::INFO:: 2MB")
        try {
            val submitted = mutableListOf<String>()
            setContent(
                draft = { ComposerDraftState("@Search ", hydrated = true, revision = 1) },
                chatBuffer = { ebooksBuffer },
                ebooksHelperRoomId = { ebooksBuffer.id },
                activityResults = pickerOwner,
                connectionState = IrcClientState.Disconnected,
                onSubmit = { text, _ -> submitted += text },
            )
            chooseResults(file)
            compose.onNodeWithTag("chat_ebooks_request").assertIsNotEnabled()
            compose.onNodeWithTag("chat_composer_field").assertTextEquals("@Search ")
            compose.runOnIdle { assertEquals(emptyList<String>(), submitted) }
        } finally {
            file.delete()
        }
    }

    @Test
    fun ebooksFeed_showsQuietSearchesAndFileRequestsUntilTapped() {
        val posts =
            listOf(
                MessageEntity(
                    id = 104,
                    bufferId = ebooksBuffer.id,
                    serverTime = 4,
                    sender = "reader2",
                    kind = MessageKind.PRIVMSG,
                    text = "!books_bot 16d6770d2ba9 | The City of Brass.epub",
                    dedupKey = "books-104",
                ),
                MessageEntity(
                    id = 103,
                    bufferId = ebooksBuffer.id,
                    serverTime = 3,
                    sender = "bookseller",
                    kind = MessageKind.NOTICE,
                    text = "File   request:\nThe  City of Brass.epub",
                    dedupKey = "books-103",
                ),
                MessageEntity(
                    id = 102,
                    bufferId = ebooksBuffer.id,
                    serverTime = 2,
                    sender = "reader",
                    kind = MessageKind.PRIVMSG,
                    text = "@Search   City of Brass",
                    dedupKey = "books-102",
                ),
                MessageEntity(
                    id = 101,
                    bufferId = ebooksBuffer.id,
                    serverTime = 1,
                    sender = "me",
                    kind = MessageKind.PRIVMSG,
                    text = "My ordinary message",
                    isSelf = true,
                    dedupKey = "books-101",
                ),
            )
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            chatBuffer = { ebooksBuffer },
            ebooksHelperRoomId = { ebooksBuffer.id },
            pages = flowOf(PagingData.from(posts)),
            onSubmit = { _, _ -> },
        )

        compose
            .onNodeWithTag("chat_ebooks_quiet_104", useUnmergedTree = true)
            .assertTextEquals("reader2 · File request · The City of Brass.epub")
        compose
            .onNodeWithTag("chat_ebooks_quiet_103", useUnmergedTree = true)
            .assertTextEquals("bookseller · File request · The City of Brass.epub")
        compose
            .onNodeWithTag("chat_ebooks_quiet_102", useUnmergedTree = true)
            .assertTextEquals("reader · Search · City of Brass")
        compose.onNodeWithTag("chat_ebooks_quiet_101").assertDoesNotExist()
        compose.onNodeWithText("My ordinary message").assertExists()
        compose.onNodeWithTag("chat_message_102", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("chat_ebooks_quiet_102").assertDoesNotExist()
        compose.onNodeWithText("@Search   City of Brass", substring = true).assertExists()
        compose.onNodeWithTag("chat_message_103", useUnmergedTree = true).performClick()
        compose.onNodeWithText("File   request:", substring = true).assertExists()
        holdMessageBubble(posts.single { it.id == 102L })
        compose.onNodeWithTag("message_action_copy").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("message_action_sheet").assertDoesNotExist()
        compose.runOnIdle {
            val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
            assertEquals(
                "@Search   City of Brass",
                clipboard.primaryClip
                    ?.getItemAt(0)
                    ?.text
                    ?.toString(),
            )
        }
    }

    @Test
    fun ebooksFeed_andPrefixDoNotAppearOutsideEligibleRoom() {
        val changed = mutableListOf<String>()
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            chatBuffer = { buffer },
            ebooksHelperRoomId = { ebooksBuffer.id + 1 },
            pages =
                flowOf(
                    PagingData.from(
                        listOf(
                            MessageEntity(
                                id = 104,
                                bufferId = buffer.id,
                                serverTime = 1,
                                sender = "reader",
                                kind = MessageKind.PRIVMSG,
                                text = "@Search   City of Brass",
                                dedupKey = "books-104",
                            ),
                        ),
                    ),
                ),
            onDraftChanged = { changed += it },
            onSubmit = { _, _ -> },
        )
        compose.onNodeWithTag("chat_ebooks_help").assertDoesNotExist()
        compose.onNodeWithTag("chat_ebooks_quiet_104").assertDoesNotExist()
        compose.onNodeWithText("@Search   City of Brass", substring = true).assertExists()
        compose
            .onNodeWithTag("chat_composer_field")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        compose.runOnIdle { assertEquals(emptyList<String>(), changed) }
    }

    @Test
    fun send_emptiesTheFieldWithoutWaitingForTheSendToLand() {
        val submitted = mutableListOf<String>()
        // Nothing acknowledges the send: no accepted result, no cleared draft comes back.
        setContent(draft = { ComposerDraftState("hello", hydrated = true, revision = 1) }) { text, _ ->
            submitted += text
        }

        compose.onNodeWithText("hello").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.waitForIdle()

        assertEquals(listOf("hello"), submitted)
        compose.onNodeWithText("hello").assertDoesNotExist()
    }

    @Test
    fun keyboardCompletionRefreshesSpeakersAfterSameSizePagingUpdate() {
        val row = translationMessage().copy(ircFormattedText = null)
        val replacement = row.copy(sender = "alicia")
        val pages = MutableStateFlow(PagingData.from(listOf(row)))
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = pages,
            memberNicks = listOf("alice", "alicia"),
        ) { _, _ -> error("Completion must not send") }
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        field.performTextInput("@al")
        compose.mainClock.advanceTimeBy(350)
        val first = compose.onNodeWithTag("autocomplete_item_0")
        first.assert(hasText("alice"))
        compose.runOnIdle { pages.value = PagingData.from(listOf(replacement)) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("autocomplete_item_0") and hasText("alicia")).fetchSemanticsNodes().isNotEmpty() }

        fun tab() {
            field.performKeyInput {
                keyDown(Key.Tab)
                keyUp(Key.Tab)
            }
        }
        tab()
        field.assertTextEquals("alicia: ")
        compose.runOnIdle { pages.value = PagingData.from(listOf(replacement.copy(text = "Updated body"))) }
        compose.onNodeWithText("Updated body", substring = true).assertIsDisplayed()
        tab()
        field.assertTextEquals("alice: ")
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-keysexposed-qwerty")
    fun keyboardCommandsUseTheFocusedChatAndRespectComposerTools() {
        val actions = mutableListOf<ChatKeyboardAction>()
        val persisted = mutableListOf<String>()
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            memberNicks = listOf("alice", "alicia"),
            onDraftChanged = { persisted += it },
            onKeyboardNavigate = { action, fromHardware ->
                assertEquals(action == ChatKeyboardAction.NEXT_UNREAD, fromHardware)
                actions.add(action)
            },
        ) { _, _ -> error("A shortcut must not submit the draft") }
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        field.performTextInput("@al")
        compose.mainClock.advanceTimeBy(350)
        compose.onNodeWithTag("autocomplete_item_0").assertIsDisplayed()
        field.performKeyInput {
            keyDown(Key.Tab)
            keyUp(Key.Tab)
        }
        field.assertTextEquals("alice: ")
        compose.runOnIdle { assertEquals("alice: ", persisted.last()) }

        fun nextUnread() {
            field.performKeyInput {
                keyDown(Key.CtrlLeft)
                keyDown(Key.ShiftLeft)
                keyDown(Key.F8)
                keyUp(Key.F8)
                keyUp(Key.ShiftLeft)
                keyUp(Key.CtrlLeft)
            }
        }
        nextUnread()
        val tools = compose.onNodeWithTag("chat_composer_tools")
        tools.performClick()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        nextUnread()
        field.assertTextEquals("alice: ")
        compose.runOnIdle { assertEquals(listOf(ChatKeyboardAction.NEXT_UNREAD), actions) }
        tools.performClick()
        compose.onNodeWithTag("chat_overflow").performClick()
        compose.onNodeWithTag("chat_keyboard_shortcuts").performClick()
        compose.onNodeWithTag("chat_keyboard_previous").performClick()
        compose.runOnIdle { assertEquals(listOf(ChatKeyboardAction.NEXT_UNREAD, ChatKeyboardAction.PREVIOUS), actions) }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-nokeys")
    fun conversationOverflowHidesKeyboardShortcutsWithoutPhysicalKeyboard() {
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            onKeyboardNavigate = { _, _ -> error("No keyboard shortcut was selected") },
        ) { _, _ -> }

        compose.onNodeWithTag("chat_overflow").performClick()
        compose.onNodeWithTag("chat_overflow_menu").assertIsDisplayed()
        compose.onNodeWithTag("chat_keyboard_shortcuts").assertDoesNotExist()
    }

    @Test
    fun conversationOverflowHidesUserProfileWithoutNegotiatedMetadata() {
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            onOpenUserProfile = { error("This network has not negotiated profile metadata") },
        ) { _, _ -> }

        compose.onNodeWithTag("chat_overflow").performClick()
        compose.onNodeWithTag("chat_overflow_menu").assertIsDisplayed()
        compose.onNodeWithTag("chat_user_profile").assertDoesNotExist()
    }

    @Test
    fun backDismissesComposerToolsBeforeLeavingChat() {
        setContent(draft = { ComposerDraftState("hello", hydrated = true, revision = 1) }) { _, _ -> }

        compose.onNodeWithTag("chat_composer_tools").performClick()
        compose.onNodeWithTag("chat_composer_format_toolbar").assertIsDisplayed()
        compose.runOnUiThread { backDispatcher?.onBackPressed() }
        compose.waitForIdle()

        compose.onNodeWithTag("chat_composer_format_toolbar").assertDoesNotExist()
    }

    @Test
    fun pendingMessage_showsProgressThenFailureRetryAndDeleteWithoutRestoringDraft() {
        val pending =
            MessageEntity(
                id = 42,
                bufferId = buffer.id,
                serverTime = 1_000,
                sender = "me",
                kind = MessageKind.PRIVMSG,
                text = "hello",
                isSelf = true,
                pendingLabel = "pending-42",
                composerDelivery = ComposerDelivery.QUEUED,
                dedupKey = "pending-42",
                timelineOrder = 42,
            )
        val expired = pending.copy(composerDelivery = ComposerDelivery.BLOCKED, failed = true)
        val pages = MutableStateFlow(PagingData.from(listOf(pending)))
        var retries = 0
        var deletes = 0
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = pages,
            onRetry = {
                assertEquals(pending.id, it.id)
                retries++
                pages.value = PagingData.from(listOf(pending))
            },
            onDelete = {
                assertEquals(pending.id, it.id)
                deletes++
                pages.value = PagingData.from(emptyList())
            },
            onSubmit = { _, _ -> },
        )
        compose.waitForIdle()
        val sending = compose.onNodeWithContentDescription("Sending…")
        val retry = compose.onNodeWithContentDescription("Retry")
        sending.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        retry.assertDoesNotExist()
        compose.runOnIdle { pages.value = PagingData.from(listOf(expired)) }
        compose.waitForIdle()
        sending.assertDoesNotExist()
        retry.performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, retries) }
        sending.assertIsDisplayed()
        compose.runOnIdle { pages.value = PagingData.from(listOf(expired)) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Delete").performClick()
        compose.runOnIdle { assertEquals(0, deletes) }
        compose.onNodeWithTag("chat_failed_delete_confirm").performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, deletes) }
        compose.onNodeWithText("hello").assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_field").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }

    @Test
    fun pendingHistoryJumpAtNewestIsPreservedOnSend() {
        val history = headerHistory()
        var jumpPending = false
        val submissions = mutableListOf<Boolean>()
        setContent(
            draft = { ComposerDraftState("Sending", hydrated = true, revision = 1) },
            pages = flowOf(PagingData.from(history)),
            hasPendingJump = { jumpPending },
            onSubmit = { _, followNewest -> submissions += followNewest },
        )
        compose.onNodeWithText(history.first().text).assertIsDisplayed()
        compose.runOnIdle { jumpPending = true }
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.runOnIdle { assertEquals(listOf(false), submissions) }
    }

    @Test
    fun slashCommandFromHistoryStillReturnsToNewest() {
        val history = headerHistory()
        val submissions = mutableListOf<Boolean>()
        setContent(
            draft = { ComposerDraftState("/whois Alice", hydrated = true, revision = 1) },
            pages = flowOf(PagingData.from(history)),
            onSubmit = { _, followNewest -> submissions += followNewest },
        )
        compose.onNodeWithTag("chat_timeline").performScrollToIndex(40)
        compose.onNodeWithText(history.first().text).assertDoesNotExist()
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.onNodeWithText(history.first().text).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(true), submissions) }
    }

    @Test
    @Config(sdk = [35])
    fun returningUsesTheMeasuredEventAfterPagingMovesItAndKeepsNewestSeparate() {
        val history = headerHistory()
        val pages = MutableStateFlow(PagingData.from(history))
        var jump by mutableStateOf<ChatPositionTarget?>(null)
        val head = MutableStateFlow<ChatReturnAnchor?>(null)
        val visit =
            ChatVisitActions(
                returnAnchor = head,
                returnTo = { anchor ->
                    val event = history.single { it.id == anchor.eventId }
                    jump =
                        ChatPositionTarget(
                            index = history.indexOf(event),
                            expectedEventId = event.id,
                            offset = anchor.offset,
                            serverTime = event.serverTime,
                            fromSavedPosition = true,
                            retainedLinkRoomId = buffer.id,
                            retainedSourceKind = event.kind,
                            requestToken = 2,
                        )
                    head.value = null
                },
                saveQuote = { _, _, _ -> error("Navigation must not edit a draft") },
            )
        setContent(
            draft = { ComposerDraftState("Unsent", hydrated = true) },
            pages = pages,
            visit = visit,
            collapseTitleBar = { false },
            jumpTarget = { jump },
            hasPendingJump = { jump != null },
            onJumpHandled = { jump = null },
            onSubmit = { _, _ -> error("Navigation must not send") },
        )
        compose.onNodeWithTag("chat_timeline").performScrollToIndex(20)
        val before = compose.runOnIdle { checkNotNull(visit.capture()) }
        assertEquals(history[20].id, before.eventId)
        val row = compose.onNodeWithText(history[20].text)
        val bounds = row.assertIsDisplayed().getUnclippedBoundsInRoot()
        compose.runOnIdle {
            head.value = before
            jump = ChatPositionTarget(index = 70, expectedEventId = history[70].id, requestToken = 1)
        }
        compose.onNodeWithText(history[70].text).assertIsDisplayed()
        val fresh = history.first().copy(id = 101, serverTime = 101_000, text = "New arrival", msgid = "fresh", dedupKey = "fresh")
        compose.runOnIdle { pages.value = PagingData.from(listOf(fresh) + history) }
        compose.onNodeWithTag("chat_scroll_to_bottom_fab").assertIsDisplayed()
        compose.onNodeWithTag("chat_return_to_position").assertIsDisplayed().performClick()
        assertEquals(bounds, row.assertIsDisplayed().getUnclippedBoundsInRoot())
        compose.onNodeWithTag("chat_return_to_position").assertDoesNotExist()
        compose.onNodeWithTag("chat_scroll_to_bottom_fab").assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_field").assertTextEquals("Unsent")
    }

    @Test
    @Config(sdk = [35])
    fun jumpToNewestAfterDeepJumpFollowsFirstPagingRefresh() {
        val history = headerHistory()
        val previousNewest = history.first()
        val olderIndex = 40
        val older = history[olderIndex]
        val destination =
            ChatPositionTarget(
                index = olderIndex,
                expectedEventId = older.id,
                expectedMsgid = older.msgid,
                serverTime = older.serverTime,
                highlightMsgid = older.msgid,
                requestToken = 1,
            )

        fun generation(rows: List<MessageEntity>): PagingData<MessageEntity> =
            PagingData.from(
                rows,
                sourceLoadStates =
                    LoadStates(
                        refresh = LoadState.NotLoading(endOfPaginationReached = false),
                        prepend = LoadState.NotLoading(endOfPaginationReached = true),
                        append = LoadState.NotLoading(endOfPaginationReached = true),
                    ),
            )

        val pages = MutableStateFlow(generation(history))
        var jump by mutableStateOf<ChatPositionTarget?>(null)
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = pages,
            collapseTitleBar = { false },
            jumpTarget = { jump },
            hasPendingJump = { jump != null },
            onJumpHandled = {
                assertEquals(destination.requestToken, it)
                jump = null
            },
            onSubmit = { _, _ -> },
        )

        val previousHead = compose.onNodeWithTag(timelineMessageTag(previousNewest.msgid, previousNewest.id), useUnmergedTree = true)
        val olderRow = compose.onNodeWithTag(timelineMessageTag(older.msgid, older.id), useUnmergedTree = true)
        val fab = compose.onNodeWithTag("chat_scroll_to_bottom_fab")
        previousHead.assertIsDisplayed()
        compose.runOnIdle { jump = destination }
        olderRow.assertIsDisplayed()
        previousHead.assertDoesNotExist()
        compose.runOnIdle { assertNull(jump) }

        fab.assertIsDisplayed().performClick()
        previousHead.assertIsDisplayed()
        fab.assertDoesNotExist()

        // Keep the deep jump and FAB animation on the original generation. The first refresh
        // after returning to live moves the previous head's stable key away from index zero.
        val arrivals =
            (104L downTo 101L).map { id ->
                previousNewest.copy(
                    id = id,
                    msgid = "arrival-$id",
                    dedupKey = "arrival-$id",
                    text = "New message $id",
                    serverTime = id * 1_000,
                    timelineOrder = id,
                )
            }
        compose.runOnIdle { pages.value = generation(arrivals + history) }
        val newest = arrivals.first()
        compose.onNodeWithTag(timelineMessageTag(newest.msgid, newest.id), useUnmergedTree = true).assertIsDisplayed()
        fab.assertDoesNotExist()
    }

    @Test
    @Config(sdk = [35])
    fun sendingFromHistoryKeepsTheReadingPositionUntilJumpToNewest() = assertSendFromHistory(longDraft = false)

    @Test
    @Config(sdk = [35])
    fun confirmingLongDraftFromHistoryKeepsTheReadingPositionWhenTheRowArrives() = assertSendFromHistory(longDraft = true)

    private fun assertSendFromHistory(longDraft: Boolean) {
        val history = headerHistory()
        val text = if (longDraft) "One\nTwo\nThree\nFour" else "Sent from history"
        val sent =
            history.first().copy(
                id = 101,
                msgid = "sent",
                dedupKey = "pending:motd-test",
                text = text,
                isSelf = true,
                sender = "me",
                serverTime = 101_000,
                timelineOrder = 101,
            )
        val pages = MutableStateFlow(PagingData.from(history))
        val submissions = mutableListOf<Pair<String, Boolean>>()
        setContent(
            draft = { ComposerDraftState(text, hydrated = true, revision = 1) },
            pages = pages,
            collapseTitleBar = { false },
            onSubmit = { submitted, followNewest ->
                submissions += submitted to followNewest
                if (!longDraft) pages.value = PagingData.from(listOf(sent) + history)
            },
        )
        compose.onNodeWithTag("chat_timeline").performScrollToIndex(40)
        val anchor = compose.onNodeWithText(history[43].text)
        val before = anchor.assertIsDisplayed().getUnclippedBoundsInRoot()
        val host = compose.onNodeWithTag("chat_bottom_host")
        val distanceBefore = host.getUnclippedBoundsInRoot().top - before.bottom
        val send = compose.onNodeWithTag("chat_composer_send")
        val submit =
            if (longDraft) {
                send.performClick()
                compose.onNodeWithText("Send as messages").assertIsDisplayed()
            } else {
                send
            }
        compose.mainClock.autoAdvance = false
        submit.performClick()
        compose.mainClock.advanceTimeBy(128)
        compose.runOnIdle {
            assertEquals(listOf(text to false), submissions)
        }
        compose.mainClock.autoAdvance = true
        val afterSend = anchor.assertIsDisplayed().getUnclippedBoundsInRoot()
        if (longDraft) {
            val distanceAfter = host.getUnclippedBoundsInRoot().top - afterSend.bottom
            assertEquals(distanceBefore.value, distanceAfter.value, 1f)
            compose.runOnIdle { pages.value = PagingData.from(listOf(sent) + history) }
            assertEquals(afterSend, anchor.assertIsDisplayed().getUnclippedBoundsInRoot())
        } else {
            assertEquals(before, afterSend)
        }
        val sentRow = compose.onNodeWithTag(timelineMessageTag(sent.msgid, sent.id), useUnmergedTree = true)
        sentRow.assertDoesNotExist()
        compose.onNodeWithTag("chat_scroll_to_bottom_fab").assertIsDisplayed().performClick()
        sentRow.assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35])
    fun durableSendShowsProgressWhileHistorySyncKeepsTheTimelineVeiled() =
        assertStartupSend(
            initialConnection = IrcClientState.Ready("me", emptySet(), emptyMap()),
            initialEntry = EntryPositionState.Pending,
            historySyncStatus = HistorySyncStatus.Syncing,
        )

    @Test
    @Config(sdk = [35])
    fun durableSendShowsProgressBeforeRegistrationCompletes() =
        assertStartupSend(
            initialConnection = IrcClientState.Registering,
            initialEntry = EntryPositionState.Settled,
            historySyncStatus = HistorySyncStatus.AwaitingConnection,
        )

    @Test
    @Config(sdk = [35])
    fun sendingFromAutomaticUnreadShowsTheQueuedRowBeforeHistoryCompletes() {
        val history = headerHistory()
        val firstUnread = history[12]
        val pending =
            history.first().copy(
                id = 101,
                msgid = null,
                text = "Queued from first unread",
                sender = "me",
                isSelf = true,
                serverTime = 101_000,
                timelineOrder = 101,
                pendingLabel = "unread-send",
                composerDelivery = ComposerDelivery.QUEUED,
                dedupKey = "pending:unread-send",
            )
        val target =
            ChatPositionTarget(
                index = 12,
                offset = 0,
                expectedEventId = firstUnread.id,
                expectedMsgid = firstUnread.msgid,
                serverTime = firstUnread.serverTime,
                placeAtTop = true,
                forceScrollOnEntry = true,
            )
        var settled by mutableStateOf(false)
        val pages = MutableStateFlow(PagingData.from(history))
        val committed = MutableStateFlow<List<MessageEntity>>(emptyList())
        val follows = mutableListOf<Boolean>()
        val handoff =
            ChatSendHandoff(
                submitWithTravel = { _, _ -> follows += true },
                unpagedSends = committed,
                onPagedSends = { adopted -> committed.value = committed.value.filterNot { send -> adopted.any { it.id == send.id } } },
            )
        setContent(
            liveConnection = { IrcClientState.Registering },
            draft = { ComposerDraftState(pending.text, hydrated = true, revision = 1) },
            pages = pages,
            historySyncStatus = HistorySyncStatus.AwaitingConnection,
            initialTarget = { target.takeUnless { settled } },
            entryState = { if (settled) EntryPositionState.Settled else EntryPositionState.Pending },
            onInitialPositionHandled = { settled = true },
            collapseTitleBar = { false },
            sendHandoff = handoff,
            onSubmit = { _, followNewest -> follows += followNewest },
        )
        compose.onNodeWithText(firstUnread.text, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.runOnIdle {
            assertEquals(listOf(true), follows)
            committed.value = listOf(pending)
        }
        compose.onAllNodesWithText(pending.text, useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithContentDescription("Sending…").assertIsDisplayed()

        val confirmed = pending.copy(msgid = "unread-send-echo", pendingLabel = null, composerDelivery = null)
        compose.runOnIdle { pages.value = PagingData.from(listOf(confirmed) + history) }
        compose.onNodeWithTag(timelineMessageTag(confirmed.msgid, confirmed.id), useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithText(pending.text, useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithContentDescription("Sending…").assertDoesNotExist()
        compose.runOnIdle { assertTrue(committed.value.isEmpty()) }
    }

    @Test
    @Config(sdk = [35])
    fun confirmedSendScrollsOutWhenPagingAdoptsItBehindNewerMessages() {
        val history = headerHistory()
        val pending =
            history.first().copy(
                id = 101,
                msgid = null,
                text = "Outgoing before the burst",
                sender = "me",
                isSelf = true,
                serverTime = 101_000,
                timelineOrder = 101,
                pendingLabel = "before-burst",
                composerDelivery = ComposerDelivery.QUEUED,
                dedupKey = "pending:before-burst",
            )
        val pages = MutableStateFlow(PagingData.from(history))
        val committed = MutableStateFlow<List<MessageEntity>>(emptyList())
        setContent(
            draft = { ComposerDraftState(hydrated = true) },
            pages = pages,
            collapseTitleBar = { false },
            sendHandoff =
                ChatSendHandoff(
                    submitWithTravel = { _, _ -> },
                    unpagedSends = committed,
                    onPagedSends = { adopted -> committed.value = committed.value.filterNot { send -> adopted.any { it.id == send.id } } },
                ),
            onSubmit = { _, _ -> error("The fixture injects accepted sends directly") },
        )
        compose.onNodeWithText(history.first().text).assertIsDisplayed()
        compose.runOnIdle { committed.value = listOf(pending) }
        compose.onNodeWithText(pending.text).assertIsDisplayed()
        compose.onNodeWithContentDescription("Sending…").assertIsDisplayed()

        val confirmed = pending.copy(msgid = "burst-echo", pendingLabel = null, composerDelivery = null)
        val newer =
            (142L downTo 102L).map { id ->
                history.first().copy(id = id, msgid = "burst-$id", serverTime = id * 1_000, text = "Incoming $id", dedupKey = "burst-$id", timelineOrder = id)
            }
        compose.runOnIdle {
            committed.value = listOf(confirmed)
            pages.value = PagingData.from(newer + confirmed + history)
        }
        compose.onNodeWithText(newer.first().text).assertIsDisplayed()
        compose.onNodeWithTag(timelineMessageTag(confirmed.msgid, confirmed.id), useUnmergedTree = true).assertIsNotDisplayed()
        compose.runOnIdle { assertTrue(committed.value.isEmpty()) }
    }

    private fun assertStartupSend(
        initialConnection: IrcClientState,
        initialEntry: EntryPositionState,
        historySyncStatus: HistorySyncStatus,
    ) {
        val parent = translationMessage().copy(text = "Quoted during startup", ircFormattedText = null).takeIf { initialEntry is EntryPositionState.Pending }
        val pending =
            MessageEntity(
                id = 42,
                bufferId = buffer.id,
                serverTime = 1_000,
                sender = "me",
                kind = MessageKind.PRIVMSG,
                text = "Outgoing during startup",
                isSelf = true,
                replyToEventId = parent?.id,
                pendingLabel = "startup-send",
                composerDelivery = ComposerDelivery.QUEUED,
                dedupKey = "pending:startup-send",
                serverTimeAuthoritative = false,
                timelineOrder = 42,
            )
        val notTerminal = LoadState.NotLoading(endOfPaginationReached = false)
        val pages =
            MutableStateFlow(
                PagingData.from(emptyList<MessageEntity>(), sourceLoadStates = LoadStates(LoadState.Loading, notTerminal, notTerminal)),
            )
        val committed = MutableStateFlow<List<MessageEntity>>(emptyList())
        var draft by mutableStateOf(ComposerDraftState(pending.text, hydrated = true, revision = 1))
        var connection by mutableStateOf(initialConnection)
        var entry by mutableStateOf(initialEntry)
        val submitted = mutableListOf<String>()
        setContent(
            liveConnection = { connection },
            draft = { draft },
            replyTo = { parent.takeIf { draft.text.isNotEmpty() } },
            replyPreview = { target ->
                MutableStateFlow(parent?.takeIf { it.id == target.eventId }?.let { ReplyPreviewData(it.sender, it.text) } ?: ReplyPreviewState.Unavailable)
            },
            pages = pages,
            historySyncStatus = historySyncStatus,
            entryState = { entry },
            collapseTitleBar = { false },
            sendHandoff = ChatSendHandoff(submitWithTravel = { text, _ -> submitted += text }, unpagedSends = committed),
            onSubmit = { text, _ -> submitted += text },
        )

        val field = compose.onNodeWithTag("chat_composer_field")
        val sending = compose.onNodeWithContentDescription("Sending…")
        val veil = compose.onNodeWithTag(CHAT_ENTRY_VEIL_TAG)
        if (initialEntry is EntryPositionState.Pending) veil.assertIsDisplayed()
        compose.onNodeWithTag("chat_composer_send").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(pending.text), submitted) }
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        sending.assertDoesNotExist()

        // Accept the send without Paging delivering a row yet.
        compose.runOnIdle {
            committed.value = listOf(pending)
            draft = draft.copy(text = "", revision = draft.revision + 1)
        }
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        if (initialEntry is EntryPositionState.Pending) veil.assertIsDisplayed()
        val body = compose.onNodeWithText(pending.text, useUnmergedTree = true)
        val bodies = compose.onAllNodesWithText(pending.text, useUnmergedTree = true)
        bodies.assertCountEquals(1)
        if (parent != null) {
            compose.onNode(hasText(parent.text) and hasAnyAncestor(hasTestTag("chat_reply_preview")), useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithTag("chat_entry_progress").assertDoesNotExist()
        }
        val bodyBounds = body.assertIsDisplayed().getUnclippedBoundsInRoot()
        val composerTop = compose.onNodeWithTag("chat_bottom_host").getUnclippedBoundsInRoot().top
        assertTrue("The outgoing body must be above the composer", bodyBounds.bottom <= composerTop)
        sending.assertIsDisplayed().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        compose.runOnIdle { committed.value = listOf(pending.copy(composerDelivery = ComposerDelivery.SENDING)) }
        sending.assertIsDisplayed().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))

        // Keep the handoff populated across the Paging update to cover the overlap before retirement.
        val confirmed = pending.copy(msgid = "startup-echo", pendingLabel = null, composerDelivery = null, serverTimeAuthoritative = true)
        compose.runOnIdle {
            connection = IrcClientState.Ready("me", emptySet(), emptyMap())
            entry = EntryPositionState.Settled
            pages.value = PagingData.from(listOf(confirmed))
        }
        compose.onNodeWithTag(timelineMessageTag(confirmed.msgid, confirmed.id), useUnmergedTree = true).assertIsDisplayed()
        body.assertIsDisplayed()
        bodies.assertCountEquals(1)
        sending.assertDoesNotExist()
    }

    @Test
    fun firstAlreadyEchoedSendIsReadableImmediatelyInSettledEmptyChatWhileHistoryIsQueued() {
        val terminal = LoadState.NotLoading(endOfPaginationReached = true)
        val pages = MutableStateFlow(PagingData.from(emptyList<MessageEntity>(), sourceLoadStates = LoadStates(terminal, terminal, terminal)))
        val echo =
            MessageEntity(
                id = 1,
                bufferId = buffer.id,
                msgid = "server-echo",
                dedupKey = "pending:motd-test",
                sender = "me",
                kind = MessageKind.PRIVMSG,
                text = "First local send",
                serverTime = 1_000,
                timelineOrder = 1,
                isSelf = true,
            )
        setContent(
            draft = { ComposerDraftState(echo.text, hydrated = true, revision = 1) },
            pages = pages,
            historySyncStatus = HistorySyncStatus.Queued,
            collapseTitleBar = { false },
            onSubmit = { text, followNewest ->
                assertEquals(echo.text, text)
                assertTrue(followNewest)
            },
        )
        compose.waitForIdle()
        compose.onNodeWithTag("chat_composer_send").performClick()
        val body = compose.onNodeWithText(echo.text, useUnmergedTree = true)
        body.assertDoesNotExist()
        val bodies = compose.onAllNodesWithText(echo.text, useUnmergedTree = true)
        val host = compose.onNodeWithTag("chat_bottom_host")
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { pages.value = PagingData.from(listOf(echo)) }
        compose.mainClock.advanceTimeUntil(1_000) { bodies.fetchSemanticsNodes().isNotEmpty() }
        val first = body.assertIsDisplayed().fetchSemanticsNode()
        val bounds = first.boundsInRoot
        val composerTop = host.fetchSemanticsNode().boundsInRoot.top
        assertEquals("The first durable body is not clipped", first.size.height.toFloat(), bounds.height, 1f)
        assertTrue("The whole body is above the composer", bounds.bottom <= composerTop)
        compose.mainClock.advanceTimeBy(1_000)
        body.assertIsDisplayed()
        assertTrue("The first durable body rises into the full-height row", body.fetchSemanticsNode().boundsInRoot.top < bounds.top)
        assertEquals(first.id, body.fetchSemanticsNode().id)
        bodies.assertCountEquals(1)
    }

    @Test
    @Config(sdk = [35])
    fun composerTravelMovesOneDurableBodyWithoutMovingHistoryWithIt() {
        val history = headerHistory()
        val pages = MutableStateFlow(PagingData.from(history))
        val text = "Travel from the composer"
        val pending = startComposerTravel(text, history, pages)
        val prior = compose.onNodeWithText(history.first().text, useUnmergedTree = true)
        val body = compose.onNodeWithText(text, useUnmergedTree = true)
        val allBodies = compose.onAllNodesWithText(text, useUnmergedTree = true)
        val start = body.getUnclippedBoundsInRoot()
        allBodies.assertCountEquals(1)
        val startId = body.fetchSemanticsNode().id
        val priorAtStart = prior.getUnclippedBoundsInRoot()
        compose.mainClock.advanceTimeBy(64)
        val beforeEcho = body.getUnclippedBoundsInRoot()
        val echo = pending.copy(msgid = "flight-echo", pendingLabel = null, serverTimeAuthoritative = true)
        compose.runOnIdle { pages.value = PagingData.from(listOf(echo) + history) }
        val confirmed = compose.onAllNodesWithTag(timelineMessageTag(echo.msgid, echo.id), useUnmergedTree = true)
        compose.mainClock.advanceTimeUntil(1_000) { confirmed.fetchSemanticsNodes().isNotEmpty() }
        allBodies.assertCountEquals(1)
        assertEquals(startId, body.fetchSemanticsNode().id)
        val afterEcho = body.getUnclippedBoundsInRoot()
        assertTrue("Echo does not restart the ongoing travel", afterEcho.top <= beforeEcho.top)
        compose.mainClock.advanceTimeBy(240)
        val finish = body.getUnclippedBoundsInRoot()
        assertTrue("An unchanged-size echo continues the flight", afterEcho.left < finish.left)
        assertTrue("The real message travels farther than the inline rise", start.top - finish.top > 8.dp)
        assertEquals(priorAtStart, prior.getUnclippedBoundsInRoot())
        assertEquals(startId, body.fetchSemanticsNode().id)
    }

    @Test
    @Config(sdk = [35])
    fun tallReplyTravelsAndStaysAtNewestWhenConfirmationBeatsPaging() =
        withTranslationOwner(sourceText = "The first quoted line\nThe second quoted line") { _, owner, parent ->
            compose.waitUntil(5_000) {
                compose.waitForIdle()
                owner.composerDraft.value.hydrated
            }
            val restored = checkNotNull(owner.composerDraft.value.replyTo)
            assertEquals(parent.id, restored.id)
            assertRestoredReplyTravel(owner, restored)
        }

    private fun assertRestoredReplyTravel(
        owner: ChatViewModel,
        parent: MessageEntity,
    ) {
        val history = headerHistory().filterNot { it.id == parent.id }
        val pages = MutableStateFlow(PagingData.from(history))
        val committed = MutableStateFlow<List<MessageEntity>>(emptyList())
        val text = "Reply motion test"
        var draft by mutableStateOf(ComposerDraftState(text, hydrated = true, revision = 1, replyTo = parent))
        var label = ""
        setContent(
            draft = { draft },
            replyTo = { draft.replyTo },
            replyPreview = { target ->
                assertEquals(ReplyTarget(parent.msgid, parent.id), target)
                owner.replyPreview(target).also { assertEquals(ReplyPreviewData(parent.sender, parent.text), it.value) }
            },
            pages = pages,
            collapseTitleBar = { false },
            sendHandoff =
                ChatSendHandoff(
                    submitWithTravel = { _, key ->
                        label = key
                        draft = draft.copy(submittingReply = true, submittingMessage = true)
                    },
                    unpagedSends = committed,
                ),
            onSubmit = { _, _ -> error("The live reply should claim composer travel") },
        )
        val timeline = compose.onNodeWithTag("chat_timeline")
        val view = checkNotNull(timeline.fetchSemanticsNode().root as? ViewRootForTest).view
        setIme(view, 240)
        timeline.performScrollToIndex(0)
        val field = compose.onNodeWithTag("chat_composer_field")
        field.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        // The editor trades width with the attachment action after Send; its row stays anchored.
        val input = compose.onNodeWithTag("chat_composer_input_row")
        val editor = input.getUnclippedBoundsInRoot()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.mainClock.advanceTimeBy(64)
        val pending =
            history.first().copy(
                id = 101,
                timelineOrder = 101,
                serverTime = 101_000,
                msgid = null,
                sender = "me",
                text = text,
                isSelf = true,
                replyToEventId = parent.id,
                replyToMsgid = parent.msgid,
                pendingLabel = label,
                dedupKey = "pending:$label",
                serverTimeAuthoritative = false,
            )
        compose.runOnIdle {
            draft = ComposerDraftState(hydrated = true, revision = 2)
            committed.value = listOf(pending)
        }
        val quote = compose.onNodeWithTag("chat_reply_preview", useUnmergedTree = true)
        val quotes = compose.onAllNodesWithTag("chat_reply_preview", useUnmergedTree = true)
        compose.mainClock.advanceTimeUntil(1_000) { quotes.fetchSemanticsNodes().isNotEmpty() }
        val quoteId = quote.fetchSemanticsNode().id
        compose.onNode(hasText(parent.text) and hasAnyAncestor(hasTestTag("chat_reply_preview")), useUnmergedTree = true).assertIsDisplayed()
        val body = compose.onNodeWithText(text, useUnmergedTree = true)
        val bodyId = body.fetchSemanticsNode().id
        val start = body.getUnclippedBoundsInRoot()
        assertTrue("The tall quote launches over the field rather than popping in inline", start.bottom > editor.top)
        compose.mainClock.advanceTimeBy(48)
        val moving = body.getUnclippedBoundsInRoot()
        assertTrue("The reply rises from the composer", moving.top < start.top)

        val echo = pending.copy(msgid = "reply-echo", pendingLabel = null, serverTimeAuthoritative = true)
        compose.runOnIdle { committed.value = listOf(echo) }
        val confirmed = compose.onAllNodesWithTag(timelineMessageTag(echo.msgid, echo.id), useUnmergedTree = true)
        compose.mainClock.advanceTimeUntil(1_000) { confirmed.fetchSemanticsNodes().isNotEmpty() }
        assertEquals("Confirmation must not substitute a quote-less startup bubble", quoteId, quote.fetchSemanticsNode().id)
        assertEquals(bodyId, body.fetchSemanticsNode().id)
        compose.mainClock.advanceTimeBy(400)
        val landed = body.getUnclippedBoundsInRoot()
        assertTrue("The reply lands above the editor", landed.top < moving.top && landed.bottom <= editor.top)

        compose.runOnIdle { pages.value = PagingData.from(listOf(echo) + history) }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { committed.value = emptyList() }
        compose.mainClock.advanceTimeBy(500)
        quotes.assertCountEquals(1)
        assertEquals(quoteId, quote.assertIsDisplayed().fetchSemanticsNode().id)
        assertEquals(bodyId, body.assertIsDisplayed().fetchSemanticsNode().id)
        assertEquals("Paging adoption keeps the reply at newest", landed, body.getUnclippedBoundsInRoot())
        assertEquals("The input row stays anchored to the keyboard", editor, input.getUnclippedBoundsInRoot())
        field.assertIsFocused()
    }

    @Test
    @Config(sdk = [35])
    fun composerTravelStillRunsWhenTheDurableRowIsDelayed() {
        val history = headerHistory()
        val text = "Travel after delayed row placement"
        startComposerTravel(text, history, MutableStateFlow(PagingData.from(history)), placementDelayMs = 240)
        assertTravelInProgress(text)
    }

    @Test
    @Config(sdk = [35])
    fun legacyReplanReplacesFlyingPayloadWithoutReplayingItsEntry() = assertReplannedTravel(multiline = true)

    @Test
    @Config(sdk = [35])
    fun changedDedupKeyCutsTravelEvenWhenPaintedSizeIsUnchanged() = assertReplannedTravel(multiline = false)

    private fun assertReplannedTravel(multiline: Boolean) {
        val firstChunk = "Travel from the composer"
        val secondChunk = "Second legacy chunk"
        val text = if (multiline) "$firstChunk\n$secondChunk" else firstChunk
        val history = headerHistory()
        val pages = MutableStateFlow(PagingData.from(history))
        val pending = startComposerTravel(text, history, pages)
        val tag = timelineMessageTag(null, pending.id)
        val row = compose.onNodeWithTag(tag, useUnmergedTree = true)
        val original = compose.onNodeWithText(text, useUnmergedTree = true)
        val rowId = row.fetchSemanticsNode().id
        assertTravelInProgress(text)

        // Legacy fallback reuses the first ID and server time, with new labels for every chunk.
        // Keep the first body's paint unchanged in the single-line control to isolate key invalidation.
        val first = pending.copy(text = firstChunk, pendingLabel = "legacy-one", dedupKey = "pending:legacy-one")
        val second = first.copy(id = 102, timelineOrder = 102, text = secondChunk, pendingLabel = "legacy-two", dedupKey = "pending:legacy-two")
        compose.runOnIdle { pages.value = PagingData.from(listOf(second, first) + history) }
        val sibling = compose.onAllNodesWithText(second.text, useUnmergedTree = true)
        compose.mainClock.advanceTimeUntil(1_000) { sibling.fetchSemanticsNodes().isNotEmpty() }
        if (multiline) original.assertDoesNotExist()
        assertEquals("The first chunk keeps the durable row", rowId, row.fetchSemanticsNode().id)
        compose.onAllNodesWithText(first.text, useUnmergedTree = true).assertCountEquals(1)
        sibling.assertCountEquals(1)
        val retainedBody = compose.onNodeWithText(first.text, useUnmergedTree = true).assertIsDisplayed()
        val siblingBody = compose.onNodeWithText(second.text, useUnmergedTree = true).assertIsDisplayed()
        val retainedAtReplan = retainedBody.getUnclippedBoundsInRoot()
        val siblingAtReplan = siblingBody.getUnclippedBoundsInRoot()
        compose.mainClock.advanceTimeBy(240)
        assertEquals("Rewritten row draws inline immediately and does not rise again", retainedAtReplan, retainedBody.getUnclippedBoundsInRoot())
        val siblingSettled = siblingBody.getUnclippedBoundsInRoot()
        assertEquals("New chunk does not inherit composer travel", siblingAtReplan.left, siblingSettled.left)
        assertTrue("New chunk can only use the normal inline rise", siblingAtReplan.top - siblingSettled.top in 0.dp..8.dp)
    }

    @Test
    @Config(sdk = [35])
    fun sameKeyEchoWithTallerBodyCutsTravelToInline() {
        val text = "Travel from the composer"
        val history = headerHistory()
        val pages = MutableStateFlow(PagingData.from(history))
        val pending = startComposerTravel(text, history, pages)
        assertTravelInProgress(text)

        val echo =
            pending.copy(
                text = "$text\nFirst extra line\nSecond extra line\nThird extra line",
                msgid = "resized-flight-echo",
                pendingLabel = null,
                serverTimeAuthoritative = true,
            )
        compose.runOnIdle { pages.value = PagingData.from(listOf(echo) + history) }
        val confirmed = compose.onAllNodesWithTag(timelineMessageTag(echo.msgid, echo.id), useUnmergedTree = true)
        compose.mainClock.advanceTimeUntil(1_000) { confirmed.fetchSemanticsNodes().isNotEmpty() }
        val body = compose.onNodeWithText(echo.text, useUnmergedTree = true).assertIsDisplayed()
        val resized = body.getUnclippedBoundsInRoot()
        compose.mainClock.advanceTimeBy(240)
        assertEquals("The resized echo immediately draws in the row at full size", resized, body.getUnclippedBoundsInRoot())
    }

    private fun assertTravelInProgress(text: String) {
        val body = compose.onNodeWithText(text, useUnmergedTree = true)
        val start = body.getUnclippedBoundsInRoot()
        compose.mainClock.advanceTimeBy(48)
        val mid = body.getUnclippedBoundsInRoot()
        assertTrue("The original body is traveling from the composer, not just rising inline", mid.left > start.left + 1.dp)
    }

    private fun startComposerTravel(
        text: String,
        history: List<MessageEntity>,
        pages: MutableStateFlow<PagingData<MessageEntity>>,
        placementDelayMs: Long = 0,
    ): MessageEntity {
        var sent: MessageEntity? = null
        setContent(
            draft = { ComposerDraftState(text, hydrated = true, revision = 1) },
            pages = pages,
            collapseTitleBar = { false },
            onSubmitWithTravel = { raw, label ->
                val outgoing =
                    history.first().copy(
                        id = 101,
                        timelineOrder = 101,
                        serverTime = 101_000,
                        msgid = null,
                        sender = "me",
                        text = raw,
                        isSelf = true,
                        pendingLabel = label,
                        dedupKey = "pending:$label",
                        serverTimeAuthoritative = false,
                    )
                sent = outgoing
                if (placementDelayMs > 0) ShadowSystemClock.advanceBy(Duration.ofMillis(placementDelayMs))
                pages.value = PagingData.from(listOf(outgoing) + history)
            },
            onSubmit = { _, _ -> error("The stationary live composer should arm the travel") },
        )
        compose.onNodeWithTag("chat_timeline").performScrollToIndex(0)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("chat_composer_send").performClick()
        val pending = checkNotNull(sent)
        val rows = compose.onAllNodesWithTag(timelineMessageTag(null, pending.id), useUnmergedTree = true)
        compose.mainClock.advanceTimeUntil(1_000) { rows.fetchSemanticsNodes().isNotEmpty() }
        return pending
    }

    @Test
    @Config(sdk = [35])
    fun localOutgoingBodyImmediatelyDisplacesHistoryAndKeepsItsNodeAfterEcho() = assertLocalOutgoingPlacement(dismissIme = false)

    @Test
    @Config(sdk = [35])
    fun twoLineAlreadyEchoedBodyImmediatelyDisplacesHistoryDuringImeDismissal() = assertLocalOutgoingPlacement(dismissIme = true)

    private fun assertLocalOutgoingPlacement(dismissIme: Boolean) {
        val history = headerHistory()
        val pending =
            history.first().copy(
                id = 101,
                timelineOrder = 101,
                serverTime = 101_000,
                msgid = null,
                sender = "me",
                text = "Local outgoing body",
                isSelf = true,
                pendingLabel = "motd-test",
                dedupKey = "pending:motd-test",
                serverTimeAuthoritative = false,
            )
        val echo = pending.copy(msgid = "server-echo", pendingLabel = null, serverTimeAuthoritative = true)
        val pages = MutableStateFlow(PagingData.from(history))
        val density = if (dismissIme) LayoutDensity.TWO_LINE else LayoutDensity.COMFORTABLE
        setContent(
            draft = { ComposerDraftState(pending.text, hydrated = true, revision = 1) },
            pages = pages,
            layoutDensity = { density },
            conversationLayout = ConversationLayoutState(global = density),
            collapseTitleBar = { false },
            onSubmit = { text, followNewest ->
                assertEquals(pending.text, text)
                assertTrue(followNewest)
            },
        )
        val timeline = compose.onNodeWithTag("chat_timeline")
        val host = compose.onNodeWithTag("chat_bottom_host")
        val view = checkNotNull(timeline.fetchSemanticsNode().root as? ViewRootForTest).view
        if (dismissIme) setIme(view, 240)
        timeline.performScrollToIndex(0)

        fun row(message: MessageEntity) = compose.onNodeWithTag(timelineMessageTag(message.msgid, message.id), useUnmergedTree = true)

        val prior = row(history.first())
        val arrival = if (dismissIme) echo else pending
        val bodies = compose.onAllNodesWithText(pending.text, useUnmergedTree = true)
        val body = compose.onNodeWithText(pending.text, useUnmergedTree = true)

        fun hostTop() = host.fetchSemanticsNode().boundsInRoot.top

        fun priorDistance() = hostTop() - prior.fetchSemanticsNode().boundsInRoot.top

        fun bodyDistance() = hostTop() - body.fetchSemanticsNode().boundsInRoot.top

        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.mainClock.advanceTimeBy(128)
        body.assertDoesNotExist()
        val before = priorDistance()
        val keyboardTop = hostTop()
        if (dismissIme) setIme(view, 160)
        compose.runOnIdle { pages.value = PagingData.from(listOf(arrival) + history) }
        compose.mainClock.advanceTimeUntil(1_000) { bodies.fetchSemanticsNodes().isNotEmpty() }
        bodies.assertCountEquals(1)
        val mountedRow = row(arrival).fetchSemanticsNode()
        val mountedRowId = mountedRow.id
        val first = body.assertIsDisplayed().fetchSemanticsNode()
        val bodyId = first.id
        assertEquals("The first frame shows the whole body", first.size.height.toFloat(), first.boundsInRoot.height, 1f)
        assertTrue("The whole body is above the composer", first.boundsInRoot.bottom <= hostTop())
        val opening = bodyDistance()
        val openingPrior = priorDistance()
        assertTrue("Existing history vacates the send slot immediately", openingPrior > before)
        val priorBottom = prior.fetchSemanticsNode().boundsInRoot.bottom
        assertTrue("The previous row does not overlap the new one", priorBottom <= mountedRow.boundsInRoot.top)

        val rowDistance = hostTop() - mountedRow.boundsInRoot.top
        compose.mainClock.advanceTimeBy(64)
        val midRise = bodyDistance()
        assertEquals("The row slot does not move with its contents", rowDistance, hostTop() - row(arrival).fetchSemanticsNode().boundsInRoot.top, 1f)
        if (dismissIme) setIme(view, 0)
        compose.mainClock.advanceTimeBy(1_000)
        body.assertIsDisplayed()
        val settled = bodyDistance()
        assertTrue("The outgoing contents rise into the already placed row", settled > opening + 1f)
        assertTrue("The rise never moves the contents down or past their destination", midRise in opening - 1f..settled + 1f)
        assertEquals("IME motion and the rise do not move the row slot relative to the composer", rowDistance, hostTop() - row(arrival).fetchSemanticsNode().boundsInRoot.top, 1f)
        assertEquals("The neighbor starts at its final distance from the composer", openingPrior, priorDistance(), 1f)
        assertEquals("Placement must not remount the text", bodyId, body.fetchSemanticsNode().id)
        if (dismissIme) {
            assertTrue("The composer follows keyboard dismissal", hostTop() > keyboardTop)
        } else {
            compose.onNodeWithContentDescription("Sending…").assertIsDisplayed()
            compose.runOnIdle { pages.value = PagingData.from(listOf(echo) + history) }
            val confirmed = compose.onAllNodesWithTag(timelineMessageTag(echo.msgid, echo.id), useUnmergedTree = true)
            compose.mainClock.advanceTimeUntil(1_000) { confirmed.fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("Sending…").assertDoesNotExist()
            compose.onAllNodesWithText(echo.text, useUnmergedTree = true).assertCountEquals(1)
            assertEquals("The server msgid changes the tag, not the row", mountedRowId, row(echo).fetchSemanticsNode().id)
            assertEquals("Echo updates the mounted local body", bodyId, body.fetchSemanticsNode().id)
            assertEquals("Echo must not move the body", settled, bodyDistance(), 1f)
        }
    }

    private fun setIme(
        view: View,
        bottom: Int,
    ) {
        compose.runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(
                view,
                WindowInsetsCompat
                    .Builder()
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, bottom))
                    .setVisible(WindowInsetsCompat.Type.ime(), bottom > 0)
                    .build(),
            )
        }
        compose.waitForIdle()
    }

    @Test
    fun draggingIntoHistoryAfterSendDoesNotFollowDelayedLocalRow() {
        val history = headerHistory()
        val pages = MutableStateFlow(PagingData.from(history))
        val sent =
            history.first().copy(
                id = 101,
                timelineOrder = 101,
                serverTime = 101_000,
                msgid = "server-echo",
                dedupKey = "pending:motd-test",
                sender = "me",
                isSelf = true,
                text = "Sent before dragging",
            )
        setContent(
            draft = { ComposerDraftState(sent.text, hydrated = true, revision = 1) },
            pages = pages,
            collapseTitleBar = { false },
            onSubmit = { _, followNewest -> assertTrue(followNewest) },
        )
        val timeline = compose.onNodeWithTag("chat_timeline")
        timeline.performScrollToIndex(0)
        compose.onNodeWithTag("chat_composer_send").performClick()
        timeline.performTouchInput {
            down(center)
            moveBy(Offset(0f, height * 0.4f))
        }
        val anchor = compose.onNodeWithText(history[10].text)
        val before = anchor.assertIsDisplayed().getUnclippedBoundsInRoot()
        compose.runOnIdle { pages.value = PagingData.from(listOf(sent) + history) }
        assertEquals("The reader's anchored row must not jump", before, anchor.assertIsDisplayed().getUnclippedBoundsInRoot())
        timeline.performTouchInput {
            advanceEventTime(200)
            up()
        }
        compose.onNodeWithText(sent.text).assertIsNotDisplayed()
        compose.onNodeWithTag("chat_scroll_to_bottom_fab").assertIsDisplayed().performClick()
        compose.onNodeWithText(sent.text).assertIsDisplayed()
    }

    @Test
    fun richBurstWithLocalSendAppearsInTranscriptOrder() {
        val launchedAt = 1_000L
        val history =
            MessageEntity(
                id = 41,
                bufferId = buffer.id,
                serverTime = launchedAt - 1,
                sender = "alice",
                kind = MessageKind.PRIVMSG,
                text = "Already at the live bottom",
                dedupKey = "rich-burst-history",
                timelineOrder = 41,
            )
        val pending =
            history.copy(
                id = 42,
                serverTime = launchedAt + 1,
                sender = "me",
                text = "My outgoing message",
                isSelf = true,
                pendingLabel = "rich-burst-pending",
                dedupKey = "pending:rich-burst-pending",
                serverTimeAuthoritative = false,
                timelineOrder = 42,
            )
        val image =
            history.copy(
                id = 43,
                serverTime = launchedAt + 2,
                text = "https://example.invalid/burst/photo.png",
                dedupKey = "rich-burst-image",
                timelineOrder = 43,
            )
        val web =
            history.copy(
                id = 44,
                serverTime = launchedAt + 3,
                sender = "bob",
                text = "https://example.invalid/burst/article",
                dedupKey = "rich-burst-web",
                timelineOrder = 44,
            )
        // Seed only the parsed URLs: the test harness leaves remote media off, so the image and
        // web card use their offline affordances without waiting for any fetch.
        MessageUrlCache.put(image.text, messageUrls(image.text))
        MessageUrlCache.put(web.text, messageUrls(web.text))
        val pages = MutableStateFlow(PagingData.from(listOf(history)))
        setContent(
            draft = { ComposerDraftState(pending.text, hydrated = true, revision = 1) },
            pages = pages,
            layoutDensity = { LayoutDensity.COMFORTABLE },
            onSubmit = { text, _ ->
                assertEquals(pending.text, text)
            },
        )

        fun row(message: MessageEntity) = compose.onNodeWithTag(timelineMessageTag(message.msgid, message.id), useUnmergedTree = true)
        val field = compose.onNodeWithTag("chat_composer_field")
        val emptyDraft = SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(""))
        row(history).assertIsDisplayed()
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(pending.text)))

        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.mainClock.advanceTimeBy(64)
        compose.runOnIdle {
            pages.value = PagingData.from(listOf(web, image, pending, history))
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        val tops =
            listOf(history, pending, image, web).map {
                row(it)
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .boundsInRoot
                    .top
            }
        assertTrue("History, outgoing, image and web must remain in transcript order: $tops", tops.zipWithNext().all { (older, newer) -> older < newer })
        compose.onNodeWithTag("inline_media_awaiting", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("link_preview_awaiting", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithText(pending.text, useUnmergedTree = true).assertCountEquals(1)
        field.assert(emptyDraft)
    }

    @Test
    fun republishedDraft_returnsTextTheSendNeverConsumed() {
        var draft by mutableStateOf(ComposerDraftState("hello", hydrated = true, revision = 1))
        setContent(draft = { draft }) { _, _ -> }

        compose.onNodeWithTag("chat_composer_send").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("hello").assertDoesNotExist()

        // What the ViewModel does when a send is rejected or its draft went stale: the same text
        // under a fresh revision, which is the screen's only signal to restore the field.
        draft = draft.copy(revision = draft.revision + 1)
        compose.waitForIdle()

        compose.onNodeWithText("hello").assertIsDisplayed()
    }

    @Test
    fun replyBanner_staysHiddenUntilDurableAcceptance() = assertReplyBannerDuringSubmission(rejection = null)

    @Test
    fun replyBanner_restoresTheSameReplyOnRejection() = assertReplyBannerDuringSubmission(rejection = SendRejectionReason.PERSISTENCE_FAILED)

    private fun assertReplyBannerDuringSubmission(rejection: SendRejectionReason?) {
        val sendGate = CompletableDeferred<Unit>()
        val submittedReply = CompletableDeferred<Long?>()
        withTranslationOwner(
            createOwner = { db, scope ->
                ChatViewModelTest.externalTranslationFixture(
                    db,
                    buffer,
                    scope,
                    sendGate = sendGate,
                    sendRejection = rejection,
                    onSendMessage = { _, _, reply, _ -> submittedReply.complete(reply) },
                )
            },
        ) { db, owner, parent ->
            val store = ComposerDraftStore(db)
            lateinit var submission: Job
            setContent(
                draft = { owner.composerDraft.value },
                chatViewModel = owner,
                pages = flowOf(PagingData.from(listOf(parent))),
                collapseTitleBar = { false },
                onSubmit = { text, followNewest -> submission = owner.submit(text, onOpenBuffer = {}, followNewest = followNewest) },
            )
            compose.waitUntil(5_000) {
                compose.waitForIdle()
                val currentRoom = owner.state.value.buffer
                owner.composerDraft.value.hydrated && currentRoom?.id == buffer.id
            }
            compose.onNodeWithTag("chat_timeline").performScrollToIndex(0)
            compose.onNodeWithTag(timelineMessageTag(parent.msgid, parent.id), useUnmergedTree = true).assertIsDisplayed()
            val banner = compose.onNodeWithText("Replying to alice")
            banner.assertIsDisplayed()
            val host = compose.onNodeWithTag("chat_bottom_host")

            fun hostHeight() = host.getUnclippedBoundsInRoot().let { it.bottom - it.top }

            val initialHeight = hostHeight()
            val draft = owner.composerDraft.value
            compose.mainClock.autoAdvance = false
            compose.onNodeWithTag("chat_composer_send").performClick()
            compose.waitUntil(5_000) {
                compose.waitForIdle()
                submittedReply.isCompleted
            }
            assertEquals(parent.id, runBlocking { submittedReply.await() })
            compose.mainClock.advanceTimeBy(128)
            compose.waitForIdle()
            assertTrue("The reply must shrink while the result is pending", hostHeight() < initialHeight)
            assertTrue(owner.composerDraft.value.submittingReply)

            compose.mainClock.advanceTimeBy(2_000)
            compose.waitForIdle()

            assertEquals(draft.revision, owner.composerDraft.value.revision)
            val pending = runBlocking { store.loadDraft(buffer.id) }
            assertEquals(parent.id, pending?.replyToEventId)
            banner.assertDoesNotExist()
            compose.mainClock.autoAdvance = true

            sendGate.complete(Unit)
            compose.waitUntil(5_000) {
                compose.waitForIdle()
                submission.isCompleted
            }
            assertTrue(owner.composerDraft.value.revision > draft.revision)
            assertFalse(owner.composerDraft.value.submittingReply)
            val persisted = runBlocking { store.loadDraft(buffer.id) }
            if (rejection == null) {
                assertNull(persisted)
                banner.assertDoesNotExist()
                compose.onNodeWithText("Unsent draft").assertDoesNotExist()
            } else {
                assertEquals(parent.id, persisted?.replyToEventId)
                banner.assertIsDisplayed()
                compose.onNodeWithText("Unsent draft").assertIsDisplayed()
                compose.onNodeWithTag("chat_composer_error").assertIsDisplayed()
            }
        }
    }
}
