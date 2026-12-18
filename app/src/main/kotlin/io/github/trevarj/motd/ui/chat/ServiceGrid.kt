package io.github.trevarj.motd.ui.chat

import android.os.Build
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.trevarj.motd.R
import io.github.trevarj.motd.bouncer.BOUNCER_SERV_NICK
import io.github.trevarj.motd.irc.client.IrcService
import io.github.trevarj.motd.irc.client.ServiceNetwork
import io.github.trevarj.motd.service.OftcChannelSetting
import io.github.trevarj.motd.service.ServiceAccessRole
import io.github.trevarj.motd.service.ServiceMenu
import io.github.trevarj.motd.service.ServiceResult
import io.github.trevarj.motd.service.ServiceTask
import io.github.trevarj.motd.service.serviceValues
import io.github.trevarj.motd.service.validMemoRecipient
import io.github.trevarj.motd.service.validServiceText
import io.github.trevarj.motd.ui.theme.UiIcon
import kotlinx.coroutines.launch
import java.text.NumberFormat
import kotlin.math.roundToInt
import io.github.trevarj.motd.ui.components.EmojiOutlinedTextField as OutlinedTextField
import io.github.trevarj.motd.ui.components.EmojiText as Text

private val servicePageShape = RoundedCornerShape(16.dp)
private val guidedViewportHeight = 352.dp

/** Same-window overlay: opening a menu never unmounts the native editor or takes IME focus. */
internal class ServiceTray {
    var expanded by mutableStateOf(false)
        private set
    private var restoreEditor: (() -> Unit)? = null
    private var gridCenterX by mutableIntStateOf(0)

    fun dismiss(restore: Boolean = true) {
        expanded = false
        if (restore) restoreEditor?.invoke()
        restoreEditor = null
    }

    @Composable
    fun Grid(restore: (() -> Unit)? = null) {
        DisposableEffect(this) { onDispose { dismiss(restore = false) } }
        val colors = MaterialTheme.colorScheme
        Surface(
            onClick = {
                if (expanded) {
                    dismiss()
                } else {
                    restoreEditor = restore
                    expanded = true
                }
            },
            modifier =
                Modifier
                    .size(48.dp)
                    .onGloballyPositioned { grid ->
                        gridCenterX = (grid.positionInRoot().x + grid.size.width / 2f).roundToInt()
                    }.testTag("chat_services_grid"),
            shape = CircleShape,
            color = if (expanded) colors.surfaceContainerHighest else colors.surfaceContainerHigh,
            border = BorderStroke(1.dp, colors.outlineVariant),
            shadowElevation = 2.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                UiIcon(Icons.Outlined.Apps, stringResource(R.string.services_shortcut), tint = if (expanded) colors.primary else colors.onSurfaceVariant)
            }
        }
    }

    @Composable
    fun Overlay(
        menu: ServiceMenu,
        openControlCenter: (Long) -> Unit,
        modifier: Modifier = Modifier,
    ) {
        if (!expanded) return
        BackHandler { dismiss() }
        // Give Back to the card before the IME, not to the underlying chat navigation.
        if (Build.VERSION.SDK_INT >= 33) {
            val view = LocalView.current
            DisposableEffect(view, this) {
                val dispatcher = view.findOnBackInvokedDispatcher()
                val callback = OnBackInvokedCallback { dismiss() }
                dispatcher?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
                onDispose { dispatcher?.unregisterOnBackInvokedCallback(callback) }
            }
        }
        val title = stringResource(R.string.services_title, menu.name)
        val colors = MaterialTheme.colorScheme
        val border = BorderStroke(1.dp, colors.outlineVariant)
        var bridgeOriginX by remember { mutableIntStateOf(0) }
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
            Box(Modifier.matchParentSize().clickable(interactionSource = null, indication = null) { dismiss() })
            Column(Modifier.padding(horizontal = 10.dp).widthIn(max = 332.dp).fillMaxWidth()) {
                // The bridge is measured first, then the guided card takes up to its fixed cap.
                // Neither the step's content nor the overlay participates in measuring the composer.
                Surface(
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .then(if (menu is ServiceMenu.Guided) Modifier.height(guidedViewportHeight) else Modifier)
                            .testTag("chat_services_menu")
                            .semantics { paneTitle = title },
                    shape = RoundedCornerShape(22.dp),
                    color = colors.surfaceContainerLow,
                    shadowElevation = 6.dp,
                    border = border,
                ) {
                    when (menu) {
                        is ServiceMenu.Soju -> {
                            Column(Modifier.padding(start = 10.dp, top = 4.dp, end = 10.dp)) {
                                ServiceHeader(title, { dismiss() })
                                Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 10.dp)) {
                                    Surface(
                                        onClick = {
                                            dismiss()
                                            openControlCenter(menu.networkId)
                                        },
                                        modifier = Modifier.fillMaxWidth().testTag("chat_services_bouncer"),
                                        color = colors.surfaceContainer,
                                        shape = servicePageShape,
                                        border = border,
                                    ) {
                                        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            UiIcon(Icons.Outlined.Dns, null)
                                            Column(Modifier.weight(1f)) {
                                                Text(BOUNCER_SERV_NICK, fontWeight = FontWeight.SemiBold)
                                                Text(stringResource(R.string.services_soju), style = MaterialTheme.typography.bodyMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        is ServiceMenu.Guided -> {
                            GuidedServices(menu, title) { dismiss() }
                        }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().onGloballyPositioned { bridgeOriginX = it.positionInRoot().x.roundToInt() },
                    contentAlignment = AbsoluteAlignment.CenterLeft,
                ) {
                    Surface(
                        modifier =
                            Modifier
                                .absoluteOffset { IntOffset(gridCenterX - bridgeOriginX - 12.dp.roundToPx(), 0) }
                                .size(24.dp, 8.dp)
                                .testTag("chat_services_bridge"),
                        color = colors.surfaceContainerLow,
                        shape = RoundedCornerShape(4.dp),
                        border = border,
                    ) {}
                }
            }
        }
    }
}

@Composable
internal fun ServiceBadge() {
    UiIcon(Icons.Outlined.Security, stringResource(R.string.services_verified), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun ServiceMenu.subtitle(): ChatSubtitleModel.Text {
    val label =
        when (this) {
            is ServiceMenu.Soju -> R.string.services_soju_server
            is ServiceMenu.Guided -> if (directMessage == null) R.string.services_readonly else R.string.services_verified
        }
    return ChatSubtitleModel.Text("$name · ${stringResource(label)}")
}

@Composable
private fun ServiceHeader(
    title: String,
    close: () -> Unit,
    back: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) {
            IconButton(onClick = back, modifier = Modifier.size(48.dp)) { UiIcon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
        }
        Text(title, Modifier.weight(1f).padding(start = if (back == null) 8.dp else 0.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        IconButton(onClick = close, modifier = Modifier.size(48.dp).testTag("chat_services_close")) {
            UiIcon(Icons.Filled.Close, stringResource(R.string.network_activity_close))
        }
    }
}

private enum class Step { PICK, TASKS, CHANNELS, WAIT, ANSWER, DESCRIPTION, REVIEW, CHANGE, WRITE, SEND, DELETE }

private enum class ChannelTask(
    val label: Int,
) {
    REGISTER(R.string.services_register),
    STATUS(R.string.services_status),
    ACCESS(R.string.services_my_channel_access),
}

private class Guide(
    directMessage: IrcService?,
) {
    var service by mutableStateOf(directMessage ?: IrcService.CHANNEL)
    var step by mutableStateOf(Step.PICK)
    var channel by mutableStateOf("")
    var channelTask by mutableStateOf(ChannelTask.REGISTER)
    var recipient by mutableStateOf("")
    var text by mutableStateOf("")
    var change by mutableStateOf("")
    var task by mutableStateOf<ServiceTask?>(null)
    var result by mutableStateOf<ServiceResult?>(null)

    fun home() {
        step = Step.PICK
        recipient = ""
        text = ""
        task = null
        result = null
    }
}

@Composable
private fun GuidedServices(
    menu: ServiceMenu.Guided,
    title: String,
    dismiss: () -> Unit,
) {
    val guide = remember(menu.session, menu.directMessage, menu.account) { Guide(menu.directMessage) }
    val scope = rememberCoroutineScope()
    val send: (ServiceTask) -> Unit = { task ->
        if (guide.step != Step.WAIT) {
            guide.step = Step.WAIT
            guide.task = task
            scope.launch {
                val result = menu.request(task)
                guide.result = result
                guide.step =
                    when {
                        result == ServiceResult.NotRegistered && guide.channelTask == ChannelTask.REGISTER && task is ServiceTask.Status && menu.account != null -> {
                            if (menu.network == ServiceNetwork.OFTC) Step.DESCRIPTION else Step.REVIEW
                        }

                        else -> {
                            Step.ANSWER
                        }
                    }
            }
        }
    }
    val service = guide.service
    val channel = guide.channel
    val account = menu.account
    val heading =
        when {
            menu.directMessage == null && guide.step == Step.PICK -> title
            service == IrcService.CHANNEL -> stringResource(R.string.services_channel_actions)
            else -> service.nick
        }
    Column(Modifier.padding(start = 10.dp, top = 4.dp, end = 10.dp, bottom = 10.dp)) {
        ServiceHeader(heading, dismiss, if (guide.step == Step.PICK || guide.step == Step.WAIT) null else guide::home)
        ServicePage(guide.step, service, Modifier.weight(1f, fill = false)) {
            if (guide.step == Step.PICK && menu.directMessage == null) {
                Row(Modifier.fillMaxWidth()) {
                    for (candidate in IrcService.entries) {
                        if (!menu.network.supports(candidate)) continue
                        val active = candidate == service
                        Column(
                            Modifier.weight(1f).testTag("chat_services_${candidate.nick}").selectable(active, role = Role.Tab) {
                                guide.home()
                                guide.service = candidate
                            },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                Text(candidate.nick, style = MaterialTheme.typography.labelLarge, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                            }
                            HorizontalDivider(thickness = 2.dp, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
            when (guide.step) {
                Step.PICK -> {
                    if (service != IrcService.CHANNEL) {
                        Note(if (account == null) stringResource(R.string.services_sign_in) else stringResource(R.string.services_signed_in, account))
                    }
                    when (service) {
                        IrcService.CHANNEL -> {
                            ServiceRow(
                                stringResource(guide.channelTask.label),
                                "task",
                                stringResource(R.string.services_task),
                            ) { guide.step = Step.TASKS }
                            HorizontalDivider()
                            if (menu.channels.isEmpty()) {
                                Note(stringResource(R.string.services_empty))
                            } else {
                                ServiceRow(channel.ifEmpty { stringResource(R.string.services_choose) }, "channel", stringResource(R.string.new_sheet_channel_hint)) {
                                    guide.step = Step.CHANNELS
                                }
                            }
                            PrivateNote(service)
                            if (channel in menu.channels) {
                                val label =
                                    if (guide.channelTask == ChannelTask.REGISTER) {
                                        stringResource(R.string.services_review, channel)
                                    } else {
                                        stringResource(guide.channelTask.label)
                                    }
                                ServiceButton(label, "review") {
                                    send(
                                        if (guide.channelTask == ChannelTask.ACCESS) ServiceTask.MyAccess(channel) else ServiceTask.Status(channel),
                                    )
                                }
                            }
                        }

                        IrcService.ACCOUNT -> {
                            PrivateNote(service)
                            if (account != null) ServiceButton(stringResource(R.string.services_account), "account") { send(ServiceTask.Account) }
                            val guideUrl =
                                when (menu.network) {
                                    ServiceNetwork.LIBERA -> "https://libera.chat/guides/registration"
                                    ServiceNetwork.OFTC -> "https://www.oftc.net/Services/"
                                    ServiceNetwork.ERGO -> "https://github.com/ergochat/ergo/blob/master/docs/MANUAL.md"
                                }
                            val uri = LocalUriHandler.current
                            ServiceRow(stringResource(R.string.services_guide), "guide") { uri.openUri(guideUrl) }
                        }

                        IrcService.MEMO -> {
                            PrivateNote(service)
                            if (account != null) {
                                ServiceButton(stringResource(R.string.services_inbox), "inbox") { send(ServiceTask.Inbox) }
                                ServiceRow(stringResource(R.string.services_memo_write), "write") { guide.step = Step.WRITE }
                            }
                        }
                    }
                }

                Step.TASKS -> {
                    ServiceRow(stringResource(R.string.services_register), "register_task") {
                        guide.channelTask = ChannelTask.REGISTER
                        guide.home()
                    }
                    ServiceRow(stringResource(R.string.services_status), "status_task") {
                        guide.channelTask = ChannelTask.STATUS
                        guide.home()
                    }
                    if (account != null) {
                        ServiceRow(stringResource(R.string.services_my_channel_access), "my_access_task") {
                            guide.channelTask = ChannelTask.ACCESS
                            guide.home()
                        }
                    }
                }

                Step.CHANNELS -> {
                    for (name in menu.channels) {
                        ServiceRow(name, "choose_$name") {
                            guide.channel = name
                            guide.home()
                        }
                    }
                }

                Step.WAIT -> {
                    Note(
                        if (guide.task is ServiceTask.Status || guide.task is ServiceTask.MyAccess) {
                            stringResource(R.string.services_checking, channel)
                        } else {
                            stringResource(R.string.services_waiting, service.nick)
                        },
                    )
                }

                Step.DESCRIPTION -> {
                    Note(channel)
                    ServiceInput(stringResource(R.string.services_description), guide.text) { guide.text = it }
                    if (validServiceText(guide.text)) ServiceButton(stringResource(R.string.services_review, channel), "description") { guide.step = Step.REVIEW }
                }

                Step.REVIEW -> {
                    Surface(
                        onClick = { guide.step = Step.CHANNELS },
                        shape = servicePageShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(channel, fontWeight = FontWeight.Bold)
                                Text(stringResource(R.string.services_available), style = MaterialTheme.typography.bodyMedium)
                            }
                            UiIcon(Icons.Filled.KeyboardArrowDown, null)
                        }
                    }
                    Note(stringResource(R.string.services_ask, menu.name), bold = true)
                    Note(stringResource(if (menu.network == ServiceNetwork.OFTC) R.string.services_master else R.string.services_founder, account.orEmpty()))
                    if (menu.network == ServiceNetwork.LIBERA) Note(stringResource(R.string.services_namespace))
                    if (guide.text.isNotEmpty()) Note(guide.text)
                    HorizontalDivider()
                    ReviewActions(stringResource(R.string.services_submit, channel), "register", guide::home) {
                        send(ServiceTask.Register(channel, guide.text))
                    }
                }

                Step.ANSWER -> {
                    GuideAnswer(guide, menu, send)
                }

                Step.CHANGE -> {
                    val previous = (guide.result as ServiceResult.Settings).current.orEmpty()
                    Note(channel, bold = true)
                    Note(settingName(menu.network))
                    Note("${settingValue(previous)} → ${settingValue(guide.change)}", bold = true)
                    if (menu.network == ServiceNetwork.ERGO) Note(stringResource(R.string.services_history_note))
                    ReviewActions(stringResource(R.string.services_apply, channel), "apply", { guide.step = Step.ANSWER }) {
                        send(ServiceTask.Apply(channel, previous, guide.change))
                    }
                }

                Step.WRITE -> {
                    ServiceInput(stringResource(R.string.services_recipient), guide.recipient) { guide.recipient = it }
                    ServiceInput(stringResource(R.string.chat_composer_placeholder), guide.text) { guide.text = it }
                    if (validServiceText(guide.text) && validMemoRecipient(guide.recipient)) {
                        ServiceButton(stringResource(R.string.services_review, guide.recipient), "review_memo") { guide.step = Step.SEND }
                    }
                }

                Step.SEND -> {
                    Note(stringResource(R.string.services_signed_in, account.orEmpty()))
                    Note(guide.recipient, bold = true)
                    Note(guide.text)
                    ReviewActions(stringResource(R.string.services_memo_send, guide.recipient), "send", { guide.step = Step.WRITE }) {
                        send(ServiceTask.Send(guide.recipient, guide.text))
                    }
                }

                Step.DELETE -> {
                    val task = guide.task as ServiceTask.Delete
                    Note(stringResource(R.string.services_memo_delete, task.memo.number.toString()), bold = true)
                    Note(task.memo.header)
                    ReviewActions(stringResource(R.string.action_delete), "delete", { guide.step = Step.ANSWER }) { send(task) }
                }
            }
        }
    }
}

@Composable
private fun ServicePage(
    step: Step,
    service: IrcService,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = servicePageShape,
        color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        key(step, service) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(6.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun GuideAnswer(
    guide: Guide,
    menu: ServiceMenu.Guided,
    send: (ServiceTask) -> Unit,
) {
    val channel = guide.channel
    val network = menu.network
    val result = guide.result
    if (guide.task is ServiceTask.MyAccess && result !is ServiceResult.Access) {
        ChannelAccess(network, channel, access = null, rejected = result == ServiceResult.Rejected)
        return
    }
    when (result) {
        is ServiceResult.Access -> {
            ChannelAccess(network, channel, result)
            return
        }

        is ServiceResult.AccountDetails -> {
            AccountDetails(network, result)
        }

        is ServiceResult.Messages -> {
            result.lines.forEach { Note(it) }
        }

        is ServiceResult.Sent -> {
            Note(stringResource(R.string.services_memo_sent, result.recipient))
        }

        is ServiceResult.Inbox -> {
            if (result.deleted) Note(stringResource(R.string.services_deleted))
            Note(result.summary)
            for (memo in result.memos) {
                HorizontalDivider()
                Note("${memo.number} · ${memo.header}")
                ServiceRow(stringResource(R.string.services_memo_read), "read_${memo.number}") { send(ServiceTask.Read(memo)) }
                ServiceRow(stringResource(R.string.action_delete), "delete_${memo.number}") {
                    guide.task = ServiceTask.Delete(memo)
                    guide.step = Step.DELETE
                }
            }
        }

        ServiceResult.NotRegistered -> {
            Note(channel, bold = true)
            Note(stringResource(R.string.services_not_registered))
            if (menu.account == null) {
                Note(stringResource(R.string.services_sign_in))
            }
        }

        is ServiceResult.Registered -> {
            Note(stringResource(R.string.services_registered, channel), bold = true)
            result.details.forEach { Note(it) }
            if (menu.account != null) {
                ServiceButton(stringResource(R.string.services_settings), "settings") { send(ServiceTask.Settings(channel)) }
            } else if (network == ServiceNetwork.OFTC) {
                OftcSettings(result.oftcSettings)
            }
            return
        }

        is ServiceResult.Settings -> {
            Note(channel, bold = true)
            if (result.restoredFrom != null) Note(stringResource(R.string.services_updated))
            if (network == ServiceNetwork.OFTC) {
                OftcSettings(result.oftcSettings)
            } else {
                Note(settingName(network), bold = true)
                Note(settingValue(result.current))
                if (result.effective != null) Note(stringResource(R.string.services_effective, settingValue(result.effective)))
                if (result.editable) {
                    for (choice in serviceValues(network)) {
                        if (choice == result.current) continue
                        val label = if (network == ServiceNetwork.LIBERA && choice == result.restoredFrom) stringResource(R.string.services_restore) else settingValue(choice)
                        ServiceRow(label, "change_$choice") {
                            guide.change = choice
                            guide.step = Step.CHANGE
                        }
                    }
                }
            }
            Note(stringResource(R.string.services_access), bold = true)
            if (result.details.isEmpty()) Note(stringResource(R.string.services_unknown)) else result.details.forEach { Note(it) }
        }

        ServiceResult.NeedsOperator -> {
            Note(stringResource(R.string.services_requires_op))
        }

        ServiceResult.Rejected -> {
            Note(stringResource(R.string.services_rejected))
        }

        ServiceResult.Unconfirmed, null -> {
            Note(stringResource(R.string.services_uncertain), bold = true)
            Note(stringResource(R.string.services_uncertain_note))
        }
    }
    if (guide.service == IrcService.CHANNEL) {
        ServiceButton(stringResource(R.string.services_status), "check") {
            guide.channelTask = ChannelTask.STATUS
            send(ServiceTask.Status(channel))
        }
    }
}

@Composable
private fun ChannelAccess(
    network: ServiceNetwork,
    channel: String,
    access: ServiceResult.Access?,
    rejected: Boolean = false,
) {
    Column(Modifier.testTag("chat_services_access_result").semantics { liveRegion = LiveRegionMode.Polite }) {
        Note(stringResource(R.string.services_my_channel_access), bold = true)
        Note(channel, bold = true)
        PrivateNote(IrcService.CHANNEL)
        Note(stringResource(R.string.services_access_scope))
        if (network == ServiceNetwork.LIBERA) {
            ReadOnlyField(R.string.services_flags, access?.flags)
        } else {
            val role =
                when (access?.role) {
                    ServiceAccessRole.FOUNDER -> R.string.services_role_founder
                    ServiceAccessRole.FOUNDER_MODE -> R.string.services_role_founder_mode
                    ServiceAccessRole.ADMINISTRATOR -> R.string.services_role_admin
                    ServiceAccessRole.OPERATOR, ServiceAccessRole.CHANOP -> R.string.services_role_operator
                    ServiceAccessRole.HALF_OPERATOR -> R.string.services_role_half_operator
                    ServiceAccessRole.VOICE -> R.string.services_role_voice
                    ServiceAccessRole.MASTER -> R.string.services_role_master
                    ServiceAccessRole.MEMBER -> R.string.services_role_member
                    null -> R.string.services_unknown
                }
            ReadOnlyField(R.string.services_role, stringResource(role))
        }
        if (rejected) Note(stringResource(R.string.services_rejected))
    }
}

@Composable
private fun AccountDetails(
    network: ServiceNetwork,
    result: ServiceResult.AccountDetails,
) {
    Column(Modifier.testTag("chat_services_account_details").semantics { liveRegion = LiveRegionMode.Polite }) {
        Note(stringResource(R.string.services_account), bold = true)
        Note(result.account, bold = true)
        PrivateNote(IrcService.ACCOUNT)
        ReadOnlyField(R.string.services_registered_on, result.registeredAt)
        if (network == ServiceNetwork.OFTC) {
            ReadOnlyField(R.string.services_primary_nick, result.primaryNick)
        }
        ReadOnlyField(R.string.services_linked_nicks, result.linkedNicks.takeIf { it.isNotEmpty() }?.joinToString("\n"))
        when (network) {
            ServiceNetwork.LIBERA -> {
                val locale = LocalConfiguration.current.locales[0]
                val numbers = remember(locale) { NumberFormat.getIntegerInstance(locale) }
                ReadOnlyField(R.string.services_founded_channels, result.founderChannelCount?.let { numbers.format(it) })
                ReadOnlyField(R.string.services_other_channels, result.otherChannelCount?.let { numbers.format(it) })
            }

            ServiceNetwork.ERGO -> {
                val founded =
                    when {
                        result.foundedChannels.isNotEmpty() -> result.foundedChannels.joinToString("\n")
                        result.founderChannelCount == 0 -> stringResource(R.string.onboarding_auth_none)
                        else -> null
                    }
                ReadOnlyField(R.string.services_founded_channels, founded)
            }

            ServiceNetwork.OFTC -> {
                val verified =
                    when (result.verified) {
                        true -> stringResource(R.string.services_yes)
                        false -> stringResource(R.string.services_no)
                        null -> null
                    }
                ReadOnlyField(R.string.services_verification, verified)
            }
        }
    }
}

@Composable
private fun OftcSettings(settings: Map<OftcChannelSetting, Boolean>) {
    Column(Modifier.testTag("chat_services_oftc_settings").semantics { liveRegion = LiveRegionMode.Polite }) {
        Note(stringResource(R.string.services_settings), bold = true)
        for (setting in OftcChannelSetting.entries) {
            val label =
                when (setting) {
                    OftcChannelSetting.TOPIC_LOCK -> R.string.services_topic_lock
                    OftcChannelSetting.PRIVATE -> R.string.services_privacy
                    OftcChannelSetting.RESTRICTED -> R.string.services_restricted
                    OftcChannelSetting.AUTO_OP -> R.string.services_auto_op
                    OftcChannelSetting.AUTO_VOICE -> R.string.services_auto_voice
                    OftcChannelSetting.LEAVE_OPS -> R.string.services_leave_ops
                    OftcChannelSetting.FLOOD_SERV -> R.string.services_flood_serv
                    OftcChannelSetting.AUTO_LIMIT -> R.string.services_auto_limit
                    OftcChannelSetting.EXPIRE_BANS -> R.string.services_expire_bans
                    OftcChannelSetting.AUTO_SAVE -> R.string.services_auto_save
                    OftcChannelSetting.VERBOSE -> R.string.services_verbose
                }
            ReadOnlyField(label, readOnlyBoolean(settings[setting]))
        }
    }
}

@Composable
private fun readOnlyBoolean(value: Boolean?): String? =
    when (value) {
        true -> stringResource(R.string.channelinfo_mode_on)
        false -> stringResource(R.string.channelinfo_mode_off)
        null -> null
    }

@Composable
private fun ReadOnlyField(
    label: Int,
    value: String?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(label),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value ?: stringResource(R.string.services_unknown), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun settingName(network: ServiceNetwork): String = stringResource(if (network == ServiceNetwork.ERGO) R.string.services_history else R.string.services_guard)

@Composable
private fun settingValue(value: String?): String =
    stringResource(
        when (value) {
            "default" -> R.string.services_default
            "ephemeral" -> R.string.services_ephemeral
            "on" -> R.string.channelinfo_mode_on
            "off" -> R.string.channelinfo_mode_off
            else -> R.string.services_unknown
        },
    )

@Composable
private fun Note(
    value: String,
    bold: Boolean = false,
) {
    Text(
        value,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp).semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    )
}

@Composable
private fun PrivateNote(service: IrcService) {
    Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        UiIcon(Icons.Outlined.Lock, null, Modifier.size(16.dp))
        Text(stringResource(R.string.services_private, service.nick), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ServiceInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value,
        onValueChange = { if (it.toByteArray().size <= 255 && it.none(Char::isISOControl)) onValueChange(it) },
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        label = { Text(label) },
        singleLine = true,
    )
}

@Composable
private fun ServiceRow(
    label: String,
    tag: String,
    prefix: String? = null,
    click: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("chat_services_$tag")
            .clickable(role = Role.Button, onClick = click)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (prefix != null) Text(prefix, Modifier.weight(0.45f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        if (prefix != null) UiIcon(Icons.Filled.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ReviewActions(
    label: String,
    tag: String,
    cancel: () -> Unit,
    submit: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = cancel) { Text(stringResource(R.string.action_cancel)) }
        Box(Modifier.weight(1f)) { ServiceButton(label, tag, submit) }
    }
}

@Composable
private fun ServiceButton(
    label: String,
    tag: String,
    click: () -> Unit,
) {
    Surface(
        onClick = click,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("chat_services_$tag"),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
    ) {
        Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            Text(label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
        }
    }
}
