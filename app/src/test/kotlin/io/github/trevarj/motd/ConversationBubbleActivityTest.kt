package io.github.trevarj.motd

import android.app.PendingIntent
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.ui.nav.ChatRoute
import io.github.trevarj.motd.ui.nav.NotificationTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ConversationBubbleActivityTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `opening another bubble does not retarget the first pending intent`() {
        fun pending(roomId: Long) =
            PendingIntent.getActivity(
                context,
                0,
                ConversationBubbleActivity.intent(context, roomId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val first = pending(7)
        val second = pending(19)
        assertEquals(7L, bubbleRoomId(shadowOf(first).savedIntent))
        assertEquals(19L, bubbleRoomId(shadowOf(second).savedIntent))
    }

    @Test
    fun `a bubble cannot adopt a room extra that disagrees with its identity`() {
        val first = ConversationBubbleActivity.intent(context, 7)
        val second = ConversationBubbleActivity.intent(context, 19)
        assertNull(bubbleRoomId(first.setData(second.data)))
    }

    @Test
    fun `handing a search hit to MOTD keeps its exact message target`() {
        val route = ChatRoute(bufferId = 19, jumpToTime = 123L, jumpToEventId = 43L)
        val intent = openConversationInMotdIntent(context, route)
        assertEquals(NotificationTarget(bufferId = 19, jumpToMsgid = null, jumpToTime = 123L, jumpToEventId = 43L), parseNotificationTarget(intent))
    }
}
