package io.github.trevarj.motd.moderation

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.trevarj.motd.BuildConfig
import io.github.trevarj.motd.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Increment whenever the posting rules change; acceptance is installation-local, not network data. */
internal const val POSTING_TERMS_VERSION = 1

internal fun mayPost(
    play: Boolean,
    acceptedVersion: Int,
): Boolean = !play || acceptedVersion == POSTING_TERMS_VERSION

internal object PostingTerms {
    private const val VERSION_KEY = "accepted_version"
    private val promptRequested = MutableStateFlow(false)
    private val versionChanges = MutableStateFlow(0)
    val prompt = promptRequested.asStateFlow()
    val changes = versionChanges.asStateFlow()

    private fun prefs(context: Context) = context.getSharedPreferences("posting_terms", Context.MODE_PRIVATE)

    fun allowed(
        context: Context,
        prompt: Boolean = true,
    ): Boolean {
        if (!BuildConfig.MOTD_PLAY || mayPost(true, prefs(context).getInt(VERSION_KEY, 0))) return true
        if (prompt) promptRequested.value = true
        return false
    }

    fun accept(context: Context) {
        prefs(context).edit { putInt(VERSION_KEY, POSTING_TERMS_VERSION) }
        versionChanges.value = POSTING_TERMS_VERSION
        dismiss()
    }

    fun dismiss() {
        promptRequested.value = false
    }
}

@Composable
internal fun PostingTermsHost() {
    if (!BuildConfig.MOTD_PLAY) return
    val requested by PostingTerms.prompt.collectAsStateWithLifecycle()
    if (!requested) return
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = PostingTerms::dismiss,
        title = { Text(stringResource(R.string.posting_terms_title)) },
        text = { Text(stringResource(R.string.posting_terms_body, POSTING_TERMS_VERSION)) },
        confirmButton = {
            TextButton(onClick = { PostingTerms.accept(context) }) { Text(stringResource(R.string.posting_terms_accept)) }
        },
        dismissButton = {
            TextButton(onClick = PostingTerms::dismiss) { Text(stringResource(R.string.posting_terms_read_only)) }
        },
    )
}
