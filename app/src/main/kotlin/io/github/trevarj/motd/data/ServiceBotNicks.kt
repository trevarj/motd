package io.github.trevarj.motd.data

import io.github.trevarj.motd.bouncer.BOUNCER_SERV_NICK
import io.github.trevarj.motd.irc.client.IrcService

internal val serviceBotNicks =
    buildList {
        IrcService.entries.mapTo(this) { it.nick }
        add("BotServ")
        add("HostServ")
        add("OperServ")
        add("HelpServ")
        add(BOUNCER_SERV_NICK)
        add("GroupServ")
    }

internal fun isServiceBotNick(nick: String): Boolean = nick.all { it < '\u0080' } && serviceBotNicks.any { it.equals(nick, ignoreCase = true) }
