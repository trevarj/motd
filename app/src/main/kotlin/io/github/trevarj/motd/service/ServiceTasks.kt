package io.github.trevarj.motd.service

import io.github.trevarj.motd.irc.client.IrcService
import io.github.trevarj.motd.irc.client.ServiceNetwork
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

/** No free-form IRC, enrollment secrets, or privilege grants cross the action boundary. */
internal sealed class ServiceTask(
    val service: IrcService,
    val channel: String? = null,
) {
    class Status(
        channel: String,
    ) : ServiceTask(IrcService.CHANNEL, channel)

    class Register(
        channel: String,
        val description: String,
    ) : ServiceTask(IrcService.CHANNEL, channel)

    class Settings(
        channel: String,
    ) : ServiceTask(IrcService.CHANNEL, channel)

    class MyAccess(
        channel: String,
    ) : ServiceTask(IrcService.CHANNEL, channel)

    class Apply(
        channel: String,
        val previous: String,
        val next: String,
    ) : ServiceTask(IrcService.CHANNEL, channel)

    data object Account : ServiceTask(IrcService.ACCOUNT)

    data object Inbox : ServiceTask(IrcService.MEMO)

    class Read(
        val memo: ServiceMemo,
    ) : ServiceTask(IrcService.MEMO)

    class Delete(
        val memo: ServiceMemo,
    ) : ServiceTask(IrcService.MEMO)

    class Send(
        val recipient: String,
        val text: String,
    ) : ServiceTask(IrcService.MEMO)
}

internal data class ServiceMemo(
    val number: Int,
    val header: String,
)

internal enum class ServiceAccessRole {
    FOUNDER,
    FOUNDER_MODE,
    ADMINISTRATOR,
    OPERATOR,
    HALF_OPERATOR,
    VOICE,
    MASTER,
    CHANOP,
    MEMBER,
}

internal enum class OftcChannelSetting {
    TOPIC_LOCK,
    PRIVATE,
    RESTRICTED,
    AUTO_OP,
    AUTO_VOICE,
    LEAVE_OPS,
    FLOOD_SERV,
    AUTO_LIMIT,
    EXPIRE_BANS,
    AUTO_SAVE,
    VERBOSE,
}

internal sealed interface ServiceResult {
    data object Unconfirmed : ServiceResult

    data object Rejected : ServiceResult

    data object NeedsOperator : ServiceResult

    data object NotRegistered : ServiceResult

    class Registered(
        val details: List<String>,
        val oftcSettings: Map<OftcChannelSetting, Boolean> = emptyMap(),
    ) : ServiceResult

    class Access(
        val role: ServiceAccessRole? = null,
        val flags: String? = null,
    ) : ServiceResult

    class AccountDetails(
        val account: String,
        val registeredAt: String? = null,
        val primaryNick: String? = null,
        val linkedNicks: List<String> = emptyList(),
        val founderChannelCount: Int? = null,
        val otherChannelCount: Int? = null,
        val foundedChannels: List<String> = emptyList(),
        val verified: Boolean? = null,
    ) : ServiceResult

    class Settings(
        val details: List<String>,
        val current: String?,
        val effective: String? = null,
        val editable: Boolean = false,
        val restoredFrom: String? = null,
        val oftcSettings: Map<OftcChannelSetting, Boolean> = emptyMap(),
    ) : ServiceResult

    class Messages(
        val lines: List<String>,
    ) : ServiceResult

    class Inbox(
        val summary: String,
        val memos: List<ServiceMemo>,
        val deleted: Boolean = false,
    ) : ServiceResult

    class Sent(
        val recipient: String,
    ) : ServiceResult
}

private val serviceNick = Regex("[a-zA-Z_\\[\\]`^{}|\\\\][a-zA-Z0-9_\\[\\]`^{}|\\\\-]{0,29}")
private val ergoNick = Regex("[\\p{L}\\p{Nd}_\\[\\]`^{}|\\\\][\\p{L}\\p{Nd}_\\[\\]`^{}|\\\\-]{0,63}")
private val registeredChannel = Regex("#[#\\p{L}\\p{Nd}_\\[\\]`^{}|\\\\+-]{1,63}")
private val memoSummary = Regex("You have ([0-9]+) memos? \\([0-9]+ new\\)\\.")
private val memoHeader = Regex("- ([0-9]+) (From: [^ ]+ Sent: .+)")
private val flagsPattern = Regex("\\+[vVoOtsriRfhHAFqabeS]+")
private val channelFlags = Regex("(?:HOLD|SECURE|VERBOSE|VERBOSE_OPS|RESTRICTED|KEEPTOPIC|TOPICLOCK|GUARD|ANTIFLOOD|FANTASY|NOSYNC|PRIVATE|PUBACL|LIMITFLAGS)")
private val liberaCounts = Regex("(0|[1-9][0-9]*) founder, (0|[1-9][0-9]*) other")
private val liberaAge = Regex(" \\((?:[0-9]+[ywdhms] ){1,3}ago\\)")
private val oftcAge = Regex(" \\((?:[0-9]+y )?(?:[0-9]+m )?(?:[0-9]+d )?[0-9]{2}:[0-9]{2}:[0-9]{2} ago\\)")
private val liberaDate = DateTimeFormatter.ofPattern("MMM dd HH:mm:ss uuuu xx", Locale.US).withResolverStyle(ResolverStyle.STRICT)
private val oftcDate = DateTimeFormatter.ofPattern("EEE dd MMM uuuu HH:mm:ss xx", Locale.US).withResolverStyle(ResolverStyle.STRICT)
private val ergoDate = DateTimeFormatter.ofPattern("EEE, dd MMM uuuu HH:mm:ss 'UTC'", Locale.US).withResolverStyle(ResolverStyle.STRICT)
private val oftcOptions = OftcChannelSetting.entries.associateBy { it.name.replace("_", "") }
private val ergoMode = Regex("Account ([^ ]+) receives mode \\+([qaohv])")
private val oftcEntry = Regex("([1-9][0-9]*): ([^ ]+) (MASTER|CHANOP|MEMBER)")
private val historyValues = listOf("default", "off", "ephemeral", "on")
private val guardValues = listOf("off", "on")

internal fun serviceValues(network: ServiceNetwork): List<String> =
    when (network) {
        ServiceNetwork.ERGO -> historyValues
        ServiceNetwork.LIBERA -> guardValues
        ServiceNetwork.OFTC -> emptyList()
    }

internal fun validServiceChannel(name: String): Boolean = name.startsWith('#') && name.length > 1 && name.none { it.isISOControl() || it.isWhitespace() || it == ',' || it.category == CharCategory.FORMAT }

internal fun validServiceText(text: String): Boolean = text.isNotBlank() && text == text.trim() && text.none { it.isISOControl() || it.category == CharCategory.FORMAT } && text.toByteArray().size <= 255

internal fun validMemoRecipient(nick: String): Boolean = serviceNick.matches(nick)

private fun List<String>.inbox(): ServiceResult.Inbox? {
    val summary = firstOrNull() ?: return null
    val count =
        memoSummary
            .matchEntire(summary)
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull() ?: return null
    if (count != size - 1) return null
    val memos =
        drop(1).mapIndexed { index, line ->
            val match = memoHeader.matchEntire(line) ?: return null
            if (match.groupValues[1] != (index + 1).toString()) return null
            ServiceMemo(index + 1, match.groupValues[2])
        }
    return ServiceResult.Inbox(summary, memos)
}

private fun List<String>.field(label: String): String? {
    val line = singleOrNull { it.trimStart(' ').startsWith(label) }?.trimStart(' ') ?: return null
    return if (line.getOrNull(label.length) == ' ') line.substring(label.length + 1) else null
}

private fun List<String>.hasAnotherHeader(): Boolean =
    (1 until size).any { index ->
        val line = this[index]
        line.startsWith("Account:") || line.startsWith("Information on ") || line.startsWith("Nickname information for ") ||
            line.startsWith("Channel information for ") || line.startsWith("Channel #")
    }

private fun timestamp(
    text: String?,
    format: DateTimeFormatter,
    age: Regex? = null,
): String? {
    if (text == null) return null
    val value = if (age == null) text else text.substringBefore(" (")
    if (age != null && !age.matches(text.substring(value.length))) return null
    return try {
        LocalDateTime.parse(value, format)
        value
    } catch (_: DateTimeParseException) {
        null
    }
}

private fun List<String>.validNames(
    rules: IrcIdentityRules,
    pattern: Regex = serviceNick,
): Boolean {
    val names = mutableSetOf<String>()
    return all { pattern.matches(it) && names.add(rules.normalize(it)) }
}

private fun List<String>.linkedNames(
    rules: IrcIdentityRules,
    account: String,
    pattern: Regex,
): List<String> {
    val self = rules.normalize(account)
    return takeIf { validNames(rules, pattern) && none { rules.normalize(it) == self } }.orEmpty()
}

private fun List<String>.liberaNames(
    rules: IrcIdentityRules,
    account: String,
): List<String> {
    val label = "Nicks      : "
    val first = indexOfFirst { it.startsWith(label) }
    if (first < 0) return emptyList()
    val names = mutableListOf<String>()
    var index = first
    while (index < size && this[index].startsWith(label)) {
        names.addAll(this[index++].substring(label.length).split(' '))
    }
    if (index == size || (index until size).any { this[it].startsWith("Nicks") }) return emptyList()
    if (!this[index].startsWith("Email      :") && !this[index].startsWith("Channels   :") && this[index] != "*** End of Info ***") return emptyList()
    if (!names.validNames(rules) || !names.remove(account)) return emptyList()
    return names
}

private fun List<String>.ergoChannels(
    rules: IrcIdentityRules,
    account: String,
): List<String>? {
    val index = indexOfFirst { it.startsWith("Account ") }
    if (index == -1) return null
    val label = "Registered channel: "
    val count = size - index - 1
    val header = "Account ${account.lowercase()} has $count registered channel(s)."
    if (this[index] != header || (0 until index).any { this[it].startsWith("Registered channel:") }) return null
    val channels = ArrayList<String>(count)
    for (i in index + 1 until size) {
        if (!this[i].startsWith(label)) return null
        channels.add(this[i].substring(label.length))
    }
    return channels.takeIf { it.validNames(rules, registeredChannel) }
}

private fun accountDetails(
    network: ServiceNetwork,
    rules: IrcIdentityRules,
    account: String,
    lines: List<String>,
): ServiceResult {
    val unknown = ServiceResult.Unconfirmed
    val first = lines.firstOrNull() ?: return unknown
    if (lines.hasAnotherHeader()) return unknown
    return when (network) {
        ServiceNetwork.LIBERA -> {
            if (first != "Information on $account:" && first != "Information on $account (account $account):") return unknown
            val counts = lines.field("Channels   :")?.let(liberaCounts::matchEntire)?.groupValues
            val founder = counts?.get(1)?.toIntOrNull()
            val other = counts?.get(2)?.toIntOrNull()
            val registered = if (lines.any { it.startsWith("User reg.  :") }) lines.field("User reg.  :") else lines.field("Registered :")
            ServiceResult.AccountDetails(
                account,
                registeredAt = timestamp(registered, liberaDate, liberaAge),
                linkedNicks = lines.liberaNames(rules, account),
                founderChannelCount = founder.takeIf { other != null },
                otherChannelCount = other.takeIf { founder != null },
            )
        }

        ServiceNetwork.OFTC -> {
            if (!first.startsWith("Nickname information for $account (") || !first.endsWith(')')) return unknown
            val names = lines.field("The following nicks are linked in to this account:")?.split(", ").orEmpty()
            val linked = names.linkedNames(rules, account, serviceNick)
            val primary = lines.field("The primary nickname for this account is")?.takeIf { it.endsWith('.') }?.dropLast(1)
            val verified =
                when (lines.field("VERIFIED:")) {
                    "YES" -> true
                    "NO" -> false
                    else -> null
                }
            ServiceResult.AccountDetails(
                account,
                registeredAt = timestamp(lines.field("Time registered:"), oftcDate, oftcAge),
                primaryNick = primary?.takeIf { it in linked },
                linkedNicks = linked,
                verified = verified,
            )
        }

        ServiceNetwork.ERGO -> {
            if (!first.startsWith("Account: ")) return unknown
            val subject = first.substringAfter(": ")
            if (!ergoNick.matches(subject) || rules.normalize(subject) != rules.normalize(account)) return unknown
            val channels = lines.ergoChannels(rules, account)
            val names = mutableListOf<String>()
            for (line in lines) {
                if (line.startsWith("Account ")) break
                if (line.startsWith("Additional grouped nick:")) names.add(line.removePrefix("Additional grouped nick: "))
            }
            ServiceResult.AccountDetails(
                subject,
                registeredAt = timestamp(lines.field("Registered at:"), ergoDate),
                linkedNicks = names.linkedNames(rules, account, ergoNick),
                founderChannelCount = channels?.size,
                foundedChannels = channels.orEmpty(),
            )
        }
    }
}

private fun List<String>.oftcSettings(): Map<OftcChannelSetting, Boolean> {
    val settings = mutableMapOf<OftcChannelSetting, Boolean>()
    val seen = mutableSetOf<OftcChannelSetting>()
    for (line in this) {
        val key = oftcOptions[line.substringBefore(':').trimStart(' ')] ?: continue
        if (!seen.add(key)) {
            settings.remove(key)
            continue
        }
        when (line.substringAfter(':')) {
            " ON" -> settings[key] = true
            " OFF" -> settings[key] = false
        }
    }
    return settings
}

private fun String.isChannelDetail(network: ServiceNetwork): Boolean =
    when (network) {
        ServiceNetwork.LIBERA -> {
            startsWith("Founder    : ") && substringAfter(": ").split(", ").all { serviceNick.matches(it.removePrefix("!")) } ||
                startsWith("Flags      : ") && substringAfter(": ").split(' ').all(channelFlags::matches)
        }

        ServiceNetwork.OFTC -> {
            startsWith("Channel masters: ") && substringAfter(": ").split(", ").all(serviceNick::matches)
        }

        ServiceNetwork.ERGO -> {
            startsWith("Founder: ") && ergoNick.matches(substringAfter(": ")) ||
                startsWith("Registered at: ") && timestamp(substringAfter(": "), ergoDate) != null
        }
    }

private fun status(
    network: ServiceNetwork,
    rules: IrcIdentityRules,
    channel: String,
    lines: List<String>,
): ServiceResult {
    val first = lines.firstOrNull()?.let(rules::normalize) ?: return ServiceResult.Unconfirmed
    val (missing, present) =
        when (network) {
            ServiceNetwork.ERGO -> "Channel $channel is not registered" to "Channel $channel is registered"
            ServiceNetwork.LIBERA -> "$channel is not registered." to "Information on $channel:"
            ServiceNetwork.OFTC -> "Channel $channel is not registered with channel services." to "Channel information for $channel"
        }
    if (first == rules.normalize(missing) && lines.size == 1) return ServiceResult.NotRegistered
    if (first != rules.normalize(present) || lines.hasAnotherHeader()) return ServiceResult.Unconfirmed
    val details = lines.filter { it.isChannelDetail(network) }
    return ServiceResult.Registered(details, if (network == ServiceNetwork.OFTC) lines.oftcSettings() else emptyMap())
}

private fun historyValue(value: String?): String? =
    when (value) {
        "default", "ephemeral" -> value
        "disabled" -> "off"
        "persistent" -> "on"
        else -> null
    }

private fun String.directFlags(
    channel: String,
    account: String,
): String? {
    val prefix = "Flags for $account in $channel are "
    if (!startsWith(prefix) || !endsWith('.')) return null
    val flags = substring(prefix.length, lastIndex)
    return flags.takeIf { flagsPattern.matches(it) && it.toSet().size == it.length }
}

private fun List<String>.oftcAccess(
    rules: IrcIdentityRules,
    channel: String,
    account: String,
): ServiceResult {
    if (singleOrNull() == "You do not have access to the ACCESS command on channel $channel.") return ServiceResult.Rejected
    if (lastOrNull() != "End of ACCESS LIST for channel $channel.") return ServiceResult.Unconfirmed
    val seen = mutableSetOf<String>()
    var role: ServiceAccessRole? = null
    for (index in 0 until lastIndex) {
        val row = oftcEntry.matchEntire(this[index])?.groupValues ?: return ServiceResult.Unconfirmed
        val target = row[2]
        if (row[1] != (index + 1).toString() || !serviceNick.matches(target.removePrefix("@")) || !seen.add(rules.normalize(target))) {
            return ServiceResult.Unconfirmed
        }
        if (target == account) role = ServiceAccessRole.valueOf(row[3])
    }
    return ServiceResult.Access(role)
}

private fun List<String>.ergoAccess(
    rules: IrcIdentityRules,
    channel: String,
    account: String,
): ServiceResult {
    if (singleOrNull() == "Insufficient privileges") return ServiceResult.Rejected
    if (firstOrNull() != "Channel $channel has $lastIndex persistent modes set") return ServiceResult.Unconfirmed
    val seen = mutableSetOf<String>()
    val self = rules.normalize(account)
    var role: ServiceAccessRole? = null
    for (index in 1 until size) {
        val row = ergoMode.matchEntire(this[index])?.groupValues ?: return ServiceResult.Unconfirmed
        val target = rules.normalize(row[1])
        if (!ergoNick.matches(row[1]) || !seen.add(target)) return ServiceResult.Unconfirmed
        if (target == self) {
            role =
                when (row[2]) {
                    "q" -> ServiceAccessRole.FOUNDER_MODE
                    "a" -> ServiceAccessRole.ADMINISTRATOR
                    "o" -> ServiceAccessRole.OPERATOR
                    "h" -> ServiceAccessRole.HALF_OPERATOR
                    "v" -> ServiceAccessRole.VOICE
                    else -> return ServiceResult.Unconfirmed
                }
        }
    }
    return ServiceResult.Access(role)
}

private fun List<String>.ergoFounder(): String? {
    if (size !in 2..3 || size == 3 && (!this[2].startsWith("Registered at: ") || timestamp(this[2].substringAfter(": "), ergoDate) == null)) return null
    return this[1].takeIf { it.startsWith("Founder: ") }?.substringAfter(": ")?.takeIf(ergoNick::matches)
}

private suspend fun myAccess(
    network: ServiceNetwork,
    rules: IrcIdentityRules,
    account: String,
    channel: String,
    request: suspend (String) -> List<String>?,
): ServiceResult {
    val unknown = ServiceResult.Unconfirmed
    return when (network) {
        ServiceNetwork.LIBERA -> {
            val response = request("FLAGS $channel $account")?.singleOrNull() ?: return unknown
            when (response) {
                "You are not authorized to perform this operation." -> ServiceResult.Rejected
                "No flags for $account in $channel." -> ServiceResult.Access()
                else -> ServiceResult.Access(flags = response.directFlags(channel, account) ?: return unknown)
            }
        }

        ServiceNetwork.OFTC -> {
            request("ACCESS $channel LIST")?.oftcAccess(rules, channel, account) ?: unknown
        }

        ServiceNetwork.ERGO -> {
            val info = request("INFO $channel") ?: return unknown
            if (info.firstOrNull()?.let(rules::normalize) != rules.normalize("Channel $channel is registered")) return unknown
            val founder = info.ergoFounder() ?: return unknown
            if (rules.normalize(founder) == rules.normalize(account)) return ServiceResult.Access(ServiceAccessRole.FOUNDER)
            request("AMODE $channel")?.ergoAccess(rules, channel, account) ?: unknown
        }
    }
}

private suspend fun settings(
    network: ServiceNetwork,
    rules: IrcIdentityRules,
    account: String,
    channel: String,
    request: suspend (String) -> List<String>?,
): ServiceResult.Settings? {
    val info = request("INFO $channel") ?: return null
    val registered = status(network, rules, channel, info) as? ServiceResult.Registered ?: return null
    val details = registered.details
    val unknown = ServiceResult.Settings(details, null, oftcSettings = registered.oftcSettings)
    return when (network) {
        ServiceNetwork.ERGO -> {
            val founder = info.ergoFounder() ?: return unknown
            if (rules.normalize(founder) != rules.normalize(account)) return unknown
            // GET does not name its channel. The Ergo transport requires a complete labeled reply.
            val values = request("GET $channel HISTORY") ?: return unknown
            if (values.size != 2) return unknown
            val stored = historyValue(values.field("The stored channel history setting is:")) ?: return unknown
            val effective = historyValue(values.field("Given current server settings, the channel history setting is:")) ?: return unknown
            ServiceResult.Settings(details, stored, effective, editable = true)
        }

        ServiceNetwork.LIBERA -> {
            val flags = info.field("Flags      :") ?: return unknown
            if (details.none { it.startsWith("Flags      : ") }) return unknown
            val guard = if ("GUARD" in flags.split(' ')) "on" else "off"
            if (!serviceNick.matches(account)) return ServiceResult.Settings(details, guard)
            val rights = request("FLAGS $channel $account")?.singleOrNull() ?: return ServiceResult.Settings(details, guard)
            val access = rights.directFlags(channel, account) ?: return ServiceResult.Settings(details, guard)
            ServiceResult.Settings(details + rights, guard, editable = 's' in access)
        }

        ServiceNetwork.OFTC -> {
            unknown
        }
    }
}

/** Each request re-enters ConnectionManager's live route check. Only reads may follow a write. */
internal suspend fun performServiceTask(
    network: ServiceNetwork,
    rules: IrcIdentityRules,
    account: String?,
    task: ServiceTask,
    request: suspend (String) -> List<String>?,
): ServiceResult {
    val channel = task.channel
    val unknown = ServiceResult.Unconfirmed
    if (!network.supports(task.service) || channel != null && (!rules.isChannel(channel) || !validServiceChannel(channel))) return unknown
    if (task is ServiceTask.Status) return status(network, rules, checkNotNull(channel), request("INFO $channel") ?: return unknown)
    if (account.isNullOrBlank() || account.any { it.isISOControl() || it.isWhitespace() } || account == "*") return unknown
    if (task is ServiceTask.MyAccess || task == ServiceTask.Account) {
        val pattern = if (network == ServiceNetwork.ERGO) ergoNick else serviceNick
        if (!pattern.matches(account)) return unknown
    }
    return when (task) {
        is ServiceTask.Status -> {
            unknown
        }

        is ServiceTask.Register -> {
            checkNotNull(channel)
            val description = task.description
            if (network == ServiceNetwork.OFTC && !validServiceText(description) || network != ServiceNetwork.OFTC && description.isNotEmpty()) return unknown
            val previous = status(network, rules, channel, request("INFO $channel") ?: return unknown)
            if (previous != ServiceResult.NotRegistered) return previous
            val command = if (description.isEmpty()) "REGISTER $channel" else "REGISTER $channel $description"
            val response = request(command)?.singleOrNull() ?: return unknown
            val success =
                when (network) {
                    ServiceNetwork.ERGO -> "Channel $channel successfully registered"
                    ServiceNetwork.LIBERA -> "$channel is now registered to $account."
                    ServiceNetwork.OFTC -> "Channel $channel successfully registered."
                }
            when {
                rules.normalize(response) == rules.normalize(success) -> {
                    val refreshed = status(network, rules, channel, request("INFO $channel") ?: return unknown)
                    refreshed as? ServiceResult.Registered ?: unknown
                }

                network == ServiceNetwork.ERGO && response == "You must be an oper on the channel to register it" -> {
                    ServiceResult.NeedsOperator
                }

                network == ServiceNetwork.ERGO && response == "Channel registration is restricted to server operators" -> {
                    ServiceResult.Rejected
                }

                else -> {
                    unknown
                }
            }
        }

        is ServiceTask.Settings -> {
            settings(network, rules, account, checkNotNull(channel), request) ?: unknown
        }

        is ServiceTask.MyAccess -> {
            myAccess(network, rules, account, checkNotNull(channel), request)
        }

        is ServiceTask.Apply -> {
            checkNotNull(channel)
            if (task.next !in serviceValues(network) || task.next == task.previous) return unknown
            val before = settings(network, rules, account, channel, request) ?: return unknown
            if (!before.editable || before.current != task.previous) return unknown
            val accepted =
                when (network) {
                    ServiceNetwork.ERGO -> {
                        request("SET $channel HISTORY ${task.next}")?.firstOrNull() == "Successfully changed the channel settings"
                    }

                    ServiceNetwork.LIBERA -> {
                        val verb = if (task.next == "on") "set" else "removed"
                        request("SET $channel GUARD ${task.next.uppercase()}")?.singleOrNull() == "The GUARD flag has been $verb for channel $channel."
                    }

                    ServiceNetwork.OFTC -> {
                        false
                    }
                }
            if (!accepted) return unknown
            val after = settings(network, rules, account, channel, request) ?: return unknown
            if (after.current != task.next) return unknown
            ServiceResult.Settings(after.details, after.current, after.effective, after.editable, task.previous)
        }

        ServiceTask.Account -> {
            val command = if (network == ServiceNetwork.ERGO) "INFO" else "INFO $account"
            accountDetails(network, rules, account, request(command) ?: return unknown)
        }

        ServiceTask.Inbox -> {
            request("LIST")?.inbox() ?: unknown
        }

        is ServiceTask.Read -> {
            val memo = task.memo
            if (request("LIST")?.inbox()?.memos?.contains(memo) != true) return unknown
            val lines = request("READ ${memo.number}") ?: return unknown
            val sender = memo.header.substringAfter("From: ").substringBefore(' ')
            if (lines.size != 4 || !lines[0].startsWith("Memo ${memo.number} - Sent by $sender, ") ||
                lines[1] != "-".repeat(64) || lines[3] != lines[1]
            ) {
                return unknown
            }
            ServiceResult.Messages(listOf(lines[0], lines[2]))
        }

        is ServiceTask.Delete -> {
            val memo = task.memo
            val before = request("LIST")?.inbox()?.memos ?: return unknown
            if (memo !in before || before.count { it.header == memo.header } != 1) return unknown
            val accepted = request("DELETE ${memo.number}")?.singleOrNull() == "1 memo deleted."
            val refreshed = request("LIST")?.inbox() ?: return unknown
            if (!accepted || refreshed.memos.map { it.header } != before.filterNot { it == memo }.map { it.header }) return unknown
            ServiceResult.Inbox(refreshed.summary, refreshed.memos, deleted = true)
        }

        is ServiceTask.Send -> {
            if (!validMemoRecipient(task.recipient) || !validServiceText(task.text)) return unknown
            val lines = request("SEND ${task.recipient} ${task.text}") ?: return unknown
            if (lines.lastOrNull() == "The memo has been successfully sent to ${task.recipient}.") ServiceResult.Sent(task.recipient) else unknown
        }
    }
}
