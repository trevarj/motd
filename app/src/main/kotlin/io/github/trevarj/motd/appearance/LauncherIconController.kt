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
 * Namespace-stable class name for the `activity-alias` that carries [icon]'s MAIN/LAUNCHER
 * filter in AndroidManifest.xml. Package-qualify at the call site with the running process's
 * `packageName` (never this literal namespace) so `.debug`/`.e2e` applicationIdSuffix builds
 * resolve their own alias rather than the release one.
 */
internal fun launcherAliasFqcn(icon: LauncherIcon): String =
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
 * Switches the enabled `activity-alias` to match [io.github.trevarj.motd.data.prefs.AppearanceConfig.launcherIcon]
 * so the launcher can show the user's chosen variant.
 *
 * Exactly one alias is ever left enabled. `.MainActivity` itself stays exported for the SEND
 * share target and explicit-component launches (notifications, E2E `am start`); none of that is
 * affected by which alias currently owns the MAIN/LAUNCHER filter.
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
                        forEachChangedAlias(packageManager, icon) { component, state ->
                            add(PackageManager.ComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP))
                        }
                    }
                if (updates.isNotEmpty()) packageManager.setComponentEnabledSettings(updates)
            } else {
                forEachChangedAlias(packageManager, icon) { component, state ->
                    packageManager.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
                }
            }
        }

        private inline fun forEachChangedAlias(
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
         * The Mono alias ships `android:enabled="true"` in the manifest, so its unset
         * ([PackageManager.COMPONENT_ENABLED_STATE_DEFAULT]) state counts as enabled; every other
         * alias ships `android:enabled="false"`, so unset counts as disabled for them.
         */
        private inline fun changedState(
            packageManager: PackageManager,
            icon: LauncherIcon,
            enabled: Boolean,
            update: (ComponentName, Int) -> Unit,
        ) {
            val component = ComponentName(context.packageName, launcherAliasFqcn(icon))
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
