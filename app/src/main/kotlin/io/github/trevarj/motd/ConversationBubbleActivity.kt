package io.github.trevarj.motd

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.service.NotificationPreview
import io.github.trevarj.motd.service.canBubbleConversation
import io.github.trevarj.motd.ui.nav.MotdNavGraph
import io.github.trevarj.motd.ui.nav.PinnedChatWindow
import io.github.trevarj.motd.ui.theme.SystemBarThemeHost
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

@AndroidEntryPoint
class ConversationBubbleActivity :
    ComponentActivity(),
    SystemBarThemeHost {
    @Inject lateinit var db: MotdDatabase

    @Inject lateinit var settingsRepository: DataStoreSettingsRepository

    @Inject internal lateinit var motdWindow: MotdWindow

    private var roomId: Long? = null
    private var roomEligible by mutableStateOf(false)
    private var chatWindowActive by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bufferId = bubbleRoomId(intent)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
            bufferId == null ||
            (savedInstanceState != null && savedInstanceState.getLong(EXTRA_ROOM_ID) != bufferId)
        ) {
            finish()
            return
        }
        roomId = bufferId
        applyRecentsPrivacy(settingsRepository)
        enableEdgeToEdge()

        val uiStates = motdWindow.observeUiState(lifecycleScope)
        val pinnedChat =
            PinnedChatWindow(bufferId) { route ->
                if (roomEligible) startActivity(openConversationInMotdIntent(this, route))
            }
        setContent {
            val navController = rememberNavController()
            val uiState by uiStates.collectAsStateWithLifecycle()
            motdWindow.Content(
                uiState = uiState,
                chatWindowActive = chatWindowActive,
                overlays = {
                    if (roomEligible && chatWindowActive) {
                        CertTrustDialogHost()
                        io.github.trevarj.motd.moderation
                            .PostingTermsHost()
                    }
                },
            ) {
                if (roomEligible && uiState.rootReady) {
                    MotdNavGraph(
                        appearance = uiState.appearance,
                        navController = navController,
                        pinnedChat = pinnedChat,
                    )
                }
            }
        }
        lifecycleScope.launch {
            val preview =
                settingsRepository.notificationPreview.catch { cause ->
                    if (cause !is IOException) throw cause
                    emit(NotificationPreview.GENERIC)
                }
            combine(db.bufferDao().observe(bufferId), db.networkDao().observeAll(), preview) { resolved, networks, mode ->
                // The regular chat query follows redirects. A bubble never adopts the new room.
                val room = resolved?.takeIf { it.id == bufferId }
                canBubbleConversation(room, networks.firstOrNull { it.id == room?.networkId }, mode)
            }.first { eligible ->
                roomEligible = eligible && !isFinishing
                !roomEligible
            }
            finish()
        }
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        chatWindowActive = isTopResumedActivity
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (bubbleRoomId(intent) != roomId) {
            roomEligible = false
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        roomId?.let { outState.putLong(EXTRA_ROOM_ID, it) }
        super.onSaveInstanceState(outState)
    }

    companion object {
        @JvmStatic
        fun intent(
            context: Context,
            bufferId: Long,
        ): Intent {
            require(bufferId > 0)
            return Intent(context, ConversationBubbleActivity::class.java)
                .setAction(ACTION_OPEN_BUBBLE)
                .setData(bubbleRoomUri(bufferId))
                .putExtra(EXTRA_ROOM_ID, bufferId)
        }
    }
}

private const val ACTION_OPEN_BUBBLE = "io.github.trevarj.motd.OPEN_CONVERSATION_BUBBLE"
private const val EXTRA_ROOM_ID = "motd.bubble.roomId"

private fun bubbleRoomUri(bufferId: Long): Uri = "motd://conversation-bubble/$bufferId".toUri()

internal fun bubbleRoomId(intent: Intent): Long? {
    if (intent.action != ACTION_OPEN_BUBBLE) return null
    val bufferId = intent.getLongExtra(EXTRA_ROOM_ID, 0L)
    return bufferId.takeIf { it > 0 && intent.data == bubbleRoomUri(it) }
}
