package io.github.trevarj.motd.service

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.R
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class NotificationChannelLocalizationTest {
    @OptIn(UnstableApi::class)
    @Test
    fun renamesExistingChannelsWithoutChangingOptionsOrRepostingNotifications() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = context.getSystemService(NotificationManager::class.java)
        val localized =
            context.createConfigurationContext(
                Configuration(context.resources.configuration).apply { setLocales(LocaleList.forLanguageTags("ar-XB")) },
            )
        val status = MotdNotifications.CHANNEL_STATUS
        val media = DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID
        val vibration = longArrayOf(100, 200)
        manager.createNotificationChannel(
            NotificationChannel(status, context.getString(R.string.connection_notification_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Existing description"
                setShowBadge(false)
                setSound(null, null)
                vibrationPattern = vibration
            },
        )
        manager.createNotificationChannel(NotificationChannel(media, "Now playing", NotificationManager.IMPORTANCE_LOW))
        manager.notify(
            1,
            NotificationCompat
                .Builder(context, status)
                .setSmallIcon(R.drawable.ic_notification_motd)
                .setContentText("Existing notification")
                .build(),
        )
        val active = manager.activeNotifications.single()

        MotdNotifications.updateChannelNames(localized)

        val renamed = manager.getNotificationChannel(status)
        assertNotEquals(context.getString(R.string.connection_notification_channel), renamed.name.toString())
        assertEquals(localized.getString(R.string.connection_notification_channel), renamed.name.toString())
        assertEquals(localized.getString(R.string.system_channel_playback), manager.getNotificationChannel(media).name.toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, renamed.importance)
        assertEquals("Existing description", renamed.description)
        assertFalse(renamed.canShowBadge())
        assertNull(renamed.sound)
        assertArrayEquals(vibration, renamed.vibrationPattern)
        assertNull(manager.getNotificationChannel(MotdNotifications.CHANNEL_MESSAGES))
        assertSame(active.notification, manager.activeNotifications.single().notification)
    }
}
