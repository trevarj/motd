package io.github.trevarj.motd.moderation

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.BuildConfig
import io.github.trevarj.motd.R
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.repo.NetworkIgnoreRepositoryImpl
import io.github.trevarj.motd.data.repo.UserBlockTarget
import io.github.trevarj.motd.service.ConnectionManager
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
internal class ModerationViewModel
    @Inject
    constructor(
        @ApplicationContext context: Context,
        db: MotdDatabase,
        connections: ConnectionManager,
        ignores: NetworkIgnoreRepositoryImpl,
    ) : ViewModel() {
        val actions = ModerationActions(context, db, connections, ignores)
    }

internal class ModerationDialogHost(
    private val actions: ModerationActions,
) {
    private var request by mutableStateOf<Request?>(null)
    val isOpen: Boolean get() = request != null

    private sealed interface Request {
        data class Report(
            val subject: ReportSubject,
        ) : Request

        data class Block(
            val room: BufferEntity,
            val nick: String,
            val account: String?,
        ) : Request
    }

    fun report(
        room: BufferEntity,
        nick: String,
    ) {
        request = Request.Report(ReportSubject(room, nick))
    }

    fun report(
        room: BufferEntity,
        message: MessageEntity,
    ) {
        if (!message.canReportMessage(room)) return
        request = Request.Report(ReportSubject(room, message.sender, ReportMessage(message.serverTime, message.msgid, initialReportExcerpt(message.text))))
    }

    fun block(
        room: BufferEntity,
        nick: String,
        account: String?,
    ) {
        request = Request.Block(room, nick, account)
    }

    @Composable
    fun Content() {
        val current = request ?: return
        key(current) {
            when (current) {
                is Request.Report -> ReportDialog(current.subject, actions) { request = null }
                is Request.Block -> BlockDialog(current.room, current.nick, current.account, actions) { request = null }
            }
        }
    }
}

@Composable
internal fun rememberModerationDialogs(): ModerationDialogHost? {
    if (!BuildConfig.MOTD_PLAY) return null
    val viewModel: ModerationViewModel = hiltViewModel()
    return remember(viewModel) { ModerationDialogHost(viewModel.actions) }
}

@Composable
private fun ReportDialog(
    subject: ReportSubject,
    actions: ModerationActions,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reason by remember { mutableStateOf<ReportReason?>(null) }
    var review by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    var route by remember { mutableStateOf<OperatorRoute?>(null) }
    var excerpt by remember { mutableStateOf(subject.message?.excerpt.orEmpty()) }
    var include by remember { mutableStateOf(false) }
    var handoff by remember { mutableStateOf<Int?>(null) }
    val reasonLabel = reason?.let { stringResource(it.label) }.orEmpty()
    AlertDialog(
        onDismissRequest = dismiss,
        title = {
            Text(
                stringResource(
                    if (review) {
                        R.string.moderation_review
                    } else if (subject.message == null) {
                        R.string.moderation_report_user
                    } else {
                        R.string.moderation_report_message
                    },
                ),
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!review) {
                    Text(stringResource(R.string.moderation_reason_prompt))
                    for (candidate in ReportReason.entries) {
                        if (candidate == ReportReason.CHANNEL_STAFF && subject.room.type != io.github.trevarj.motd.data.db.BufferType.CHANNEL) continue
                        Row(
                            Modifier.fillMaxWidth().selectable(candidate == reason, role = Role.RadioButton, enabled = !busy, onClick = { reason = candidate }),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = candidate == reason, onClick = null)
                            Text(stringResource(candidate.label))
                        }
                    }
                } else {
                    val recipient = route
                    if (recipient == null || unavailable) {
                        Text(stringResource(R.string.moderation_route_unavailable))
                    } else {
                        Text(stringResource(R.string.moderation_recipient, recipient.email))
                        Text(recipient.documentation)
                        Text(reportBody(subject, recipient, reasonLabel, false, ""))
                        if (subject.message != null) {
                            Text(stringResource(R.string.moderation_excerpt_help))
                            OutlinedTextField(
                                value = excerpt,
                                onValueChange = {
                                    excerpt = it.take(500)
                                    include = false
                                },
                                label = { Text(stringResource(R.string.moderation_excerpt)) },
                                minLines = 2,
                                maxLines = 5,
                            )
                            Row(
                                Modifier.fillMaxWidth().toggleable(include, enabled = excerpt.isNotBlank(), role = Role.Checkbox, onValueChange = {
                                    if (it) excerpt = initialReportExcerpt(excerpt)
                                    include = it && excerpt.isNotBlank()
                                }),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Checkbox(checked = include, onCheckedChange = null, enabled = excerpt.isNotBlank())
                                Text(stringResource(R.string.moderation_include_excerpt))
                            }
                        }
                        Text(stringResource(handoff ?: R.string.moderation_email_handoff))
                    }
                }
            }
        },
        confirmButton = {
            if (!review) {
                TextButton(enabled = reason != null && !busy, onClick = {
                    val selected = reason ?: return@TextButton
                    busy = true
                    scope.launch {
                        try {
                            route = actions.route(subject, selected)
                            review = true
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(stringResource(R.string.moderation_review)) }
            } else if (route != null && !unavailable) {
                TextButton(enabled = !busy && handoff != R.string.moderation_draft_opened, onClick = {
                    val recipient = route ?: return@TextButton
                    val selected = reason ?: return@TextButton
                    val body = reportBody(subject, recipient, reasonLabel, include, excerpt)
                    busy = true
                    scope.launch {
                        try {
                            if (actions.route(subject, selected) != recipient) {
                                unavailable = true
                            } else {
                                try {
                                    context.startActivity(operatorDraft(recipient, body))
                                    handoff = R.string.moderation_draft_opened
                                } catch (_: ActivityNotFoundException) {
                                    handoff = R.string.moderation_email_unavailable
                                }
                            }
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(stringResource(R.string.moderation_open_operator_draft)) }
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

private data class BlockResolution(
    val target: UserBlockTarget?,
)

@Composable
private fun BlockDialog(
    room: BufferEntity,
    nick: String,
    account: String?,
    actions: ModerationActions,
    dismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val resolved by produceState<BlockResolution?>(null, room, nick, account) { value = BlockResolution(actions.blockTarget(room, nick, account)) }
    val target = resolved?.target
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val rules =
        if (target == null) {
            null
        } else {
            val observed = remember(actions, target.networkId) { actions.blockRules(target.networkId) }
            observed.collectAsStateWithLifecycle(initialValue = null).value
        }
    val blocked = rules?.let { target?.isBlocked(it) } == true
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(if (blocked) R.string.moderation_unblock_user else R.string.moderation_block_user)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    resolved == null || (target != null && rules == null) -> {
                        Text(stringResource(R.string.moderation_block_loading))
                    }

                    target == null || failed -> {
                        Text(stringResource(R.string.moderation_block_unavailable))
                    }

                    else -> {
                        val identity = target.account
                        Text(stringResource(if (identity == null) R.string.moderation_block_nick else R.string.moderation_block_account, identity ?: target.nick))
                        Text(stringResource(R.string.moderation_block_local))
                    }
                }
            }
        },
        confirmButton = {
            if (target != null && rules != null) {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            if (actions.setBlocked(target, !blocked)) dismiss() else failed = true
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(stringResource(if (blocked) R.string.moderation_unblock_user else R.string.moderation_block_user)) }
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
