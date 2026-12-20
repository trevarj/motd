package io.github.trevarj.motd

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle

internal abstract class LauncherActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Start or bring forward the chat task, not the transient launcher entry's task.
        startActivity(
            Intent
                .makeMainActivity(ComponentName(this, MainActivity::class.java))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
        )
        finish()
    }
}

internal class LauncherDefault : LauncherActivity()

internal class LauncherMono : LauncherActivity()

internal class LauncherTerminal : LauncherActivity()

internal class LauncherGruvbox : LauncherActivity()

internal class LauncherCatppuccin : LauncherActivity()

internal class LauncherNord : LauncherActivity()

internal class LauncherLight : LauncherActivity()
