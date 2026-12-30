package io.github.trevarj.motd.irc.client

import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.proto.IrcMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistrationStateMachineTest {
    @Test
    fun `labeled-response is requested only alongside batch during registration`() {
        val config = IrcClientConfig("irc.example", 6697, true, "motd", "motd", "motd", extraCaps = setOf("labeled-response"))
        val withoutBatch = RegistrationStateMachine(config)
        withoutBatch.start()
        assertEquals(listOf("CAP END"), withoutBatch.onMessage(cap("LS", "labeled-response")).sentLines())

        val withBatch = RegistrationStateMachine(config)
        withBatch.start()
        assertEquals(listOf("CAP REQ :batch labeled-response"), withBatch.onMessage(cap("LS", "labeled-response batch")).sentLines())
        assertEquals(listOf("CAP END"), withBatch.onMessage(cap("ACK", "labeled-response batch")).sentLines())
        val ready = withBatch.onMessage(IrcMessage(command = "001", params = listOf("motd", "Welcome")))
        assertEquals(setOf("batch", "labeled-response"), ready.filterIsInstance<RegistrationStateMachine.Action.Complete>().single().caps)
    }

    @Test
    fun `labeled-response is unavailable if batch is missing or withdrawn before welcome`() {
        val config = IrcClientConfig("irc.example", 6697, true, "motd", "motd", "motd")
        for (batchLoss in listOf(null, cap("ACK", "-batch"), cap("DEL", "batch"))) {
            val machine = RegistrationStateMachine(config)
            machine.start()
            machine.onMessage(cap("LS", "batch labeled-response"))
            machine.onMessage(cap("ACK", if (batchLoss == null) "labeled-response" else "batch labeled-response"))
            if (batchLoss != null) machine.onMessage(batchLoss)
            val welcome = machine.onMessage(IrcMessage(command = "001", params = listOf("motd", "Welcome")))
            assertEquals(emptySet<String>(), welcome.filterIsInstance<RegistrationStateMachine.Action.Complete>().single().caps)
        }
    }

    @Test
    fun `server password is sent before the client identifies itself`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    host = "cloak",
                    port = 6697,
                    tls = true,
                    nick = "motd",
                    username = "motd-android",
                    realname = "motd",
                    serverPassword = "trev/libera:secret",
                ),
            )

        assertEquals(
            listOf(
                "PASS trev/libera:secret",
                "NICK motd",
                "CAP LS 302",
                "USER motd-android 0 * :motd",
            ),
            machine.start().sentLines(),
        )
    }

    @Test
    fun `server password uses safe trailing parameter serialization`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    host = "irc.example",
                    port = 6697,
                    tls = true,
                    nick = "motd",
                    username = "motd",
                    realname = "motd",
                    serverPassword = "secret with spaces",
                ),
            )

        assertEquals("PASS :secret with spaces", machine.start().sentLines().first())
    }

    @Test
    fun `invalid server password fails without transmitting registration`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    host = "irc.example",
                    port = 6697,
                    tls = true,
                    nick = "motd",
                    username = "motd",
                    realname = "motd",
                    serverPassword = "secret\r\nQUIT",
                ),
            )

        val actions = machine.start()
        val fail = actions.single() as RegistrationStateMachine.Action.Fail
        assertEquals("invalid server password", fail.reason)
        assertTrue(fail.fatal)
    }

    @Test
    fun `password mismatch is a fatal registration failure`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig("cloak", 6697, true, "motd", "motd", "motd", serverPassword = "bad"),
            )

        val fail =
            machine
                .onMessage(
                    IrcMessage(command = "464", params = listOf("motd", "Password incorrect")),
                ).single() as RegistrationStateMachine.Action.Fail

        assertEquals("server password rejected", fail.reason)
        assertTrue(fail.fatal)
    }

    @Test
    fun `SASL LS uses the configured mechanism with unknown or absent advertisements`() {
        val advertisements =
            listOf(
                SaslMechanism.PLAIN to "sasl",
                SaslMechanism.PLAIN to "sasl=FUTURE,EXTERNAL,PLAIN",
                SaslMechanism.EXTERNAL to "sasl=FUTURE,PLAIN,external",
            )
        for ((mechanism, advertisement) in advertisements) {
            val config = IrcClientConfig("irc.example", 6697, true, "motd", "motd", "motd", sasl = mechanism)
            val machine = RegistrationStateMachine(config)
            machine.start()
            val partial = IrcMessage(command = "CAP", params = listOf("*", "LS", "*", advertisement))
            assertTrue(machine.onMessage(partial).isEmpty())
            assertEquals(listOf("CAP REQ :sasl"), machine.onMessage(cap("LS", "")).sentLines())
            assertEquals(listOf("AUTHENTICATE $mechanism"), machine.onMessage(cap("ACK", "sasl")).sentLines())
            machine.onMessage(IrcMessage(command = "AUTHENTICATE", params = listOf("+")))
            assertEquals(listOf("CAP END"), machine.onMessage(IrcMessage(command = "903", params = listOf("motd", "Authenticated"))).sentLines())
            val complete = machine.onMessage(IrcMessage(command = "001", params = listOf("motd", "Welcome")))
            assertEquals(setOf(advertisement), complete.filterIsInstance<RegistrationStateMachine.Action.Complete>().single().caps)
        }
    }

    @Test
    fun `SASL LS rejects an unavailable configured mechanism without falling back`() {
        val config = IrcClientConfig("irc.example", 6697, true, "motd", "motd", "motd", sasl = SaslMechanism.PLAIN)
        val machine = RegistrationStateMachine(config)
        machine.start()
        assertEquals(
            listOf(RegistrationStateMachine.Action.Fail("Server does not advertise SASL PLAIN", fatal = true)),
            machine.onMessage(cap("LS", "sasl=FUTURE,EXTERNAL")),
        )
    }

    @Test
    fun `SASL numerics for another nick cannot fail or finish registration`() {
        val config = IrcClientConfig("irc.example", 6697, true, "motd", "motd", "motd", sasl = SaslMechanism.EXTERNAL)
        val machine = RegistrationStateMachine(config)
        machine.start()
        machine.onMessage(cap("LS", "sasl=EXTERNAL"))
        assertEquals(listOf("AUTHENTICATE EXTERNAL"), machine.onMessage(cap("ACK", "sasl")).sentLines())

        assertTrue(machine.onMessage(IrcMessage(command = "908", params = listOf("other", "PLAIN", "Available mechanisms"))).isEmpty())
        assertEquals(listOf("AUTHENTICATE +"), machine.onMessage(IrcMessage(command = "AUTHENTICATE", params = listOf("+"))).sentLines())
        assertTrue(machine.onMessage(IrcMessage(command = "903", params = listOf("other", "Authenticated"))).isEmpty())
        assertEquals(listOf("CAP END"), machine.onMessage(IrcMessage(command = "903", params = listOf("MoTD", "Authenticated"))).sentLines())
    }

    @Test
    fun `Soju password mismatch after successful child SASL reports a selection failure`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig("soju", 6697, true, "motd", "motd", "motd", sasl = SaslMechanism.PLAIN, saslUser = "motd/stale"),
            )
        machine.start()
        machine.onMessage(cap("LS", "sasl soju.im/bouncer-networks"))
        machine.onMessage(cap("ACK", "sasl"))
        machine.onMessage(IrcMessage(command = "AUTHENTICATE", params = listOf("+")))
        assertEquals(listOf("CAP END"), machine.onMessage(IrcMessage(command = "903", params = listOf("motd", "Authenticated"))).sentLines())

        val fail = machine.onMessage(IrcMessage(command = "464", params = listOf("motd", "Failed to connect"))).single()
        assertEquals(RegistrationStateMachine.Action.Fail("Soju could not select the upstream network", fatal = true), fail)
    }

    @Test
    fun `required BIND does not fall back to an unbound session when rejected`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig("soju", 6697, true, "motd", "motd", "motd", bouncerNetId = "42"),
            )
        machine.start()
        assertEquals(listOf("CAP REQ :soju.im/bouncer-networks"), machine.onMessage(cap("LS", "soju.im/bouncer-networks")).sentLines())
        assertEquals(
            listOf(RegistrationStateMachine.Action.Fail("server did not allow bouncer network binding", fatal = true)),
            machine.onMessage(cap("NAK", "soju.im/bouncer-networks")),
        )
    }

    @Test
    fun `NickServ identify supports all argument forms after welcome`() {
        val base =
            IrcClientConfig(
                host = "irc.example",
                port = 6697,
                tls = true,
                nick = "motd",
                username = "motd",
                realname = "motd",
                nickServPassword = "nick-secret",
            )

        val nickPassword = RegistrationStateMachine(base)
        nickPassword.start()
        nickPassword.onMessage(cap("LS", ""))
        val nickPasswordWelcome =
            nickPassword.onMessage(
                IrcMessage(command = "001", params = listOf("motd", "Welcome")),
            )
        assertEquals(
            listOf("PRIVMSG NickServ :IDENTIFY motd nick-secret"),
            nickPasswordWelcome.sentLines(),
        )
        assertTrue(
            nickPasswordWelcome.indexOfFirst { it is RegistrationStateMachine.Action.Send } <
                nickPasswordWelcome.indexOfFirst { it is RegistrationStateMachine.Action.Complete },
        )

        val passwordNick =
            RegistrationStateMachine(
                base.copy(nickServIdentifySyntax = NickServIdentifySyntax.PASSWORD_NICK),
            )
        passwordNick.start()
        passwordNick.onMessage(cap("LS", ""))
        assertEquals(
            listOf("PRIVMSG NickServ :IDENTIFY nick-secret motd"),
            passwordNick
                .onMessage(
                    IrcMessage(command = "001", params = listOf("motd", "Welcome")),
                ).sentLines(),
        )

        val passwordOnly =
            RegistrationStateMachine(
                base.copy(nickServIdentifySyntax = NickServIdentifySyntax.PASSWORD_ONLY),
            )
        passwordOnly.start()
        passwordOnly.onMessage(cap("LS", ""))
        assertEquals(
            listOf("PRIVMSG NickServ :IDENTIFY nick-secret"),
            passwordOnly
                .onMessage(
                    IrcMessage(command = "001", params = listOf("motd", "Welcome")),
                ).sentLines(),
        )
    }

    @Test
    fun `targeted collisions before and after CAP END confirm only the last fallback`() {
        val config = IrcClientConfig("irc.example", 6697, true, "mot[d", "motd", "motd")
        for (error in listOf("432", "433", "436")) {
            val machine = RegistrationStateMachine(config)
            machine.start()

            fun line(raw: String) = machine.onMessage(IrcMessage.parse(raw))
            line(":srv 005 bystander CASEMAPPING=ascii :Misdirected")
            line("@batch=old :srv 005 * CASEMAPPING=ascii :Replay")
            line(":intruder!u@h 005 * CASEMAPPING=ascii :Not a server")
            assertTrue(line(":srv $error * other :Unavailable").isEmpty())
            assertEquals(listOf("NICK mot[d_"), line(":srv $error * MOT{D :Unavailable").sentLines())
            assertEquals(listOf("CAP END"), machine.onMessage(cap("LS", "")).sentLines())
            assertTrue(line(":srv $error * mot[d :Stale").isEmpty())
            assertTrue(line(":srv $error other mot[d_ :Misdirected").isEmpty())
            assertEquals(listOf("NICK mot[d__"), line(":srv $error * MOT{D_ :Unavailable").sentLines())
            val ready = line(":srv 001 MOT{D__ :Welcome").filterIsInstance<RegistrationStateMachine.Action.Complete>().single()
            assertEquals("MOT{D__", ready.registrationFallbackNick)
            assertTrue(line(":srv $error * MOT{D__ :Too late").isEmpty())
        }
    }

    @Test
    fun `collisions after CAP END still exhaust the registration retry budget`() {
        val machine = RegistrationStateMachine(IrcClientConfig("irc.example", 6697, true, "motd", "motd", "motd"))
        machine.start()
        machine.onMessage(cap("LS", ""))
        for (nick in listOf("motd", "motd_", "motd__")) {
            assertEquals(listOf("NICK ${nick}_"), machine.onMessage(IrcMessage.parse(":srv 433 * $nick :Busy")).sentLines())
        }
        assertTrue(machine.onMessage(IrcMessage.parse(":srv 433 * motd___ :Busy")).single() is RegistrationStateMachine.Action.Fail)
    }

    @Test
    fun `assigned and casemap mismatched welcome nicks are not fallback provenance`() {
        val config = IrcClientConfig("irc.example", 6697, true, "mot[d", "motd", "motd")
        for (welcome in listOf("guest", "mot{d_", "mot[d")) {
            val machine = RegistrationStateMachine(config)
            machine.start()
            machine.onMessage(cap("LS", ""))
            machine.onMessage(IrcMessage.parse(":srv 005 * CASEMAPPING=ascii :supported"))
            assertEquals(listOf("NICK mot[d_"), machine.onMessage(IrcMessage.parse(":srv 433 * mot[d :Unavailable")).sentLines())
            val ready = machine.onMessage(IrcMessage.parse(":srv 001 $welcome :Welcome"))
            assertEquals(null, ready.filterIsInstance<RegistrationStateMachine.Action.Complete>().single().registrationFallbackNick)
        }
    }

    @Test
    fun `alternate nick runs configured recovery then requests preferred nick`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    host = "irc.example",
                    port = 6697,
                    tls = true,
                    nick = "motd",
                    username = "motd",
                    realname = "motd",
                    nickServPassword = "nick-secret",
                    nickServRecoveryCommands = listOf("GHOST", "REGAIN"),
                ),
            )

        machine.start()
        assertEquals(
            listOf("NICK motd_"),
            machine.onMessage(IrcMessage(command = "433", params = listOf("*", "motd"))).sentLines(),
        )
        machine.onMessage(cap("LS", ""))

        assertEquals(
            listOf(
                "PRIVMSG NickServ :IDENTIFY motd nick-secret",
                "PRIVMSG NickServ :GHOST motd nick-secret",
                "PRIVMSG NickServ :REGAIN motd nick-secret",
                "NICK motd",
            ),
            machine
                .onMessage(
                    IrcMessage(command = "001", params = listOf("motd_", "Welcome")),
                ).sentLines(),
        )
    }

    @Test
    fun `invalid persisted NickServ values fail before registration`() {
        listOf(
            IrcClientConfig(
                "irc.example",
                6697,
                true,
                "motd",
                "motd",
                "motd",
                nickServPassword = "two words",
            ),
            IrcClientConfig(
                "irc.example",
                6697,
                true,
                "motd",
                "motd",
                "motd",
                nickServPassword = "secret",
                nickServRecoveryCommands = listOf("QUIT now"),
            ),
            IrcClientConfig(
                "irc.example",
                6697,
                true,
                "motd",
                "motd",
                "motd",
                nickServPassword = "x".repeat(500),
            ),
        ).forEach { config ->
            val fail =
                RegistrationStateMachine(config).start().single()
                    as RegistrationStateMachine.Action.Fail
            assertEquals("invalid NickServ configuration", fail.reason)
            assertTrue(fail.fatal)
        }
    }

    @Test
    fun `disabled or missing NickServ recovery sends no recovery commands`() {
        val disabled =
            RegistrationStateMachine(
                IrcClientConfig(
                    "irc.example",
                    6697,
                    true,
                    "motd",
                    "motd",
                    "motd",
                    nickServPassword = "secret",
                ),
            )
        disabled.start()
        disabled.onMessage(IrcMessage(command = "433", params = listOf("*", "motd")))
        disabled.onMessage(cap("LS", ""))
        assertEquals(
            listOf("PRIVMSG NickServ :IDENTIFY motd secret"),
            disabled
                .onMessage(
                    IrcMessage(command = "001", params = listOf("motd_", "Welcome")),
                ).sentLines(),
        )

        val missing =
            RegistrationStateMachine(
                IrcClientConfig(
                    "irc.example",
                    6697,
                    true,
                    "motd",
                    "motd",
                    "motd",
                    nickServRecoveryCommands = listOf("REGAIN"),
                ),
            )
        missing.start()
        missing.onMessage(IrcMessage(command = "433", params = listOf("*", "motd")))
        missing.onMessage(cap("LS", ""))
        assertTrue(
            missing
                .onMessage(
                    IrcMessage(command = "001", params = listOf("motd_", "Welcome")),
                ).sentLines()
                .isEmpty(),
        )
    }

    @Test
    fun `SASL configuration ignores NickServ fallback`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    "irc.example",
                    6697,
                    true,
                    "motd",
                    "motd",
                    "motd",
                    sasl = SaslMechanism.PLAIN,
                    nickServPassword = "two words",
                    nickServRecoveryCommands = listOf("QUIT now"),
                ),
            )

        assertTrue(machine.start().none { it is RegistrationStateMachine.Action.Fail })
    }

    @Test
    fun `bouncer bind negotiates replay safety before fallback ready`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    host = "soju",
                    port = 6697,
                    tls = true,
                    nick = "motd",
                    username = "motd",
                    realname = "motd",
                    bouncerNetId = "2",
                ),
            )

        machine.start()
        val req =
            machine.onMessage(
                cap(
                    "LS",
                    "sasl soju.im/bouncer-networks cap-notify draft/chathistory batch " +
                        "message-tags server-time echo-message extended-monitor",
                ),
            )
        val replayBarrier =
            "sasl soju.im/bouncer-networks draft/chathistory batch message-tags server-time"
        assertEquals(listOf("CAP REQ :$replayBarrier"), req.sentLines())

        val afterAck = machine.onMessage(cap("ACK", replayBarrier))
        assertEquals(listOf("BOUNCER BIND 2", "CAP END"), afterAck.sentLines())

        val afterFirstBindCapChange = machine.onMessage(cap("DEL", "extended-monitor"))
        assertTrue(afterFirstBindCapChange.any { it is RegistrationStateMachine.Action.Complete })
        assertTrue(afterFirstBindCapChange.sentLines().isEmpty())
        assertEquals(listOf("CAP REQ :echo-message"), afterFirstBindCapChange.deferredLines())
        val ready = afterFirstBindCapChange.filterIsInstance<RegistrationStateMachine.Action.Complete>().single()
        assertTrue(ready.caps.containsAll(replayBarrier.split(' ')))
        assertEquals(setOf("echo-message"), ready.deferredCaps)
        assertTrue(afterFirstBindCapChange.deferredLines().all { it.substringAfter("CAP REQ :").contains(' ').not() })
    }

    @Test
    fun `registration FAIL surfaces instead of hanging`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    host = "soju",
                    port = 6697,
                    tls = true,
                    nick = "motd",
                    username = "motd",
                    realname = "motd",
                    bouncerNetId = "404",
                ),
            )

        val actions =
            machine.onMessage(
                IrcMessage(command = "FAIL", params = listOf("BOUNCER", "INVALID_NETID", "No such network")),
            )

        val fail = actions.single() as RegistrationStateMachine.Action.Fail
        assertEquals("INVALID_NETID No such network", fail.reason)
        assertTrue(fail.fatal)
    }

    @Test
    fun `EXTERNAL bind rejects unknown wrong and unconfirmed network IDs`() {
        val replies =
            listOf(
                ":soju FAIL BOUNCER INVALID_NETID 2 :Unknown network ID",
                ":soju 005 upstream BOUNCER_NETID=1 :are supported",
                ":soju 422 upstream :No MOTD",
            )
        for (line in replies) {
            val machine = externalBindRegistration()
            val afterSasl = machine.onMessage(IrcMessage.parse(":soju 903 motd :SASL successful"))
            assertEquals(listOf("BOUNCER BIND 2", "CAP END"), afterSasl.sentLines())
            assertTrue(machine.onMessage(cap("DEL", "sasl")).isEmpty())
            assertTrue(machine.onMessage(IrcMessage.parse(":soju 001 upstream :Welcome")).isEmpty())
            assertTrue(machine.onMessage(IrcMessage.parse(":soju 005 upstream CHANTYPES=# :are supported")).isEmpty())
            val failure = machine.onMessage(IrcMessage.parse(line)).single() as RegistrationStateMachine.Action.Fail
            assertTrue(failure.fatal)
        }
    }

    @Test
    fun `EXTERNAL bind trusts only live unlabeled ISUPPORT from the welcome server`() {
        val machine = externalBindRegistration()
        machine.onMessage(IrcMessage.parse(":soju 903 motd :SASL successful"))
        val unrelated =
            listOf(
                ":soju 005 motd BOUNCER_NETID=2 :premature",
                ":soju 001 upstream :Welcome",
                "005 upstream BOUNCER_NETID=2 :no server prefix",
                ":other 005 upstream BOUNCER_NETID=2 :wrong server",
                ":soju 005 motd BOUNCER_NETID=2 :wrong recipient",
                "@label=old :soju 005 upstream BOUNCER_NETID=2 :labeled response",
                "@batch=replay :soju 005 upstream BOUNCER_NETID=2 :replay",
                "@draft/chathistory-context=old :soju 005 upstream BOUNCER_NETID=2 :history context",
            )
        for (line in unrelated) {
            assertTrue(line, machine.onMessage(IrcMessage.parse(line)).isEmpty())
        }
        val actions = machine.onMessage(IrcMessage.parse(":soju 005 * BOUNCER_NETID=2 CHANTYPES=# :supported"))
        val ready = actions.filterIsInstance<RegistrationStateMachine.Action.Complete>().single()
        assertEquals("upstream", ready.nick)
        assertEquals("2", ready.isupport["BOUNCER_NETID"])
    }

    @Test
    fun `EXTERNAL bind cannot finish after SASL rejection or without the bind capability`() {
        val rejected = externalBindRegistration()
        val rejectActions = rejected.onMessage(IrcMessage.parse(":soju 904 motd :SASL failed"))
        assertTrue((rejectActions.single() as RegistrationStateMachine.Action.Fail).fatal)

        val noBind = externalBindRegistration(caps = "sasl")
        val unboundActions = noBind.onMessage(IrcMessage.parse(":soju 903 motd :SASL successful"))
        assertTrue((unboundActions.single() as RegistrationStateMachine.Action.Fail).fatal)
    }

    @Test
    fun `pre-away sends AWAY before CAP END when capability is acked`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    host = "irc.example",
                    port = 6697,
                    tls = true,
                    nick = "motd",
                    username = "motd",
                    realname = "motd",
                    initialAwayMessage = "back later",
                ),
            )

        machine.start()
        assertEquals(listOf("CAP REQ :draft/pre-away"), machine.onMessage(cap("LS", "draft/pre-away")).sentLines())
        assertEquals(
            listOf("AWAY :back later", "CAP END"),
            machine.onMessage(cap("ACK", "draft/pre-away")).sentLines(),
        )
    }

    @Test
    fun `initial away falls back after welcome when pre-away is absent`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    host = "irc.example",
                    port = 6697,
                    tls = true,
                    nick = "motd",
                    username = "motd",
                    realname = "motd",
                    initialAwayMessage = "back later",
                ),
            )

        machine.start()
        assertEquals(listOf("CAP END"), machine.onMessage(cap("LS", "")).sentLines())
        val welcome = machine.onMessage(IrcMessage(command = "001", params = listOf("motd", "Welcome")))

        assertTrue(welcome.any { it is RegistrationStateMachine.Action.Complete })
        assertEquals(listOf("AWAY :back later"), welcome.sentLines())
    }

    @Test
    fun `pre-away failure is reported and retried after welcome`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    host = "irc.example",
                    port = 6697,
                    tls = true,
                    nick = "motd",
                    username = "motd",
                    realname = "motd",
                    initialAwayMessage = "back later",
                ),
            )

        machine.start()
        machine.onMessage(cap("LS", "draft/pre-away"))
        machine.onMessage(cap("ACK", "draft/pre-away"))
        val failure =
            machine
                .onMessage(
                    IrcMessage(command = "FAIL", params = listOf("AWAY", "INVALID_PARAMS", "rejected")),
                ).single() as RegistrationStateMachine.Action.Emit
        val reply = failure.event as IrcEvent.StandardReply
        assertEquals("AWAY", reply.commandName)

        val welcome = machine.onMessage(IrcMessage(command = "001", params = listOf("motd", "Welcome")))
        assertEquals(listOf("AWAY :back later"), welcome.sentLines())
    }

    @Test
    fun `account network authcid negotiates replay safety before fallback ready`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    host = "soju",
                    port = 6697,
                    tls = true,
                    nick = "motd",
                    username = "motd",
                    realname = "motd",
                    saslUser = "motd/libera",
                ),
            )

        machine.start()
        val req =
            machine.onMessage(
                cap(
                    "LS",
                    "cap-notify sasl soju.im/bouncer-networks draft/chathistory batch message-tags " +
                        "server-time znc.in/server-time-iso echo-message",
                ),
            )
        val replayBarrier = "sasl draft/chathistory batch message-tags server-time"
        assertEquals(listOf("CAP REQ :$replayBarrier"), req.sentLines())

        val afterAck = machine.onMessage(cap("ACK", replayBarrier))
        assertEquals(listOf("CAP END"), afterAck.sentLines())

        val afterCapChange = machine.onMessage(cap("DEL", "extended-monitor"))
        assertTrue(afterCapChange.any { it is RegistrationStateMachine.Action.Complete })
        assertTrue(afterCapChange.sentLines().isEmpty())
        assertEquals(listOf("CAP REQ :echo-message"), afterCapChange.deferredLines())
    }

    @Test
    fun `soju child negotiates Web Push in time for the welcome VAPID token`() {
        for (binding in listOf("2", null)) {
            val machine =
                RegistrationStateMachine(
                    IrcClientConfig(
                        "soju",
                        6697,
                        true,
                        "motd",
                        "motd",
                        "motd",
                        saslUser = if (binding == null) "motd/libera" else "motd",
                        bouncerNetId = binding,
                    ),
                )
            machine.start()
            val requested = machine.onMessage(cap("LS", "soju.im/bouncer-networks soju.im/webpush echo-message")).sentLines()
            val early = requested.single().removePrefix("CAP REQ :")
            assertTrue("soju.im/webpush" in early.split(' '))
            assertTrue("echo-message" !in early)
            machine.onMessage(cap("ACK", early))
            val welcome = machine.onMessage(IrcMessage(command = "001", params = listOf("motd", "Welcome")))
            val ready = welcome.filterIsInstance<RegistrationStateMachine.Action.Complete>().single()
            assertTrue("soju.im/webpush" in ready.caps)
            assertTrue("soju.im/webpush" !in ready.deferredCaps)
        }
    }

    @Test
    fun `normal bouncer welcome exposes deferred capability decisions`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    host = "soju",
                    port = 6697,
                    tls = true,
                    nick = "motd",
                    username = "motd",
                    realname = "motd",
                    bouncerNetId = "2",
                ),
            )
        machine.start()
        val replayBarrier =
            "sasl soju.im/bouncer-networks draft/chathistory batch message-tags server-time"
        machine.onMessage(cap("LS", "$replayBarrier draft/read-marker"))
        machine.onMessage(cap("ACK", replayBarrier))

        val welcome = machine.onMessage(IrcMessage(command = "001", params = listOf("motd", "Welcome")))
        val ready = welcome.filterIsInstance<RegistrationStateMachine.Action.Complete>().single()

        assertTrue("draft/read-marker" in ready.deferredCaps)
        assertTrue(welcome.sentLines().contains("CAP REQ :draft/read-marker"))
    }

    @Test
    fun `fallback CAP DEL updates ready snapshot and drops stale deferred caps`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    host = "soju",
                    port = 6697,
                    tls = true,
                    nick = "motd",
                    username = "motd",
                    realname = "motd",
                    bouncerNetId = "2",
                ),
            )

        machine.start()
        val replayBarrier =
            "sasl soju.im/bouncer-networks draft/chathistory batch message-tags server-time"
        machine.onMessage(cap("LS", "$replayBarrier extended-monitor"))
        machine.onMessage(cap("ACK", replayBarrier))

        val actions = machine.onMessage(cap("DEL", "message-tags extended-monitor"))
        val ready = actions.filterIsInstance<RegistrationStateMachine.Action.Complete>().single()

        assertTrue("message-tags" !in ready.caps)
        assertTrue("draft/chathistory" in ready.caps)
        assertTrue("message-tags" !in ready.deferredCaps)
        assertTrue(
            actions.deferredLines().none {
                it.endsWith("message-tags") || it.endsWith("extended-monitor")
            },
        )
    }

    @Test
    fun `fallback CAP NEW adds newly advertised desired cap to deferred requests`() {
        val machine =
            RegistrationStateMachine(
                IrcClientConfig(
                    host = "soju",
                    port = 6697,
                    tls = true,
                    nick = "motd",
                    username = "motd",
                    realname = "motd",
                    bouncerNetId = "2",
                ),
            )

        machine.start()
        val replayBarrier =
            "sasl soju.im/bouncer-networks draft/chathistory batch message-tags server-time"
        machine.onMessage(cap("LS", replayBarrier))
        machine.onMessage(cap("ACK", replayBarrier))

        val actions =
            machine.onMessage(
                cap("NEW", "draft/metadata-2=before-connect,max-keys=0,max-value-bytes=1"),
            )

        assertTrue(actions.deferredLines().contains("CAP REQ :draft/metadata-2"))
        val ready = actions.filterIsInstance<RegistrationStateMachine.Action.Complete>().single()
        assertTrue(ready.caps.none { it.startsWith("draft/metadata-2") })
        assertTrue("draft/metadata-2" in ready.deferredCaps)
    }

    private fun externalBindRegistration(caps: String = "sasl soju.im/bouncer-networks"): RegistrationStateMachine {
        val config =
            IrcClientConfig(
                "soju",
                6697,
                true,
                "motd",
                "motd",
                "motd",
                sasl = SaslMechanism.EXTERNAL,
                bouncerNetId = "2",
            )
        return RegistrationStateMachine(config).apply {
            start()
            onMessage(cap("LS", caps))
            assertEquals(listOf("AUTHENTICATE EXTERNAL"), onMessage(cap("ACK", caps)).sentLines())
            onMessage(IrcMessage.parse("AUTHENTICATE +"))
        }
    }

    private fun cap(
        subcommand: String,
        caps: String,
    ) = IrcMessage(command = "CAP", params = listOf("*", subcommand, caps))

    private fun List<RegistrationStateMachine.Action>.sentLines(): List<String> = filterIsInstance<RegistrationStateMachine.Action.Send>().map { it.line }

    private fun List<RegistrationStateMachine.Action>.deferredLines(): List<String> = filterIsInstance<RegistrationStateMachine.Action.SendDeferred>().map { it.line }
}
