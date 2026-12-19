package io.github.trevarj.motd.irc.client

import io.github.trevarj.motd.irc.event.IrcClientState
import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.event.ServerTimeSource
import io.github.trevarj.motd.irc.event.messageContextOrNull
import io.github.trevarj.motd.irc.ext.SearchRequest
import io.github.trevarj.motd.irc.ext.SearchResultKind
import io.github.trevarj.motd.irc.ext.SearchResultMessage
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.irc.transport.TransportFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class IrcClientTest {
    /**
     * Client scope for tests: an Unconfined test dispatcher on the test scheduler so launched
     * coroutines run eagerly, while delays still use virtual time. Child of backgroundScope so
     * it is torn down automatically.
     */
    private fun TestScope.clientScope(): CoroutineScope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))

    private fun config(
        sasl: SaslMechanism = SaslMechanism.NONE,
        saslUser: String? = null,
        saslPassword: String? = null,
        bouncerNetId: String? = null,
        extraCaps: Set<String> = emptySet(),
    ) = IrcClientConfig(
        host = "irc.example.org",
        port = 6697,
        tls = true,
        nick = "motd",
        username = "motd",
        realname = "motd User",
        sasl = sasl,
        saslUser = saslUser,
        saslPassword = saslPassword,
        bouncerNetId = bouncerNetId,
        extraCaps = extraCaps,
    )

    /** Standard advertised caps line covering all tiers Libera/soju provide. */
    private val fullLs =
        "sasl cap-notify message-tags server-time batch labeled-response echo-message " +
            "multi-prefix account-tag extended-join userhost-in-names " +
            "draft/chathistory draft/read-marker soju.im/bouncer-networks"
    private val multilineLs =
        "$fullLs standard-replies draft/multiline=max-bytes=4096,max-lines=16"

    private fun responseLabel(line: String): String =
        checkNotNull(Regex("label=(motd-\\d+)").find(line)) { "missing response label in $line" }
            .groupValues[1]

    @Test
    fun `labeled join rejections preserve distinct request ids including a response batch`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val replies = mutableListOf<IrcEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { client.broadcastEvents.toList(replies) }

            assertTrue(client.sendJoinForRejection("#locked", "old-key", "join-old"))
            assertTrue(client.sendJoinForRejection("#locked", "new-key", "join-new"))
            assertEquals(listOf("@label=join-old JOIN #locked old-key", "@label=join-new JOIN #locked new-key"), ft.sent.takeLast(2))
            ft.feed("@label=join-old :srv 475 motd #locked :Old bad key")
            ft.feed("@label=join-new :srv BATCH +retry labeled-response")
            ft.feed("@batch=retry :srv FAIL JOIN BAD_KEY #locked :Current bad key")
            ft.feed(":srv BATCH -retry")
            runCurrent()
            assertEquals(listOf("join-old", "join-new"), replies.mapNotNull { it.messageContextOrNull()?.label })

            assertTrue(client.sendJoinForRejection("#locked", "correct", "join-ok"))
            ft.feed("@label=join-ok :srv BATCH +joined labeled-response")
            ft.feed("@batch=joined :motd!u@h JOIN #locked")
            ft.feed(":srv BATCH -joined")
            runCurrent()
            assertEquals(setOf("#locked"), client.joinedChannels.value)
            assertTrue(replies.filterIsInstance<IrcEvent.Joined>().single().isSelf)
        }

    @Test
    fun `unlabeled join retries drain prior tracked and raw multi-join failures without transferring ownership`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            val errors = mutableListOf<IrcEvent.ServerError>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                client.broadcastEvents.filterIsInstance<IrcEvent.ServerError>().toList(errors)
            }

            client.send(IrcMessage(command = "JOIN", params = listOf("#elsewhere,#locked", "first,old")))
            val cancelled = async { client.sendJoinForRejection("#Locked", "old-key", "join-old") }
            runCurrent()
            assertEquals("JOIN #elsewhere,#locked first,old", ft.sent.last())
            ft.feed(":srv 475 motd #locked :Raw JOIN rejected")
            assertTrue(cancelled.await())
            assertNull(errors.single().unlabeledJoinRequestId)
            client.releaseJoinRejection("#Locked", "join-old")

            val retry = async { client.sendJoinForRejection("#locked", "new-key", "join-new") }
            ft.feed(":srv 403 motd #locked :Unrelated no such channel")
            ft.feed(":srv 475 other #locked :Unrelated recipient")
            runCurrent()
            assertFalse(retry.isCompleted)
            assertEquals("JOIN #Locked old-key", ft.sent.last())

            ft.feed(":srv 475 motd #LOCKED :Old bad key")
            assertTrue(retry.await())
            assertEquals("JOIN #locked new-key", ft.sent.last())
            ft.feed(":srv 475 motd #locked :Current bad key")
            runCurrent()
            assertEquals(listOf(null, null, null, null, "join-new"), errors.map { it.unlabeledJoinRequestId })
        }

    @Test
    fun `unlabeled drain timeout still sends but cannot give ambiguous errors to the retry`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            val errors = mutableListOf<IrcEvent.ServerError>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                client.broadcastEvents.filterIsInstance<IrcEvent.ServerError>().toList(errors)
            }

            assertTrue(client.sendJoinForRejection("#locked", "old-key", "join-old"))
            val retry = async { client.sendJoinForRejection("#locked", "new-key", "join-new") }
            advanceTimeBy(5_001L)
            assertTrue(retry.await())
            assertEquals("JOIN #locked new-key", ft.sent.last())
            ft.feed(":srv 475 motd #locked :Too late to know which JOIN")
            assertTrue(client.sendJoinForRejection("#other", "new-key", "join-other"))
            ft.feed(":srv 475 motd #other :Other channel is unambiguous")
            runCurrent()
            assertEquals(listOf(null, "join-other"), errors.map { it.unlabeledJoinRequestId })

            assertTrue(client.sendJoinForRejection("#overlap", "new-key", "join-overlap"))
            client.send(IrcMessage(command = "JOIN", params = listOf("#overlap", "raw-key")))
            ft.feed(":srv 475 motd #overlap :May belong to the raw JOIN")
            runCurrent()
            assertNull(errors.last().unlabeledJoinRequestId)
        }

    @Test
    fun `channel bans collect exact masks for the current recipient and canonical joined channel`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            ft.feed(":srv 005 motd CHANTYPES=+ CASEMAPPING=rfc1459 :are supported")
            ft.feed(":motd!u@h JOIN +Room[")
            ft.feed(":motd!u@h NICK :Current")
            runCurrent()
            val unrelated = mutableListOf<IrcEvent.Raw>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                client.broadcastEvents.filterIsInstance<IrcEvent.Raw>().toList(unrelated)
            }

            val bans = async { client.listChannelBans("+rOOM{") }
            runCurrent()
            assertEquals("MODE +Room[ +b", ft.sent.last())
            ft.feed(":srv 367 motd +Room[ stale!*@*")
            ft.feed(":srv 368 MOTD +Room[ :Old recipient")
            ft.feed(":srv 368 Current +elsewhere :Another channel")
            ft.feed(":srv 367 CURRENT +ROOM{ *!*@Example.COM Op!u@host 1712345678")
            ft.feed(":srv 367 CURRENT +ROOM{ ${'$'}a:AnAccount")
            runCurrent()
            assertFalse(bans.isCompleted)
            ft.feed(":srv 368 CURRENT +ROOM{ :End of ban list")
            runCurrent()

            assertEquals(
                ChannelBanListResult.Complete(
                    listOf(ChannelBanEntry("*!*@Example.COM", "Op!u@host", 1_712_345_678), ChannelBanEntry("${'$'}a:AnAccount")),
                ),
                bans.await(),
            )
            assertEquals(listOf("367", "368", "368"), unrelated.map { it.message.command })
        }

    @Test
    fun `channel bans distinguish denial from empty without consuming another channel's terminator`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            ft.feed(":srv 005 motd CHANTYPES=+ :are supported")
            ft.feed(":motd!u@h JOIN +Room")
            ft.feed(":motd!u@h JOIN +Other")
            runCurrent()

            val denied = async { client.listChannelBans("+Room") }
            runCurrent()
            ft.feed(":srv 482 motd +Room :You're not channel operator")
            runCurrent()
            assertEquals(ChannelBanListResult.Denied, denied.await())
            assertEquals(ChannelBanListResult.Unavailable, client.listChannelBans("+Room"))

            val empty = async { client.listChannelBans("+Other") }
            runCurrent()
            ft.feed(":srv 368 somebody +Room :End for someone else")
            ft.feed(":srv 368 motd +Other :End of empty ban list")
            runCurrent()
            assertEquals(ChannelBanListResult.Complete(emptyList()), empty.await())
            assertEquals(ChannelBanListResult.Unavailable, client.listChannelBans("+Room"))
            ft.feed(":srv 368 motd +Room :Late optional end")
            runCurrent()

            val refreshed = async { client.listChannelBans("+Room") }
            runCurrent()
            assertFalse(refreshed.isCompleted)
            ft.feed(":srv 368 motd +Room :End of empty ban list")
            runCurrent()
            assertEquals(ChannelBanListResult.Complete(emptyList()), refreshed.await())
        }

    @Test
    fun `unlabeled ban refresh keeps removal errors visible without denying the list`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            ft.feed(":srv 376 motd :End of MOTD")
            ft.feed(":motd!u@h JOIN #Room")
            ft.feed(":motd!u@h JOIN #Other")
            runCurrent()
            val errors = mutableListOf<IrcEvent.ServerError>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                client.broadcastEvents.filterIsInstance<IrcEvent.ServerError>().toList(errors)
            }

            val mask = "*!*@Example.COM"
            assertTrue(client.removeChannelBan("#room", mask))
            val refresh = async { client.listChannelBans("#Room") }
            runCurrent()
            assertEquals(listOf("MODE #Room -b $mask", "MODE #Room +b"), ft.sent.takeLast(2))
            ft.feed(":srv 482 MOTD #ROOM :Removal denied")
            ft.feed(":srv 482 motd #Other :Unrelated channel error")
            runCurrent()
            assertFalse(refresh.isCompleted)
            assertEquals(listOf("Removal denied", "Unrelated channel error"), errors.map { it.text })
            ft.feed(":srv 367 motd #Room $mask")
            ft.feed(":srv 368 motd #Room :End of refresh")
            runCurrent()
            assertEquals(ChannelBanListResult.Complete(listOf(ChannelBanEntry(mask))), refresh.await())

            assertTrue(client.removeChannelBan("#Room", mask))
            val ambiguous = async { client.listChannelBans("#Room") }
            runCurrent()
            ft.feed(":srv 482 motd #Room :Ambiguous denial")
            ft.feed(":srv 368 motd #Room :Possible optional end after denial")
            runCurrent()
            assertEquals(ChannelBanListResult.Incomplete, ambiguous.await())
            assertEquals("Ambiguous denial", errors.last().text)

            val denied = async { client.listChannelBans("#Room") }
            runCurrent()
            ft.feed(":srv 482 motd #Room :List denied")
            runCurrent()
            assertEquals(ChannelBanListResult.Denied, denied.await())
            assertEquals(ChannelBanListResult.Unavailable, client.listChannelBans("#Room"))
            assertEquals(3, errors.size)
        }

    @Test
    fun `an older ban list terminator does not fence a later removal`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            ft.feed(":srv 376 motd :End of MOTD")
            ft.feed(":motd!u@h JOIN #Room")
            runCurrent()

            val older = async { client.listChannelBans("#Room") }
            runCurrent()
            assertTrue(client.removeChannelBan("#Room", "*!*@*"))
            ft.feed(":srv 368 motd #Room :End of older list")
            runCurrent()
            assertEquals(ChannelBanListResult.Complete(emptyList()), older.await())

            val refresh = async { client.listChannelBans("#Room") }
            runCurrent()
            ft.feed(":srv 482 motd #Room :Removal denied")
            runCurrent()
            assertFalse(refresh.isCompleted)
            refresh.cancelAndJoin()
            assertEquals(ChannelBanListResult.Unavailable, client.listChannelBans("#Room"))
            ft.feed(":srv 368 motd #Room :End of canceled list")
            runCurrent()

            val fresh = async { client.listChannelBans("#Room") }
            runCurrent()
            assertFalse(fresh.isCompleted)
            ft.feed(":srv 368 motd #Room :End of new list")
            runCurrent()
            assertEquals(ChannelBanListResult.Complete(emptyList()), fresh.await())
        }

    @Test
    fun `channel bans drain canceled and truncated reads before reusing their channel`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            ft.feed(":srv 376 motd :End of MOTD")
            ft.feed(":motd!u@h JOIN #Room")
            runCurrent()

            val truncated = async { client.listChannelBans("#Room") }
            runCurrent()
            ft.feed(":srv 367 motd #Room stale!*@*")
            advanceTimeBy(15_001)
            runCurrent()
            assertEquals(ChannelBanListResult.Incomplete, truncated.await())
            ft.feed(":srv PONG srv :not-an-upstream-fence")
            ft.feed(":srv 368 motd #Other :Another channel")
            runCurrent()
            assertEquals(ChannelBanListResult.Unavailable, client.listChannelBans("#room"))
            assertEquals(1, ft.sent.count { it == "MODE #Room +b" })
            ft.feed(":srv 368 motd #ROOM :End of truncated response")
            runCurrent()

            val canceled = async { client.listChannelBans("#Room") }
            runCurrent()
            canceled.cancelAndJoin()
            assertEquals(ChannelBanListResult.Unavailable, client.listChannelBans("#Room"))
            ft.feed(":srv 367 motd #Room also-stale!*@*")
            ft.feed(":srv 368 motd #Room :End of canceled response")
            runCurrent()

            val fresh = async { client.listChannelBans("#Room") }
            runCurrent()
            ft.feed(":srv 368 motd #Room :End of empty response")
            runCurrent()
            assertEquals(ChannelBanListResult.Complete(emptyList()), fresh.await())
            assertEquals(3, ft.sent.count { it == "MODE #Room +b" })
        }

    @Test
    fun `channel bans report malformed replies disconnect and lost membership as incomplete`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            ft.feed(":srv 376 motd :End of MOTD")
            ft.feed(":motd!u@h JOIN #Room")
            runCurrent()

            val malformed = async { client.listChannelBans("#Room") }
            runCurrent()
            ft.feed(":srv 367 motd #Room")
            ft.feed(":srv 368 motd #Room :End after malformed row")
            runCurrent()
            assertEquals(ChannelBanListResult.Incomplete, malformed.await())

            val parted = async { client.listChannelBans("#Room") }
            runCurrent()
            ft.feed(":srv KICK #Room motd :Left during read")
            ft.feed(":motd!u@h JOIN #Room")
            runCurrent()
            assertEquals(ChannelBanListResult.Incomplete, parted.await())
            assertEquals(ChannelBanListResult.Unavailable, client.listChannelBans("#Room"))
            ft.feed(":srv 368 motd #Room :End after leaving")
            runCurrent()

            val disconnected = async { client.listChannelBans("#Room") }
            runCurrent()
            ft.eof()
            runCurrent()
            assertEquals(ChannelBanListResult.Incomplete, disconnected.await())
            assertEquals(ChannelBanListResult.Unavailable, client.listChannelBans("#Room"))
        }

    @Test
    fun `channel ban drain never carries over to a reconnected transport`() =
        runTest {
            val first = FakeTransport()
            val second = FakeTransport()
            val caps = "message-tags server-time batch"
            val factory = TransportFactory { _, _, _, _, _ -> if (first.connected) second else first }
            val client = registered(first, caps = caps, factory = factory)
            first.feed(":srv 376 motd :End of MOTD")
            first.feed(":motd!u@h JOIN #Room")
            runCurrent()

            val denied = async { client.listChannelBans("#Room") }
            runCurrent()
            first.feed(":srv 482 motd #Room :Denied")
            runCurrent()
            assertEquals(ChannelBanListResult.Denied, denied.await())
            assertEquals(ChannelBanListResult.Unavailable, client.listChannelBans("#Room"))

            client.stop()
            runCurrent()
            client.start()
            runCurrent()
            second.feed(":srv CAP * LS :$caps")
            runCurrent()
            second.feed(":srv CAP motd ACK :$caps")
            runCurrent()
            second.feed(":srv 001 motd :Welcome")
            second.feed(":srv 376 motd :End of MOTD")
            second.feed(":motd!u@h JOIN #Room")
            runCurrent()

            val fresh = async { client.listChannelBans("#Room") }
            runCurrent()
            assertEquals("MODE #Room +b", second.sent.last())
            second.feed(":srv 368 motd #Room :End of empty list")
            runCurrent()
            assertEquals(ChannelBanListResult.Complete(emptyList()), fresh.await())
        }

    @Test
    fun `channel bans use labeled replies without consuming unrelated numerics or accepting ACK as empty`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            ft.feed(":srv 376 motd :End of MOTD")
            ft.feed(":motd!u@h JOIN #Room")
            runCurrent()
            val unrelated = mutableListOf<IrcEvent.Raw>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                client.broadcastEvents.filterIsInstance<IrcEvent.Raw>().toList(unrelated)
            }

            val labeled = async { client.listChannelBans("#Room") }
            runCurrent()
            val firstLabel = responseLabel(ft.sent.last())
            assertEquals("@label=$firstLabel MODE #Room +b", ft.sent.last())
            ft.feed("@label=$firstLabel BATCH +bans labeled-response")
            ft.feed("@batch=bans :srv 368 motd #Other :Unrelated channel")
            ft.feed("@batch=bans :srv 368 somebody #Room :Unrelated recipient")
            ft.feed(":srv 367 motd #Room unlabeled!*@*")
            ft.feed("@batch=bans :srv 367 MOTD #ROOM matched!*@*")
            ft.feed("@batch=bans :srv 368 MOTD #ROOM :End of list")
            runCurrent()
            assertFalse(labeled.isCompleted)
            ft.feed("BATCH -bans")
            runCurrent()
            assertEquals(ChannelBanListResult.Complete(listOf(ChannelBanEntry("matched!*@*"))), labeled.await())
            assertEquals(listOf("368", "368", "367"), unrelated.map { it.message.command })

            val ack = async { client.listChannelBans("#Room") }
            runCurrent()
            ft.feed("@label=${responseLabel(ft.sent.last())} :srv ACK")
            runCurrent()
            assertEquals(ChannelBanListResult.Incomplete, ack.await())

            val denied = async { client.listChannelBans("#Room") }
            runCurrent()
            ft.feed("@label=${responseLabel(ft.sent.last())} :srv 482 motd #Room :Denied")
            runCurrent()
            assertEquals(ChannelBanListResult.Denied, denied.await())

            val canceled = async { client.listChannelBans("#Room") }
            runCurrent()
            val oldLabel = responseLabel(ft.sent.last())
            canceled.cancelAndJoin()
            val fresh = async { client.listChannelBans("#Room") }
            runCurrent()
            val freshLabel = responseLabel(ft.sent.last())
            ft.feed("@label=$oldLabel :srv 368 motd #Room :End of canceled list")
            runCurrent()
            assertFalse(fresh.isCompleted)
            ft.feed("@label=$freshLabel :srv 368 motd #Room :End of empty list")
            runCurrent()
            assertEquals(ChannelBanListResult.Complete(emptyList()), fresh.await())
        }

    @Test
    fun `labeled ban denial accepts missing context but not another channel`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            ft.feed(":srv 376 motd :End of MOTD")
            ft.feed(":motd!u@h JOIN #Room")
            runCurrent()
            val unrelated = mutableListOf<IrcEvent.StandardReply>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                client.broadcastEvents.filterIsInstance<IrcEvent.StandardReply>().toList(unrelated)
            }

            val bans = async { client.listChannelBans("#Room") }
            runCurrent()
            val label = responseLabel(ft.sent.last())
            ft.feed("@label=$label :srv FAIL MODE FORBIDDEN #Other :Another channel")
            runCurrent()
            assertFalse(bans.isCompleted)
            assertEquals(listOf("#Other"), unrelated.single().context)

            ft.feed("@label=$label :srv FAIL MODE FORBIDDEN :Permission denied")
            runCurrent()
            assertTrue(bans.isCompleted)
            assertEquals(ChannelBanListResult.Denied, bans.await())
            assertEquals(1, unrelated.size)
        }

    @Test
    fun `raw channel ban reads still publish replies without contaminating active bans`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            ft.feed(":srv 376 motd :End of MOTD")
            ft.feed(":motd!u@h JOIN #Room")
            runCurrent()
            val raw = mutableListOf<IrcEvent.Raw>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                client.broadcastEvents.filterIsInstance<IrcEvent.Raw>().toList(raw)
            }

            val bans = async { client.listChannelBans("#Room") }
            runCurrent()
            client.send(IrcMessage(command = "MODE", params = listOf("#rOOM", "+b")))
            assertEquals("MODE #rOOM +b", ft.sent.last())
            assertEquals(ChannelBanListResult.Incomplete, bans.await())
            ft.feed(":srv 368 motd #Room :End of first list")
            runCurrent()
            assertEquals(ChannelBanListResult.Unavailable, client.listChannelBans("#Room"))
            ft.feed(":srv 367 motd #Room raw!*@*")
            ft.feed(":srv 368 motd #Room :End of raw list")
            runCurrent()
            assertEquals(listOf("368", "367", "368"), raw.map { it.message.command })

            val fresh = async { client.listChannelBans("#Room") }
            runCurrent()
            ft.feed(":srv 368 motd #Room :End of empty list")
            runCurrent()
            assertEquals(ChannelBanListResult.Complete(emptyList()), fresh.await())
        }

    @Test
    fun `raw combined ban mutations do not interrupt or block ban lists`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            ft.feed(":srv 005 motd PREFIX=(oyv)@%+ CHANMODES=be,k,l,imnpstz :are supported")
            ft.feed(":srv 376 motd :End of MOTD")
            ft.feed(":motd!u@h JOIN #Room")
            runCurrent()

            val doubleBan = "MODE #Room +bb first!*@* second!*@*"
            client.send(IrcMessage.parse(doubleBan))
            assertEquals(doubleBan, ft.sent.last())

            val bans = async { client.listChannelBans("#Room") }
            runCurrent()
            assertEquals("MODE #Room +b", ft.sent.last())
            val mixedMutation = "MODE #Room +ye-lk+lzb alice except!*@* key 10 third!*@*"
            client.send(IrcMessage.parse(mixedMutation))
            assertEquals(mixedMutation, ft.sent.last())
            runCurrent()
            assertFalse(bans.isCompleted)
            ft.feed(":srv 367 motd #Room first!*@*")
            ft.feed(":srv 368 motd #Room :End of list")
            runCurrent()
            assertEquals(ChannelBanListResult.Complete(listOf(ChannelBanEntry("first!*@*"))), bans.await())

            val competing = async { client.listChannelBans("#Room") }
            runCurrent()
            val mixedRead = "MODE #Room +yb alice"
            client.send(IrcMessage.parse(mixedRead))
            assertEquals(mixedRead, ft.sent.last())
            assertEquals(ChannelBanListResult.Incomplete, competing.await())
            assertEquals(ChannelBanListResult.Unavailable, client.listChannelBans("#Room"))
        }

    @Test
    fun `channel ban removal writes one exact mask and rejects unsupported framing and oversized UTF-8`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            ft.feed(":srv 005 motd CHANTYPES=+ :are supported")
            ft.feed(":motd!u@h JOIN +Room")
            runCurrent()
            val exactMask = "${'$'}a:User/Éxact"
            assertTrue(client.removeChannelBan("+rOOM", exactMask))
            assertEquals("MODE +Room -b $exactMask", ft.sent.last())
            assertTrue(client.removeChannelBan("+Room", "é".repeat(248)))
            val wireSize =
                ft.sent
                    .last()
                    .toByteArray(Charsets.UTF_8)
                    .size + 2
            assertEquals(512, wireSize)

            val lastWrite = ft.sent.size
            for (mask in listOf("", ":prefix", "bad mask", "bad\tmask", "bad\u0000mask", "bad\r\nJOIN +Elsewhere", "\uD800", "é".repeat(249))) {
                assertFalse(client.removeChannelBan("+Room", mask))
            }
            assertFalse(client.removeChannelBan("#Room", exactMask))
            assertFalse(client.removeChannelBan("+Room,+Elsewhere", exactMask))
            assertFalse(client.removeChannelBan("+Elsewhere", exactMask))
            assertEquals(ChannelBanListResult.Unavailable, client.listChannelBans("#Room"))
            assertEquals(lastWrite, ft.sent.size)

            ft.feed(":motd!u@h PART +Room")
            runCurrent()
            assertFalse(client.removeChannelBan("+Room", exactMask))
            assertEquals(lastWrite, ft.sent.size)
        }

    @Test
    fun guardedMessageRechecksMembershipAfterWaitingBehindAWrite() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            ft.feed(":motd!u@h JOIN #Room")
            runCurrent()
            val originalMembership = checkNotNull(client.latestSelfMembershipEvent)
            val held = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            ft.beforeSend = { line ->
                if (line.endsWith(" :held message")) {
                    held.complete(Unit)
                    release.await()
                }
            }
            val ordinary = async { client.sendMessage("#Room", "held message", null, "motd-ordinary") }
            held.await()
            var checked = false
            val scheduled =
                async {
                    client.sendGuardedMessage("#Room", "scheduled message", "motd-scheduled") {
                        checked = true
                        client.latestSelfMembershipEvent === originalMembership
                    }
                }
            runCurrent()
            assertFalse(checked)
            ft.feed(":motd!u@h PART #Room :leaving")
            ft.feed(":motd!u@h JOIN #Room")
            runCurrent()
            assertTrue("#Room" in client.joinedChannels.value)
            release.complete(Unit)
            assertTrue(ordinary.await())
            assertFalse(scheduled.await())
            assertTrue(checked)
            assertFalse(ft.sent.any { it.endsWith(" :scheduled message") })
        }

    @Test
    fun `joined channels track only self membership before event publication`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val observed = mutableListOf<Set<String>>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    client.broadcastEvents.collect { event ->
                        if (event is IrcEvent.Joined || event is IrcEvent.Parted || event is IrcEvent.Kicked) {
                            observed += client.joinedChannels.value
                        }
                    }
                }

            ft.feed(":alice!u@h JOIN #Room")
            runCurrent()
            assertEquals(emptySet<String>(), client.joinedChannels.value)
            ft.feed(":MOTD!u@h JOIN #Room")
            runCurrent()
            assertEquals(setOf("#Room"), client.joinedChannels.value)
            ft.feed(":motd!u@h JOIN #rOOM")
            ft.feed(":motd!u@h JOIN #Other")
            runCurrent()
            assertEquals(setOf("#Room", "#Other"), client.joinedChannels.value)
            ft.feed(":alice!u@h PART #Room :leaving")
            ft.feed(":op!u@h KICK #Room alice :removed")
            runCurrent()
            assertEquals(setOf("#Room", "#Other"), client.joinedChannels.value)
            ft.feed(":motd!u@h PART #ROOM :leaving")
            runCurrent()
            assertEquals(setOf("#Other"), client.joinedChannels.value)
            ft.feed(":motd!u@h JOIN #Room")
            ft.feed(":op!u@h KICK #rOoM MOTD :removed")
            runCurrent()
            assertEquals(setOf("#Other"), client.joinedChannels.value)
            job.cancelAndJoin()

            assertEquals(
                listOf(
                    emptySet(),
                    setOf("#Room"),
                    setOf("#Room"),
                    setOf("#Room", "#Other"),
                    setOf("#Room", "#Other"),
                    setOf("#Room", "#Other"),
                    setOf("#Other"),
                    setOf("#Room", "#Other"),
                    setOf("#Other"),
                ),
                observed,
            )
        }

    @Test
    fun `joined channels keep server spelling and use current CASEMAPPING`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredWithIsupport(ft, "CASEMAPPING=ascii")
            ft.feed(":motd!u@h JOIN #Room[")
            ft.feed(":motd!u@h JOIN #Room{")
            runCurrent()
            assertEquals(setOf("#Room[", "#Room{"), client.joinedChannels.value)

            ft.feed(":srv 005 motd CASEMAPPING=rfc1459 :are supported")
            ft.feed(":motd!u@h JOIN #ROOM{")
            runCurrent()
            assertEquals(setOf("#Room[", "#Room{"), client.joinedChannels.value)
            ft.feed(":motd!u@h PART #rOOM{ :leaving")
            runCurrent()
            assertEquals(emptySet<String>(), client.joinedChannels.value)

            ft.feed(":motd!u@h JOIN #Spelling[")
            ft.feed(":srv 005 motd CASEMAPPING=ascii :are supported")
            ft.feed(":motd!u@h PART #spelling{ :different channel")
            runCurrent()
            assertEquals(setOf("#Spelling["), client.joinedChannels.value)
            ft.feed(":op!u@h KICK #sPELLING[ motd :removed")
            runCurrent()
            assertEquals(emptySet<String>(), client.joinedChannels.value)
        }

    @Test
    fun explicitIdentityRemovalsPropagateThroughRuntimeSnapshots() =
        runTest {
            val ft = FakeTransport()
            val client = registeredWithIsupport(ft, "CASEMAPPING=ascii CHANTYPES=+!")
            val events = mutableListOf<IrcEvent.Registered>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    client.broadcastEvents.filterIsInstance<IrcEvent.Registered>().toList(events)
                }
            try {
                ft.feed(":srv 005 motd -CHANTYPES :are supported")
                runCurrent()
                val channelReset = client.state.value as IrcClientState.Ready
                assertNull(channelReset.isupport["CHANTYPES"])
                assertEquals("ascii", channelReset.isupport["CASEMAPPING"])
                assertEquals(setOf("CHANTYPES"), channelReset.removedIsupport)
                assertEquals(channelReset.removedIsupport, events.last().removedIsupport)
                assertTrue(client.isupport.isChannel("#room"))
                assertFalse(client.isupport.isChannel("+room"))
                assertEquals("nick[", client.isupport.normalize("Nick["))

                ft.feed(":srv 005 motd -CASEMAPPING :are supported")
                ft.feed(":srv 005 motd NETWORK=Test :are supported")
                ft.feed(":srv 001 renamed :Welcome")
                runCurrent()
                val reset = client.state.value as IrcClientState.Ready
                assertNull(reset.isupport["CASEMAPPING"])
                assertEquals(setOf("CASEMAPPING", "CHANTYPES"), reset.removedIsupport)
                assertEquals(
                    IrcEvent.Registered(reset.nick, reset.caps, reset.isupport, reset.removedIsupport, startsSession = false),
                    events.last(),
                )
                assertEquals("nick{|}^", client.isupport.normalize("Nick[\\]~"))
                assertEquals(setOf("CHANTYPES"), channelReset.removedIsupport)
                assertEquals(setOf("CHANTYPES"), events.first().removedIsupport)

                ft.feed(":srv 005 renamed CASEMAPPING=ascii CHANTYPES=+! :are supported")
                runCurrent()
                assertEquals(emptySet<String>(), (client.state.value as IrcClientState.Ready).removedIsupport)
                assertEquals(emptySet<String>(), events.last().removedIsupport)
                assertTrue(client.isupport.isChannel("+room"))
                assertFalse(client.isupport.isChannel("#room"))
                assertEquals("nick[", client.isupport.normalize("Nick["))
            } finally {
                job.cancelAndJoin()
            }
        }

    @Test
    fun identityRemovalsBeforeWelcomePublishAuthoritativeDefaults() =
        runTest {
            val client = registeredWithIsupport(FakeTransport(), "-CHANTYPES -CASEMAPPING")
            val ready = client.state.value as IrcClientState.Ready
            assertEquals(setOf("CHANTYPES", "CASEMAPPING"), ready.removedIsupport)
            assertNull(ready.isupport["CHANTYPES"])
            assertNull(ready.isupport["CASEMAPPING"])
            assertTrue(client.targetClassificationReady.value)
            assertTrue(client.isupport.isChannel("#room"))
            assertEquals("nick{", client.isupport.normalize("Nick["))
        }

    @Test
    fun `stop restart and EOF clear current socket membership`() =
        runTest {
            val first = FakeTransport()
            val second = FakeTransport()
            var currentTransport = first
            val client =
                registered(
                    first,
                    factory = TransportFactory { _, _, _, _, _ -> currentTransport },
                )
            first.feed(":motd!u@h JOIN #First")
            runCurrent()
            assertEquals(setOf("#First"), client.joinedChannels.value)

            client.stop()
            assertEquals(emptySet<String>(), client.joinedChannels.value)
            runCurrent()
            currentTransport = second
            client.start()
            assertEquals(emptySet<String>(), client.joinedChannels.value)
            runCurrent()
            second.feed(":srv CAP * LS :$fullLs")
            runCurrent()
            second.feed(":srv CAP motd ACK :$fullLs")
            runCurrent()
            second.feed(":srv 001 motd :Welcome")
            second.feed(":srv 005 motd CHATHISTORY=100 :are supported")
            runCurrent()
            assertTrue(client.state.value is IrcClientState.Ready)
            assertEquals(emptySet<String>(), client.joinedChannels.value)
            second.feed(":motd!u@h JOIN #Second")
            runCurrent()
            assertEquals(setOf("#Second"), client.joinedChannels.value)

            val membershipAtDisconnect =
                clientScope().async {
                    client.broadcastEvents.filterIsInstance<IrcEvent.Disconnected>().first()
                    client.joinedChannels.value
                }
            second.eof()
            runCurrent()
            client.awaitTermination()
            assertEquals(IrcClientState.Disconnected, client.state.value)
            assertEquals(emptySet<String>(), client.joinedChannels.value)
            assertEquals(emptySet<String>(), membershipAtDisconnect.await())
        }

    @Test
    fun `live netjoin updates membership but parsed context and playback do not`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val observed = mutableListOf<Pair<IrcEvent, Set<String>>>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    client.broadcastEvents.collect { event ->
                        observed += event to client.joinedChannels.value
                    }
                }

            ft.feed("BATCH +peers netjoin server.a server.b")
            ft.feed("@batch=peers :alice!u@h JOIN #Peer")
            ft.feed("BATCH -peers")
            runCurrent()
            assertEquals(emptySet<String>(), client.joinedChannels.value)

            ft.feed("@label=network-order :srv BATCH +response labeled-response")
            ft.feed("@batch=response BATCH +live netjoin server.a server.b")
            ft.feed("@batch=live :motd!u@h JOIN #Live")
            ft.feed("@batch=live :srv MODE #Live +o motd")
            ft.feed(":srv MODE #Live +v motd")
            ft.feed("@batch=live :alice!u@h JOIN #Peer")
            ft.feed("@batch=live :alice!u@h PRIVMSG #Live :not a membership event")
            ft.feed("@batch=live;draft/chathistory-context :motd!u@h JOIN #ContextLeaf")
            runCurrent()
            assertEquals(setOf("#Live"), client.joinedChannels.value)
            assertEquals(setOf('o', 'v'), client.selfChannelModes.value["#live"])
            val beforeClose = observed.takeLast(5)
            val selfJoin = beforeClose.first().first as IrcEvent.Joined
            assertTrue(selfJoin.isSelf)
            assertEquals("network-order", selfJoin.ctx.label)
            assertEquals(setOf("#Live"), beforeClose.first().second)
            assertEquals(listOf("+o", "+v"), beforeClose.mapNotNull { (it.first as? IrcEvent.ModeChanged)?.modes })
            assertEquals("not a membership event", (beforeClose.last().first as IrcEvent.ChatMessage).text)
            assertEquals(1, observed.count { it.first is IrcEvent.NetworkBatch })
            ft.feed("@batch=response BATCH -live")
            runCurrent()
            assertEquals(setOf("#Live"), client.joinedChannels.value)
            val live = observed.last()
            val liveBatch = live.first as IrcEvent.NetworkBatch
            assertEquals(false, liveBatch.historyMetadata?.isContext)
            assertEquals(listOf("motd", "alice"), liveBatch.events.map { (it as IrcEvent.Joined).nick })
            assertTrue(client.latestSelfMembershipEvent === selfJoin)
            assertEquals(setOf('o', 'v'), client.selfChannelModes.value["#live"])
            ft.feed("BATCH -response")
            runCurrent()
            assertEquals(2, observed.count { it.first is IrcEvent.NetworkBatch })
            assertEquals(setOf("#Live"), live.second)

            ft.feed("@draft/chathistory-context BATCH +context netjoin server.a server.b")
            ft.feed("@batch=context :motd!u@h JOIN #Context")
            ft.feed("BATCH -context")
            runCurrent()
            assertEquals(setOf("#Live"), client.joinedChannels.value)
            val context = observed.last().first as IrcEvent.NetworkBatch
            assertEquals(true, context.historyMetadata?.isContext)
            assertEquals("#Context", (context.events.single() as IrcEvent.Joined).channel)

            for ((batchType, source, channel) in listOf(
                Triple("chathistory", IrcEvent.PlaybackSource.CHATHISTORY, "#History"),
                Triple("znc.in/playback", IrcEvent.PlaybackSource.ZNC_PLAYBACK, "#Playback"),
            )) {
                ft.feed("BATCH +history $batchType $channel")
                ft.feed("@batch=history BATCH +nested netjoin server.a server.b")
                ft.feed("@batch=nested :motd!u@h JOIN $channel")
                ft.feed("@batch=history BATCH -nested")
                ft.feed("@batch=history :srv MODE #Live -o motd")
                ft.feed("BATCH -history")
                runCurrent()
                assertEquals(setOf("#Live"), client.joinedChannels.value)
                val playback = observed.last().first as IrcEvent.PlaybackBatch
                assertEquals(source, playback.source)
                val nested = playback.events.filterIsInstance<IrcEvent.NetworkBatch>().single()
                assertEquals(false, nested.historyMetadata?.isContext)
                assertTrue((nested.events.single() as IrcEvent.Joined).isSelf)
                assertEquals(channel, (nested.events.single() as IrcEvent.Joined).channel)
                assertEquals(setOf("#Live"), observed.last().second)
                assertEquals(setOf('o', 'v'), client.selfChannelModes.value["#live"])
            }
            job.cancelAndJoin()
        }

    @Test
    fun `live split publishes quit and rejoin before close and discarded batches do not publish summaries`() =
        runTest {
            val ft = FakeTransport()
            val next = FakeTransport()
            var socket = ft
            val client = registered(ft, factory = TransportFactory { _, _, _, _, _ -> socket })
            val events = mutableListOf<IrcEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { client.broadcastEvents.toList(events) }

            ft.feed("@label=order BATCH +wrapper labeled-response")
            ft.feed("@batch=wrapper :alice!u@h JOIN #room")
            ft.feed("@batch=wrapper BATCH +split netsplit server.a server.b")
            ft.feed("@batch=split :alice!u@h QUIT :server.a server.b")
            ft.feed("@batch=wrapper :alice!u@h JOIN #room")
            ft.feed("@batch=wrapper :srv MODE #room +o alice")
            runCurrent()
            assertEquals(
                listOf(IrcEvent.Joined::class, IrcEvent.Quit::class, IrcEvent.Joined::class, IrcEvent.ModeChanged::class),
                events.map { it::class },
            )
            assertEquals(List(4) { "order" }, events.map { it.messageContextOrNull()?.label })
            ft.feed("@batch=wrapper BATCH -split")
            ft.feed("BATCH -wrapper")
            runCurrent()
            val summary = events.filterIsInstance<IrcEvent.NetworkBatch>().single()
            assertTrue(summary.events.single() === events[1])
            assertEquals(2, events.count { it is IrcEvent.Joined })
            assertEquals(1, events.count { it is IrcEvent.ModeChanged })

            ft.feed("BATCH +parent vendor/unknown")
            ft.feed("@batch=parent BATCH +incomplete netjoin server.a server.b")
            ft.feed("@batch=incomplete :motd!u@h NICK :newnick")
            ft.feed("@batch=incomplete :newnick!u@h JOIN #Unclosed")
            ft.feed("BATCH -parent")
            ft.feed("@batch=parent BATCH -incomplete")
            runCurrent()
            assertEquals(setOf("#Unclosed"), client.joinedChannels.value)
            assertEquals("newnick", (client.state.value as IrcClientState.Ready).nick)
            assertEquals(listOf(summary), events.filterIsInstance<IrcEvent.NetworkBatch>())

            ft.feed("BATCH +eof netjoin server.a server.b")
            ft.feed("@batch=eof :newnick!u@h JOIN #AtEof")
            runCurrent()
            assertEquals(setOf("#Unclosed", "#AtEof"), client.joinedChannels.value)
            ft.eof()
            runCurrent()
            client.awaitTermination()
            assertTrue(client.joinedChannels.value.isEmpty())

            socket = next
            client.start()
            runCurrent()
            next.feed(":srv CAP * LS :$fullLs")
            next.feed(":srv CAP motd ACK :$fullLs")
            next.feed(":srv 001 motd :Welcome")
            next.feed("BATCH -eof")
            runCurrent()
            assertTrue(client.state.value is IrcClientState.Ready)
            assertTrue(client.joinedChannels.value.isEmpty())
            assertEquals(1, events.filterIsInstance<IrcEvent.Joined>().count { it.channel == "#AtEof" })
            assertEquals(listOf(summary), events.filterIsInstance<IrcEvent.NetworkBatch>())
        }

    @Test
    fun `CTCP VERSION replies with framed app version only to PRIVMSG`() =
        runTest {
            val ft = FakeTransport()
            registered(ft, clientVersion = "motd 0.19.0-debug")

            ft.feed(":alice!u@h PRIVMSG motd :\u0001VERSION\u0001")
            runCurrent()
            val notices = ft.sent.filter { it.startsWith("NOTICE ") }
            assertEquals(listOf("NOTICE alice :\u0001VERSION motd 0.19.0-debug\u0001"), notices)

            ft.feed(":alice!u@h NOTICE motd :\u0001VERSION\u0001")
            runCurrent()
            assertEquals(notices, ft.sent.filter { it.startsWith("NOTICE ") })
        }

    @Test
    fun `sensitive NickServ self echo is not published`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(), ft.factory(), clientScope())
            client.start()
            runCurrent()
            ft.feed(":srv CAP * LS :echo-message")
            runCurrent()
            ft.feed(":srv CAP motd ACK :echo-message")
            runCurrent()
            ft.feed(":srv 001 motd :welcome")
            runCurrent()
            val observed = async { client.broadcastEvents.filterIsInstance<IrcEvent.ChatMessage>().first() }
            runCurrent()
            val secret = "REGISTER generated-secret me@example.org"

            assertTrue(client.sendSensitivePrivmsg("NickServ", secret))
            ft.feed(":motd!u@h PRIVMSG NickServ :$secret")
            ft.feed(":alice!u@h PRIVMSG motd :ordinary")

            assertEquals("ordinary", observed.await().text)
        }

    @Test
    fun `draft account registration reports success and verification`() =
        runTest {
            val ft = FakeTransport(secure = true)
            val client = IrcClient(config(), ft.factory(), clientScope())
            client.start()
            runCurrent()
            val cap = "draft/account-registration=email-required,min-password-length=16,max-password-length=64 standard-replies"
            ft.feed(":srv CAP * LS :$cap")
            runCurrent()
            ft.feed(":srv CAP motd ACK :$cap")
            runCurrent()
            ft.feed(":srv 001 motd :welcome")
            runCurrent()

            assertEquals(true, client.accountRegistrationPolicy?.emailRequired)
            val registering = async { client.registerAccount("*", "me@example.org", "0123456789abcdef") }
            runCurrent()
            assertTrue(ft.sent.last().startsWith("REGISTER * me@example.org "))
            ft.feed(":srv REGISTER VERIFICATION_REQUIRED motd :check email")
            assertEquals(
                AccountRegistrationResult.VerificationRequired("motd", "check email"),
                registering.await(),
            )

            val verifying = async { client.verifyAccount("motd", "code") }
            runCurrent()
            ft.feed(":srv VERIFY SUCCESS motd :done")
            assertEquals(AccountRegistrationResult.Success("motd", "done"), verifying.await())
        }

    @Test
    fun `draft account registration redacts password and verification code from failures`() =
        runTest {
            val ft = FakeTransport(secure = true)
            val client = IrcClient(config(), ft.factory(), clientScope())
            client.start()
            runCurrent()
            val cap = "draft/account-registration standard-replies"
            ft.feed(":srv CAP * LS :$cap")
            runCurrent()
            ft.feed(":srv CAP motd ACK :$cap")
            runCurrent()
            ft.feed(":srv 001 motd :welcome")
            runCurrent()
            val result = async { runCatching { client.registerAccount("*", null, "never-log-this-password") } }
            runCurrent()
            ft.feed(":srv FAIL REGISTER ACCOUNT_EXISTS motd :already exists: never-log-this-password")
            val error = result.await().exceptionOrNull() as IrcCommandException
            assertEquals("ACCOUNT_EXISTS", error.code)
            assertFalse(error.message.orEmpty().contains("never-log"))

            val malformedFailures =
                listOf(
                    Triple("REGISTER", "private_password", "PRIVATE_PASSWORD"),
                    Triple("VERIFY", "12345", "12345"),
                    Triple("VERIFY", "67890", "BAD_ß"),
                )
            for ((command, secret, code) in malformedFailures) {
                val failure =
                    async {
                        runCatching {
                            if (command == "REGISTER") {
                                client.registerAccount("*", null, secret)
                            } else {
                                client.verifyAccount("*", secret)
                            }
                        }
                    }
                runCurrent()
                ft.feed(":srv FAIL $command $code motd :refused $secret")
                val rejected = failure.await().exceptionOrNull() as IrcCommandException
                assertEquals("ACCOUNT_REGISTRATION_FAILED", rejected.code)
                assertFalse(rejected.code.contains(secret, ignoreCase = true))
                assertFalse(rejected.message.orEmpty().contains(secret, ignoreCase = true))
            }
        }

    @Test
    fun `early account registration keeps CAP open until addressed verification succeeds`() =
        runTest {
            val ft = FakeTransport(secure = true)
            val client = IrcClient(config().copy(tls = false), ft.factory(), clientScope(), holdForAccountRegistration = true)
            client.start()
            val cap = "draft/account-registration=before-connect,email-required,min-password-length=8,max-password-length=12"
            ft.feed(":srv CAP * LS :$cap standard-replies")
            ft.feed(":srv CAP other ACK :draft/account-registration standard-replies")
            runCurrent()
            assertNull(client.preRegistrationAccount.value)
            ft.feed(":srv CAP motd ACK :draft/account-registration standard-replies")
            ft.feed(":srv 433 motd motd :Nickname unavailable")
            ft.feed("PING :keepalive")
            runCurrent()
            assertEquals(
                AccountRegistrationOffer(
                    "motd_",
                    AccountRegistrationPolicy(beforeConnect = true, emailRequired = true, minPasswordLength = 8, maxPasswordLength = 12),
                ),
                client.preRegistrationAccount.value,
            )
            assertTrue(client.isSecureTransport)
            assertTrue("PONG keepalive" in ft.sent)
            assertFalse("CAP END" in ft.sent)
            val invalidRegistrations =
                listOf(
                    Triple("other", "me@example.org", "éééé"),
                    Triple("*", null, "éééé"),
                    Triple("*", "me@example.org", "ééé"),
                    Triple("*", "me@example.org", "ééééééé"),
                )
            for ((account, email, password) in invalidRegistrations) {
                assertTrue(runCatching { client.registerAccount(account, email, password) }.exceptionOrNull() is IllegalArgumentException)
            }
            assertFalse(ft.sent.any { it.startsWith("REGISTER ") })

            val registering = async { client.registerAccount("*", "me@example.org", "éééé") }
            runCurrent()
            assertEquals("REGISTER * me@example.org éééé", ft.sent.last())
            val verifying = async { client.verifyAccount("Motd_", "12345") }
            ft.feed(":srv FAIL REGISTER ACCOUNT_EXISTS other :wrong account")
            ft.feed(":bad!user@host REGISTER SUCCESS motd_ :not a server reply")
            ft.feed("@batch=history :srv REGISTER SUCCESS motd_ :replayed")
            ft.feed(":srv REGISTER SUCCESS other :wrong account")
            runCurrent()
            assertFalse(registering.isCompleted)
            assertFalse(ft.sent.any { it.startsWith("VERIFY ") })
            assertFalse("CAP END" in ft.sent)
            ft.feed(":srv REGISTER VERIFICATION_REQUIRED Motd_ :check email")
            assertEquals(AccountRegistrationResult.VerificationRequired("Motd_", "check email"), registering.await())
            assertFalse("CAP END" in ft.sent)
            runCurrent()
            assertEquals("VERIFY Motd_ 12345", ft.sent.last())
            ft.feed(":srv VERIFY SUCCESS motd_ :verified")
            assertEquals(AccountRegistrationResult.Success("motd_", "verified"), verifying.await())
            assertEquals("CAP END", ft.sent.last())
            assertNull(client.preRegistrationAccount.value)
            ft.feed(":srv 001 motd_ :welcome")
            runCurrent()
            assertTrue(client.state.value is IrcClientState.Ready)
        }

    @Test
    fun `early account registration retries only one explicit rejection after welcome`() =
        runTest {
            val ft = FakeTransport(secure = true)
            val client = IrcClient(config(), ft.factory(), clientScope(), holdForAccountRegistration = true)
            client.start()
            ft.feed(":srv CAP * LS :draft/account-registration=before-connect,custom-account-name")
            ft.feed(":srv CAP motd ACK :draft/account-registration")
            runCurrent()
            val result = async { runCatching { client.registerAccount("newacct", null, "safe-password") } }
            runCurrent()
            val register = "REGISTER newacct * safe-password"
            assertEquals(register, ft.sent.last())
            ft.feed(":srv FAIL REGISTER COMPLETE_CONNECTION_REQUIRED :finish connecting")
            runCurrent()
            assertEquals("CAP END", ft.sent.last())
            assertEquals(1, ft.sent.count { it == register })
            assertFalse(result.isCompleted)
            ft.feed(":srv 001 motd :welcome")
            runCurrent()
            assertEquals(register, ft.sent.last())
            ft.feed(":srv FAIL REGISTER COMPLETE_CONNECTION_REQUIRED :still refused")
            assertEquals("COMPLETE_CONNECTION_REQUIRED", (result.await().exceptionOrNull() as IrcCommandException).code)
            assertEquals(2, ft.sent.count { it == register })
        }

    @Test
    fun `early account registration does not replay a timed out or disconnected write`() =
        runTest {
            for (disconnect in listOf(false, true)) {
                val ft = FakeTransport(secure = true)
                val client = IrcClient(config(), ft.factory(), clientScope(), holdForAccountRegistration = true)
                client.start()
                ft.feed(":srv CAP * LS :draft/account-registration=before-connect")
                ft.feed(":srv CAP motd ACK :draft/account-registration")
                runCurrent()
                val result = async { runCatching { client.registerAccount("*", null, "safe-password") } }
                runCurrent()
                if (disconnect) {
                    ft.eof()
                    assertTrue(result.await().exceptionOrNull() is IrcDisconnectedException)
                    assertNull(client.preRegistrationAccount.value)
                    assertFalse(client.isSecureTransport)
                } else {
                    advanceTimeBy(30_001L)
                    assertTrue(result.await().exceptionOrNull() is IrcTimeoutException)
                    assertTrue(runCatching { client.registerAccount("*", null, "next-password") }.exceptionOrNull() is IrcProtocolException)
                    ft.feed(":srv FAIL REGISTER COMPLETE_CONNECTION_REQUIRED :late reply")
                    ft.feed(":srv 001 motd :welcome")
                    runCurrent()
                }
                assertEquals(1, ft.sent.count { it.startsWith("REGISTER ") })
                client.stop()
            }
        }

    @Test
    fun `before-connect is opt-in and plaintext never sends account credentials`() =
        runTest {
            for (secure in listOf(false, true)) {
                val ft = FakeTransport(secure = secure)
                val client = IrcClient(config().copy(tls = secure), ft.factory(), clientScope(), holdForAccountRegistration = !secure)
                client.start()
                ft.feed(":srv CAP * LS :draft/account-registration=before-connect")
                ft.feed(":srv CAP motd ACK :draft/account-registration")
                runCurrent()
                assertNull(client.preRegistrationAccount.value)
                assertEquals("CAP END", ft.sent.last())
                ft.feed(":srv 001 motd :welcome")
                runCurrent()
                assertTrue(client.state.value is IrcClientState.Ready)
                if (!secure) {
                    assertFalse(client.isSecureTransport)
                    assertTrue(runCatching { client.registerAccount("*", null, "safe-password") }.exceptionOrNull() is IrcProtocolException)
                    assertTrue(runCatching { client.verifyAccount("*", "12345") }.exceptionOrNull() is IrcProtocolException)
                    assertFalse(client.sendIfConnected(IrcMessage(command = "REGISTER", params = listOf("*", "*", "safe-password"))))
                    assertFalse(ft.sent.any { it.startsWith("REGISTER ") || it.startsWith("VERIFY ") })
                }
                client.stop()
            }
        }

    @Test
    fun `account capability withdrawal rejects pending credentials and drains their late reply`() =
        runTest {
            val ft = FakeTransport(secure = true)
            val client = IrcClient(config(), ft.factory(), clientScope(), holdForAccountRegistration = true)
            client.start()
            ft.feed(":srv CAP * LS :draft/account-registration=before-connect")
            ft.feed(":srv CAP motd ACK :draft/account-registration")
            runCurrent()
            val registering = async { runCatching { client.registerAccount("*", null, "safe-password") } }
            runCurrent()
            ft.feed(":srv CAP motd DEL :draft/account-registration")
            assertTrue(registering.await().exceptionOrNull() is IrcProtocolException)
            assertNull(client.preRegistrationAccount.value)
            assertTrue(runCatching { client.verifyAccount("*", "12345") }.exceptionOrNull() is IrcProtocolException)
            assertEquals(1, ft.sent.count { it.startsWith("REGISTER ") })
            assertFalse(ft.sent.any { it.startsWith("VERIFY ") })
            assertEquals("CAP END", ft.sent.last())

            ft.feed(":srv REGISTER SUCCESS motd :late result")
            ft.feed(":srv 001 motd :welcome")
            ft.feed(":srv CAP motd NEW :draft/account-registration=before-connect")
            runCurrent()
            assertEquals("CAP REQ :draft/account-registration", ft.sent.last())
            ft.feed(":srv CAP motd ACK :draft/account-registration")
            runCurrent()
            val retry = async { client.registerAccount("*", null, "another-password") }
            runCurrent()
            assertEquals("REGISTER * * another-password", ft.sent.last())
            ft.feed(":srv REGISTER SUCCESS motd :done")
            assertEquals(AccountRegistrationResult.Success("motd", "done"), retry.await())
            assertEquals(1, ft.sent.count { it == "CAP END" })
        }

    @Test
    fun `account required failure advertises enrollment only on secure before-connect servers`() =
        runTest {
            for (secure in listOf(false, true)) {
                val ft = FakeTransport(secure = secure)
                val client = IrcClient(config().copy(tls = secure), ft.factory(), clientScope())
                client.start()
                ft.feed(":srv CAP * LS :draft/account-registration=before-connect")
                ft.feed(":srv CAP motd ACK :draft/account-registration")
                ft.feed("@batch=history :srv FAIL * ACCOUNT_REQUIRED :stale failure")
                runCurrent()
                assertEquals(IrcClientState.Registering, client.state.value)
                ft.feed(":srv FAIL * ACCOUNT_REQUIRED :log in")
                runCurrent()
                val failure = client.state.value as IrcClientState.Failed
                assertTrue(failure.fatal)
                assertEquals(secure, failure.canRegisterAccount)
            }
        }

    @Test
    fun `disconnected chat send reports no transport acceptance`() =
        runTest {
            val client = IrcClient(config(), FakeTransport().factory(), clientScope())

            val accepted = client.sendMessage("#chan", "not sent", null, "motd-disconnected")

            assertFalse(accepted)
        }

    @Test
    fun `bouncer notifications patch known attrs and honor explicit removals`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, caps = "batch soju.im/bouncer-networks soju.im/bouncer-networks-notify")

            ft.feed(":srv BATCH +initial soju.im/bouncer-networks")
            ft.feed("@batch=initial :srv BOUNCER NETWORK 42 name=Libera;host=irc.libera.chat;tls=1;port=6697;error=timeout;state=disconnected")
            ft.feed(":srv BATCH -initial")
            runCurrent()
            val original = client.bouncerNetworks.value.getValue("42")

            ft.feed(":srv BOUNCER NETWORK 42 state=connecting")
            runCurrent()
            assertEquals(original + ("state" to "connecting"), client.bouncerNetworks.value.getValue("42"))

            ft.feed(":srv BOUNCER NETWORK 42 state=connected;error;port=")
            runCurrent()
            assertEquals(
                mapOf("name" to "Libera", "host" to "irc.libera.chat", "tls" to "1", "state" to "connected"),
                client.bouncerNetworks.value.getValue("42"),
            )

            ft.feed(":srv BOUNCER NETWORK 42 *")
            runCurrent()
            assertTrue(client.bouncerNetworks.value.isEmpty())
        }

    @Test
    fun `bouncer list refresh waits for its complete authoritative batch`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, caps = "batch soju.im/bouncer-networks soju.im/bouncer-networks-notify")

            val refresh = async { client.bouncerListNetworks() }
            runCurrent()
            assertEquals("BOUNCER LISTNETWORKS", ft.sent.last())
            ft.feed(":srv BATCH +initial soju.im/bouncer-networks")
            ft.feed("@batch=initial :srv BOUNCER NETWORK 42 name=Old;host=irc.old.example;tls=1")
            ft.feed("@batch=initial :srv BOUNCER NETWORK 43 name=Removed")
            ft.feed(":srv BATCH -initial")
            ft.feed(":srv BOUNCER NETWORK 42 state=disconnected")
            ft.feed(":srv BATCH +incomplete soju.im/bouncer-networks")
            ft.feed("@batch=incomplete :srv BOUNCER NETWORK 99 name=Uncommitted")
            ft.feed(":srv BATCH -incomplete extra")
            runCurrent()
            val beforeRefresh = client.bouncerNetworks.value
            assertEquals(setOf("42", "43"), beforeRefresh.keys)
            assertFalse(refresh.isCompleted)

            ft.feed(":srv BATCH +list soju.im/bouncer-networks")
            ft.feed("@batch=list :srv BOUNCER NETWORK 42 name=New;state=connected;host=irc.list.example;tls=1;error=timeout")
            ft.feed("@batch=list :srv BOUNCER NETWORK 45 host=irc.libera.chat;tls=1")
            runCurrent()
            assertEquals(beforeRefresh, client.bouncerNetworks.value)
            assertFalse(refresh.isCompleted)

            ft.feed(":srv BOUNCER NETWORK 42 host=irc.updated.example;error")
            ft.feed(":srv BOUNCER NETWORK 45 *")
            ft.feed(":srv BOUNCER NETWORK 44 host=irc.old.example;tls=0")
            ft.feed("@batch=list :srv BOUNCER NETWORK 44 name=Later;host=irc.libera.chat")

            ft.feed(":srv BATCH -list")
            val updated = mapOf("name" to "New", "state" to "connected", "host" to "irc.updated.example", "tls" to "1")
            val later = mapOf("name" to "Later", "host" to "irc.libera.chat")
            assertEquals(listOf(BouncerNetwork("42", updated), BouncerNetwork("44", later)), refresh.await())
            assertEquals(mapOf("42" to updated, "44" to later), client.bouncerNetworks.value)

            val empty = async { client.bouncerListNetworks() }
            runCurrent()
            ft.feed(":srv BATCH +empty soju.im/bouncer-networks")
            ft.feed(":srv BATCH -empty")
            assertTrue(empty.await().isEmpty())
            assertTrue(client.bouncerNetworks.value.isEmpty())
        }

    @Test
    fun `bouncer list reply from cancelled refresh cannot complete the next caller`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, caps = "batch soju.im/bouncer-networks")

            val first = async { client.bouncerListNetworks() }
            runCurrent()
            assertEquals("BOUNCER LISTNETWORKS", ft.sent.last())
            first.cancelAndJoin()

            val second = async { client.bouncerListNetworks() }
            runCurrent()
            val fence = IrcMessage.parse(ft.sent.last())
            assertEquals("PING", fence.command)
            ft.feed(":srv PONG srv :unrelated")
            ft.feed(":srv BATCH +old soju.im/bouncer-networks")
            ft.feed("@batch=old :srv BOUNCER NETWORK 42 name=Old")
            ft.feed(":srv BATCH -old")
            runCurrent()
            assertEquals(1, ft.sent.count { it == "BOUNCER LISTNETWORKS" })
            assertFalse(second.isCompleted)

            ft.feed(":srv PONG srv :${fence.params.single()}")
            runCurrent()
            assertEquals(2, ft.sent.count { it == "BOUNCER LISTNETWORKS" })
            assertFalse(second.isCompleted)
            ft.feed(":srv BATCH +current soju.im/bouncer-networks")
            ft.feed("@batch=current :srv BOUNCER NETWORK 43 name=Current")
            ft.feed(":srv BATCH -current")
            assertEquals(listOf(BouncerNetwork("43", mapOf("name" to "Current"))), second.await())
        }

    @Test
    fun `bouncer snapshotted rows and unfinished batches do not survive reconnect`() =
        runTest {
            val ft = FakeTransport()
            val next = FakeTransport()
            val caps = "batch soju.im/bouncer-networks soju.im/bouncer-networks-notify"
            val transports = ArrayDeque(listOf(ft, next))
            val client = registered(ft, caps = caps, factory = TransportFactory { _, _, _, _, _ -> transports.removeFirst() })

            ft.feed(":srv BATCH +initial soju.im/bouncer-networks")
            ft.feed("@batch=initial :srv BOUNCER NETWORK 42 host=irc.old.example;tls=1")
            ft.feed(":srv BATCH -initial")
            ft.feed(":srv BATCH +list soju.im/bouncer-networks")
            ft.feed("@batch=list :srv BOUNCER NETWORK 99 name=Uncommitted")
            runCurrent()
            assertEquals(setOf("42"), client.bouncerNetworks.value.keys)

            ft.eof()
            client.awaitTermination()
            assertTrue(client.bouncerNetworks.value.isEmpty())

            client.start()
            runCurrent()
            next.feed(":srv CAP * LS :$caps")
            next.feed(":srv CAP motd ACK :$caps")
            next.feed(":srv 001 motd :Welcome")
            next.feed(":srv BATCH +list soju.im/bouncer-networks")
            next.feed("@batch=list :srv BOUNCER NETWORK 42 state=connected")
            next.feed(":srv BATCH -list")
            runCurrent()
            assertEquals(mapOf("42" to mapOf("state" to "connected")), client.bouncerNetworks.value)
        }

    @Test
    fun `bouncer list reports a disconnected or failed transport`() =
        runTest {
            val disconnected = IrcClient(config(), FakeTransport().factory(), clientScope())
            try {
                disconnected.bouncerListNetworks()
                fail("disconnected LISTNETWORKS must not look like an empty snapshot")
            } catch (_: IrcDisconnectedException) {
                // Expected: discovery can render a retryable connection failure.
            }

            val transport = FakeTransport()
            val connected = IrcClient(config(), transport.factory(), clientScope())
            connected.start()
            runCurrent()
            transport.sendFailure = IOException("socket closed")
            try {
                connected.bouncerListNetworks()
                fail("failed LISTNETWORKS write must propagate")
            } catch (error: IOException) {
                assertEquals("socket closed", error.message)
            }
        }

    @Test
    fun `bouncer list refuses to answer from cache when the link has gone silent`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(SaslMechanism.PLAIN, "alice", "s3cret"), ft.factory(), clientScope())
            client.start()
            runCurrent()
            ft.feed(":srv CAP * LS :$fullLs")
            runCurrent()
            ft.feed(":srv CAP motd ACK :$fullLs")
            runCurrent()
            ft.feed("AUTHENTICATE +")
            runCurrent()
            ft.feed(":srv 903 motd :SASL authentication successful")
            runCurrent()
            ft.feed(":srv 001 motd :Welcome to the network")
            ft.feed(":srv 005 motd PREFIX=(ov)@+ :are supported")
            runCurrent()
            assertTrue(client.state.value is IrcClientState.Ready)

            // A populated snapshot is the case that used to answer without touching the socket at all.
            ft.feed(":srv BOUNCER NETWORK 1 name=libera;state=connected")
            runCurrent()
            assertTrue(client.bouncerNetworks.value.isNotEmpty())

            // The peer is gone but the OS has not failed the socket yet, so the LISTNETWORKS write
            // still succeeds and nothing comes back. Returning the cached rows here would report a
            // successful refresh against a bouncer that is no longer there.
            try {
                client.bouncerListNetworks()
                fail("a refresh with no reply must not be answered from the cached snapshot")
            } catch (error: IrcDisconnectedException) {
                assertEquals("BOUNCER LISTNETWORKS", error.ircCommand)
            }
        }

    @Test
    fun `unconfirmed bouncer add is a server rejection`() =
        runTest {
            val transport = FakeTransport()
            val client = IrcClient(config(), transport.factory(), clientScope())
            client.start()
            runCurrent()

            try {
                client.bouncerAddNetwork(mapOf("name" to "New", "host" to "irc.new.example"))
                fail("missing ADDNETWORK confirmation must not report success")
            } catch (error: IrcCommandException) {
                assertEquals("BOUNCER ADDNETWORK", error.ircCommand)
                assertEquals("NO_RESPONSE", error.code)
            }
        }

    @Test
    fun `registration happy path with SASL PLAIN reaches Ready`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(SaslMechanism.PLAIN, "alice", "s3cret"), ft.factory(), clientScope())
            client.start()
            runCurrent()

            // Opening lines.
            assertEquals("NICK motd", ft.sent[0])
            assertEquals("CAP LS 302", ft.sent[1])
            assertEquals("USER motd 0 * :motd User", ft.sent[2])

            ft.feed(":srv CAP * LS :$fullLs")
            runCurrent()

            // A CAP REQ was issued containing sasl and echo-message.
            val reqLine = ft.sent.first { it.startsWith("CAP REQ") }
            assertTrue(reqLine.contains("sasl"))
            assertTrue(reqLine.contains("echo-message"))

            ft.feed(":srv CAP motd ACK :$fullLs")
            runCurrent()

            assertEquals("AUTHENTICATE PLAIN", ft.sent.last())
            ft.feed("AUTHENTICATE +")
            runCurrent()

            // Exact base64 of authzid\0authcid\0password.
            val expected = Base64.getEncoder().encodeToString("alice\u0000alice\u0000s3cret".toByteArray())
            assertEquals("AUTHENTICATE $expected", ft.sent.last())

            ft.feed(":srv 903 motd :SASL authentication successful")
            runCurrent()
            assertEquals("CAP END", ft.sent.last())

            ft.feed(":srv 001 motd :Welcome to the network")
            ft.feed(":srv 005 motd CHATHISTORY=100 MONITOR=10 PREFIX=(ov)@+ :are supported")
            runCurrent()

            val state = client.state.value
            assertTrue(state is IrcClientState.Ready)
            state as IrcClientState.Ready
            assertEquals("motd", state.nick)
            assertEquals("10", state.isupport["MONITOR"])
            assertTrue(client.hasCap("sasl"))
            assertTrue(client.hasCap("echo-message"))
        }

    @Test
    fun `registration cannot accept SASL success when the response write fails`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(SaslMechanism.EXTERNAL), ft.factory(), clientScope())
            client.start()
            ft.feed(":srv CAP * LS :sasl")
            ft.feed(":srv CAP motd ACK :sasl")
            runCurrent()
            assertEquals("AUTHENTICATE EXTERNAL", ft.sent.last())

            ft.beforeSend = {
                ft.beforeSend = null
                ft.feed(":srv 903 motd :SASL authentication successful")
                ft.feed(":srv 001 motd :Welcome")
                throw IOException("registration write failed")
            }
            ft.feed("AUTHENTICATE +")
            runCurrent()

            assertEquals(IrcClientState.Disconnected, client.state.value)
            assertTrue(ft.closed)
            assertFalse("CAP END" in ft.sent)
        }

    @Test
    fun `runtime SASL continuation write failure closes the connection`() =
        runTest {
            val ft = FakeTransport()
            val config = config(SaslMechanism.PLAIN).copy(saslPassword = "a".repeat(700))
            val client = IrcClient(config, ft.factory(), clientScope())
            client.start()
            ft.feed(":srv CAP * LS :sasl=PLAIN")
            ft.feed(":srv CAP motd ACK :sasl")
            ft.feed("AUTHENTICATE +")
            ft.feed(":srv 903 motd :SASL authentication successful")
            ft.feed(":srv 001 motd :Welcome")
            runCurrent()
            assertTrue(client.state.value is IrcClientState.Ready)

            ft.feed(":srv 901 motd :You are now logged out")
            runCurrent()
            assertEquals("AUTHENTICATE PLAIN", ft.sent.last())
            var attemptedChunks = 0
            ft.beforeSend = { if (++attemptedChunks == 2) throw IOException("continuation write failed") }
            val before = ft.sent.size
            ft.feed("AUTHENTICATE +")
            runCurrent()

            assertEquals(2, attemptedChunks)
            val line = ft.sent.drop(before).single()
            assertEquals(400, line.substringAfter("AUTHENTICATE ").length)
            assertTrue(ft.closed)
            assertEquals(IrcClientState.Disconnected, client.state.value)
        }

    private suspend fun TestScope.registerFallback(
        ft: FakeTransport,
        nick: String = "motd",
    ): IrcClient {
        val client = IrcClient(config().copy(nick = nick), ft.factory(), clientScope())
        client.start()
        ft.feed(":srv CAP * LS :")
        ft.feed(":srv 433 * $nick :Nickname in use")
        ft.feed(":srv 001 ${nick}_ :Welcome")
        ft.feed(":srv 005 ${nick}_ MONITOR=1 :supported")
        runCurrent()
        assertEquals(nick, (client.state.value as IrcClientState.Ready).preferredNickToRegain)
        client.send(IrcMessage.parse("MONITOR + $nick"))
        return client
    }

    private suspend fun TestScope.offlineOpportunity(
        client: IrcClient,
        ft: FakeTransport,
        line: String = ":srv 731 motd_ :motd",
    ): Long {
        val offline = async(UnconfinedTestDispatcher(testScheduler)) { client.broadcastEvents.filterIsInstance<IrcEvent.MonitorOffline>().first() }
        ft.feed(line)
        return offline.await().regainOpportunity
    }

    @Test
    fun `assigned nick and failed registration retry never arm regain`() =
        runTest {
            for (failedRetry in listOf(false, true)) {
                val ft = FakeTransport()
                val client = IrcClient(config(), ft.factory(), clientScope())
                client.start()
                ft.feed(":srv CAP * LS :")
                runCurrent()
                if (failedRetry) {
                    ft.sendFailure = IOException("registration write failed")
                    ft.feed(":srv 433 * motd :Unavailable")
                    runCurrent()
                    ft.sendFailure = null
                }
                ft.feed(":srv 001 motd_ :Welcome")
                ft.feed(":srv 005 motd_ MONITOR=1 :supported")
                runCurrent()
                assertNull((client.state.value as IrcClientState.Ready).preferredNickToRegain)
                assertEquals(0L, offlineOpportunity(client, ft))
                client.stop()
            }
        }

    @Test
    fun `live offline cycle allows one pending nick write and only a matching failure releases it`() =
        runTest {
            val ft = FakeTransport()
            val client = registerFallback(ft, "mot[d")

            suspend fun offline() = offlineOpportunity(client, ft, ":srv 731 * :MOT{D")

            suspend fun attempt(token: Long) = client.tryRegainPreferredNick("mot[d", token) { true }
            assertEquals(0L, offlineOpportunity(client, ft, ":srv 731 bystander :MOT{D"))
            val first = offline()
            assertTrue(first > 0)
            assertEquals(first, offline())
            assertFalse(client.tryRegainPreferredNick("mot[d", first) { false })
            assertFalse(client.tryRegainPreferredNick("changed", first) { true })
            assertTrue(attempt(first))
            assertFalse(attempt(first))
            assertFalse(attempt(offline()))
            ft.feed(":srv 433 mot[d_ unrelated :Busy")
            ft.feed(":srv FAIL NICK UNAVAILABLE unrelated :Busy")
            ft.feed(":srv 730 mot[d_ :MOT{D!u@h")
            assertFalse(attempt(offline()))
            ft.feed(":srv 438 mot[d_ MOT{D :Too fast")
            assertFalse(attempt(offline()))
            ft.feed(":srv 730 * :MOT{D!u@h")
            val second = offline()
            assertTrue(second > first)
            assertFalse(attempt(first))
            assertTrue(attempt(second))
            ft.feed(":srv FAIL NICK UNAVAILABLE mot[d :Busy")
            assertFalse(attempt(offline()))
            ft.feed(":srv 730 mot[d_ :MOT{D!u@h")
            assertTrue(attempt(offline()))
            ft.feed(":MOT{D_!u@h NICK MOT{D")
            runCurrent()
            val ready = client.state.value as IrcClientState.Ready
            assertEquals("MOT{D", ready.nick)
            assertNull(ready.preferredNickToRegain)
            assertEquals(4, ft.sent.count { it == "NICK mot[d" })
        }

    @Test
    fun `manual raw nick disarms before acknowledgement and 005 never rearms`() =
        runTest {
            val ft = FakeTransport()
            val client = registerFallback(ft)
            val token = offlineOpportunity(client, ft)
            ft.beforeSend = { if (it == "@label=manual NICK chosen") assertNull((client.state.value as IrcClientState.Ready).preferredNickToRegain) }
            assertTrue(client.sendIfConnected(IrcMessage.parse("@label=manual nIcK chosen")))
            ft.feed(":srv 005 motd_ CASEMAPPING=ascii MONITOR=2 :supported")
            assertFalse(client.tryRegainPreferredNick("motd", token) { true })
            assertEquals(0L, offlineOpportunity(client, ft))
            assertEquals("motd_", (client.state.value as IrcClientState.Ready).nick)
            assertNull((client.state.value as IrcClientState.Ready).preferredNickToRegain)
            assertEquals(1, ft.sent.count { it == "NICK motd" })
            assertTrue(ft.sent.contains("@label=manual NICK chosen"))
        }

    @Test
    fun `replay and stale offline reports cannot authorize nick writes`() =
        runTest {
            val ft = FakeTransport()
            val client = registerFallback(ft)
            val stale = offlineOpportunity(client, ft)
            ft.feed(":srv 730 motd_ :motd!u@h")
            ft.feed(":srv BATCH +history chathistory motd")
            ft.feed("@batch=history :srv 731 motd_ :motd")
            ft.feed(":srv BATCH -history")
            assertEquals(0L, offlineOpportunity(client, ft, "@batch=unknown :srv 731 motd_ :motd"))
            assertEquals(0L, offlineOpportunity(client, ft, "@draft/chathistory-context :srv 731 motd_ :motd"))
            assertFalse(client.tryRegainPreferredNick("motd", stale) { true })
            val fresh = offlineOpportunity(client, ft)
            ft.feed(":srv BATCH +history znc.in/playback motd")
            ft.feed("@batch=history :srv 730 motd_ :motd!u@h")
            ft.feed("@batch=history :motd_!u@h NICK chosen")
            ft.feed(":srv BATCH -history")
            runCurrent()
            assertTrue(client.tryRegainPreferredNick("motd", fresh) { true })
            client.stop()
            assertFalse(client.tryRegainPreferredNick("motd", fresh) { true })
        }

    @Test
    fun `new watch and limit rejection invalidate queued offline opportunity without resetting a consumed one`() =
        runTest {
            val ft = FakeTransport()
            val client = registerFallback(ft)

            suspend fun attempt(token: Long) = client.tryRegainPreferredNick("motd", token) { true }
            val beforeWatch = offlineOpportunity(client, ft)
            client.send(IrcMessage.parse("MONITOR - MOTD"))
            assertEquals(0L, offlineOpportunity(client, ft))
            client.send(IrcMessage.parse("MONITOR C"))
            assertEquals(0L, offlineOpportunity(client, ft))
            client.send(IrcMessage.parse("MONITOR + other,MOTD"))
            assertFalse(attempt(beforeWatch))
            val rejected = offlineOpportunity(client, ft)
            ft.feed(":srv 734 motd_ 1 MOTD :Monitor list full")
            runCurrent()
            assertFalse(attempt(rejected))
            assertEquals(0L, offlineOpportunity(client, ft))
            client.send(IrcMessage.parse("MONITOR + MOTD"))
            val current = offlineOpportunity(client, ft)
            client.send(IrcMessage.parse("MONITOR + other"))
            assertTrue(attempt(current))
            ft.feed(":srv 433 motd_ motd :Busy")
            client.send(IrcMessage.parse("MONITOR C"))
            client.send(IrcMessage.parse("MONITOR + motd"))
            assertFalse(attempt(offlineOpportunity(client, ft)))
        }

    @Test
    fun `queued preferred rejection applies only to the watch that received it`() =
        runTest {
            val ft = FakeTransport()
            val client = registerFallback(ft)
            val replies = mutableListOf<IrcEvent.MonitorLimitExceeded>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                client.broadcastEvents.filterIsInstance<IrcEvent.MonitorLimitExceeded>().toList(replies)
            }
            repeat(2) { ft.feed(":srv 734 * 1 motd,friend :Full") }
            runCurrent()
            val (rejection, duplicate) = replies
            assertEquals(-rejection.regainWatchRevision, duplicate.regainWatchRevision)
            assertFalse(client.isCurrentRegainWatch(duplicate))
            client.send(IrcMessage.parse("NICK chosen"))
            assertNull((client.state.value as IrcClientState.Ready).preferredNickToRegain)
            client.send(IrcMessage.parse("MONITOR + unrelated"))
            assertTrue(client.isCurrentRegainWatch(rejection))
            client.send(IrcMessage.parse("MONITOR - motd"))
            client.send(IrcMessage.parse("MONITOR + MOTD"))
            assertFalse(client.isCurrentRegainWatch(rejection))
            assertFalse(client.isCurrentRegainWatch(duplicate))
        }

    @Test
    fun `only live self addressed monitor limit replies confirm rejections`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            val limits = mutableListOf<IrcEvent.MonitorLimitExceeded>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                client.broadcastEvents.filterIsInstance<IrcEvent.MonitorLimitExceeded>().toList(limits)
            }
            ft.feed(":srv 734 other 1 peer :Full")
            ft.feed(":peer!u@h 734 motd 1 peer :Full")
            ft.feed("@draft/chathistory-context :srv 734 motd 1 peer :Full")
            ft.feed("@batch=missing :srv 734 motd 1 peer :Full")
            ft.feed(":srv BATCH +old example.net/replay")
            ft.feed("@batch=old :srv 734 motd 1 peer :Full")
            ft.feed(":srv BATCH -old")
            ft.feed(":srv 734 MOTD 1 peer :Full")
            ft.feed(":srv 734 * 1 peer :Full")
            runCurrent()
            assertEquals(listOf(false, false, false, false, false, true, true), limits.map { it.confirmedForSelf })
        }

    @Test
    fun `loss and readvertisement of MONITOR invalidate old opportunity without disarming`() =
        runTest {
            val ft = FakeTransport()
            val client = registerFallback(ft)
            val old = offlineOpportunity(client, ft)
            ft.feed(":srv 005 bystander -MONITOR :Misdirected")
            ft.feed("@batch=old :srv 005 motd_ -MONITOR :Replay")
            ft.feed(":intruder!u@h 005 * -MONITOR :Not a server")
            assertEquals(old, offlineOpportunity(client, ft))
            ft.feed(":srv 005 motd_ -MONITOR :removed")
            assertEquals(0L, offlineOpportunity(client, ft))
            ft.feed(":srv 005 motd_ MONITOR=invalid :unsupported")
            assertEquals(0L, offlineOpportunity(client, ft))
            ft.feed(":srv 005 motd_ MONITOR=1 :restored")
            runCurrent()
            assertFalse(client.tryRegainPreferredNick("motd", old) { true })
            assertEquals(0L, offlineOpportunity(client, ft))
            client.send(IrcMessage.parse("MONITOR + motd"))
            assertTrue(client.tryRegainPreferredNick("motd", offlineOpportunity(client, ft)) { true })
        }

    @Test
    fun `restarted socket ignores tokens issued before disconnect`() =
        runTest {
            var ft = FakeTransport()
            val client = IrcClient(config(), TransportFactory { _, _, _, _, _ -> ft }, clientScope())

            suspend fun fallback(): Long {
                client.start()
                ft.feed(":srv 433 * motd :Unavailable")
                ft.feed(":srv CAP * LS :")
                ft.feed(":srv 001 motd_ :Welcome")
                ft.feed(":srv 005 motd_ MONITOR=1 :supported")
                runCurrent()
                client.send(IrcMessage.parse("MONITOR + motd"))
                return offlineOpportunity(client, ft)
            }
            val stale = fallback()
            client.stop()
            ft = FakeTransport()
            val fresh = fallback()
            assertFalse(client.tryRegainPreferredNick("motd", stale) { true })
            assertTrue(client.tryRegainPreferredNick("motd", fresh) { true })
        }

    @Test
    fun `uncertain nick write disarms even after another online cycle`() =
        runTest {
            val ft = FakeTransport()
            val client = registerFallback(ft)
            val token = offlineOpportunity(client, ft)
            ft.sendFailure = IOException("lost acknowledgement")
            assertFalse(client.tryRegainPreferredNick("motd", token) { true })
            ft.sendFailure = null
            ft.feed(":srv 730 motd_ :motd!u@h")
            assertEquals(0L, offlineOpportunity(client, ft))
            assertNull((client.state.value as IrcClientState.Ready).preferredNickToRegain)
            assertEquals(2, ft.sent.count { it == "NICK motd" })
        }

    @Test
    fun `live self nick change updates Ready and runs one recovery sequence`() =
        runTest {
            val ft = FakeTransport()
            val client =
                IrcClient(
                    config().copy(
                        nickServPassword = "nick-secret",
                        nickServRecoveryCommands = listOf("REGAIN"),
                    ),
                    ft.factory(),
                    clientScope(),
                )
            client.start()
            runCurrent()
            ft.feed(":srv CAP * LS :$fullLs")
            runCurrent()
            ft.feed(":srv CAP motd ACK :$fullLs")
            runCurrent()
            ft.feed(":srv 001 motd :Welcome")
            runCurrent()

            ft.feed(":motd!u@h NICK motd-away")
            runCurrent()

            assertEquals("motd-away", (client.state.value as IrcClientState.Ready).nick)
            assertEquals(
                listOf(
                    "PRIVMSG NickServ :REGAIN motd nick-secret",
                    "NICK motd",
                ),
                ft.sent.takeLast(2),
            )

            ft.feed(":motd-away!u@h NICK motd")
            runCurrent()
            assertEquals("motd", (client.state.value as IrcClientState.Ready).nick)

            val recoveryWrites = ft.sent.count { it.contains("REGAIN") }
            ft.feed(":motd!u@h NICK motd-away-again")
            runCurrent()
            assertEquals("motd-away-again", (client.state.value as IrcClientState.Ready).nick)
            assertEquals(recoveryWrites, ft.sent.count { it.contains("REGAIN") })
        }

    @Test
    fun `shared recovery guard suppresses recovery on automatic reconnect`() =
        runTest {
            val guard = NickRecoveryGuard()
            val cfg =
                config().copy(
                    nickServPassword = "nick-secret",
                    nickServRecoveryCommands = listOf("REGAIN"),
                )
            val firstTransport = FakeTransport()
            val first = IrcClient(cfg, firstTransport.factory(), clientScope(), nickRecoveryGuard = guard)
            first.start()
            runCurrent()
            firstTransport.feed(":srv CAP * LS :$fullLs")
            runCurrent()
            firstTransport.feed(":srv CAP motd ACK :$fullLs")
            runCurrent()
            firstTransport.feed(":srv 001 motd :Welcome")
            firstTransport.feed(":motd!u@h NICK motd-away")
            runCurrent()
            assertTrue(firstTransport.sent.any { it.contains("REGAIN") })
            first.stop()

            val secondTransport = FakeTransport()
            val second = IrcClient(cfg, secondTransport.factory(), clientScope(), nickRecoveryGuard = guard)
            second.start()
            runCurrent()
            secondTransport.feed(":srv 433 * motd :Nickname is already in use")
            secondTransport.feed(":srv CAP * LS :$fullLs")
            runCurrent()
            secondTransport.feed(":srv CAP motd_ ACK :$fullLs")
            runCurrent()
            secondTransport.feed(":srv 001 motd_ :Welcome")
            runCurrent()

            assertTrue(second.state.value is IrcClientState.Ready)
            assertEquals("motd_", (second.state.value as IrcClientState.Ready).nick)
            assertNull((second.state.value as IrcClientState.Ready).preferredNickToRegain)
            assertEquals(1, secondTransport.sent.count { it == "NICK motd" })
            assertTrue(secondTransport.sent.none { it.contains("REGAIN") })
        }

    @Test
    fun `SASL 904 is fatal Failed`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(SaslMechanism.PLAIN, "bob", "wrong"), ft.factory(), clientScope())
            client.start()
            val critical =
                clientScope().async {
                    buildList { for (event in client.criticalEvents) add(event) }
                }
            runCurrent()
            ft.feed(":srv CAP * LS :$fullLs")
            runCurrent()
            ft.feed(":srv CAP motd ACK :$fullLs")
            runCurrent()
            ft.feed("AUTHENTICATE +")
            runCurrent()
            ft.feed(":srv 904 motd :SASL authentication failed")
            runCurrent()

            val state = client.state.value
            assertTrue(state is IrcClientState.Failed)
            state as IrcClientState.Failed
            assertTrue(state.fatal)
            client.awaitTermination()
            assertEquals(1, critical.await().count { it is IrcEvent.Disconnected })
        }

    @Test
    fun `SASL required but cap absent is fatal`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(SaslMechanism.PLAIN, "bob", "pw"), ft.factory(), clientScope())
            client.start()
            runCurrent()
            // LS without sasl.
            ft.feed(":srv CAP * LS :message-tags server-time batch")
            runCurrent()
            ft.feed(":srv CAP motd ACK :message-tags server-time batch")
            runCurrent()

            val state = client.state.value
            assertTrue(state is IrcClientState.Failed)
            assertTrue((state as IrcClientState.Failed).fatal)
        }

    @Test
    fun `BOUNCER BIND ignores post-bind CAP changes while waiting for welcome`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(bouncerNetId = "42"), ft.factory(), clientScope())
            client.start()
            runCurrent()
            ft.feed(":srv CAP * LS :$fullLs")
            runCurrent()
            ft.feed(":srv CAP motd ACK :$fullLs")
            runCurrent()

            val bindIdx = ft.sent.indexOfFirst { it == "BOUNCER BIND 42" }
            val firstCapEndIdx = ft.sent.indexOfFirst { it == "CAP END" }
            val ackReqIdx = ft.sent.indexOfLast { it.startsWith("CAP REQ") }
            assertTrue("BIND present", bindIdx >= 0)
            assertTrue("BIND after REQ", bindIdx > ackReqIdx)
            assertTrue("initial CAP END after BIND", firstCapEndIdx > bindIdx)

            ft.feed(":srv CAP motd DEL :extended-monitor")
            runCurrent()
            ft.feed(":srv CAP motd DEL :draft/extended-monitor")
            runCurrent()

            val capEndCount = ft.sent.count { it == "CAP END" }
            assertEquals("CAP END must not repeat after post-bind capability mutation", 1, capEndCount)
        }

    @Test
    fun `labeled PRIVMSG echo correlates`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)

            val label = "motd-exact-label"
            assertTrue(client.sendMessage("#chan", "hello", null, label))
            runCurrent()
            val sent = ft.sent.last()
            assertTrue(sent.contains("label=$label"))
            assertTrue(sent.contains("PRIVMSG #chan"))
            assertTrue(sent.endsWith("hello"))

            // Echo carrying the label flows through as a self ChatMessage.
            val collected = mutableListOf<IrcEvent>()
            val job = launch { client.broadcastEvents.toList(collected) }
            runCurrent() // ensure the subscriber is registered before the emit
            ft.feed("@label=$label;msgid=abc :motd!u@h PRIVMSG #chan :hello")
            runCurrent()
            job.cancel()

            val chat = collected.filterIsInstance<IrcEvent.ChatMessage>().first()
            assertEquals("hello", chat.text)
            assertTrue(chat.isSelf)
            assertEquals(label, chat.ctx.label)
            assertEquals("abc", chat.ctx.msgid)
        }

    @Test
    fun clientTagsRespectNegotiationAndClientTagDeny() =
        runTest {
            val body = "[voice 0:01 audio/ogg] https://files.example/voice.ogg"
            val marker = mapOf("+trevarj.github.io/audio" to "1")
            val label = "motd-audio"

            val allowedTransport = FakeTransport()
            val allowed = registered(allowedTransport)
            assertTrue(allowed.sendMessage("#chan", body, null, label, clientTags = marker))

            val deniedTransport = FakeTransport()
            val denied = registered(deniedTransport)
            deniedTransport.feed(":srv 005 motd CLIENTTAGDENY=trevarj.github.io/audio :are supported")
            runCurrent()
            assertTrue(denied.sendMessage("#chan", body, null, label, clientTags = marker))

            val noTagsTransport = FakeTransport()
            val noTags = registeredWithCaps(noTagsTransport, fullLs.replace("message-tags ", ""))
            assertTrue(noTags.sendMessage("#chan", body, null, label, clientTags = marker))
            runCurrent()

            val messages =
                listOf(allowedTransport, deniedTransport, noTagsTransport).map { transport ->
                    IrcMessage.parse(transport.sent.last { it.contains("PRIVMSG #chan") })
                }
            assertEquals("1", messages[0].tags["+trevarj.github.io/audio"])
            assertFalse("+trevarj.github.io/audio" in messages[1].tags)
            assertFalse("+trevarj.github.io/audio" in messages[2].tags)
            assertEquals(List(3) { label }, messages.map { it.tags["label"] })
            assertEquals(List(3) { listOf("#chan", body) }, messages.map(IrcMessage::params))
        }

    @Test
    fun guardedMultilineClaimsOnceBeforeOpeningTheBatch() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, multilineLs)
            val before = ft.sent.size
            assertFalse(client.sendGuardedMessage("#chan", "alpha\nbeta", "motd-cancel", forceLegacy = false) { false })
            assertEquals(before, ft.sent.size)
            var claims = 0
            val written =
                client.sendGuardedMessage("#chan", "alpha\nbeta", "motd-multi", forceLegacy = false) {
                    claims++
                    ft.sent.size == before
                }
            assertTrue(written)
            assertEquals(1, claims)
            assertEquals("@label=motd-multi BATCH +motd-multi draft/multiline #chan", ft.sent[before])
            assertEquals("BATCH -motd-multi", ft.sent.last())
        }

    @Test
    fun `labeled multiline send opens one client batch with blank lines preserved`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, multilineLs)

            assertTrue(client.sendMessage("#chan", "alpha\n\nbeta", null, "motd-multi"))
            runCurrent()

            assertEquals(
                listOf(
                    "@label=motd-multi BATCH +motd-multi draft/multiline #chan",
                    "@batch=motd-multi PRIVMSG #chan alpha",
                    "@batch=motd-multi PRIVMSG #chan :",
                    "@batch=motd-multi PRIVMSG #chan beta",
                    "BATCH -motd-multi",
                ),
                ft.sent.takeLast(5),
            )
        }

    @Test
    fun `CAP NEW replaces enabled multiline limits before the next send`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, multilineLs)
            assertTrue(client.sendMessage("#chan", "alpha\nbeta", null, "before"))
            assertEquals("BATCH -before", ft.sent.last())
            val before = ft.sent.toList()

            ft.feed(":srv CAP motd NEW :draft/multiline=max-bytes=8,max-lines=2")
            runCurrent()

            assertFalse(client.sendMessage("#chan", "alpha\nbeta", null, "too-many-bytes"))
            assertFalse(client.sendMessage("#chan", "a\nb\nc", null, "too-many-lines"))
            assertEquals(before, ft.sent)
            assertTrue(client.sendMessage("#chan", "a\nb", null, "fits"))
            assertEquals("BATCH -fits", ft.sent.last())
        }

    @Test
    fun `live CLIENTTAGDENY blocks typing without consuming throttle`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            ft.feed(":srv 005 motd CLIENTTAGDENY=typing :are supported")
            runCurrent()
            client.sendTyping("#chan", "active")
            assertFalse(ft.sent.any { "TAGMSG" in it })

            ft.feed(":srv 005 motd CLIENTTAGDENY=*,-typing :are supported")
            runCurrent()
            client.sendTyping("#chan", "active")
            client.sendTyping("#chan", "active")
            assertEquals(listOf("@+typing=active TAGMSG #chan"), ft.sent.filter { "TAGMSG" in it })
        }

    @Test
    fun `minimal multiline capabilities send an unlabeled batch`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(), ft.factory(), clientScope())
            client.start()
            runCurrent()

            ft.feed(":srv CAP * LS :batch draft/multiline=max-bytes=4096")
            runCurrent()
            val requested = ft.sent.single { it.startsWith("CAP REQ :") }
            assertEquals(
                setOf("batch", "draft/multiline"),
                requested.substringAfter("CAP REQ :").split(' ').toSet(),
            )

            ft.feed(":srv CAP motd ACK :batch draft/multiline=max-bytes=4096")
            ft.feed(":srv 001 motd :Welcome")
            ft.feed(":srv 005 motd CHATHISTORY=100 :are supported")
            runCurrent()

            assertTrue(client.canSendMultilineMessage("alpha\nbeta"))
            assertTrue(client.sendMessage("#chan", "alpha\nbeta", null, "motd-minimal"))
            runCurrent()

            val sent = ft.sent.takeLast(4).map(IrcMessage::parse)
            val ref = sent[0].params.first().removePrefix("+")
            assertEquals(emptyMap<String, String>(), sent[0].tags)
            assertEquals("BATCH", sent[0].command)
            assertEquals(listOf("draft/multiline", "#chan"), sent[0].params.drop(1))
            assertEquals(mapOf("batch" to ref), sent[1].tags)
            assertEquals(listOf("#chan", "alpha"), sent[1].params)
            assertEquals(mapOf("batch" to ref), sent[2].tags)
            assertEquals(listOf("#chan", "beta"), sent[2].params)
            assertEquals("BATCH", sent[3].command)
            assertEquals(listOf("-$ref"), sent[3].params)
        }

    @Test
    fun `long logical line uses multiline concat fragments`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, multilineLs)
            val body = "x".repeat(410)

            assertTrue(client.sendMessage("#chan", body, null, "motd-long"))
            runCurrent()

            val sent = ft.sent.takeLast(4)
            assertEquals("@label=motd-long BATCH +motd-long draft/multiline #chan", sent[0])
            assertEquals("@batch=motd-long PRIVMSG #chan ${"x".repeat(400)}", sent[1])
            assertEquals("@batch=motd-long;draft/multiline-concat PRIVMSG #chan ${"x".repeat(10)}", sent[2])
            assertEquals("BATCH -motd-long", sent[3])
        }

    @Test
    fun `incoming multiline batch maps to one logical chat message`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, multilineLs)
            val collected = mutableListOf<IrcEvent>()
            val job = launch { client.broadcastEvents.toList(collected) }
            runCurrent()

            ft.feed("@label=motd-multi;msgid=abc;+reply=parent BATCH +srv1 draft/multiline #chan")
            ft.feed("@batch=srv1;msgid=fragment :alice!u@h PRIVMSG #chan al")
            ft.feed("@batch=srv1;draft/multiline-concat :alice!u@h PRIVMSG #chan pha")
            ft.feed("@batch=srv1 :alice!u@h PRIVMSG #chan :")
            ft.feed("@batch=srv1 :alice!u@h PRIVMSG #chan beta")
            ft.feed("BATCH -srv1")
            ft.feed("@msgid=opener :bob!u@h BATCH +srv2 draft/multiline #chan")
            ft.feed("@batch=srv2 PRIVMSG #chan first")
            ft.feed("@batch=srv2 PRIVMSG #chan second")
            ft.feed("BATCH -srv2")
            runCurrent()
            job.cancel()

            val (chat, inherited) = collected.filterIsInstance<IrcEvent.ChatMessage>().also { assertEquals(2, it.size) }
            assertEquals("alpha\n\nbeta", chat.text)
            assertEquals("abc", chat.ctx.msgid)
            assertEquals("motd-multi", chat.ctx.label)
            assertEquals("parent", chat.replyToMsgid)
            assertEquals("alice", chat.source.nick)
            assertEquals("bob", inherited.source.nick)
            assertEquals("opener", inherited.ctx.msgid)
            assertEquals("first\nsecond", inherited.text)
        }

    @Test
    fun `incoming multiline completed inside a response precedes later direct chat`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, multilineLs)
            val chat = mutableListOf<IrcEvent.ChatMessage>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                client.broadcastEvents.filterIsInstance<IrcEvent.ChatMessage>().toList(chat)
            }

            ft.feed("@label=chat-order BATCH +response labeled-response")
            ft.feed("@batch=response;msgid=multiline BATCH +multi draft/multiline #chan")
            ft.feed("@batch=multi :alice!u@h PRIVMSG #chan first")
            ft.feed("@batch=multi :alice!u@h PRIVMSG #chan second")
            ft.feed("@batch=response BATCH -multi")
            ft.feed("@batch=response;msgid=direct :alice!u@h PRIVMSG #chan later")
            runCurrent()

            assertEquals(listOf("first\nsecond", "later"), chat.map { it.text })
            assertEquals(listOf("multiline", "direct"), chat.map { it.ctx.msgid })
            assertEquals(listOf("chat-order", "chat-order"), chat.map { it.ctx.label })
            ft.feed("BATCH -response")
            runCurrent()
            assertEquals(2, chat.size)
        }

    @Test
    fun `incoming multiline keeps mixed sources and disagreeing opener components separate`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, multilineLs)
            val chat = mutableListOf<IrcEvent.ChatMessage>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                client.broadcastEvents.filterIsInstance<IrcEvent.ChatMessage>().toList(chat)
            }

            ft.feed("BATCH +mixed draft/multiline #chan")
            ft.feed("@batch=mixed :alice!u@h PRIVMSG #chan one")
            ft.feed("@batch=mixed;draft/multiline-concat :bob!u@h PRIVMSG #chan two")
            ft.feed("BATCH -mixed")
            ft.feed(":alice!u@other BATCH +mismatch draft/multiline #chan")
            ft.feed("@batch=mismatch :alice!u@h PRIVMSG #chan three")
            ft.feed("@batch=mismatch :alice!u@h PRIVMSG #chan four")
            ft.feed("BATCH -mismatch")
            runCurrent()

            assertEquals(listOf("alice", "bob", "alice", "alice"), chat.map { it.source.nick })
            assertEquals(listOf("one", "two", "three", "four"), chat.map { it.text })
        }

    @Test
    fun `multiline rejection is exposed as a typed event`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, multilineLs)
            val collected = mutableListOf<IrcEvent>()
            val job = launch { client.broadcastEvents.toList(collected) }
            runCurrent()

            ft.feed("@label=motd-multi FAIL BATCH MULTILINE_MAX_LINES :too many lines")
            runCurrent()
            job.cancel()

            val rejection = collected.filterIsInstance<IrcEvent.MultilineRejected>().single()
            assertEquals("motd-multi", rejection.label)
            assertEquals("MULTILINE_MAX_LINES", rejection.code)
        }

    @Test
    fun `reply and reaction sends use the ratified reply tag`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)

            client.sendMessage("#chan", "child", "parent-1", "motd-reply")
            runCurrent()
            assertTrue(ft.sent.last().startsWith("@+reply=parent-1;label="))

            client.sendReact("#chan", "parent-1", "👍")
            runCurrent()
            assertEquals("@+draft/react=👍;+reply=parent-1 TAGMSG #chan", ft.sent.last())
        }

    @Test
    fun `reaction sends select allowed reply tag and respect tag policy changes`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)

            ft.feed(":srv 005 motd CLIENTTAGDENY=*,-draft/react,-draft/reply :are supported")
            runCurrent()
            client.sendReact("#chan", "parent-1", "👍")
            runCurrent()
            assertEquals("@+draft/react=👍;+draft/reply=parent-1 TAGMSG #chan", ft.sent.last())

            ft.feed(":srv 005 motd CLIENTTAGDENY=*,-draft/react,-draft/reply,-reply :are supported")
            runCurrent()
            client.sendReact("#chan", "parent-2", "👍")
            runCurrent()
            assertEquals("@+draft/react=👍;+reply=parent-2 TAGMSG #chan", ft.sent.last())

            for (policy in listOf("*,-draft/react", "*,-reply,-draft/reply")) {
                ft.feed(":srv 005 motd CLIENTTAGDENY=$policy :are supported")
                runCurrent()
                val before = ft.sent.toList()
                client.sendReact("#chan", "blocked", "👍")
                runCurrent()
                assertEquals(before, ft.sent)
            }

            ft.feed(":srv 005 motd CLIENTTAGDENY=*,-draft/react,-draft/reply :are supported")
            ft.feed(":srv CAP motd DEL :message-tags")
            runCurrent()
            val before = ft.sent.toList()
            client.sendReact("#chan", "blocked", "👍")
            runCurrent()
            assertEquals(before, ft.sent)
        }

    @Test
    fun `private messages attach only valid allowed channel context`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)

            client.sendMessage("alice", "help", null, "motd-context", channelContext = "#support")
            runCurrent()
            assertTrue(ft.sent.last().startsWith("@+channel-context=#support;label=motd-context"))

            client.sendMessage("#public", "no context", null, "motd-public", channelContext = "#support")
            runCurrent()
            assertFalse(ft.sent.last().contains("channel-context"))
        }

    @Test
    fun `chat labels reject values outside the wire-safe contract`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)

            val failure =
                runCatching {
                    client.sendMessage("#chan", "hello", null, "bad label")
                }

            assertTrue(failure.exceptionOrNull() is IllegalArgumentException)
            assertFalse(ft.sent.last().contains("PRIVMSG #chan"))
        }

    @Test
    fun `live mapper prefers ratified reply and retains legacy fallback`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val collected = mutableListOf<IrcEvent>()
            val job = launch { client.broadcastEvents.toList(collected) }
            runCurrent()

            ft.feed("@+reply=new;+draft/reply=old :alice!u@h PRIVMSG #chan :new reply")
            ft.feed("@+draft/reply=legacy :alice!u@h PRIVMSG #chan :legacy reply")
            runCurrent()
            job.cancel()

            assertEquals(
                listOf("new", "legacy"),
                collected.filterIsInstance<IrcEvent.ChatMessage>().map { it.replyToMsgid },
            )
        }

    @Test
    fun `unreact remains raw for the app-owned mutation store`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val collected = mutableListOf<IrcEvent>()
            val job = launch { client.broadcastEvents.toList(collected) }
            runCurrent()

            ft.feed("@+draft/unreact=👍;+reply=parent-1 :alice!u@h TAGMSG #chan")
            runCurrent()
            job.cancel()

            val raw = collected.filterIsInstance<IrcEvent.Raw>().single()
            assertEquals("👍", raw.message.tags["+draft/unreact"])
            assertEquals("parent-1", raw.message.tags["+reply"])
        }

    @Test
    fun `post-welcome CLIENTTAGDENY updates Ready state`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)

            ft.feed(":srv 005 motd CLIENTTAGDENY=*,-reply :are supported")
            runCurrent()

            val ready = client.state.value as IrcClientState.Ready
            assertEquals("*,-reply", ready.isupport["CLIENTTAGDENY"])
        }

    @Test
    fun `network icon is exposed in ready isupport`() =
        runTest {
            val client =
                registeredWithIsupport(
                    FakeTransport(),
                    "draft/ICON=https://example.org/icon-{size}.png",
                )

            assertEquals(
                "https://example.org/icon-{size}.png",
                (client.state.value as IrcClientState.Ready).isupport["draft/ICON"],
            )
        }

    @Test
    fun `target classification waits for CHANTYPES or end of registration burst`() =
        runTest {
            val explicitTransport = FakeTransport()
            val explicit = registered(explicitTransport)
            assertFalse(explicit.targetClassificationReady.value)

            explicitTransport.feed(":srv 005 motd CHANTYPES=+ :are supported")
            runCurrent()
            assertTrue(explicit.targetClassificationReady.value)

            val defaultTransport = FakeTransport()
            val defaults = registered(defaultTransport)
            assertFalse(defaults.targetClassificationReady.value)

            defaultTransport.feed(":srv 376 motd :End of motd")
            runCurrent()
            assertTrue(defaults.targetClassificationReady.value)
        }

    @Test
    fun `history availability defaults references and honors zero as unlimited`() =
        runTest {
            val defaultTransport = FakeTransport()
            val defaultClient = registeredWithIsupport(defaultTransport, "CHATHISTORY=25")
            assertEquals(
                HistoryAvailability.Ready(
                    setOf(HistoryReferenceType.TIMESTAMP, HistoryReferenceType.MSGID),
                    25,
                    supportsConcurrentRequests = true,
                ),
                defaultClient.historyAvailability,
            )

            val timestampTransport = FakeTransport()
            val timestampClient =
                registeredWithIsupport(
                    timestampTransport,
                    "CHATHISTORY=0 MSGREFTYPES=timestamp",
                )
            assertEquals(
                HistoryAvailability.Ready(
                    setOf(HistoryReferenceType.TIMESTAMP),
                    Int.MAX_VALUE,
                    supportsConcurrentRequests = true,
                ),
                timestampClient.historyAvailability,
            )
            assertEquals("timestamp", (timestampClient.state.value as IrcClientState.Ready).isupport["MSGREFTYPES"])

            val unlimitedRequest =
                clientScope().async {
                    timestampClient.chathistory(
                        ChatHistoryRequest(ChatHistoryRequest.Subcommand.LATEST, "#chan", limit = 250),
                    )
                }
            runCurrent()
            assertTrue(timestampTransport.sent.last { it.contains("CHATHISTORY") }.contains(" #chan * 250"))
            unlimitedRequest.cancelAndJoin()
        }

    @Test
    fun `history availability without labeled-response reports no concurrent request support`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, caps = fullLs.replace(" labeled-response", ""))
            val ready = client.historyAvailability as HistoryAvailability.Ready
            assertFalse(ready.supportsConcurrentRequests)
        }

    @Test
    fun `bouncer child without chathistory settles on unsupported once deferred caps land`() =
        runTest {
            // ZNC shape: the authcid carries the '/' that marks a bouncer child, and the server never
            // advertises draft/chathistory. Reporting NegotiatingOrOffline here never converged, so the
            // Ready-session history gate that waits on it stayed held for the life of the connection.
            val ft = FakeTransport()
            val caps = fullLs.replace(" draft/chathistory", "")
            var recipient = "unknown-nick"
            ft.beforeSend = { line ->
                when {
                    line.startsWith("NICK ") -> recipient = line.substringAfter(' ')
                    line == "CAP LS 302" -> ft.feed(":irc.znc.in CAP $recipient LS :$caps")
                    line.startsWith("CAP REQ ") -> ft.feed(":irc.znc.in CAP $recipient ACK :sasl batch message-tags server-time")
                }
            }
            val client =
                IrcClient(
                    config(sasl = SaslMechanism.PLAIN, saslUser = "motd/libera", saslPassword = "pw"),
                    ft.factory(),
                    clientScope(),
                )
            client.start()
            runCurrent()
            assertTrue("AUTHENTICATE PLAIN" in ft.sent)
            ft.feed("AUTHENTICATE +")
            runCurrent()
            ft.feed(":srv 903 motd :SASL authentication successful")
            runCurrent()
            ft.feed(":srv 001 motd :Welcome")
            runCurrent()

            assertTrue(client.state.value is IrcClientState.Ready)
            assertFalse(client.hasCap("draft/chathistory"))
            assertTrue(client.pendingFeatureCaps.value.none { it.startsWith("draft/chathistory") })
            assertEquals(HistoryAvailability.Unsupported, client.historyAvailability)
        }

    @Test
    fun `chathistory awaiting its deferred cap ack still reads as negotiating`() =
        runTest {
            // The window the old bouncer-child fallback actually existed for: the extension was
            // requested and no ACK/NAK has landed yet, so "unsupported" would be a premature verdict.
            val ft = FakeTransport()
            val client = registered(ft, caps = fullLs.replace(" draft/chathistory", ""))
            runCurrent()
            assertEquals(HistoryAvailability.Unsupported, client.historyAvailability)

            ft.feed(":srv CAP motd NEW :draft/chathistory")
            runCurrent()
            assertEquals(HistoryAvailability.NegotiatingOrOffline, client.historyAvailability)

            ft.feed(":srv CAP motd ACK :draft/chathistory")
            runCurrent()
            assertTrue(client.historyAvailability is HistoryAvailability.Ready)
        }

    @Test
    fun `labeled chathistory reassembles nested batch`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)

            val result =
                clientScope().async {
                    client.chathistory(
                        ChatHistoryRequest(ChatHistoryRequest.Subcommand.LATEST, "#chan", limit = 50),
                    )
                }
            runCurrent()

            val labeled = ft.sent.last { it.contains("CHATHISTORY") }
            val label = responseLabel(labeled)

            // Outer chathistory batch containing a nested batch and messages.
            ft.feed("@label=$label;draft/chathistory-end BATCH +hist chathistory #chan")
            ft.feed("@batch=hist BATCH +nested draft/foo")
            ft.feed("@batch=nested :a!u@h PRIVMSG #chan :nested-line")
            ft.feed("@batch=nested BATCH -nested")
            ft.feed("@batch=hist;+reply=parent-1 :b!u@h PRIVMSG #chan :outer-line")
            ft.feed("@batch=hist;+draft/react=👍;+reply=parent-1 :b!u@h TAGMSG #chan")
            ft.feed("@batch=hist;+draft/unreact=👍;+reply=parent-1 :b!u@h TAGMSG #chan")
            ft.feed("BATCH -hist")
            runCurrent()

            val res = result.await() as ChatHistoryResponse.Messages
            assertTrue(res.endOfHistory)
            val texts = res.events.filterIsInstance<IrcEvent.ChatMessage>().map { it.text }
            assertEquals(listOf("nested-line", "outer-line"), texts)
            assertEquals(
                "parent-1",
                res.events
                    .filterIsInstance<IrcEvent.ChatMessage>()
                    .last()
                    .replyToMsgid,
            )
            assertEquals(
                "parent-1",
                res.events
                    .filterIsInstance<IrcEvent.TagMessage>()
                    .single()
                    .reactTargetMsgid,
            )
            assertEquals(
                "👍",
                res.events
                    .filterIsInstance<IrcEvent.Raw>()
                    .single()
                    .message.tags["+draft/unreact"],
            )
        }

    @Test
    fun `labeled chathistory accepts a labeled-response wrapper`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)

            val result =
                clientScope().async {
                    client.chathistory(
                        ChatHistoryRequest(ChatHistoryRequest.Subcommand.LATEST, "#chan", limit = 50),
                    )
                }
            runCurrent()

            val label = responseLabel(ft.sent.last { it.contains("CHATHISTORY") })

            ft.feed("@label=$label BATCH +wrap labeled-response")
            ft.feed("@batch=wrap;draft/chathistory-end BATCH +hist chathistory #chan")
            ft.feed("@batch=hist :a!u@h PRIVMSG #chan :first")
            ft.feed("@batch=hist :b!u@h PRIVMSG #chan :second")
            ft.feed("@batch=wrap BATCH -hist")
            ft.feed("BATCH -wrap")
            runCurrent()

            val res = result.await() as ChatHistoryResponse.Messages
            assertTrue(res.endOfHistory)
            assertEquals(
                listOf("first", "second"),
                res.events.filterIsInstance<IrcEvent.ChatMessage>().map { it.text },
            )
        }

    @Test
    fun `labeled chathistory reconstructs nested multiline message`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, multilineLs)

            val result =
                clientScope().async {
                    client.chathistory(
                        ChatHistoryRequest(ChatHistoryRequest.Subcommand.LATEST, "#chan", limit = 50),
                    )
                }
            runCurrent()

            val label = responseLabel(ft.sent.last { it.contains("CHATHISTORY") })
            ft.feed("@label=$label BATCH +hist chathistory #chan")
            ft.feed(
                "@batch=hist;msgid=multi-1;time=2026-07-28T20:17:04.564Z " +
                    ":motd!u@h BATCH +multi draft/multiline #chan",
            )
            ft.feed("@batch=multi :motd!u@h PRIVMSG #chan :first line")
            ft.feed("@batch=multi :motd!u@h PRIVMSG #chan :second line")
            ft.feed("@batch=hist BATCH -multi")
            ft.feed("BATCH -hist")
            runCurrent()

            val response = result.await() as ChatHistoryResponse.Messages
            assertEquals(1, response.primaryMessageCount)
            assertEquals(ChatHistoryReference("multi-1", 1_785_269_824_564L), response.oldest)
            assertEquals(response.oldest, response.newest)

            val message = response.events.single() as IrcEvent.ChatMessage
            assertEquals("first line\nsecond line", message.text)
            assertEquals("multi-1", message.ctx.msgid)
            assertEquals(1_785_269_824_564L, message.ctx.serverTime)
            assertEquals(ServerTimeSource.TAG, message.ctx.serverTimeSource)
            assertTrue(message.isSelf)
        }

    @Test
    fun `labeled root close with open nested batch fails and clears aliases`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val request =
                clientScope().async {
                    runCatching {
                        client.chathistory(
                            ChatHistoryRequest(ChatHistoryRequest.Subcommand.LATEST, "#chan", limit = 50),
                        )
                    }.exceptionOrNull()
                }
            runCurrent()
            val label = responseLabel(ft.sent.last { it.contains("CHATHISTORY") })

            ft.feed("@label=$label BATCH +history chathistory #chan")
            ft.feed("@batch=history BATCH +nested draft/example")
            ft.feed("BATCH -history")
            runCurrent()
            assertTrue(request.await() is IrcProtocolException)

            val retry =
                clientScope().async {
                    client.chathistory(
                        ChatHistoryRequest(ChatHistoryRequest.Subcommand.LATEST, "#chan", limit = 50),
                    )
                }
            runCurrent()
            val retryLabel = responseLabel(ft.sent.last { it.contains("CHATHISTORY") })
            // Reusing the failed request's nested ref proves every alias was removed eagerly.
            ft.feed("@label=$retryLabel BATCH +nested chathistory #chan")
            ft.feed("BATCH -nested")
            runCurrent()

            assertTrue(retry.await() is ChatHistoryResponse.Messages)
        }

    @Test
    fun `concurrent labeled requests remain independently correlated`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)

            val first =
                clientScope().async {
                    client.sendLabeled(
                        io.github.trevarj.motd.irc.proto
                            .IrcMessage(command = "WHOIS", params = listOf("alice")),
                    )
                }
            val second =
                clientScope().async {
                    client.sendLabeled(
                        io.github.trevarj.motd.irc.proto
                            .IrcMessage(command = "WHOIS", params = listOf("bob")),
                    )
                }
            runCurrent()
            val firstLabel = responseLabel(ft.sent.first { it.contains("WHOIS alice") })
            val secondLabel = responseLabel(ft.sent.first { it.contains("WHOIS bob") })

            ft.feed("@label=$secondLabel :srv 318 motd bob :End of WHOIS")
            ft.feed("@label=$firstLabel :srv 318 motd alice :End of WHOIS")
            runCurrent()

            assertEquals("alice", first.await().single().params[1])
            assertEquals("bob", second.await().single().params[1])
        }

    @Test
    fun `unregistered labeled response batch keeps its label on mapped children`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val motdLine =
                clientScope().async {
                    client.broadcastEvents.first { event ->
                        event is IrcEvent.Raw && event.message.command == "372"
                    } as IrcEvent.Raw
                }
            val motdEnd =
                clientScope().async {
                    client.broadcastEvents.first { event ->
                        event is IrcEvent.Raw && event.message.command == "376"
                    } as IrcEvent.Raw
                }
            val away =
                clientScope().async {
                    client.broadcastEvents.first { it is IrcEvent.SelfAwayChanged } as IrcEvent.SelfAwayChanged
                }

            client.send(
                io.github.trevarj.motd.irc.proto.IrcMessage(
                    tags = mapOf("label" to "chat-command"),
                    command = "MOTD",
                ),
            )
            ft.feed("@label=chat-command BATCH +reply labeled-response")
            ft.feed("@batch=reply :srv 372 motd :- hello")
            ft.feed("@batch=reply :srv 376 motd :End of MOTD")
            ft.feed("@batch=reply :srv 306 motd :You have been marked as being away")
            ft.feed("BATCH -reply")
            runCurrent()

            assertEquals("chat-command", motdLine.await().message.tags["label"])
            assertEquals("chat-command", motdEnd.await().message.tags["label"])
            assertEquals("chat-command", away.await().ctx?.label)
            assertNull(away.await().ctx?.batchId)
        }

    @Test
    fun `unlabeled whois is serialized and consumed until terminal reply`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            val first = clientScope().async { client.whois("alice") }
            val second = clientScope().async { client.whois("bob") }
            runCurrent()
            assertEquals(1, ft.sent.count { it.startsWith("WHOIS ") })

            ft.feed(":srv 311 motd alice user host * :Alice")
            ft.feed(":srv 318 motd alice :End of WHOIS")
            runCurrent()
            assertEquals(listOf("311", "318"), first.await().map { it.command })
            assertTrue(ft.sent.last().startsWith("WHOIS bob"))

            ft.feed(":srv 311 motd bob user host * :Bob")
            ft.feed(":srv 318 motd bob :End of WHOIS")
            runCurrent()
            assertEquals("bob", second.await().first().params[1])
        }

    @Test
    fun `unlabeled manual whois owns replies when a same nick lookup overlaps`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            val replies = mutableListOf<IrcEvent.Raw>()
            clientScope().launch { client.broadcastEvents.filterIsInstance<IrcEvent.Raw>().toList(replies) }
            ft.beforeSend = { line ->
                if (line == "WHOIS alice") ft.feed(":srv 335 motd Alice :is a bot")
            }

            val manual = IrcMessage(command = "WHOIS", params = listOf("alice"))
            assertTrue(client.sendIfConnected(manual, unlabeledWhoisLabel = "manual-lookup"))
            runCurrent()
            assertEquals("manual-lookup", replies.single { it.message.command == "335" }.message.tags["label"])
            val overlap = runCatching { client.whois("ALICE") }.exceptionOrNull()
            assertEquals("BUSY", (overlap as? IrcCommandException)?.code)
            assertEquals(listOf("WHOIS alice"), ft.sent.filter { "WHOIS " in it })

            ft.feed(":srv 344 motd alice :is in United States")
            ft.feed(":srv 350 motd alice :connected via a gateway")
            ft.feed(":srv 799 motd alice :private WHOIS detail")
            ft.feed(":srv 799 motd bob :unrelated private reply")
            ft.feed(":srv 341 motd alice #room")
            ft.feed(":srv 303 motd :alice")
            ft.feed(":srv 318 motd alice :End of WHOIS")
            runCurrent()
            assertEquals("manual-lookup", replies.single { it.message.command == "318" }.message.tags["label"])
            assertEquals(
                listOf("335", "344", "350", "799", "318"),
                replies.filter { it.message.tags["label"] == "manual-lookup" }.map { it.message.command },
            )
            assertEquals(listOf("799", "341", "303"), replies.filter { "label" !in it.message.tags }.map { it.message.command })

            val lookup = clientScope().async { client.whois("ALICE") }
            runCurrent()
            assertFalse(client.sendIfConnected(manual, unlabeledWhoisLabel = "other-manual-lookup"))
            ft.feed(":srv 318 motd alice :End of WHOIS")
            runCurrent()
            assertEquals(listOf("318"), lookup.await().map { it.command })
            assertEquals(1, replies.count { it.message.command == "318" })
        }

    @Test
    fun `timed out unlabeled whois reserves its nick until the late terminal reply`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            val replies = mutableListOf<IrcEvent.Raw>()
            clientScope().launch { client.broadcastEvents.filterIsInstance<IrcEvent.Raw>().toList(replies) }
            val request = clientScope().async { runCatching { client.whois("slow") }.exceptionOrNull() }
            runCurrent()
            ft.feed(":srv 311 motd slow user host * :Old reply")
            advanceTimeBy(30_001)
            runCurrent()
            assertTrue(request.await() is IrcTimeoutException)

            val overlap = runCatching { client.whois("SLOW") }.exceptionOrNull()
            assertEquals("BUSY", (overlap as? IrcCommandException)?.code)
            ft.feed(":srv 335 motd slow :old bot flag")
            runCurrent()
            assertFalse(client.sendIfConnected(IrcMessage(command = "WHOIS", params = listOf("SLOW"))))
            assertEquals(listOf("WHOIS slow"), ft.sent.filter { "WHOIS " in it })
            ft.feed(":srv 318 motd slow :End of old WHOIS")
            runCurrent()
            assertFalse(replies.any { it.message.command in setOf("311", "335", "318") })

            val fresh = clientScope().async { client.whois("SLOW") }
            runCurrent()
            assertEquals(listOf("WHOIS slow", "WHOIS SLOW"), ft.sent.filter { "WHOIS " in it })
            ft.feed(":srv 318 motd slow :End of fresh WHOIS")
            runCurrent()
            assertEquals(listOf("318"), fresh.await().map { it.command })
        }

    @Test
    fun `unlabeled whois does not consume same target ISON reply`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            val whois = clientScope().async { client.whois("alice") }
            val ison =
                clientScope().async {
                    client.broadcastEvents.first { it is IrcEvent.Raw && it.message.command == "303" }
                }
            runCurrent()

            val reply = ":srv 303 motd :alice"
            ft.feed(reply)
            ft.feed(":srv 335 motd Alice :is a bot")
            ft.feed(":srv 318 motd alice :End of WHOIS")
            runCurrent()

            assertTrue(ison.isCompleted)
            assertEquals(IrcEvent.Raw(IrcMessage.parse(reply)), ison.await())
            assertEquals(listOf("335", "318"), whois.await().map { it.command })
        }

    @Test
    fun `unlabeled whois ends on error and timeout and reconnect clears unfinished replies`() =
        runTest {
            val ft = FakeTransport()
            val reconnected = FakeTransport()
            val caps = "message-tags server-time batch"
            val factory = TransportFactory { _, _, _, _, _ -> if (ft.connected) reconnected else ft }
            val client = registered(ft, caps = caps, factory = factory)
            val rejected = clientScope().async { runCatching { client.whois("missing") }.exceptionOrNull() }
            runCurrent()
            ft.feed(":srv 401 motd missing :No such nick")
            runCurrent()
            assertTrue(rejected.await() is IrcCommandException)

            val timedOut = clientScope().async { runCatching { client.whois("slow") }.exceptionOrNull() }
            runCurrent()
            advanceTimeBy(30_001)
            runCurrent()
            assertTrue(timedOut.await() is IrcTimeoutException)

            client.start()
            runCurrent()
            reconnected.feed(":srv CAP * LS :$caps")
            runCurrent()
            reconnected.feed(":srv CAP motd ACK :$caps")
            runCurrent()
            reconnected.feed(":srv 001 motd :Welcome")
            runCurrent()
            val fresh = clientScope().async { client.whois("slow") }
            runCurrent()
            assertEquals("WHOIS slow", reconnected.sent.last())
            reconnected.feed(":srv 318 motd slow :End of WHOIS")
            runCurrent()
            assertEquals(listOf("318"), fresh.await().map { it.command })
        }

    @Test
    fun `unlabeled whois fails when connection closes`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            val request = clientScope().async { runCatching { client.whois("alice") }.exceptionOrNull() }
            runCurrent()

            ft.eof()
            runCurrent()

            assertTrue(request.await() is IrcDisconnectedException)
        }

    @Test
    fun `cancelled labeled request unregisters before a late response`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val request =
                clientScope().async {
                    client.sendLabeled(
                        io.github.trevarj.motd.irc.proto
                            .IrcMessage(command = "WHOIS", params = listOf("alice")),
                    )
                }
            runCurrent()
            val label = responseLabel(ft.sent.last { it.contains("WHOIS alice") })
            request.cancelAndJoin()
            val late =
                clientScope().async {
                    client.broadcastEvents.first { event ->
                        event is IrcEvent.Raw && event.message.tags["label"] == label
                    }
                }

            ft.feed("@label=$label :srv 318 motd alice :late")
            runCurrent()

            assertTrue(late.await() is IrcEvent.Raw)
        }

    @Test
    fun `timed out labeled request unregisters before a late response`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val request =
                clientScope().async {
                    runCatching {
                        client.sendLabeled(
                            io.github.trevarj.motd.irc.proto
                                .IrcMessage(command = "WHOIS", params = listOf("alice")),
                        )
                    }.exceptionOrNull()
                }
            runCurrent()
            val label = responseLabel(ft.sent.last { it.contains("WHOIS alice") })
            advanceTimeBy(30_001L)
            runCurrent()
            assertTrue(request.await() is IrcTimeoutException)
            val late =
                clientScope().async {
                    client.broadcastEvents.first { event ->
                        event is IrcEvent.Raw && event.message.tags["label"] == label
                    }
                }

            ft.feed("@label=$label :srv 318 motd alice :late")
            runCurrent()

            assertTrue(late.await() is IrcEvent.Raw)
        }

    @Test
    fun `labeled write failure unregisters before a late response`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            ft.sendFailure = IOException("write failed")

            val error =
                runCatching {
                    client.sendLabeled(
                        io.github.trevarj.motd.irc.proto
                            .IrcMessage(command = "WHOIS", params = listOf("alice")),
                    )
                }.exceptionOrNull()
            val label = responseLabel(ft.sent.last { it.contains("WHOIS alice") })
            assertTrue(error is IOException)
            ft.sendFailure = null
            val late =
                clientScope().async {
                    client.broadcastEvents.first { event ->
                        event is IrcEvent.Raw && event.message.tags["label"] == label
                    }
                }

            ft.feed("@label=$label :srv 318 motd alice :late")
            runCurrent()

            assertTrue(late.await() is IrcEvent.Raw)
        }

    @Test
    fun `critical channel retains ordered burst through clean EOF`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val collected =
                clientScope().async {
                    buildList {
                        for (event in client.criticalEvents) add(event)
                    }
                }
            repeat(500) { index ->
                ft.feed(":alice!u@h PRIVMSG #chan :line-$index")
            }
            ft.eof()
            runCurrent()
            client.awaitTermination()

            val events = collected.await()
            assertEquals(
                (0 until 500).map { "line-$it" },
                events.filterIsInstance<IrcEvent.ChatMessage>().map { it.text },
            )
            assertTrue(events.last() is IrcEvent.Disconnected)
            assertEquals(1, events.count { it is IrcEvent.Disconnected })
        }

    @Test
    fun `socket read failure publishes one terminal event`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val critical =
                clientScope().async {
                    buildList { for (event in client.criticalEvents) add(event) }
                }

            ft.fail(IOException("read reset"))
            runCurrent()
            client.awaitTermination()

            val disconnects = critical.await().filterIsInstance<IrcEvent.Disconnected>()
            assertEquals(1, disconnects.size)
            assertEquals("read reset", disconnects.single().reason)
        }

    @Test
    fun `CAP NEW mid session requests and emits CapsChanged`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, caps = fullLs.replace(" draft/chathistory", ""))

            val collected = mutableListOf<IrcEvent>()
            val job = launch { client.broadcastEvents.toList(collected) }
            runCurrent() // ensure the subscriber is registered before emits

            ft.feed(":srv CAP motd NEW :draft/chathistory")
            runCurrent()
            // We should REQ the newly advertised cap.
            assertTrue(ft.sent.any { it.startsWith("CAP REQ") && it.contains("draft/chathistory") })
            assertTrue("draft/chathistory" in client.pendingFeatureCaps.value)

            ft.feed(":srv CAP motd ACK :draft/chathistory")
            runCurrent()
            assertTrue(client.hasCap("draft/chathistory"))
            assertTrue(client.pendingFeatureCaps.value.isEmpty())
            job.cancel()

            assertTrue(collected.any { it is IrcEvent.CapsChanged && it.added.contains("draft/chathistory") })
        }

    @Test
    fun `live SASL waits for a compatible CAP ACK and recovers after failure`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(SaslMechanism.PLAIN, "alice", "s3cret"), ft.factory(), clientScope())
            client.start()
            ft.feed(":srv CAP * LS :sasl=PLAIN")
            ft.feed(":srv CAP motd ACK :sasl")
            ft.feed("AUTHENTICATE +")
            ft.feed(":srv 903 motd :SASL authentication successful")
            ft.feed(":srv 001 motd :Welcome")
            runCurrent()
            assertTrue(client.state.value is IrcClientState.Ready)
            ft.sent.clear()

            ft.feed(":srv CAP motd DEL :sasl")
            ft.feed(":srv 901 motd motd!u@h :Logged out")
            ft.feed(":srv CAP motd NEW :sasl=FUTURE,EXTERNAL")
            runCurrent()
            assertTrue(ft.sent.isEmpty())

            ft.feed(":srv CAP motd NEW :sasl=FUTURE,PLAIN")
            ft.feed(":srv CAP motd NEW :sasl=FUTURE,PLAIN")
            runCurrent()
            assertEquals(listOf("CAP REQ :sasl"), ft.sent)
            assertTrue("sasl" in client.pendingFeatureCaps.value)
            ft.feed(":srv CAP motd NAK :sasl")
            ft.feed(":srv CAP motd ACK :sasl")
            runCurrent()
            assertFalse(client.hasCap("sasl"))
            assertTrue(client.pendingFeatureCaps.value.isEmpty())
            assertEquals(listOf("CAP REQ :sasl"), ft.sent)

            ft.sent.clear()
            ft.feed(":srv CAP motd NEW :sasl=FUTURE,PLAIN")
            ft.feed(":srv CAP motd ACK :sasl")
            ft.feed(":srv CAP motd ACK :sasl")
            ft.feed(":srv CAP motd NEW :sasl=FUTURE,PLAIN")
            ft.feed(":other!u@h AUTHENTICATE +")
            ft.feed("AUTHENTICATE +")
            ft.feed("AUTHENTICATE +")
            ft.feed(":srv 904 motd :SASL authentication failed")
            ft.feed("AUTHENTICATE +")
            runCurrent()
            val payload = Base64.getEncoder().encodeToString("alice\u0000alice\u0000s3cret".toByteArray())
            assertEquals(listOf("CAP REQ :sasl", "AUTHENTICATE PLAIN", "AUTHENTICATE $payload"), ft.sent)
            assertEquals(setOf("sasl=FUTURE,PLAIN"), client.caps)
            assertTrue(client.state.value is IrcClientState.Ready)
            assertFalse(ft.closed)

            ft.sent.clear()
            ft.feed(":srv CAP motd DEL :sasl")
            ft.feed(":srv CAP motd NEW :sasl")
            ft.feed(":srv CAP motd ACK :sasl")
            ft.feed(":srv CAP motd DEL :sasl")
            ft.feed("AUTHENTICATE +")
            ft.feed(":srv CAP motd NEW :sasl")
            ft.feed(":srv CAP motd ACK :sasl")
            ft.feed(":srv 903 motd :Stale success from the previous exchange")
            ft.feed("AUTHENTICATE +")
            ft.feed(":srv 900 motd motd!u@h alice :Logged in")
            ft.feed(":srv 903 motd :SASL authentication successful")
            runCurrent()
            assertEquals(
                listOf("CAP REQ :sasl", "AUTHENTICATE PLAIN", "CAP REQ :sasl", "AUTHENTICATE PLAIN", "AUTHENTICATE $payload"),
                ft.sent,
            )
            assertTrue(client.state.value is IrcClientState.Ready)
        }

    @Test
    fun `live SASL retries once when CAP NEW restores a mechanism rejected by 908`() =
        runTest {
            for (failedFirst in listOf(false, true)) {
                val ft = FakeTransport()
                val client = IrcClient(config(SaslMechanism.PLAIN, "alice", "s3cret"), ft.factory(), clientScope())
                client.start()
                ft.feed(":srv CAP * LS :sasl=PLAIN")
                ft.feed(":srv CAP motd ACK :sasl")
                ft.feed("AUTHENTICATE +")
                ft.feed(":srv 903 motd :SASL authentication successful")
                ft.feed(":srv 001 motd :Welcome")
                ft.feed(":srv 901 motd motd!u@h :Logged out")
                runCurrent()
                assertTrue(client.state.value is IrcClientState.Ready)
                assertEquals("AUTHENTICATE PLAIN", ft.sent.last())
                ft.sent.clear()

                if (failedFirst) ft.feed(":srv 904 motd :SASL authentication failed")
                ft.feed(":srv 908 motd EXTERNAL :Available mechanisms")
                ft.feed("AUTHENTICATE +")
                runCurrent()
                assertTrue(ft.sent.isEmpty())

                ft.feed(":srv CAP motd NEW :sasl=PLAIN")
                ft.feed(":srv CAP motd NEW :sasl=PLAIN")
                runCurrent()
                assertEquals(listOf("AUTHENTICATE PLAIN"), ft.sent)
                assertTrue(client.state.value is IrcClientState.Ready)
            }
        }

    @Test
    fun `live SASL tracks login and logout around late capability availability`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(SaslMechanism.EXTERNAL), ft.factory(), clientScope())
            client.start()
            ft.feed(":srv CAP * LS :sasl")
            ft.feed(":srv CAP motd ACK :sasl")
            ft.feed("AUTHENTICATE +")
            ft.feed(":srv 903 motd :SASL authentication successful")
            ft.feed(":srv CAP motd DEL :sasl")
            ft.feed(":srv CAP motd NEW :sasl=EXTERNAL")
            ft.feed(":srv 001 motd :Welcome")
            runCurrent()
            assertTrue(client.state.value is IrcClientState.Ready)
            assertEquals("CAP REQ :sasl", ft.sent.last())

            ft.sent.clear()
            ft.feed(":srv 900 motd motd!u@h alice :Logged in")
            ft.feed(":srv CAP motd ACK :sasl")
            ft.feed(":srv 901 other other!u@h :Logged out")
            ft.feed("@batch=history :srv 901 motd motd!u@h :Logged out")
            runCurrent()
            assertTrue(ft.sent.isEmpty())

            ft.feed(":srv CAP motd NEW :sasl=FUTURE,PLAIN")
            ft.feed(":srv 901 motd motd!u@h :Logged out")
            ft.feed(":srv 901 motd motd!u@h :Logged out")
            runCurrent()
            assertTrue(ft.sent.isEmpty())
            ft.feed(":srv CAP motd NEW :sasl=FUTURE,PLAIN,EXTERNAL")
            ft.feed("AUTHENTICATE +")
            ft.feed(":srv 903 motd :SASL authentication successful")
            runCurrent()
            assertEquals(listOf("AUTHENTICATE EXTERNAL", "AUTHENTICATE +"), ft.sent)
            assertTrue(client.state.value is IrcClientState.Ready)
        }

    @Test
    fun `live SASL never authenticates when none is configured`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, caps = "echo-message")
            ft.feed(":srv CAP motd NEW :sasl=PLAIN,EXTERNAL")
            ft.feed(":srv CAP motd ACK :sasl")
            ft.feed(":srv 900 motd motd!u@h alice :Logged in")
            ft.feed(":srv 901 motd motd!u@h :Logged out")
            runCurrent()
            assertTrue(client.hasCap("sasl"))
            assertTrue(ft.sent.none { it.startsWith("AUTHENTICATE") })
        }

    @Test
    fun `labeled-response advertised before welcome is requested after registration`() =
        runTest {
            for ((batchNegotiated, labelsAfterWelcome) in listOf(true to false, false to false, false to true)) {
                val ft = FakeTransport()
                val client = IrcClient(config(), ft.factory(), clientScope())
                client.start()
                runCurrent()
                if (batchNegotiated) {
                    ft.feed(":srv CAP * LS :batch")
                    ft.feed(":srv CAP motd ACK :batch")
                    ft.feed(":srv CAP motd NEW :labeled-response")
                } else {
                    if (labelsAfterWelcome) {
                        ft.feed(":srv CAP * LS :echo-message")
                        ft.feed(":srv CAP motd ACK :echo-message")
                    } else {
                        ft.feed(":srv CAP * LS :labeled-response")
                    }
                    ft.feed(":srv CAP motd NEW :batch")
                }
                runCurrent()
                assertEquals("CAP END", ft.sent.last())

                ft.feed(":srv 001 motd :Welcome")
                runCurrent()
                if (!batchNegotiated) {
                    assertEquals("CAP REQ :batch", ft.sent.last())
                    ft.feed(":srv CAP motd ACK :batch")
                    runCurrent()
                    if (labelsAfterWelcome) {
                        ft.feed(":srv CAP motd NEW :labeled-response")
                        runCurrent()
                    }
                }
                assertEquals("CAP REQ :labeled-response", ft.sent.last())
                assertFalse(client.hasCap("labeled-response"))
                ft.feed(":srv CAP motd ACK :labeled-response")
                runCurrent()
                assertTrue(client.hasCap("labeled-response"))
                client.stop()
            }
        }

    @Test
    fun `runtime labeled-response waits for batch regardless of advertisement order`() =
        runTest {
            for (batchFirst in listOf(false, true)) {
                val ft = FakeTransport()
                val client = registered(ft, caps = "echo-message")
                val first = if (batchFirst) "batch" else "labeled-response"
                val second = if (batchFirst) "labeled-response" else "batch"

                ft.feed(":srv CAP motd NEW :$first")
                runCurrent()
                assertEquals(if (batchFirst) "CAP REQ :batch" else "CAP END", ft.sent.last())
                ft.feed(":srv CAP motd NEW :$second")
                runCurrent()
                assertFalse(client.hasCap("labeled-response"))
                assertEquals("CAP REQ :batch", ft.sent.last())
                if (!batchFirst) ft.feed(":srv CAP motd DEL :labeled-response")
                ft.feed(":srv CAP motd ACK :batch")
                runCurrent()
                assertTrue(client.hasCap("batch"))
                if (!batchFirst) {
                    assertEquals("CAP REQ :batch", ft.sent.last())
                    ft.feed(":srv CAP motd NEW :labeled-response")
                    runCurrent()
                }
                assertEquals("CAP REQ :labeled-response", ft.sent.last())
                ft.feed(":srv CAP motd ACK :labeled-response")
                runCurrent()
                assertTrue(client.hasCap("labeled-response"))
                assertTrue(client.pendingFeatureCaps.value.isEmpty())
                client.stop()
            }
        }

    @Test
    fun `runtime labeled-response drops on batch removal and resumes only after batch ACK`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, caps = "echo-message batch labeled-response")
            val changes = mutableListOf<IrcEvent.CapsChanged>()
            val job = launch { client.broadcastEvents.filterIsInstance<IrcEvent.CapsChanged>().toList(changes) }
            runCurrent()

            for (loss in listOf("DEL :batch", "ACK :-batch")) {
                ft.feed(":srv CAP motd $loss")
                runCurrent()
                assertFalse(client.hasCap("labeled-response"))
                assertFalse("labeled-response" in (client.state.value as IrcClientState.Ready).caps)
                assertEquals(setOf("batch", "labeled-response"), changes.last().removed)
                assertTrue(client.sendMessage("#chan", "hello", null, "motd-unlabeled"))
                assertEquals(emptyMap<String, String>(), IrcMessage.parse(ft.sent.last()).tags)

                ft.feed(":srv CAP motd NEW :batch")
                runCurrent()
                assertEquals("CAP REQ :batch", ft.sent.last())
                assertFalse(client.hasCap("labeled-response"))
                ft.feed(":srv CAP motd ACK :batch")
                runCurrent()
                assertTrue(client.hasCap("labeled-response"))
                assertEquals(setOf("batch", "labeled-response"), changes.last().added)
                assertTrue(client.sendMessage("#chan", "hello", null, "motd-labeled"))
                assertEquals(mapOf("label" to "motd-labeled"), IrcMessage.parse(ft.sent.last()).tags)
            }
            job.cancel()
        }

    @Test
    fun `bouncer fallback does not request deferred labeled-response after batch DEL`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(bouncerNetId = "42"), ft.factory(), clientScope())
            client.start()
            runCurrent()
            ft.feed(":srv CAP * LS :soju.im/bouncer-networks batch labeled-response")
            runCurrent()
            assertEquals("CAP REQ :soju.im/bouncer-networks batch", ft.sent.last())
            ft.feed(":srv CAP motd ACK :soju.im/bouncer-networks batch")
            ft.feed(":srv CAP motd NEW :vendor/post-bind")
            runCurrent()
            assertTrue("labeled-response" in client.pendingFeatureCaps.value)

            ft.feed(":srv CAP motd DEL :batch")
            runCurrent()
            assertFalse("labeled-response" in client.pendingFeatureCaps.value)
            assertFalse(ft.sent.contains("CAP REQ :labeled-response"))
        }

    @Test
    fun `bouncer fallback drops deferred labeled-response dequeued after CAP DEL`() =
        runTest {
            for (removed in listOf("batch", "labeled-response")) {
                val ft = FakeTransport()
                val client = IrcClient(config(bouncerNetId = "42"), ft.factory(), clientScope())
                client.start()
                runCurrent()
                ft.feed(":srv CAP * LS :soju.im/bouncer-networks batch labeled-response")
                ft.feed(":srv CAP motd ACK :soju.im/bouncer-networks batch")
                ft.feed(":srv CAP motd NEW :vendor/post-bind")
                runCurrent()
                assertTrue("labeled-response" in client.pendingFeatureCaps.value)

                val releaseWrite = CompletableDeferred<Unit>()
                ft.beforeSend = { if (it.startsWith("NOTICE ")) releaseWrite.await() }
                val writer = async { client.send(IrcMessage(command = "NOTICE", params = listOf("motd", "hello"))) }
                runCurrent()
                ft.feed(":srv NOTICE motd :Ready")
                runCurrent()
                ft.feed(":srv CAP motd DEL :$removed")
                runCurrent()
                releaseWrite.complete(Unit)
                writer.await()
                runCurrent()

                assertFalse("labeled-response" in client.pendingFeatureCaps.value)
                assertFalse(ft.sent.contains("CAP REQ :labeled-response"))
                client.stop()
            }
        }

    @Test
    fun `CAP NEW preserves advertised values after value-less ACK`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)

            ft.feed(
                ":srv CAP motd NEW :draft/metadata-2=before-connect,max-keys=0,max-value-bytes=1",
            )
            runCurrent()
            assertTrue(ft.sent.any { it.startsWith("CAP REQ") && it.contains("draft/metadata-2") })

            ft.feed(":srv CAP motd ACK :draft/metadata-2")
            runCurrent()

            assertTrue(
                client.caps.contains(
                    "draft/metadata-2=before-connect,max-keys=0,max-value-bytes=1",
                ),
            )
            assertEquals(client.caps, (client.state.value as IrcClientState.Ready).caps)

            client.stop()
            assertFalse(client.hasCap("draft/metadata-2"))
        }

    @Test
    fun `bouncer pre-welcome CAP NEW preserves limits through deferred ACK`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(bouncerNetId = "42"), ft.factory(), clientScope())
            val metadata = "draft/metadata-2=before-connect,max-keys=0,max-value-bytes=1"
            client.start()
            runCurrent()

            ft.feed(":srv CAP * LS :$fullLs $metadata")
            runCurrent()
            val initialCaps = ft.sent.first { it.startsWith("CAP REQ :") }.substringAfter("CAP REQ :")
            ft.feed(":srv CAP motd ACK :$initialCaps")
            runCurrent()
            ft.feed(":srv CAP motd NEW :$metadata")
            runCurrent()

            assertTrue(client.state.value is IrcClientState.Ready)
            assertTrue(client.targetClassificationReady.value)
            advanceTimeBy(RegistrationStateMachine.FALLBACK_FEATURE_CAP_DELAY_MS)
            runCurrent()
            val deferredCaps =
                ft.sent
                    .first { it == "CAP REQ :draft/metadata-2" }
                    .substringAfter("CAP REQ :")
            ft.feed(":srv CAP motd ACK :$deferredCaps")
            runCurrent()

            assertTrue(client.caps.contains(metadata))
            assertEquals(client.caps, (client.state.value as IrcClientState.Ready).caps)
        }

    @Test
    fun `bouncer fallback sends deferred CAP REQs on the first post-ready line, not the ceiling`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(bouncerNetId = "42"), ft.factory(), clientScope())
            client.start()
            runCurrent()

            ft.feed(":srv CAP * LS :$fullLs")
            runCurrent()
            val initialCaps = ft.sent.first { it.startsWith("CAP REQ :") }.substringAfter("CAP REQ :")
            ft.feed(":srv CAP motd ACK :$initialCaps")
            runCurrent()
            // The pre-welcome CAP mutation marks the child Ready and queues the deferred feature REQs.
            ft.feed(":srv CAP motd DEL :extended-monitor")
            runCurrent()
            assertTrue(client.state.value is IrcClientState.Ready)
            assertTrue(ft.sent.none { it == "CAP REQ :draft/read-marker" })

            // The welcome burst did not stall: the first post-registration line is proof the stream is
            // flowing, so the deferred REQs go out now. No virtual time is advanced in this test, so a
            // REQ appearing at all means it did NOT wait the FALLBACK_FEATURE_CAP_DELAY_MS ceiling.
            ft.feed(":srv 005 motd CHANTYPES=# :are supported")
            runCurrent()

            assertTrue(ft.sent.any { it == "CAP REQ :draft/read-marker" })
        }

    @Test
    fun `bouncer fallback applies late welcome nick before synthetic self join`() =
        runTest {
            val ft = FakeTransport()
            val client =
                IrcClient(
                    config(SaslMechanism.PLAIN, "quaff/matrix2051", "secret").copy(
                        nick = "quaff",
                        username = "quaff",
                    ),
                    ft.factory(),
                    clientScope(),
                )
            val events = mutableListOf<IrcEvent>()
            val job = launch { client.broadcastEvents.toList(events) }
            runCurrent()
            client.start()
            runCurrent()
            ft.feed(":srv CAP * LS :$fullLs")
            runCurrent()
            val initialCaps = ft.sent.first { it.startsWith("CAP REQ :") }.substringAfter("CAP REQ :")
            ft.feed(":srv CAP quaff ACK :$initialCaps")
            runCurrent()
            ft.feed("AUTHENTICATE +")
            runCurrent()
            ft.feed(":srv 903 quaff :SASL authentication successful")
            runCurrent()
            assertTrue(ft.sent.contains("CAP END"))
            assertTrue(ft.sent.none { it.startsWith("BOUNCER BIND") })

            // soju mutates child capabilities before sending the upstream's authoritative nick.
            ft.feed(":srv CAP quaff DEL :extended-monitor")
            runCurrent()
            val fallback = client.state.value as IrcClientState.Ready
            assertEquals("quaff", fallback.nick)
            assertNull(fallback.preferredNickToRegain)
            assertEquals("quaff", events.filterIsInstance<IrcEvent.Registered>().single().nick)
            events.clear()

            val actual = "matrixnick:matrix.example"
            val welcome = ":srv 001 $actual :Welcome to soju, $actual"
            ft.feed(welcome)
            ft.feed(":$actual!user@host JOIN #room")
            ft.feed(":quaff!peer@host JOIN #peer")
            runCurrent()
            assertNull((client.state.value as IrcClientState.Ready).preferredNickToRegain)

            val corrected = IrcEvent.Registered(actual, fallback.caps, fallback.isupport, startsSession = false)
            assertEquals(fallback.copy(nick = actual), client.state.value)
            assertEquals(corrected, events[0])
            assertEquals(IrcEvent.Raw(IrcMessage.parse(welcome)), events[1])
            val joins = events.filterIsInstance<IrcEvent.Joined>()
            assertEquals(2, joins.size)
            assertEquals(joins, events.drop(2))
            assertEquals(actual, joins[0].nick)
            assertTrue(joins[0].isSelf)
            assertFalse(joins[1].isSelf)
            assertEquals(setOf("#room"), client.joinedChannels.value)

            // A repeated welcome stays Raw, while late 005 retains the corrected identity.
            ft.feed(welcome)
            ft.feed(":srv 005 $actual CHANTYPES=# CASEMAPPING=ascii :are supported")
            runCurrent()
            val ready = client.state.value as IrcClientState.Ready
            assertEquals(actual, ready.nick)
            assertEquals("#", ready.isupport["CHANTYPES"])
            assertEquals("ascii", ready.isupport["CASEMAPPING"])
            assertEquals(
                listOf(corrected, IrcEvent.Registered(actual, fallback.caps, ready.isupport, startsSession = false)),
                events.filterIsInstance<IrcEvent.Registered>(),
            )
            assertEquals(2, events.filterIsInstance<IrcEvent.Raw>().count { it.message.command == "001" })
            assertEquals(setOf("#room"), client.joinedChannels.value)
            job.cancelAndJoin()
        }

    @Test
    fun `bouncer fallback has message-tags before ready so typing works immediately`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(bouncerNetId = "42"), ft.factory(), clientScope())
            client.start()
            runCurrent()

            ft.feed(":srv CAP * LS :$fullLs")
            runCurrent()

            val initialReq = ft.sent.first { it.startsWith("CAP REQ") }
            assertTrue(initialReq.contains("sasl"))
            assertTrue(initialReq.contains("soju.im/bouncer-networks"))
            assertTrue(initialReq.contains("draft/chathistory"))
            assertTrue(initialReq.contains("batch"))
            assertTrue(initialReq.contains("message-tags"))
            assertTrue(initialReq.contains("server-time"))

            ft.feed(":srv CAP motd ACK :${initialReq.substringAfter("CAP REQ :")}")
            runCurrent()
            ft.feed(":srv CAP motd DEL :extended-monitor")
            runCurrent()

            assertTrue(client.state.value is IrcClientState.Ready)
            assertTrue(client.hasCap("message-tags"))
            assertTrue(client.hasCap("draft/chathistory"))

            client.sendTyping("#chan", "active")
            runCurrent()
            assertTrue(ft.sent.any { it.startsWith("@+typing=active TAGMSG #chan") })

            advanceTimeBy(RegistrationStateMachine.FALLBACK_FEATURE_CAP_DELAY_MS)
            runCurrent()

            val deferredRequests =
                ft.sent
                    .filter { it.startsWith("CAP REQ :") }
                    .drop(1)
            assertTrue(deferredRequests.none { it == "CAP REQ :message-tags" })
            assertTrue(deferredRequests.none { it == "CAP REQ :draft/chathistory" })
            assertTrue(deferredRequests.contains("CAP REQ :draft/read-marker"))
            assertTrue("draft/read-marker" in client.pendingFeatureCaps.value)

            for (request in deferredRequests) {
                ft.feed(":srv CAP motd ACK :${request.substringAfter("CAP REQ :")}")
                runCurrent()
            }

            val ready = client.state.value as IrcClientState.Ready
            assertTrue(ready.caps.contains("message-tags"))
            assertTrue(client.pendingFeatureCaps.value.isEmpty())
        }

    @Test
    fun `bouncer fallback isolates rejected cap so other deferred features still activate`() =
        runTest {
            val ft = FakeTransport()
            val staleCap = "vendor/stale-after-bind"
            val client =
                IrcClient(
                    config(bouncerNetId = "42", extraCaps = setOf(staleCap)),
                    ft.factory(),
                    clientScope(),
                )
            client.start()
            runCurrent()

            ft.feed(":srv CAP * LS :$fullLs $staleCap")
            runCurrent()
            val initialCaps = ft.sent.first { it.startsWith("CAP REQ :") }.substringAfter("CAP REQ :")
            ft.feed(":srv CAP motd ACK :$initialCaps")
            runCurrent()

            // Soju changes its available capabilities after BOUNCER BIND. The first NEW also
            // completes the fallback registration path while the deferred feature requests wait.
            ft.feed(":srv CAP motd NEW :vendor/post-bind")
            runCurrent()
            assertTrue(client.state.value is IrcClientState.Ready)

            advanceTimeBy(RegistrationStateMachine.FALLBACK_FEATURE_CAP_DELAY_MS)
            runCurrent()

            val deferredRequests =
                ft.sent
                    .filter { it.startsWith("CAP REQ :") }
                    .drop(1)
            assertTrue(deferredRequests.any { it.contains("draft/read-marker") })
            assertTrue(staleCap in client.pendingFeatureCaps.value)
            for (request in deferredRequests) {
                val caps = request.substringAfter("CAP REQ :")
                val reply = if (caps.split(' ').contains(staleCap)) "NAK" else "ACK"
                ft.feed(":srv CAP motd $reply :$caps")
                runCurrent()
            }

            assertTrue(client.hasCap("draft/chathistory"))
            assertTrue(client.hasCap("draft/read-marker"))
            assertTrue(client.pendingFeatureCaps.value.isEmpty())
        }

    @Test
    fun `bouncer fallback emits tagged soju backlog as one history batch`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(bouncerNetId = "42"), ft.factory(), clientScope())
            val collected = mutableListOf<IrcEvent>()
            val job = launch { client.broadcastEvents.toList(collected) }
            client.start()
            runCurrent()

            ft.feed(":srv CAP * LS :$fullLs")
            runCurrent()
            val initialCaps = ft.sent.first { it.startsWith("CAP REQ :") }.substringAfter("CAP REQ :")
            ft.feed(":srv CAP motd ACK :$initialCaps")
            runCurrent()
            ft.feed(":srv CAP motd NEW :vendor/post-bind")
            runCurrent()

            assertTrue(client.state.value is IrcClientState.Ready)
            assertTrue(client.hasCap("draft/chathistory"))
            assertTrue(client.hasCap("batch"))
            assertTrue(client.hasCap("message-tags"))
            assertTrue(client.hasCap("server-time"))

            ft.feed("BATCH +history chathistory #chan")
            ft.feed(
                "@batch=history;msgid=history-1;time=2026-07-28T20:17:04.564Z " +
                    ":alice!u@h PRIVMSG #chan :retained message",
            )
            ft.feed("BATCH -history")
            runCurrent()
            job.cancel()

            val history = collected.filterIsInstance<IrcEvent.PlaybackBatch>().single()
            assertEquals(IrcEvent.PlaybackSource.CHATHISTORY, history.source)
            assertEquals("#chan", history.target)
            val message = history.events.single() as IrcEvent.ChatMessage
            assertEquals("retained message", message.text)
            assertEquals("history-1", message.ctx.msgid)
            assertEquals(1_785_269_824_564L, message.ctx.serverTime)
            assertEquals(ServerTimeSource.TAG, message.ctx.serverTimeSource)
            assertTrue(collected.none { it is IrcEvent.ChatMessage })
        }

    @Test
    fun `433 nick in use retries with underscore`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(), ft.factory(), clientScope())
            client.start()
            runCurrent()
            ft.feed(":srv 433 * motd :Nickname is already in use")
            runCurrent()
            assertEquals("NICK motd_", ft.sent.last())
            ft.feed(":srv 433 * motd_ :Nickname is already in use")
            runCurrent()
            assertEquals("NICK motd__", ft.sent.last())
        }

    @Test
    fun `background lag probes do not replace the watchdog or delay its timeout`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, foreground = MutableStateFlow(false))
            val critical =
                clientScope().async {
                    buildList { for (event in client.criticalEvents) add(event) }
                }
            assertTrue(client.state.value is IrcClientState.Ready)

            // The idle window running when the welcome lines arrived is reset by them; the next
            // full 90s of silence triggers the PING, then +30s with no inbound -> disconnect.
            advanceTimeBy(90_001) // reset window (observed the registration inbound) restarts here
            runCurrent()
            assertEquals(listOf("PING motd-lag-1"), ft.sent.filter { it.startsWith("PING ") })
            advanceTimeBy(90_001) // a full silent window -> PING
            runCurrent()
            val watchdogPing = Regex("PING motd-\\d+")
            assertEquals(1, ft.sent.count(watchdogPing::matches))
            advanceTimeBy(30_001)
            runCurrent()
            assertEquals(IrcClientState.Disconnected, client.state.value)
            client.awaitTermination()
            val disconnects = critical.await().filterIsInstance<IrcEvent.Disconnected>()
            assertEquals(1, disconnects.size)
            assertEquals("watchdog timeout", disconnects.single().reason)
        }

    @Test
    fun `immediate liveness probe response preserves Ready connection on resume`() =
        runTest {
            val ft = FakeTransport()
            val foreground = MutableStateFlow(false)
            val client = registered(ft, foreground = foreground)
            ft.feed("PING :keepalive")
            runCurrent()
            assertEquals("PONG keepalive", ft.sent.last())

            foreground.value = true
            val probe = clientScope().async { client.probeLiveness(5_000) }
            runCurrent()

            val ping = ft.sent.single { it.startsWith("PING ") }
            assertTrue(ping.matches(Regex("PING motd-\\d+")))
            ft.feed(":srv PONG ${ping.substringAfter("PING ")}")
            runCurrent()
            advanceTimeBy(5_001)
            runCurrent()

            assertTrue(probe.await())
            assertTrue(client.state.value is IrcClientState.Ready)
            assertFalse(ft.closed)

            advanceTimeBy(25_000)
            runCurrent()
            assertEquals(listOf(ping, "PING motd-lag-1"), ft.sent.filter { it.startsWith("PING ") })
        }

    @Test
    fun `immediate liveness probe timeout on resume disconnects for actor recovery`() =
        runTest {
            val ft = FakeTransport()
            val foreground = MutableStateFlow(false)
            val client = registered(ft, foreground = foreground)
            foreground.value = true
            val probe = clientScope().async { client.probeLiveness(5_000) }
            runCurrent()

            advanceTimeBy(5_001)
            runCurrent()

            assertFalse(probe.await())
            assertEquals(IrcClientState.Disconnected, client.state.value)
            assertTrue(ft.closed)
        }

    @Test
    fun `lag probe measures round trip and consumes its pong`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val rawPongs = mutableListOf<IrcEvent.Raw>()
            val rawJob =
                launch {
                    client.broadcastEvents.collect {
                        if (it is IrcEvent.Raw && it.message.command == "PONG") rawPongs += it
                    }
                }
            runCurrent()

            assertNull(client.lag.value)
            // The LagMonitor cadence is 30s; advancing past it fires the first probe.
            advanceTimeBy(LagMonitor.DEFAULT_INTERVAL_MS + 1)
            runCurrent()
            val ping = ft.sent.last { it.startsWith("PING motd-lag-") }

            // The matching PONG is consumed by the monitor and surfaces as a latency reading.
            ft.feed(":srv PONG ${ping.substringAfter("PING ")}")
            runCurrent()
            val lag = client.lag.value
            assertTrue("lag reading published", lag != null)
            assertTrue("lag is non-negative", lag!! >= 0)

            // The consumed PONG must not leak through as a Raw event.
            rawJob.cancel()
            assertTrue("matched PONG was not dispatched", rawPongs.isEmpty())
        }

    @Test
    fun `unmatched pong still dispatches as raw`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val raws =
                clientScope().async {
                    client.broadcastEvents.first { it is IrcEvent.Raw && it.message.command == "PONG" } as IrcEvent.Raw
                }
            runCurrent()

            // A watchdog keepalive PONG (motd-<epoch>) is not a lag probe and must still dispatch.
            ft.feed(":srv PONG motd-1700000000000")
            runCurrent()
            assertEquals(
                "motd-1700000000000",
                raws
                    .await()
                    .message.params
                    .first(),
            )
        }

    // -- LIST / listChannels --

    @Test
    fun `raw LIST collector subscribes before the request can be sent`() =
        runTest {
            val events = MutableSharedFlow<IrcEvent>()

            val collector = UnlabeledChannelListCollector(backgroundScope, events, isRecipient = { true }, onListLine = {})

            assertEquals(1, events.subscriptionCount.value)
            collector.job.cancel()
        }

    @Test
    fun `labeled LIST parses 321-322-323 batch into listings`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)

            val result = clientScope().async { client.listChannels() }
            runCurrent()

            val labeled = ft.sent.last { it.contains("LIST") }
            val label = responseLabel(labeled)

            ft.feed("@label=$label BATCH +list draft/labeled-response")
            ft.feed("@batch=list :srv 321 motd Channel :Users Name")
            ft.feed("@batch=list :srv 322 motd #chan 42 :the topic")
            ft.feed("@batch=list :srv 322 motd #other 7 :another topic")
            ft.feed("@batch=list :srv 323 motd :End of /LIST")
            ft.feed("BATCH -list")
            runCurrent()

            val listings = result.await()
            assertEquals(
                listOf(
                    ChannelListing("#chan", 42, "the topic"),
                    ChannelListing("#other", 7, "another topic"),
                ),
                listings,
            )
        }

    @Test
    fun `labeled LIST surfaces throttling and batch FAIL as rejections`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)

            val throttled = clientScope().async { runCatching { client.listChannels() } }
            runCurrent()
            val throttleLabel = responseLabel(ft.sent.last { it.contains("LIST") })
            ft.feed("@label=$throttleLabel :srv 263 motd LIST :Try again soon")
            runCurrent()
            assertEquals("263", (throttled.await().exceptionOrNull() as IrcCommandException).code)

            val failed = clientScope().async { runCatching { client.listChannels() } }
            runCurrent()
            val failureLabel = responseLabel(ft.sent.last { it.contains("LIST") })
            ft.feed("@label=$failureLabel BATCH +failure draft/labeled-response")
            ft.feed("@batch=failure :srv FAIL LIST THROTTLED :Try again later")
            ft.feed("@batch=failure :srv 323 motd :End of /LIST")
            ft.feed("BATCH -failure")
            runCurrent()
            assertEquals("THROTTLED", (failed.await().exceptionOrNull() as IrcCommandException).code)
        }

    @Test
    fun `labeled LIST cap retains the most populated rows`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)

            val result = clientScope().async { client.listChannels(cap = 2) }
            runCurrent()

            val label = responseLabel(ft.sent.last { it.contains("LIST") })
            ft.feed("@label=$label BATCH +list draft/labeled-response")
            ft.feed("@batch=list :srv 322 motd #small 3 :small")
            ft.feed("@batch=list :srv 322 motd #largest 300 :largest")
            ft.feed("@batch=list :srv 322 motd #large 200 :large")
            ft.feed("@batch=list :srv 323 motd :End of /LIST")
            ft.feed("BATCH -list")
            runCurrent()

            assertEquals(listOf("#largest", "#large"), result.await().map { it.name })
        }

    @Test
    fun `LIST applies user bounds before the cap without ELIST U`() =
        runTest {
            for (useLabels in listOf(false, true)) {
                val ft = FakeTransport()
                val client = if (useLabels) registered(ft) else registeredNoCaps(ft)
                val result = clientScope().async { client.listChannels(minUsers = 10, cap = 3, maxUsers = 40) }
                runCurrent()

                val prefix =
                    if (useLabels) {
                        val label = responseLabel(ft.sent.last { it.contains("LIST") })
                        ft.feed("@label=$label BATCH +list draft/labeled-response")
                        "@batch=list "
                    } else {
                        ""
                    }
                ft.feed("$prefix:srv 322 motd #small 11 :small")
                ft.feed("$prefix:srv 322 motd #too-small 10 :too small")
                ft.feed("$prefix:srv 322 motd #upper-bound 40 :upper bound")
                repeat(3) { ft.feed("$prefix:srv 322 motd #large$it ${41 + it} :large") }
                ft.feed("$prefix:srv 323 motd :End of /LIST")
                if (useLabels) ft.feed("BATCH -list")
                runCurrent()

                assertEquals(listOf("#upper-bound", "#small"), result.await().map { it.name })
            }
        }

    @Test
    fun `LIST publishes bounded matches before the terminator on both response paths`() =
        runTest {
            for (useLabels in listOf(false, true)) {
                val ft = FakeTransport()
                val client = if (useLabels) registered(ft) else registeredNoCaps(ft)
                for (cap in 0..1) {
                    val snapshots = LinkedBlockingQueue<ChannelListProgress>()
                    val result =
                        clientScope().async {
                            client.listChannels(minUsers = 10, cap = cap) {
                                snapshots.add(it)
                                if (cap == 0) error("observer stopped")
                            }
                        }
                    runCurrent()
                    val prefix =
                        if (useLabels) {
                            val label = responseLabel(ft.sent.last { it.contains("LIST") })
                            ft.feed("@label=$label BATCH +list draft/labeled-response")
                            "@batch=list "
                        } else {
                            ""
                        }
                    ft.feed("$prefix:srv 322 motd #filtered 10 :filtered")
                    ft.feed("$prefix:srv 322 motd #first 11 :first")
                    assertTrue(snapshots.isEmpty()) // Never run the observer inline on the eager IRC reader.
                    runCurrent()
                    assertFalse(result.isCompleted)
                    val first = listOf(ChannelListing("#first", 11, "first")).take(cap)
                    assertEquals(ChannelListProgress(first, 1), snapshots.remove())

                    if (cap > 0) {
                        // No publication without a match, even across an entire throttle interval.
                        ft.feed("$prefix:srv 322 motd #ignored 0 :ignored")
                        runCurrent()
                        assertNull(snapshots.poll(250, TimeUnit.MILLISECONDS))
                    }

                    ft.feed("$prefix:srv 322 motd #largest 50 :largest")
                    val largest = listOf(ChannelListing("#largest", 50, "largest")).take(cap)
                    if (cap > 0) {
                        runCurrent()
                        assertEquals(ChannelListProgress(largest, 2), snapshots.remove())
                    }
                    ft.feed("$prefix:srv 322 motd #tie 50 :later tie")
                    ft.feed("$prefix:srv 323 motd :End of /LIST")
                    if (useLabels) ft.feed("BATCH -list")
                    runCurrent()
                    assertEquals(largest, result.await())
                }
            }
        }

    @Test
    fun `cancelled raw LIST discards queued progress but drains remaining numerics`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            val snapshots = mutableListOf<ChannelListProgress>()
            val request = clientScope().async { client.listChannels { snapshots.add(it) } }
            runCurrent()
            ft.feed(":srv 322 motd #queued 3 :queued before cancellation")
            request.cancel()
            runCurrent()
            val next = clientScope().async { client.listChannels() }
            runCurrent()
            assertEquals(1, ft.sent.count { it == "LIST" })
            ft.feed(":srv 322 motd #late 5 :drained after cancellation")
            ft.feed(":srv 323 motd :End of /LIST")
            runCurrent()
            assertTrue(snapshots.isEmpty())
            assertEquals(2, ft.sent.count { it == "LIST" })
            ft.feed(":srv 323 motd :End of /LIST")
            runCurrent()
            assertTrue(next.await().isEmpty())
        }

    @Test
    fun `LIST matches case mapped literal names before applying the cap`() =
        runTest {
            for (elist in listOf("U", "MU")) {
                val ft = FakeTransport()
                val client = registeredWithIsupport(ft, "CASEMAPPING=rfc1459-strict ELIST=$elist")
                val result = clientScope().async { client.listChannels(cap = 1, nameContains = "QUIET{^") }
                runCurrent()

                val line = ft.sent.last { it.contains("LIST") }
                assertEquals(if (elist == "MU") " *QUIET{^*" else "", line.substringAfter(" LIST"))
                val label = responseLabel(line)
                ft.feed("@label=$label BATCH +list draft/labeled-response")
                ft.feed("@batch=list :srv 322 motd #quiet[^ 3 :match")
                ft.feed("@batch=list :srv 322 motd #quiet[~ 100 :not equivalent in strict RFC1459")
                ft.feed("@batch=list :srv 322 motd #unrelated 200 :unrelated")
                ft.feed("@batch=list :srv 323 motd :End of /LIST")
                ft.feed("BATCH -list")
                runCurrent()

                assertEquals(listOf("#quiet[^"), result.await().map { it.name })
            }
        }

    @Test
    fun `labeled LIST streams a hundred thousand rows into bounded top set`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val result = clientScope().async { client.listChannels(cap = 2) }
            runCurrent()

            val label = responseLabel(ft.sent.last { it.contains("LIST") })
            ft.feed("@label=$label BATCH +list draft/labeled-response")
            repeat(100_000) { index ->
                ft.feed("@batch=list :srv 322 motd #c$index $index :topic")
                if (index % 1_000 == 0) runCurrent()
            }
            ft.feed("@batch=list :srv 323 motd :End of /LIST")
            ft.feed("BATCH -list")
            runCurrent()

            assertEquals(listOf("#c99999", "#c99998"), result.await().map { it.name })
        }

    @Test
    fun `raw fallback collects 322s until 323 without labeled-response`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)

            val result = clientScope().async { client.listChannels() }
            runCurrent()

            // Unlabeled LIST goes out (no label tag).
            val listLine = ft.sent.last { it.startsWith("LIST") }
            assertTrue(!listLine.contains("label="))

            ft.feed(":srv 322 motd #a 10 :topic a")
            ft.feed(":srv 322 motd #b 5 :topic b")
            ft.feed(":srv 323 motd :End of /LIST")
            runCurrent()

            val listings = result.await()
            assertEquals(
                listOf(ChannelListing("#a", 10, "topic a"), ChannelListing("#b", 5, "topic b")),
                listings,
            )
        }

    @Test
    fun `raw LIST requests are serialized because their replies have no request identity`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)

            val first = clientScope().async { client.listChannels(mask = "*first*") }
            val second = clientScope().async { client.listChannels(mask = "*second*") }
            runCurrent()

            assertEquals(1, ft.sent.count { it.startsWith("LIST") })
            ft.feed(":srv 322 motd #first 10 :first topic")
            ft.feed(":srv 323 motd :End of /LIST")
            runCurrent()

            assertEquals(2, ft.sent.count { it.startsWith("LIST") })
            ft.feed(":srv 322 motd #second 20 :second topic")
            ft.feed(":srv 323 motd :End of /LIST")
            runCurrent()

            assertEquals(listOf("#first"), first.await().map { it.name })
            assertEquals(listOf("#second"), second.await().map { it.name })
        }

    @Test
    fun `raw LIST ignores a rejected request's terminator even after PONG and retry write`() =
        runTest {
            val rejections = listOf("263" to "263 motd LIST :Try again soon", "THROTTLED" to "FAIL LIST THROTTLED :Try again later")
            for ((code, rejection) in rejections) {
                val ft = FakeTransport()
                val client = registeredNoCaps(ft)
                val first = clientScope().async { runCatching { client.listChannels() } }
                runCurrent()

                ft.feed(":srv 263 motd WHO :Not a LIST response")
                ft.feed(":srv 263 other LIST :Not our LIST response")
                ft.feed(":srv FAIL WHO THROTTLED :Not a LIST response")
                runCurrent()
                assertFalse(first.isCompleted)

                ft.feed(":srv $rejection")
                runCurrent()
                assertTrue(first.isCompleted)
                val error = first.await().exceptionOrNull() as IrcCommandException
                assertEquals("LIST", error.ircCommand)
                assertEquals(code, error.code)

                val retry = clientScope().async { client.listChannels() }
                runCurrent()
                val ping = ft.sent.single { it.startsWith("PING list-") }.substringAfter("PING ")
                ft.feed(":srv PONG srv :unrelated")
                runCurrent()
                assertEquals(1, ft.sent.count { it == "LIST" })

                ft.feed(":srv PONG srv :$ping")
                runCurrent()
                assertEquals(2, ft.sent.count { it == "LIST" })
                if (code == "263") ft.feed(":srv 323 motd :Optional end of rejected LIST")
                runCurrent()
                assertFalse(retry.isCompleted)
                ft.feed(":srv 321 motd Channel :Users Name")
                ft.feed(":srv 322 motd #found 17 :Retry result")
                ft.feed(":srv 323 motd :End of /LIST")
                runCurrent()
                assertEquals(listOf("#found"), retry.await().map { it.name })

                val ordinary = clientScope().async { client.listChannels() }
                runCurrent()
                assertEquals(3, ft.sent.count { it == "LIST" })
                assertEquals(1, ft.sent.count { it.startsWith("PING list-") })
                ft.feed(":srv 323 motd :Empty LIST")
                runCurrent()
                assertTrue(ordinary.await().isEmpty())
            }
        }

    @Test
    fun `raw LIST accepts a bare empty retry when the rejected reply already ended`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            val first = clientScope().async { runCatching { client.listChannels() } }
            runCurrent()
            ft.feed(":srv 263 motd LIST :Try again soon")
            runCurrent()
            assertTrue(first.await().exceptionOrNull() is IrcCommandException)

            ft.feed(":srv 323 motd :End of rejected LIST")
            runCurrent()
            val retry = clientScope().async { client.listChannels() }
            runCurrent()
            assertEquals(2, ft.sent.count { it == "LIST" })
            assertFalse(ft.sent.any { it.startsWith("PING list-") })

            ft.feed(":srv 323 motd :Empty LIST")
            runCurrent()
            assertTrue(retry.await().isEmpty())
        }

    @Test
    fun `timed out raw LIST drains its response before sending the queued search`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)

            val snapshots = mutableListOf<ChannelListProgress>()
            val first = clientScope().async { runCatching { client.listChannels { snapshots.add(it) } } }
            runCurrent()
            assertEquals(1, ft.sent.count { it.startsWith("LIST") })

            advanceTimeBy(15_000)
            runCurrent()
            assertTrue(first.await().exceptionOrNull() is IrcTimeoutException)

            val search = clientScope().async { client.listChannels(mask = "*motd*") }
            runCurrent()
            assertEquals(1, ft.sent.count { it.startsWith("LIST") })

            // Late completion of the first response must be drained, not mistaken for the search.
            ft.feed(":srv 322 motd #old 500 :old response")
            ft.feed(":srv 323 motd :End of /LIST")
            runCurrent()
            assertEquals(2, ft.sent.count { it.startsWith("LIST") })
            assertTrue(snapshots.isEmpty())

            ft.feed(":srv 322 motd #motd 42 :search response")
            ft.feed(":srv 323 motd :End of /LIST")
            runCurrent()
            assertEquals(listOf("#motd"), search.await().map { it.name })
        }

    @Test
    fun `ELIST U gates user count filter params`() =
        runTest {
            val ftU = FakeTransport()
            val clientU = registeredWithIsupport(ftU, "CHATHISTORY=100 ELIST=CMNTU")
            clientScope().async { clientU.listChannels(minUsers = 50, maxUsers = 100, nameContains = "quiet") }
            runCurrent()
            assertEquals(" *quiet*,>50,<101", ftU.sent.last { it.contains("LIST") }.substringAfter(" LIST"))

            val ftNo = FakeTransport()
            val clientNo = registeredWithIsupport(ftNo, "CHATHISTORY=100 ELIST=CMNT")
            clientScope().async { clientNo.listChannels(minUsers = 50, maxUsers = 100) }
            runCurrent()
            assertEquals("", ftNo.sent.last { it.contains("LIST") }.substringAfter(" LIST"))

            clientScope().async { clientU.listChannels(mask = "*motd*", maxUsers = Int.MAX_VALUE) }
            runCurrent()
            assertEquals(" *motd*", ftU.sent.last { it.contains("LIST") }.substringAfter(" LIST"))

            clientScope().async { clientU.listChannels(nameContains = "quiet,?") }
            runCurrent()
            assertEquals("", ftU.sent.last { it.contains("LIST") }.substringAfter(" LIST"))
        }

    @Test
    fun `listChannels truncates to cap`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)

            val result = clientScope().async { client.listChannels(cap = 2) }
            runCurrent()

            ft.feed(":srv 322 motd #a 3 :a")
            ft.feed(":srv 322 motd #b 3 :b")
            ft.feed(":srv 322 motd #c 3 :c")
            ft.feed(":srv 323 motd :End of /LIST")
            runCurrent()

            assertEquals(listOf("#a", "#b"), result.await().map { it.name })
        }

    @Test
    fun `listChannels cap retains the most populated raw rows`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)

            val result = clientScope().async { client.listChannels(cap = 2) }
            runCurrent()

            ft.feed(":srv 322 motd #small 3 :small")
            ft.feed(":srv 322 motd #largest 300 :largest")
            ft.feed(":srv 322 motd #large 200 :large")
            ft.feed(":srv 323 motd :End of /LIST")
            runCurrent()

            assertEquals(listOf("#largest", "#large"), result.await().map { it.name })
        }

    @Test
    fun `WEBPUSH register waits for exact raw acknowledgement`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val endpoint = "https://push.example/subscription"

            val result = clientScope().async { client.webpushRegister(endpoint, ByteArray(65), ByteArray(16)) }
            runCurrent()
            assertTrue(ft.sent.last().startsWith("WEBPUSH REGISTER $endpoint "))
            assertFalse(result.isCompleted)

            ft.feed(":srv WEBPUSH REGISTER https://push.example/other")
            runCurrent()
            assertFalse("an unrelated endpoint must not arm push", result.isCompleted)

            ft.feed(":srv WEBPUSH REGISTER $endpoint")
            runCurrent()
            result.await()
        }

    @Test
    fun `WEBPUSH register surfaces matching FAIL`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val result =
                clientScope().async {
                    runCatching {
                        client.webpushRegister("https://push.example/subscription", ByteArray(65), ByteArray(16))
                    }
                }
            runCurrent()

            ft.feed(":srv FAIL WEBPUSH INVALID_PARAMS REGISTER :endpoint rejected")
            runCurrent()
            val error = result.await().exceptionOrNull()
            if (error !is IrcCommandException) fail("expected WEBPUSH failure, got $error")
            error as IrcCommandException
            assertEquals("INVALID_PARAMS", error.code)
            assertEquals("endpoint rejected", error.text)
        }

    @Test
    fun `WEBPUSH register fails when connection closes`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val result =
                clientScope().async {
                    runCatching {
                        client.webpushRegister("https://push.example/subscription", ByteArray(65), ByteArray(16))
                    }
                }
            runCurrent()

            ft.eof()
            runCurrent()
            val error = result.await().exceptionOrNull()
            if (error !is IrcDisconnectedException) fail("expected disconnect, got $error")
            assertEquals("WEBPUSH REGISTER", (error as IrcDisconnectedException).ircCommand)
        }

    @Test
    fun `WEBPUSH register times out`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            val result =
                clientScope().async {
                    runCatching {
                        client.webpushRegister("https://push.example/subscription", ByteArray(65), ByteArray(16))
                    }
                }
            runCurrent()
            advanceTimeBy(30_001L)
            runCurrent()

            val error = result.await().exceptionOrNull()
            if (error !is IrcTimeoutException) fail("expected WEBPUSH timeout, got $error")
            assertEquals("WEBPUSH REGISTER", (error as IrcTimeoutException).label)
        }

    @Test
    fun serviceReviewAfterRejoinUsesLabeledNamesAndHonorsLaterDeop() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft, caps = "$fullLs draft/no-implicit-names")
            val channel = "#lantern-fixture"
            ft.feed(":srv 004 motd srv ergo-2.17.0 ai o")
            ft.feed(":srv 005 motd CASEMAPPING=ascii CHANTYPES=# PREFIX=(qaohv)~&@%+ :are supported")
            ft.feed(":srv 900 motd motd!~motd@127.0.0.1 river :Logged in")
            ft.feed(":motd!~motd@127.0.0.1 JOIN $channel river :Motd")
            runCurrent()
            val identity = checkNotNull(client.serviceIdentity.value)
            assertTrue(client.hasCap("draft/no-implicit-names"))
            assertTrue(channel in client.joinedChannels.value)
            assertNull(client.selfChannelModes.value[channel])

            suspend fun respond(
                target: String,
                during: String? = null,
            ): Boolean? {
                val query = async { client.serviceOperator(identity, channel) { true } }
                runCurrent()
                val message = IrcMessage.parse(ft.sent.last())
                assertEquals("NAMES", message.command)
                assertEquals(listOf(channel), message.params)
                val label = checkNotNull(message.tags["label"])
                ft.feed("@label=$label :srv BATCH +1 labeled-response")
                ft.feed("@batch=1 :srv 353 motd = $target :+someone!u@host @MOTD!~motd@127.0.0.1")
                if (during != null) ft.feed(during)
                ft.feed("@batch=1 :srv 366 motd $target :End of NAMES list")
                runCurrent()
                assertFalse(query.isCompleted)
                ft.feed(":srv BATCH -1")
                return query.await()
            }
            assertNull(respond("#another"))
            assertNull(client.selfChannelModes.value[channel])
            assertEquals(true, respond("#Lantern-fixture"))
            assertEquals(setOf('o'), client.selfChannelModes.value[channel])
            ft.feed(":srv MODE $channel -o motd")
            runCurrent()
            assertEquals(emptySet<Char>(), client.selfChannelModes.value[channel])
            assertNull(respond(channel, during = ":srv MODE $channel -o MOTD"))
            assertEquals(emptySet<Char>(), client.selfChannelModes.value[channel])
            val before = ft.sent.size
            ft.feed(":motd!~motd@127.0.0.1 PART $channel")
            runCurrent()
            assertNull(client.serviceOperator(identity, channel) { true })
            assertEquals(before, ft.sent.size)
        }

    @Test
    fun servicePreWelcomeSaslMustCompleteOnTheWelcomingSocket() {
        val wire = ServiceExchange()

        fun feed(line: String) =
            wire.receive(
                IrcMessage.parse(line),
                "motd",
                io.github.trevarj.motd.irc.proto
                    .IrcIdentityRules(),
            )

        fun welcome() {
            feed(":ergo.local 001 motd :Welcome")
            feed(":ergo.local 004 motd ergo.local ergo-2.17.0 ai o")
        }
        feed(":ergo.local 900 * * river :Logged in")
        feed(":ergo.local 903 * :Authentication successful")
        welcome()
        assertEquals("river", wire.identity.value?.account)
        wire.reset()
        feed(":other 900 * * other :Logged in")
        feed(":other 903 * :Authentication successful")
        welcome()
        assertNull(wire.identity.value?.account)
        feed(":ergo.local 900 * * river :Logged in")
        feed(":ergo.local 903 * :Authentication successful")
        assertNull(wire.identity.value?.account)
        feed("@batch=replay :ChanServ!someone@example NOTICE motd :Not evidence")
        assertEquals("ergo.local", wire.identity.value?.server)
        feed(":ChanServ!someone@example NOTICE motd :Untrusted service")
        assertNull(wire.identity.value)
    }

    @Test
    fun guidedServiceRequiresFreshPrivateReplyFromExactMaskAndSocket() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            ft.feed(":srv 004 motd srv ergo-2.17.0 ai o")
            ft.feed(":srv 900 motd motd!u@host river :Logged in")
            runCurrent()
            val owner = checkNotNull(client.serviceIdentity.value)
            assertEquals("river", owner.account)

            suspend fun status(live: Boolean) = client.requestService(owner, ServiceNetwork.ERGO, IrcService.CHANNEL, "INFO #Chat") { live }
            val before = ft.sent.size
            assertNull(status(false))
            assertEquals(before, ft.sent.size)
            val reply = async { status(true) }
            runCurrent()
            val request = IrcMessage.parse(ft.sent.last())
            assertEquals("CHANSERV", request.command)
            assertEquals(listOf("INFO", "#Chat"), request.params)
            val label = checkNotNull(request.tags["label"])
            val sender = "ChanServ!ChanServ@localhost"
            val body = "Channel #chat is registered"
            ft.feed("@label=$label :ChanServ!bot@localhost NOTICE motd :$body")
            ft.feed("@label=$label :$sender NOTICE other :$body")
            ft.feed("@label=$label :$sender PRIVMSG #Chat :$body")
            ft.feed("@label=$label;batch=replay :$sender NOTICE motd :$body")
            ft.feed("@label=wrong :$sender NOTICE motd :$body")
            ft.feed("@label=$label;draft/chathistory-context :$sender NOTICE motd :$body")
            ft.feed("@label=$label :motd!u@host PRIVMSG ChanServ :INFO #Chat")
            ft.feed("@label=$label :srv ACK")
            ft.feed(":other!u@host 900 motd motd!u@host other :forged")
            runCurrent()
            assertFalse(reply.isCompleted)
            ft.feed("@label=$label :srv BATCH +r labeled-response")
            ft.feed("@batch=r :$sender NOTICE motd :$body")
            ft.feed("@batch=r :$sender NOTICE motd :Founder: river")
            runCurrent()
            assertFalse(reply.isCompleted)
            ft.feed(":srv BATCH -r")
            assertEquals(listOf(body, "Founder: river"), reply.await()?.lines)
            ft.feed(":srv 901 motd motd!u@host :Logged out")
            ft.feed(":srv 900 motd motd!u@host river :Logged in")
            runCurrent()
            val count = ft.sent.size
            assertNull(status(true))
            assertEquals(count, ft.sent.size)
        }

    @Test
    fun privateServiceCommandsDoNotEnterChatAndAWriteTimeoutIsNeverRetried() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            ft.feed(":srv 004 motd srv solanum-1.0 ai o")
            runCurrent()
            val events = mutableListOf<IrcEvent.ChatMessage>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { client.broadcastEvents.filterIsInstance<IrcEvent.ChatMessage>().toList(events) }
            val owner = checkNotNull(client.serviceIdentity.value)
            val result = async { client.requestService(owner, ServiceNetwork.LIBERA, IrcService.MEMO, "SEND sol a private note") { true } }
            runCurrent()
            val request = IrcMessage.parse(ft.sent.last())
            assertEquals("PRIVMSG", request.command)
            assertEquals(listOf("MemoServ", "SEND sol a private note"), request.params)
            ft.feed(":motd!u@host PRIVMSG MemoServ :SEND sol a private note")
            ft.feed(":MemoServ!MemoServ@services.libera.chat NOTICE motd :The memo has been successfully sent to sol.")
            assertEquals(listOf("The memo has been successfully sent to sol."), result.await()?.lines)
            assertTrue(events.isEmpty())
            assertNull(client.requestService(owner, ServiceNetwork.LIBERA, IrcService.CHANNEL, "REGISTER ##test") { true })
            assertEquals(1, ft.sent.count { "REGISTER ##test" in it })
        }

    // -- helpers --

    /** Registers a client through the happy path (no SASL) and returns it in Ready state. */
    private suspend fun kotlinx.coroutines.test.TestScope.registered(
        ft: FakeTransport,
        caps: String = fullLs,
        observerBufferCapacity: Int = 4096,
        clientVersion: String = "motd",
        factory: TransportFactory = ft.factory(),
        foreground: StateFlow<Boolean>? = null,
    ): IrcClient {
        val client =
            IrcClient(
                config(),
                factory,
                clientScope(),
                observerBufferCapacity,
                clientVersion = clientVersion,
                listProgressDispatcher = StandardTestDispatcher(testScheduler),
                foreground = foreground,
            )
        client.start()
        runCurrent()
        ft.feed(":srv CAP * LS :$caps")
        runCurrent()
        ft.feed(":srv CAP motd ACK :$caps")
        runCurrent()
        ft.feed(":srv 001 motd :Welcome")
        ft.feed(":srv 005 motd CHATHISTORY=100 :are supported")
        runCurrent()
        return client
    }

    /**
     * Registers a client with the given 005 [isupport] tokens. Registration completes at 001, so
     * the 005 is fed BEFORE 001 to ensure the tokens (e.g. ELIST) are captured into the client's
     * ISUPPORT snapshot.
     */
    private suspend fun kotlinx.coroutines.test.TestScope.registeredWithIsupport(
        ft: FakeTransport,
        isupport: String,
    ): IrcClient {
        val client = IrcClient(config(), ft.factory(), clientScope())
        client.start()
        runCurrent()
        ft.feed(":srv CAP * LS :$fullLs")
        runCurrent()
        ft.feed(":srv CAP motd ACK :$fullLs")
        runCurrent()
        ft.feed(":srv 005 motd $isupport :are supported")
        ft.feed(":srv 001 motd :Welcome")
        runCurrent()
        return client
    }

    /** Registers a client whose server offers no labeled-response cap (raw LIST fallback path). */
    private suspend fun kotlinx.coroutines.test.TestScope.registeredNoCaps(ft: FakeTransport): IrcClient {
        val caps = "message-tags server-time batch"
        val client = IrcClient(config(), ft.factory(), clientScope(), listProgressDispatcher = StandardTestDispatcher(testScheduler))
        client.start()
        runCurrent()
        ft.feed(":srv CAP * LS :$caps")
        runCurrent()
        ft.feed(":srv CAP motd ACK :$caps")
        runCurrent()
        ft.feed(":srv 001 motd :Welcome")
        ft.feed(":srv 005 motd CHATHISTORY=100 :are supported")
        runCurrent()
        return client
    }

    /** Registers a client whose server advertises exactly [caps] (ACK mirrors the same set). */
    private suspend fun kotlinx.coroutines.test.TestScope.registeredWithCaps(
        ft: FakeTransport,
        caps: String,
    ): IrcClient {
        val client = IrcClient(config(), ft.factory(), clientScope())
        client.start()
        runCurrent()
        ft.feed(":srv CAP * LS :$caps")
        runCurrent()
        ft.feed(":srv CAP motd ACK :$caps")
        runCurrent()
        ft.feed(":srv 001 motd :Welcome")
        ft.feed(":srv 005 motd CHATHISTORY=100 :are supported")
        runCurrent()
        return client
    }

    @Test
    fun `markRead sends MARKREAD when draft read marker is negotiated`() =
        runTest {
            val ft = FakeTransport()
            val client = registered(ft)
            assertTrue(client.hasReadMarkerCap())

            client.markRead("#motd", 1_000)
            runCurrent()
            assertEquals("MARKREAD #motd timestamp=1970-01-01T00:00:01.000Z", ft.sent.last())

            client.fetchReadMarker("#motd")
            runCurrent()
            assertEquals("MARKREAD #motd", ft.sent.last())
        }

    @Test
    fun `markRead sends READ when only soju im read is negotiated`() =
        runTest {
            val ft = FakeTransport()
            val caps = "message-tags server-time batch soju.im/read"
            val client = registeredWithCaps(ft, caps)
            assertTrue(client.hasReadMarkerCap())
            assertFalse(client.hasCap("draft/read-marker"))

            client.markRead("#motd", 1_000)
            runCurrent()
            assertEquals("READ #motd timestamp=1970-01-01T00:00:01.000Z", ft.sent.last())

            client.fetchReadMarker("#motd")
            runCurrent()
            assertEquals("READ #motd", ft.sent.last())
        }

    @Test
    fun `markRead is a no-op when neither read marker cap is negotiated`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredNoCaps(ft)
            assertFalse(client.hasReadMarkerCap())

            val before = ft.sent.size
            client.markRead("#motd", 1_000)
            client.fetchReadMarker("#motd")
            runCurrent()
            assertEquals(before, ft.sent.size)
        }

    @Test
    fun `inbound READ maps to ReadMarker only when soju im read is negotiated`() =
        runTest {
            val ft = FakeTransport()
            val caps = "message-tags server-time batch soju.im/read"
            val client = registeredWithCaps(ft, caps)

            val collected = mutableListOf<IrcEvent>()
            val job = launch { client.broadcastEvents.toList(collected) }
            runCurrent()
            ft.feed(":srv READ #motd timestamp=2026-07-25T12:00:00.000Z")
            runCurrent()
            job.cancel()

            val marker = collected.filterIsInstance<IrcEvent.ReadMarker>().first()
            assertEquals("#motd", marker.target)
        }

    /** SEARCH with labeled-response available (unreleased soju master); correlation is by label. */
    private val searchCaps = "message-tags server-time batch labeled-response soju.im/search"

    /**
     * The CAP LS a real released soju (0.10.x) advertises: `soju.im/search` is present but
     * `labeled-response` is NOT — that cap exists only in unreleased soju master. Fixtures built
     * from this set exercise the wire the feature actually ships against.
     */
    private val sojuReleaseLs =
        "draft/pre-away draft/no-implicit-names cap-notify soju.im/search message-tags batch " +
            "draft/chathistory extended-join draft/message-redaction invite-notify " +
            "soju.im/no-implicit-names sasl=PLAIN multi-prefix soju.im/account-required " +
            "account-notify chghost server-time draft/metadata-2=before-connect account-tag " +
            "away-notify soju.im/webpush draft/read-marker soju.im/bouncer-networks " +
            "soju.im/read soju.im/bouncer-networks-notify extended-monitor setname " +
            "echo-message draft/extended-monitor"

    @Test
    fun `soju search cap is requested when advertised`() =
        runTest {
            val ft = FakeTransport()
            val client = IrcClient(config(), ft.factory(), clientScope())
            client.start()
            runCurrent()

            ft.feed(":srv CAP * LS :$fullLs soju.im/search")
            runCurrent()

            assertTrue("soju.im/search must be negotiable", "soju.im/search" in CapTiers.ALL)
            assertTrue(
                ft.sent.toString(),
                ft.sent.any { it.startsWith("CAP REQ") && it.contains("soju.im/search") },
            )
        }

    @Test
    fun `search round trip assembles the soju search batch`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredWithCaps(ft, searchCaps)
            assertTrue(client.searchAvailable)

            val result =
                clientScope().async {
                    client.search(SearchRequest(target = "#motd", text = "coroutine", from = "alice"))
                }
            runCurrent()

            val sent = ft.sent.last { it.contains("SEARCH") }
            assertTrue(sent, sent.contains("in=#motd;text=coroutine;from=alice;limit=100"))
            val label = responseLabel(sent)
            ft.feed("@label=$label BATCH +s soju.im/search")
            ft.feed(
                "@batch=s;time=2026-07-14T19:00:00.000Z;msgid=older " +
                    ":alice!u@h PRIVMSG #motd :older coroutine hit",
            )
            ft.feed(
                "@batch=s;time=2026-07-14T19:05:00.000Z;msgid=newer " +
                    ":alice!u@h PRIVMSG #motd :ACTION mentions coroutines",
            )
            ft.feed("@batch=s :srv NOTICE #motd :not a chat hit but still a result")
            ft.feed("BATCH -s")
            runCurrent()

            val hits = result.await()
            // Server (ascending) order is preserved verbatim; nothing is sorted or deduplicated here.
            assertEquals(listOf("older", "newer", null), hits.map { it.msgid })
            assertEquals(
                listOf(SearchResultKind.PRIVMSG, SearchResultKind.ACTION, SearchResultKind.NOTICE),
                hits.map { it.kind },
            )
            assertEquals("mentions coroutines", hits[1].text)
            assertEquals(1_784_055_600_000L, hits[0].serverTime)
            assertNull(hits[2].serverTime)
        }

    @Test
    fun `search FAIL completes with the server code`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredWithCaps(ft, searchCaps)

            val result =
                clientScope().async {
                    runCatching { client.search(SearchRequest(target = "#motd", text = "x")) }
                }
            runCurrent()
            val label = responseLabel(ft.sent.last { it.contains("SEARCH") })
            ft.feed("@label=$label FAIL SEARCH INVALID_PARAMS :missing in attribute")
            runCurrent()

            val error = result.await().exceptionOrNull()
            assertTrue(error.toString(), error is IrcCommandException)
            assertEquals("SEARCH", (error as IrcCommandException).ircCommand)
            assertEquals("INVALID_PARAMS", error.code)
        }

    @Test
    fun `search rejects a wrong batch type`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredWithCaps(ft, searchCaps)

            val result =
                clientScope().async {
                    runCatching { client.search(SearchRequest(target = "#motd", text = "x")) }
                }
            runCurrent()
            val label = responseLabel(ft.sent.last { it.contains("SEARCH") })
            ft.feed("@label=$label BATCH +s chathistory #motd")
            ft.feed("BATCH -s")
            runCurrent()

            assertTrue(result.await().exceptionOrNull() is IrcProtocolException)
        }

    @Test
    fun `search without the cap throws before writing`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredWithCaps(ft, "message-tags server-time batch labeled-response")
            assertFalse(client.searchAvailable)
            val before = ft.sent.size

            val error =
                runCatching { client.search(SearchRequest(target = "#motd", text = "x")) }
                    .exceptionOrNull()

            assertTrue(error.toString(), error is IllegalStateException)
            assertEquals("an unavailable SEARCH must not touch the wire", before, ft.sent.size)
        }

    @Test
    fun `search empty batch yields no results`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredWithCaps(ft, searchCaps)

            val batched = clientScope().async { client.search(SearchRequest(target = "#motd", text = "x")) }
            runCurrent()
            val batchedLabel = responseLabel(ft.sent.last { it.contains("SEARCH") })
            ft.feed("@label=$batchedLabel BATCH +s soju.im/search")
            ft.feed("BATCH -s")
            runCurrent()
            assertEquals(emptyList<SearchResultMessage>(), batched.await())

            // Tolerated the other way too: a zero-result SEARCH that never opens a batch.
            val unbatched = clientScope().async { client.search(SearchRequest(target = "#motd", text = "y")) }
            runCurrent()
            val unbatchedLabel = responseLabel(ft.sent.last { it.contains("SEARCH") })
            ft.feed("@label=$unbatchedLabel ACK")
            runCurrent()
            assertEquals(emptyList<SearchResultMessage>(), unbatched.await())
        }

    @Test
    fun `search is available on released soju caps without labeled-response`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredWithCaps(ft, sojuReleaseLs)

            assertFalse(client.hasCap("labeled-response"))
            assertTrue(client.hasCap("soju.im/search"))
            assertTrue(
                "SEARCH must be available on released soju, which never offers labeled-response",
                client.searchAvailable,
            )
        }

    @Test
    fun `unlabeled search round trip assembles the soju search batch`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredWithCaps(ft, sojuReleaseLs)
            assertTrue(client.searchAvailable)

            val result =
                clientScope().async {
                    client.search(SearchRequest(target = "#motd", text = "coroutine", from = "alice"))
                }
            runCurrent()

            val sent = ft.sent.last { it.contains("SEARCH") }
            assertTrue(sent, sent.contains("in=#motd;text=coroutine;from=alice;limit=100"))
            assertFalse("no label without labeled-response", sent.contains("label="))
            // soju 0.10.x: a bare soju.im/search batch, no label tag anywhere.
            ft.feed("BATCH +s soju.im/search")
            ft.feed(
                "@batch=s;time=2026-07-14T19:00:00.000Z;msgid=older " +
                    ":alice!u@h PRIVMSG #motd :older coroutine hit",
            )
            ft.feed(
                "@batch=s;time=2026-07-14T19:05:00.000Z;msgid=newer " +
                    ":alice!u@h PRIVMSG #motd :ACTION mentions coroutines",
            )
            ft.feed("BATCH -s")
            runCurrent()

            val hits = result.await()
            assertEquals(listOf("older", "newer"), hits.map { it.msgid })
            assertEquals(listOf(SearchResultKind.PRIVMSG, SearchResultKind.ACTION), hits.map { it.kind })
            assertEquals("mentions coroutines", hits[1].text)
        }

    @Test
    fun `unlabeled search results stay out of the live event stream`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredWithCaps(ft, sojuReleaseLs)

            val collected = mutableListOf<IrcEvent>()
            val job = launch { client.broadcastEvents.toList(collected) }
            runCurrent()
            val result = clientScope().async { client.search(SearchRequest(target = "#motd", text = "x")) }
            runCurrent()
            ft.feed("BATCH +s soju.im/search")
            ft.feed("@batch=s :alice!u@h PRIVMSG #motd :a buffered hit")
            ft.feed("BATCH -s")
            runCurrent()
            job.cancel()

            assertEquals(1, result.await().size)
            assertTrue(
                "search hits must not surface as live chat events",
                collected.filterIsInstance<IrcEvent.ChatMessage>().isEmpty(),
            )
        }

    @Test
    fun `unlabeled search FAIL completes with the server code`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredWithCaps(ft, sojuReleaseLs)

            val result =
                clientScope().async {
                    runCatching { client.search(SearchRequest(target = "#motd", text = "x")) }
                }
            runCurrent()
            ft.feed(":srv FAIL SEARCH INTERNAL_ERROR :search failed")
            runCurrent()

            val error = result.await().exceptionOrNull()
            assertTrue(error.toString(), error is IrcCommandException)
            assertEquals("SEARCH", (error as IrcCommandException).ircCommand)
            assertEquals("INTERNAL_ERROR", error.code)
        }

    @Test
    fun `search accepts the soju master labeled-response wrapper batch`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredWithCaps(ft, searchCaps)

            val result = clientScope().async { client.search(SearchRequest(target = "#motd", text = "x")) }
            runCurrent()
            val label = responseLabel(ft.sent.last { it.contains("SEARCH") })
            // soju master (post-70c4ded): the search batch arrives nested in a labeled-response batch.
            ft.feed("@label=$label BATCH +outer labeled-response")
            ft.feed("@batch=outer BATCH +inner soju.im/search")
            ft.feed(
                "@batch=inner;time=2026-07-14T19:00:00.000Z;msgid=hit " +
                    ":alice!u@h PRIVMSG #motd :a wrapped hit",
            )
            ft.feed("@batch=outer BATCH -inner")
            ft.feed("BATCH -outer")
            runCurrent()

            val hits = result.await()
            assertEquals(listOf("hit"), hits.map { it.msgid })
            assertEquals("a wrapped hit", hits[0].text)
        }

    @Test
    fun `search rejects a labeled-response wrapper holding the wrong batch type`() =
        runTest {
            val ft = FakeTransport()
            val client = registeredWithCaps(ft, searchCaps)

            val result =
                clientScope().async {
                    runCatching { client.search(SearchRequest(target = "#motd", text = "x")) }
                }
            runCurrent()
            val label = responseLabel(ft.sent.last { it.contains("SEARCH") })
            ft.feed("@label=$label BATCH +outer labeled-response")
            ft.feed("@batch=outer BATCH +inner chathistory #motd")
            ft.feed("@batch=outer BATCH -inner")
            ft.feed("BATCH -outer")
            runCurrent()

            assertTrue(result.await().exceptionOrNull() is IrcProtocolException)
        }
}
