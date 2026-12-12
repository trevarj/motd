package io.github.trevarj.motd.irc.client

import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.irc.proto.Isupport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WhoxTest {
    @Test fun `command uses exact consumed fields and bounded token`() {
        assertEquals("WHO #room %tuhnfar,999", WhoxCommands.request("#room", 999).serialize())
        runCatching { WhoxCommands.request("#room", 1_000) }
            .onSuccess { error("out-of-range token accepted") }
    }

    @Test fun `advertised bot mode identifies only matching WHO flags`() {
        assertTrue(whoxFlagsIndicateBot("H@B", 'B'))
        assertFalse(whoxFlagsIndicateBot("H@", 'B'))
        assertFalse(whoxFlagsIndicateBot("HB", null))
        assertFalse(whoxFlagsIndicateBot("G", 'G'))
        assertTrue(whoxFlagsIndicateBot("Gb*", 'b'))
    }

    @Test fun `token pool wraps and reports exhaustion without collision`() {
        val pool = WhoxTokenPool(size = 3)
        assertEquals(listOf(0, 1, 2), listOf(pool.acquire(), pool.acquire(), pool.acquire()))
        assertEquals(null, pool.acquire())

        pool.release(1)
        assertEquals(1, pool.acquire())
        assertEquals(null, pool.acquire())

        pool.clear()
        assertEquals(2, pool.acquire())
    }

    @Test fun `mapper parses canonical row placeholders and completion`() {
        val mapper = EventMapper({ "motd" }, { Isupport() }, now = { 1L })
        val row =
            mapper.map(
                IrcMessage.parse(":srv 354 motd 7 ~user cloak.example Nick H@ 0 :Real Name"),
            ) as IrcEvent.WhoxRow
        assertEquals(7, row.token)
        assertEquals("~user", row.username)
        assertEquals("cloak.example", row.host)
        assertEquals("Nick", row.nick)
        assertEquals(null, row.account)
        assertEquals("H@", row.flags)
        assertEquals("Real Name", row.realname)
        assertEquals(IrcEvent.WhoxComplete("#Room"), mapper.map(IrcMessage.parse(":srv 315 motd #Room :End")))
    }

    @Test fun `partial row keeps safely positioned identity fields`() {
        val mapper = EventMapper({ "motd" }, { Isupport() }, now = { 1L })
        val row =
            mapper.map(
                IrcMessage.parse(":srv 354 motd 8 ~user cloak.example Nick"),
            ) as IrcEvent.WhoxRow

        assertEquals("~user", row.username)
        assertEquals("cloak.example", row.host)
        assertEquals("Nick", row.nick)
        assertEquals(null, row.account)
        assertEquals(null, row.flags)
        assertEquals(null, row.realname)
    }

    @Test fun `ordinary WHO maps identity and ignores malformed flags`() {
        val mapper = EventMapper({ "motd" }, { Isupport() })
        val reply = IrcMessage.parse(":srv 352 motd #Room alice example.org irc.example Alice Gb@ :2 Alice Real")
        val row = mapper.map(reply) as IrcEvent.WhoRow
        assertEquals("Alice", row.nick)
        assertEquals("alice", row.username)
        assertEquals("example.org", row.host)
        assertEquals("Gb@", row.flags)
        assertEquals("Alice Real", row.realname)
        val malformed = IrcMessage.parse(":srv 352 motd #Room alice example.org irc.example Alice B")
        assertEquals(IrcEvent.Raw(malformed), mapper.map(malformed))
    }

    @Test fun `same normalized mask coalesces and concurrent masks keep tokens separate`() =
        runTest {
            val transport = FakeTransport()
            val client = registeredWhox(transport)

            val first = async { client.whox("#Room") }
            val duplicate = async { client.whox("#room") }
            val other = async { client.whox("#other") }
            runCurrent()
            val commands = transport.sent.filter { it.startsWith("WHO ") }
            assertEquals(2, commands.size)
            val roomToken = commands.first { it.startsWith("WHO #Room ") }.substringAfterLast(',').toInt()
            val otherToken = commands.first { it.startsWith("WHO #other ") }.substringAfterLast(',').toInt()
            assertTrue(roomToken in 0..999)
            assertTrue(otherToken in 0..999)
            assertTrue(roomToken != otherToken)

            transport.feed(":srv 354 motd $otherToken u h Other H acct :Other Real")
            transport.feed(":srv 315 motd #other :End")
            transport.feed(":srv 354 motd $roomToken u h Nick G * :Room Real")
            transport.feed(":srv 315 motd #ROOM :End")
            runCurrent()

            val roomResult = first.await()
            assertEquals(roomResult, duplicate.await())
            assertTrue(roomResult.completed)
            val roomRow = roomResult.rows.single()
            assertEquals("Nick", roomRow.nick)
            assertEquals(null, roomRow.account)
            assertEquals("G", roomRow.flags)
            val otherResult = other.await()
            val otherRow = otherResult.rows.single()
            assertEquals("Other", otherRow.nick)
            assertEquals("acct", otherRow.account)
            assertEquals("H", otherRow.flags)
        }

    @Test fun `unsupported server returns incomplete without wire command`() =
        runTest {
            val transport = FakeTransport()
            val client = registeredWhox(transport, advertiseWhox = false)
            val before = transport.sent.size
            val result = client.whox("#room")
            assertFalse(result.completed)
            assertTrue(result.rows.isEmpty())
            assertEquals(before, transport.sent.size)
        }

    @Test fun `timeout returns partial rows as non authoritative and permits retry`() =
        runTest {
            val transport = FakeTransport()
            val client = registeredWhox(transport)

            val first = async { client.whox("#room") }
            runCurrent()
            val token = transport.sent.last { it.startsWith("WHO #room ") }.substringAfterLast(',')
            transport.feed(":srv 354 motd $token u h Nick H acct :Partial")
            runCurrent()
            advanceTimeBy(15_001)
            runCurrent()

            assertFalse(first.await().completed)
            assertEquals(listOf("Nick"), first.await().rows.map { it.nick })

            val retry = async { client.whox("#room") }
            runCurrent()
            assertEquals(2, transport.sent.count { it.startsWith("WHO #room ") })
            retry.cancel()
        }

    @Test fun `disconnect cancels an in flight generation`() =
        runTest {
            val transport = FakeTransport()
            val client = registeredWhox(transport)
            val request = async { client.whox("#room") }
            runCurrent()

            client.stop()
            runCurrent()

            assertTrue(request.isCancelled)
        }

    private fun TestScope.clientScope(): CoroutineScope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))

    private suspend fun TestScope.registeredWhox(
        transport: FakeTransport,
        advertiseWhox: Boolean = true,
    ): IrcClient {
        val client =
            IrcClient(
                IrcClientConfig("irc.example", 6697, true, "motd", "motd", "motd"),
                transport.factory(),
                clientScope(),
            )
        client.start()
        runCurrent()
        transport.feed(":srv CAP * LS :message-tags")
        runCurrent()
        transport.feed(":srv CAP motd ACK :message-tags")
        runCurrent()
        val tokens = if (advertiseWhox) "WHOX CASEMAPPING=rfc1459" else "CASEMAPPING=rfc1459"
        transport.feed(":srv 005 motd $tokens :supported")
        transport.feed(":srv 001 motd :Welcome")
        runCurrent()
        return client
    }
}
