package io.github.trevarj.motd.irc.client

import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.proto.IrcMessage
import io.github.trevarj.motd.irc.proto.Isupport
import org.junit.Assert.assertEquals
import org.junit.Test

class EventMapperBouncerTest {
    @Test
    fun only_the_literal_star_is_a_network_deletion() {
        val mapper = EventMapper({ "me" }, { Isupport() })
        val malformed = listOf("42", "42 :", "42 : ", "42 ;;;", "42 name=test;;error", "42 =value", "42 * extra", "42 :* ")
        for (params in malformed) {
            val message = IrcMessage.parse(":soju BOUNCER NETWORK $params")
            assertEquals(IrcEvent.Raw(message), mapper.map(message))
        }
        assertEquals(
            IrcEvent.BouncerNetworkState("42", mapOf("name" to "My IRC", "state" to "connected")),
            mapper.map(IrcMessage.parse(":soju BOUNCER NETWORK 42 name=My\\sIRC;state=connected")),
        )
        assertEquals(
            IrcEvent.BouncerNetworkState("42", mapOf("state" to "connected", "error" to "")),
            mapper.map(IrcMessage.parse(":soju BOUNCER NETWORK 42 state=connected;error")),
        )
        assertEquals(
            IrcEvent.BouncerNetworkState("42", emptyMap()),
            mapper.map(IrcMessage.parse(":soju BOUNCER NETWORK 42 *")),
        )
    }
}
