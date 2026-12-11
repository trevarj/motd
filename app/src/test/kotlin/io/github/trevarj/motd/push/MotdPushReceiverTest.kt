package io.github.trevarj.motd.push

import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class MotdPushReceiverTest {
    private val child =
        NetworkEntity(
            id = 42,
            name = "soju network",
            role = NetworkRole.BOUNCER_CHILD,
            host = "localhost",
            port = 6697,
            nick = "motd",
            username = "motd",
            realname = "motd",
        )

    @Test
    fun known_numeric_instance_resolves_to_network_id() =
        runTest {
            val decision = classifyInstance("42") { child.takeIf { network -> network.id == it } }
            assertEquals(InstanceDecision.Known(42L), decision)
        }

    @Test
    fun non_numeric_instance_is_stale() =
        runTest {
            val decision = classifyInstance("garbage") { child }
            assertEquals(InstanceDecision.Stale, decision)
        }

    @Test
    fun numeric_instance_without_row_is_stale() =
        runTest {
            val decision = classifyInstance("7") { null }
            assertEquals(InstanceDecision.Stale, decision)
        }

    @Test
    fun numeric_instance_for_hidden_child_is_stale() =
        runTest {
            val decision = classifyInstance("42") { child.copy(hiddenLocally = true) }
            assertEquals(InstanceDecision.Stale, decision)
        }
}
