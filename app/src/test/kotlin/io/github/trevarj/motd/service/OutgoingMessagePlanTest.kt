package io.github.trevarj.motd.service

import io.github.trevarj.motd.bouncer.isBouncerConsole
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.ScheduledMessageEntity
import io.github.trevarj.motd.irc.format.IRC_BOLD
import io.github.trevarj.motd.irc.format.IRC_COLOR
import io.github.trevarj.motd.irc.format.parseIrcFormatting
import io.github.trevarj.motd.ui.chat.appendSharedDraftLinks
import io.github.trevarj.motd.ui.chat.separatePhotoAlbumDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OutgoingMessagePlanTest {
    @Test
    fun scheduledDestinationRejectsChangedTargetAndMembershipCycle() {
        val room =
            BufferEntity(
                id = 42,
                networkId = 7,
                name = "#room",
                displayName = "#Room",
                type = BufferType.CHANNEL,
                joined = true,
                membershipCycle = 3,
            )
        val message =
            ScheduledMessageEntity(
                bufferId = 42,
                networkId = 7,
                networkName = "network",
                target = "#Room",
                membershipCycle = 3,
                text = "hello",
                dueAt = null,
                zoneId = null,
            )

        assertTrue(scheduledDestinationMatches(message, room))
        assertFalse(scheduledDestinationMatches(message, room.copy(membershipCycle = 4)))
        assertFalse(scheduledDestinationMatches(message, room.copy(displayName = "#room")))
        assertFalse(scheduledDestinationMatches(message, room.copy(pendingCloseAt = 1)))
        assertFalse(scheduledDestinationMatches(message, room.copy(redirectToRoomId = 12)))
        assertFalse(scheduledDestinationMatches(message, room.copy(dismissed = true)))
        assertFalse(scheduledDestinationMatches(message, room.copy(joined = false)))
    }

    @Test
    fun `utf8 chunks respect byte limit and never split a code point`() {
        val chunks = splitUtf8("hello 😀 world café", maxBytes = 10)

        assertTrue(chunks.all { it.toByteArray(Charsets.UTF_8).size <= 10 })
        assertEquals("hello😀worldcafé", chunks.joinToString(""))
        assertTrue(chunks.none(::hasUnpairedSurrogate))
    }

    @Test
    fun `single line admission keeps complete invite and rejects any split`() {
        val invite = "Call link: https://zoom.us/j/1234?pwd=a%2Bb Café 😀"
        val bytes = invite.toByteArray(Charsets.UTF_8).size
        val accepted = prepareOutgoingMessageChunks(invite, isBouncerServ = false, maxBytes = bytes, requireSingleLine = true)
        assertEquals(OutgoingMessageChunk(invite, invite, MessageKind.PRIVMSG), accepted.single())
        assertTrue(
            prepareOutgoingMessageChunks(
                invite,
                isBouncerServ = false,
                maxBytes = bytes - 1,
                preferLogicalMultiline = true,
                requireSingleLine = true,
            ).isEmpty(),
        )
        assertTrue(prepareOutgoingMessageChunks("$invite\r\nanother", isBouncerServ = false, requireSingleLine = true).isEmpty())
    }

    @Test
    fun `single line invitation budget includes the IRC target and framing`() {
        val prefix = "Call link: https://meet.example.org/"
        val invite = prefix + "x".repeat(400 - prefix.length)
        val exactTarget = "é".repeat(50)
        assertEquals(
            invite,
            prepareOutgoingMessageChunks(invite, false, singleLinePayloadBudget(exactTarget), requireSingleLine = true).single().wireText,
        )
        assertTrue(
            prepareOutgoingMessageChunks(invite, false, singleLinePayloadBudget("${exactTarget}a"), requireSingleLine = true).isEmpty(),
        )
    }

    @Test
    fun `an album fits as one IRC payload only when its encoded target and reply prefix fit`() {
        val target = "#" + "é".repeat(50)
        val photos = listOf("https://example.org/一.jpg?x=1", "https://example.org/two.png")
        val suffix = "Café 😀 ${photos.joinToString(" ")}"
        val sender = "李"
        val prefix = "$sender: "
        val exactCaption = "a".repeat(399 - (prefix + suffix).toByteArray(Charsets.UTF_8).size) + "Café 😀"
        val album = requireNotNull(appendSharedDraftLinks(exactCaption, photos, asAlbum = true))

        fun plan(
            text: String,
            recipient: String = target,
            replyTagAllowed: Boolean = false,
        ): List<OutgoingMessageChunk> {
            val delivered = prepareReplyDelivery(text, "photo-parent", sender, BufferType.CHANNEL, false, replyTagAllowed)
            return prepareOutgoingMessageChunks(
                delivered.text,
                isBouncerServ = false,
                maxBytes = singleLinePayloadBudget(recipient),
                preferLogicalMultiline = true,
                requireSingleLine = true,
            )
        }

        assertEquals("$prefix$album", plan(album).single().wireText)
        assertTrue(plan(album, "${target}é").isEmpty())
        assertTrue(plan("é$album").isEmpty())
        assertEquals("é$album", plan("é$album", replyTagAllowed = true).single().wireText)
        assertTrue(plan("$album\nmore").isEmpty())

        val separate = requireNotNull(separatePhotoAlbumDraft(album))
        val chunks = prepareOutgoingMessageChunks(separate, isBouncerServ = false)
        assertEquals(listOf(exactCaption) + photos, chunks.map { it.wireText })
    }

    @Test
    fun `formatted chunks keep plain projection and independent wire state`() {
        val raw = "$IRC_BOLD${IRC_COLOR}04" + "alpha beta gamma delta$IRC_BOLD"
        val chunks = prepareOutgoingMessageChunks(raw, isBouncerServ = false, maxBytes = 14)

        assertTrue(chunks.size > 1)
        assertEquals("alpha beta gamma delta", chunks.joinToString("") { it.displayText })
        assertTrue(chunks.all { it.ircFormattedText == it.wireText })
        assertTrue(chunks.all { parseIrcFormatting(it.wireText).activeState.isDefault })
        assertTrue(chunks.all { it.wireText.toByteArray(Charsets.UTF_8).size <= 14 })
    }

    @Test
    fun `multiline action only wraps the first physical line`() {
        val chunks = prepareOutgoingMessageChunks("/me waves\nplain text", isBouncerServ = false)

        assertEquals(
            listOf(
                OutgoingMessageChunk("\u0001ACTION waves\u0001", "waves", MessageKind.ACTION),
                OutgoingMessageChunk("plain text", "plain text", MessageKind.PRIVMSG),
            ),
            chunks,
        )
    }

    @Test
    fun `logical multiline planning preserves blank lines in one durable row`() {
        val chunks =
            prepareOutgoingMessageChunks(
                "alpha\r\n\r\nbeta",
                isBouncerServ = false,
                preferLogicalMultiline = true,
            )

        assertEquals(
            listOf(OutgoingMessageChunk("alpha\n\nbeta", "alpha\n\nbeta", MessageKind.PRIVMSG)),
            chunks,
        )
    }

    @Test
    fun `long action chunks are individually valid actions and keep display text clean`() {
        val text = "/me " + "😀".repeat(80)
        val chunks = prepareOutgoingMessageChunks(text, isBouncerServ = false, maxBytes = 40)

        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.kind == MessageKind.ACTION })
        assertTrue(chunks.all { it.wireText.startsWith("\u0001ACTION ") && it.wireText.endsWith("\u0001") })
        assertTrue(chunks.all { it.wireText.toByteArray(Charsets.UTF_8).size <= 40 })
        assertEquals("😀".repeat(80), chunks.joinToString("") { it.displayText })
    }

    @Test
    fun `bouncer service rejects multiline and oversized commands before planning`() {
        assertTrue(prepareOutgoingMessageChunks("help\nserver status", isBouncerServ = true).isEmpty())
        assertTrue(prepareOutgoingMessageChunks("x".repeat(401), isBouncerServ = true).isEmpty())
    }

    @Test
    fun `bouncer service transcript redacts secrets while wire text stays intact`() {
        val chunks =
            prepareOutgoingMessageChunks(
                "network create -addr irc.example -pass hunter2",
                isBouncerServ = true,
            )

        assertEquals("network create -addr irc.example -pass hunter2", chunks.single().wireText)
        assertFalse(chunks.single().displayText.contains("hunter2"))
        assertTrue(chunks.single().displayText.contains("<redacted>"))
    }

    @Test
    fun `missing transport fails every already durable event without writes`() =
        runTest {
            val writes = mutableListOf<Int>()
            val failed = mutableListOf<Long>()

            val result =
                transmitDurableOutgoingPlan(
                    eventIds = listOf(10L, 11L, 12L),
                    write = { index ->
                        writes += index
                        ImmediateWireAcceptance.DISCONNECTED
                    },
                    onWritten = {},
                    failRemaining = { ids -> failed.addAll(ids) },
                )

            assertEquals(ImmediateWireAcceptance.DISCONNECTED, result)
            assertEquals(listOf(0), writes)
            assertEquals(listOf(10L, 11L, 12L), failed)
        }

    @Test
    fun `mid plan failure leaves written prefix and fails current plus tail`() =
        runTest {
            val written = mutableListOf<Int>()
            val failed = mutableListOf<Long>()

            val result =
                transmitDurableOutgoingPlan(
                    eventIds = listOf(20L, 21L, 22L),
                    write = { index ->
                        if (index < 1) ImmediateWireAcceptance.ACCEPTED else ImmediateWireAcceptance.FAILED
                    },
                    onWritten = { index -> written.add(index) },
                    failRemaining = { ids -> failed.addAll(ids) },
                )

            assertEquals(ImmediateWireAcceptance.FAILED, result)
            assertEquals(listOf(0), written)
            assertEquals(listOf(21L, 22L), failed)
        }

    @Test
    fun `every durable id exists before the first write`() =
        runTest {
            val eventIds = listOf(25L, 26L, 27L)
            val durableRows = eventIds.toMutableSet()
            var checked = false

            val result =
                transmitDurableOutgoingPlan(
                    eventIds = eventIds,
                    write = {
                        assertTrue(eventIds.all(durableRows::contains))
                        checked = true
                        ImmediateWireAcceptance.ACCEPTED
                    },
                    onWritten = {},
                    failRemaining = {},
                )

            assertTrue(checked)
            assertEquals(ImmediateWireAcceptance.ACCEPTED, result)
        }

    @Test
    fun `cancellation during post-write transition fails current and unattempted tail`() =
        runTest {
            val written = mutableListOf<Int>()
            val failed = mutableListOf<Long>()

            val result =
                transmitDurableOutgoingPlan(
                    eventIds = listOf(30L, 31L, 32L),
                    write = { ImmediateWireAcceptance.ACCEPTED },
                    onWritten = { index ->
                        if (index == 1) throw CancellationException("cancel after write")
                        written += index
                    },
                    failRemaining = { failed += it },
                )

            assertEquals(ImmediateWireAcceptance.FAILED, result)
            assertEquals(listOf(0), written)
            assertEquals(listOf(31L, 32L), failed)
        }

    @Test
    fun `cancellation before a write fails the complete unattempted plan`() =
        runTest {
            val failed = mutableListOf<Long>()

            val result =
                transmitDurableOutgoingPlan(
                    eventIds = listOf(35L, 36L),
                    write = { throw CancellationException("cancel before write") },
                    onWritten = { error("write was not accepted") },
                    failRemaining = { failed += it },
                )

            assertEquals(ImmediateWireAcceptance.FAILED, result)
            assertEquals(listOf(35L, 36L), failed)
        }

    @Test
    fun `caller cancellation after commit still returns acceptance and ignores sound cancellation`() =
        runTest {
            val lifecycle = DurableSendLifecycle()
            val transitionEntered = CompletableDeferred<Unit>()
            val releaseTransition = CompletableDeferred<Unit>()
            val accepted = CompletableDeferred<SendAcceptance.Accepted>()
            val job =
                launch {
                    val result =
                        lifecycle.sending {
                            completeDurableAcceptance(
                                scope = this@runTest,
                                lifecycle = lifecycle,
                                failPending = {},
                                eventIds = listOf(40L, 41L),
                                networkId = 1L,
                                transition = {
                                    transitionEntered.complete(Unit)
                                    releaseTransition.await()
                                    ImmediateWireAcceptance.ACCEPTED
                                },
                                secondaryEffect = { throw CancellationException("sound cancelled") },
                            )
                        }
                    accepted.complete(result)
                }
            transitionEntered.await()

            job.cancel()
            releaseTransition.complete(Unit)
            job.join()

            assertEquals(listOf(40L, 41L), accepted.await().eventIds)
            assertEquals(ImmediateWireAcceptance.ACCEPTED, accepted.await().wireOutcome.await())
        }

    @Test
    fun `caller cancellation while waiting for the wire mutex still returns durable ids`() =
        runTest {
            val wireMutex = Mutex(locked = true)
            val waiting = CompletableDeferred<Unit>()
            val accepted = CompletableDeferred<SendAcceptance.Accepted>()
            val written = mutableListOf<Long>()
            val lifecycle = DurableSendLifecycle()
            val job =
                launch {
                    val result =
                        lifecycle.sending {
                            completeDurableAcceptance(
                                scope = this@runTest,
                                lifecycle = lifecycle,
                                failPending = {},
                                eventIds = listOf(45L, 46L),
                                networkId = 1L,
                                transition = {
                                    waiting.complete(Unit)
                                    wireMutex.withLock {
                                        written += listOf(45L, 46L)
                                        ImmediateWireAcceptance.ACCEPTED
                                    }
                                },
                                secondaryEffect = {},
                            )
                        }
                    accepted.complete(result)
                }
            waiting.await()
            job.cancel()
            runCurrent()
            assertTrue(accepted.isCompleted)
            assertFalse(accepted.await().wireOutcome.isCompleted)
            assertEquals(emptyList<Long>(), written)

            wireMutex.unlock()
            job.join()

            assertEquals(listOf(45L, 46L), accepted.await().eventIds)
            assertEquals(ImmediateWireAcceptance.ACCEPTED, accepted.await().wireOutcome.await())
            assertEquals(listOf(45L, 46L), written)
        }

    @Test
    fun `blocked wire returns acceptance while lifecycle stop still drains its task`() =
        runTest {
            val lifecycle = DurableSendLifecycle()
            val releaseWire = CompletableDeferred<Unit>()
            val enteredWire = CompletableDeferred<Unit>()
            val written = mutableListOf<Long>()
            val acceptance =
                lifecycle.sending {
                    completeDurableAcceptance(
                        eventIds = listOf(47L),
                        networkId = 1L,
                        scope = this@runTest,
                        lifecycle = lifecycle,
                        failPending = {},
                        transition = {
                            enteredWire.complete(Unit)
                            releaseWire.await()
                            written += 47L
                            ImmediateWireAcceptance.ACCEPTED
                        },
                        secondaryEffect = {},
                    )
                }
            enteredWire.await()
            val queued =
                lifecycle.sending {
                    lifecycle.continueSending(this@runTest, 1L) {
                        written += 48L
                        ImmediateWireAcceptance.ACCEPTED
                    }
                }
            val otherNetwork =
                lifecycle.sending {
                    lifecycle.continueSending(this@runTest, 2L) {
                        written += 50L
                        ImmediateWireAcceptance.ACCEPTED
                    }
                }
            assertEquals(ImmediateWireAcceptance.ACCEPTED, otherNetwork.await())
            assertEquals(listOf(50L), written)
            assertFalse(queued.isCompleted)
            assertEquals(listOf(47L), acceptance.eventIds)
            assertFalse(acceptance.wireOutcome.isCompleted)
            var recovered = false
            val stop = launch { lifecycle.quiesce { recovered = true } }
            runCurrent()
            assertFalse(recovered)
            releaseWire.complete(Unit)
            stop.join()
            assertTrue(recovered)
            assertEquals(ImmediateWireAcceptance.ACCEPTED, acceptance.wireOutcome.await())
            assertEquals(ImmediateWireAcceptance.ACCEPTED, queued.await())
            assertEquals(listOf(50L, 47L, 48L), written)
        }

    @Test
    fun `unexpected transition failure fails committed rows through persistence boundary`() =
        runTest {
            val failed = mutableListOf<Long>()
            val lifecycle = DurableSendLifecycle()
            val acceptance =
                lifecycle.sending {
                    completeDurableAcceptance(
                        eventIds = listOf(48L, 49L),
                        networkId = 1L,
                        scope = this@runTest,
                        lifecycle = lifecycle,
                        failPending = { failed += it },
                        transition = { error("write failed") },
                        secondaryEffect = {},
                    )
                }
            assertEquals(ImmediateWireAcceptance.FAILED, acceptance.wireOutcome.await())
            assertEquals(listOf(48L, 49L), failed)
        }

    @Test
    fun `lifecycle stop drains active sends runs recovery and gates the next send`() =
        runTest {
            val lifecycle = DurableSendLifecycle()
            val firstEntered = CompletableDeferred<Unit>()
            val releaseFirst = CompletableDeferred<Unit>()
            val order = mutableListOf<String>()
            val first =
                launch {
                    lifecycle.sending {
                        order += "first-start"
                        firstEntered.complete(Unit)
                        releaseFirst.await()
                        order += "first-end"
                    }
                }
            firstEntered.await()
            val stop =
                launch {
                    lifecycle.quiesce(
                        onBlocked = { order += "timeouts-cancelled" },
                        block = { order += "pending-recovered" },
                    )
                }
            runCurrent()
            val next = launch { lifecycle.sending { order += "next-send" } }
            runCurrent()
            assertEquals(listOf("first-start", "timeouts-cancelled"), order)

            releaseFirst.complete(Unit)
            first.join()
            stop.join()
            next.join()

            assertEquals(
                listOf("first-start", "timeouts-cancelled", "first-end", "pending-recovered", "next-send"),
                order,
            )
            lifecycle.quiesce { order += "pending-recovered-again" }
            assertEquals("pending-recovered-again", order.last())
        }

    @Test
    fun `generic retry rejects the bouncer console and redacted durable rows`() {
        val room =
            BufferEntity(
                networkId = 1,
                name = "#room",
                displayName = "#room",
                type = BufferType.CHANNEL,
            )
        val console =
            BufferEntity(
                networkId = 1,
                name = "bouncerserv",
                displayName = "BouncerServ",
                type = BufferType.SERVER,
            )
        // Off a bouncer root that nick is an ordinary user, whose failed DM retries like any other.
        val user = console.copy(type = BufferType.QUERY)
        val failed =
            MessageEntity(
                bufferId = 1,
                serverTime = 1,
                sender = "me",
                kind = MessageKind.PRIVMSG,
                text = "safe retry",
                isSelf = true,
                failed = true,
                dedupKey = "retry",
            )

        assertTrue(isGenericRetryEligible(room, failed))
        assertFalse(isGenericRetryEligible(console, failed))
        assertTrue(isGenericRetryEligible(user, failed))
        assertFalse(isGenericRetryEligible(room, failed.copy(text = "password <redacted>")))
    }

    /** The console flag the send path derives is what selects redacted planning. */
    @Test
    fun `only the console row plans as a bouncer command`() {
        val console =
            BufferEntity(
                networkId = 1,
                name = "bouncerserv",
                displayName = "BouncerServ",
                type = BufferType.SERVER,
            )
        val user = console.copy(type = BufferType.QUERY)

        assertTrue(console.isBouncerConsole)
        assertFalse(user.isBouncerConsole)
        val planned =
            prepareOutgoingMessageChunks(
                "sasl set-plain -network libera alice hunter2",
                isBouncerServ = console.isBouncerConsole,
            ).single()
        assertEquals("sasl set-plain -network libera alice hunter2", planned.wireText)
        assertTrue(planned.displayText.contains("<redacted>"))
        assertFalse(
            prepareOutgoingMessageChunks("my password is hunter2", isBouncerServ = user.isBouncerConsole)
                .single()
                .displayText
                .contains("<redacted>"),
        )
    }

    private fun hasUnpairedSurrogate(text: String): Boolean {
        for (index in text.indices) {
            when {
                text[index].isHighSurrogate() &&
                    (index + 1 >= text.length || !text[index + 1].isLowSurrogate()) -> return true

                text[index].isLowSurrogate() &&
                    (index == 0 || !text[index - 1].isHighSurrogate()) -> return true
            }
        }
        return false
    }
}
