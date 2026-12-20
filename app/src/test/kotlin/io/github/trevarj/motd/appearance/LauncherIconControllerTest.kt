package io.github.trevarj.motd.appearance

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.LauncherActivity
import io.github.trevarj.motd.MainActivity
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.prefs.LauncherIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

class LauncherIconControllerTest {
    @Test fun activityFqcn_preserves_all_seven_launcher_component_names() {
        assertEquals("io.github.trevarj.motd.LauncherDefault", launcherActivityFqcn(LauncherIcon.DEFAULT))
        assertEquals("io.github.trevarj.motd.LauncherMono", launcherActivityFqcn(LauncherIcon.MONO))
        assertEquals("io.github.trevarj.motd.LauncherTerminal", launcherActivityFqcn(LauncherIcon.TERMINAL))
        assertEquals("io.github.trevarj.motd.LauncherGruvbox", launcherActivityFqcn(LauncherIcon.GRUVBOX))
        assertEquals("io.github.trevarj.motd.LauncherCatppuccin", launcherActivityFqcn(LauncherIcon.CATPPUCCIN))
        assertEquals("io.github.trevarj.motd.LauncherNord", launcherActivityFqcn(LauncherIcon.NORD))
        assertEquals("io.github.trevarj.motd.LauncherLight", launcherActivityFqcn(LauncherIcon.LIGHT))
    }
}

@RunWith(RobolectricTestRunner::class)
class LauncherIconControllerApplyTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val packageManager: PackageManager get() = context.packageManager
    private val controller by lazy { LauncherIconController(context) }

    private fun componentFor(icon: LauncherIcon) = ComponentName(context.packageName, launcherActivityFqcn(icon))

    private fun launcherActivities() =
        packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName),
            0,
        )

    @Test fun fresh_install_uses_mono_for_the_launcher_and_application_icon() {
        val activity = launcherActivities().single().activityInfo
        assertEquals(launcherActivityFqcn(LauncherIcon.MONO), activity.name)
        val monoIcons = setOf(R.mipmap.ic_launcher_mono, R.mipmap.ic_launcher_mono_round)
        assertTrue(activity.icon in monoIcons)
        assertTrue(context.applicationInfo.icon in monoIcons)
    }

    @Test fun apply_enables_only_the_selected_launcher_entry() {
        controller.apply(LauncherIcon.GRUVBOX)

        assertEquals(launcherActivityFqcn(LauncherIcon.GRUVBOX), launcherActivities().single().activityInfo.name)
    }

    @Test
    @Config(sdk = [32, 36])
    fun apply_switching_variants_exposes_only_the_selected_launcher_artwork() {
        controller.apply(LauncherIcon.NORD)
        val nord = launcherActivities().single().activityInfo
        assertEquals(launcherActivityFqcn(LauncherIcon.NORD), nord.name)
        assertTrue(nord.icon in setOf(R.mipmap.ic_launcher_nord, R.mipmap.ic_launcher_nord_round))

        controller.apply(LauncherIcon.LIGHT)
        val light = launcherActivities().single().activityInfo
        assertEquals(launcherActivityFqcn(LauncherIcon.LIGHT), light.name)
        assertTrue(light.icon in setOf(R.mipmap.ic_launcher_light, R.mipmap.ic_launcher_light_round))
    }

    @Test fun apply_mono_reconciles_legacy_component_overrides() {
        packageManager.setComponentEnabledSetting(
            componentFor(LauncherIcon.DEFAULT),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        packageManager.setComponentEnabledSetting(
            componentFor(LauncherIcon.MONO),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )

        controller.apply(LauncherIcon.MONO)

        assertEquals(launcherActivityFqcn(LauncherIcon.MONO), launcherActivities().single().activityInfo.name)
    }

    @Test fun apply_teal_enables_the_original_default_entry_instead_of_mono() {
        controller.apply(LauncherIcon.DEFAULT)

        val activity = launcherActivities().single().activityInfo
        assertEquals(launcherActivityFqcn(LauncherIcon.DEFAULT), activity.name)
        assertTrue(activity.icon in setOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_round))
    }

    @Test fun every_launcher_entry_opens_the_existing_chat_task_and_finishes() {
        val mainComponent = ComponentName(context, MainActivity::class.java)
        val main = packageManager.getActivityInfo(mainComponent, 0)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, main.launchMode)

        for (choice in LauncherIcon.entries) {
            controller.apply(choice)
            val entry = launcherActivities().single().activityInfo
            val entryClass = Class.forName(entry.name).asSubclass(LauncherActivity::class.java)
            val launch = Intent.makeMainActivity(ComponentName(context.packageName, entry.name))
            val activity = Robolectric.buildActivity(entryClass, launch).create().get()
            val destination = requireNotNull(shadowOf(activity).nextStartedActivity)

            assertEquals(mainComponent, destination.component)
            assertEquals(Intent.ACTION_MAIN, destination.action)
            assertTrue(destination.hasCategory(Intent.CATEGORY_LAUNCHER))
            assertTrue(destination.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            assertTrue(activity.isFinishing)
            assertNull(entry.taskAffinity)
            assertTrue(entry.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        }
    }

    @Test fun apply_does_not_override_mono_manifest_default_when_already_selected() {
        controller.apply(LauncherIcon.MONO)

        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            packageManager.getComponentEnabledSetting(componentFor(LauncherIcon.MONO)),
        )
    }
}
