package io.github.trevarj.motd.appearance

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.data.prefs.LauncherIcon
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Namespace-stable name of [icon]'s launcher activity. Use the running process's `packageName`
 * for the other half of the ComponentName so applicationIdSuffix builds resolve their own entry.
 */
internal fun launcherActivityFqcn(icon: LauncherIcon): String =
    when (icon) {
        LauncherIcon.DEFAULT -> "io.github.trevarj.motd.LauncherDefault"
        LauncherIcon.MONO -> "io.github.trevarj.motd.LauncherMono"
        LauncherIcon.TERMINAL -> "io.github.trevarj.motd.LauncherTerminal"
        LauncherIcon.GRUVBOX -> "io.github.trevarj.motd.LauncherGruvbox"
        LauncherIcon.CATPPUCCIN -> "io.github.trevarj.motd.LauncherCatppuccin"
        LauncherIcon.NORD -> "io.github.trevarj.motd.LauncherNord"
        LauncherIcon.LIGHT -> "io.github.trevarj.motd.LauncherLight"
    }

/**
 * Enables the launcher activity for [io.github.trevarj.motd.data.prefs.AppearanceConfig.launcherIcon]
 * and disables the other launcher entries without changing `.MainActivity`.
 */
@Singleton
class LauncherIconController
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        fun apply(icon: LauncherIcon) {
            val packageManager = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val updates =
                    buildList {
                        forEachChangedActivity(packageManager, icon) { component, state ->
                            add(PackageManager.ComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP))
                        }
                    }
                if (updates.isNotEmpty()) packageManager.setComponentEnabledSettings(updates)
            } else {
                forEachChangedActivity(packageManager, icon) { component, state ->
                    packageManager.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
                }
            }
        }

        private inline fun forEachChangedActivity(
            packageManager: PackageManager,
            target: LauncherIcon,
            update: (ComponentName, Int) -> Unit,
        ) {
            changedState(packageManager, target, enabled = true, update)
            for (icon in LauncherIcon.entries) {
                if (icon != target) changedState(packageManager, icon, enabled = false, update)
            }
        }

        /**
         * Applies the target state only when it differs from the component's current state, so a
         * repeat call (e.g. process restart re-collecting the same preference) never trips the
         * launcher-icon refresh some home-screen implementations perform on every
         * `setComponentEnabledSetting` call.
         *
         * Only Mono is enabled in the manifest, so an unset override
         * ([PackageManager.COMPONENT_ENABLED_STATE_DEFAULT]) counts as enabled only for Mono.
         */
        private inline fun changedState(
            packageManager: PackageManager,
            icon: LauncherIcon,
            enabled: Boolean,
            update: (ComponentName, Int) -> Unit,
        ) {
            val component = ComponentName(context.packageName, launcherActivityFqcn(icon))
            val currentlyEnabled =
                when (packageManager.getComponentEnabledSetting(component)) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == LauncherIcon.MONO
                    else -> false
                }
            if (currentlyEnabled == enabled) return
            val state =
                if (enabled) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                }
            update(component, state)
        }
    }
