package io.github.trevarj.motd.service

import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.irc.client.IrcService
import io.github.trevarj.motd.irc.client.ServiceNetwork
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceTasksTest {
    private val direct =
        NetworkEntity(
            id = 1,
            name = "Libera.Chat",
            role = NetworkRole.DIRECT,
            host = "irc.libera.chat",
            port = 6697,
            nick = "river",
            username = "river",
            realname = "River",
        )
    private val rules = IrcIdentityRules()

    @Test
    fun serviceScopeRequiresExactPrivateTargetsAndLiveTransportEvidence() {
        fun candidate(
            type: BufferType,
            target: String,
        ) = BufferEntity(networkId = 1, name = target.lowercase(), displayName = target, type = type).isServiceCandidate()
        assertFalse(candidate(BufferType.CHANNEL, "ChanServ"))
        assertFalse(candidate(BufferType.QUERY, "river"))
        assertFalse(candidate(BufferType.QUERY, "ChanServ_"))
        assertFalse(candidate(BufferType.QUERY, "NıcKServ"))
        assertFalse(candidate(BufferType.SERVER, "BouncerServ"))
        assertTrue(candidate(BufferType.SERVER, "*"))
        assertTrue(candidate(BufferType.QUERY, "cHaNsErV"))
        val support = mapOf("NETWORK" to "Libera.Chat")

        fun resolve(
            row: NetworkEntity,
            secure: Boolean = true,
        ) = serviceNetwork(row, secure, "silver.libera.chat", "solanum-1.0", support, null)
        assertEquals(ServiceNetwork.LIBERA, resolve(direct))
        assertNull(resolve(direct, secure = false))
        assertNull(resolve(direct.copy(host = "irc.libera.chat.example")))
        assertNull(resolve(direct.copy(wsUrl = "wss://unrelated.example")))
        assertNull(resolve(direct.copy(role = NetworkRole.BOUNCER_ROOT)))
        val ergo = serviceNetwork(direct.copy(host = "irc.example"), true, "ergo.test", "ergo-2.17.0", support, null)
        assertEquals(ServiceNetwork.ERGO, ergo)
        assertFalse(checkNotNull(ergo).supports(IrcService.MEMO))
        assertFalse(ServiceNetwork.OFTC.supports(IrcService.MEMO))
    }

    @Test
    fun boundSojuChildRequiresConnectedAuthenticatedExactUpstream() {
        val child = direct.copy(role = NetworkRole.BOUNCER_CHILD, parentId = 2L, bouncerNetId = "8")
        val attrs = mapOf("host" to "irc.libera.chat", "state" to "connected", "tls" to "1")

        fun resolve(
            binding: String,
            upstream: Map<String, String>?,
        ) = serviceNetwork(child, true, "bnc.example", "soju", mapOf("NETWORK" to "Libera.Chat", "BOUNCER_NETID" to binding), upstream)
        assertEquals(ServiceNetwork.LIBERA, resolve("8", attrs))
        assertNull(resolve("7", attrs))
        assertNull(resolve("8", null))
        assertNull(resolve("8", attrs + ("host" to "attacker.example")))
        assertNull(resolve("8", attrs + ("state" to "disconnected")))
        assertNull(resolve("8", attrs + ("tls" to "0")))
    }

    @Test
    fun registrationRequiresFreshSubjectAndExactOwnerWithoutRetryingUnknownWrites() =
        runTest {
            val channel = "##Lantern"
            val sent = mutableListOf<String>()

            suspend fun register(
                first: String,
                answer: String,
            ): ServiceResult {
                sent.clear()
                return performServiceTask(ServiceNetwork.LIBERA, rules, "river", ServiceTask.Register(channel, "")) { command ->
                    sent.add(command)
                    listOf(
                        when (sent.size) {
                            1 -> first
                            2 -> answer
                            else -> "Information on ##Lantern:"
                        },
                    )
                }
            }
            val missing = "##lantern is not registered."
            assertEquals(ServiceResult.Unconfirmed, register("##other is not registered.", "OK"))
            assertEquals(listOf("INFO ##Lantern"), sent)
            assertEquals(ServiceResult.Unconfirmed, register(missing, "##Lantern is now registered to guest."))
            assertEquals(listOf("INFO ##Lantern", "REGISTER ##Lantern"), sent)
            assertEquals(ServiceResult.Unconfirmed, register(missing, "OK"))
            assertEquals(listOf("INFO ##Lantern", "REGISTER ##Lantern"), sent)
            assertTrue(register(missing, "##Lantern is now registered to river.") is ServiceResult.Registered)
            assertEquals(listOf("INFO ##Lantern", "REGISTER ##Lantern", "INFO ##Lantern"), sent)
        }

    @Test
    fun oftcRequiresDescriptionAndNeverAcceptsMultilineInput() =
        runTest {
            val sent = mutableListOf<String>()

            suspend fun register(description: String) =
                performServiceTask(ServiceNetwork.OFTC, rules, "river", ServiceTask.Register("#Chat", description)) {
                    sent.add(it)
                    listOf("Channel #Chat is not registered with channel services.")
                }
            register("")
            register("hi\r\nJOIN #other")
            assertTrue(sent.isEmpty())
            register("Project chat")
            assertEquals(listOf("INFO #Chat", "REGISTER #Chat Project chat"), sent)
        }

    @Test
    fun settingsRecheckFounderAndValueThenRefreshOnlyAfterExactSuccess() =
        runTest {
            val requests = mutableListOf<String>()

            suspend fun apply(
                owner: String,
                stored: String,
            ) = performServiceTask(ServiceNetwork.ERGO, rules, "river", ServiceTask.Apply("#test", "default", "ephemeral")) { command ->
                requests.add(command)
                when (command) {
                    "INFO #test" -> {
                        listOf("Channel #test is registered", "Founder: $owner")
                    }

                    "GET #test HISTORY" -> {
                        val value = if (requests.any { it.startsWith("SET ") }) "ephemeral" else stored
                        listOf("The stored channel history setting is: $value", "Given current server settings, the channel history setting is: ephemeral")
                    }

                    "SET #test HISTORY ephemeral" -> {
                        listOf("Successfully changed the channel settings")
                    }

                    else -> {
                        error("unexpected service action")
                    }
                }
            }
            assertEquals(ServiceResult.Unconfirmed, apply("other", "default"))
            assertEquals(ServiceResult.Unconfirmed, apply("river", "persistent"))
            assertFalse(requests.any { it.startsWith("SET ") })
            requests.clear()
            val updated = apply("river", "default") as ServiceResult.Settings
            assertEquals("ephemeral", updated.current)
            assertEquals(listOf("INFO #test", "GET #test HISTORY", "SET #test HISTORY ephemeral", "INFO #test", "GET #test HISTORY"), requests)
        }

    @Test
    fun historyNormalizesBothSerializedValuesBeforeAndAfterExactlyOneWrite() =
        runTest {
            fun values(
                stored: String,
                effective: String,
            ) = listOf("The stored channel history setting is: $stored", "Given current server settings, the channel history setting is: $effective")

            suspend fun change(
                previous: String,
                next: String,
                before: List<String>,
                after: List<String>?,
            ): ServiceResult {
                val requests = mutableListOf<String>()
                val result =
                    performServiceTask(ServiceNetwork.ERGO, rules, "river", ServiceTask.Apply("#test", previous, next)) { command ->
                        requests.add(command)
                        when (command) {
                            "INFO #test" -> listOf("Channel #test is registered", "Founder: river")
                            "GET #test HISTORY" -> if (requests.size == 2) before else after
                            "SET #test HISTORY $next" -> listOf("Successfully changed the channel settings") + values("persistent", "disabled")
                            else -> error("unexpected command")
                        }
                    }
                assertEquals(listOf("INFO #test", "GET #test HISTORY", "SET #test HISTORY $next", "INFO #test", "GET #test HISTORY"), requests)
                return result
            }
            val enabled = values("persistent", "disabled")
            val disabled = values("disabled", "persistent")
            val on = change("off", "on", disabled, enabled) as ServiceResult.Settings
            assertEquals("on", on.current)
            assertEquals("off", on.effective)
            assertEquals("off", on.restoredFrom)
            assertTrue(on.editable)
            val off = change("on", "off", enabled, disabled) as ServiceResult.Settings
            assertEquals("off", off.current)
            assertEquals("on", off.effective)
            assertEquals(ServiceResult.Unconfirmed, change("off", "on", disabled, null))
            assertEquals(ServiceResult.Unconfirmed, change("off", "on", disabled, disabled))
        }

    @Test
    fun historyRejectsUnserializedBooleanAliasesAndPartialOrMixedReadback() =
        runTest {
            val stored = "The stored channel history setting is: disabled"
            val effective = "Given current server settings, the channel history setting is: persistent"
            for (values in listOf(
                listOf(stored),
                listOf(stored, stored, effective),
                listOf(stored, effective, "Insufficient privileges"),
                listOf(stored, effective.replace("persistent", "on")),
                listOf(stored.replace("disabled", "off"), effective),
                listOf(stored, "$effective key"),
            )) {
                val result =
                    performServiceTask(ServiceNetwork.ERGO, rules, "river", ServiceTask.Settings("#test")) {
                        when (it) {
                            "INFO #test" -> listOf("Channel #test is registered", "Founder: river")
                            "GET #test HISTORY" -> values
                            else -> error("unexpected command")
                        }
                    } as ServiceResult.Settings
                assertNull(result.current)
                assertFalse(result.editable)
            }
        }

    @Test
    fun guardReadsSpaceSeparatedFlagsAndNeedsExplicitSetRights() =
        runTest {
            suspend fun load(
                flags: String?,
                rights: String,
            ) = performServiceTask(ServiceNetwork.LIBERA, rules, "river", ServiceTask.Settings("##test")) {
                when (it) {
                    "INFO ##test" -> listOfNotNull("Information on ##test:", flags?.let { value -> "Flags      : $value" })
                    "FLAGS ##test river" -> listOf("Flags for river in ##test are $rights.")
                    else -> error("Settings must not write")
                }
            } as ServiceResult.Settings
            val active = load("SECURE GUARD PUBACL", "+os")
            assertEquals("on", active.current)
            assertTrue(active.editable)
            assertFalse(load("GUARD", "+o").editable)
            assertNull(load(null, "+os").current)
        }

    @Test
    fun memoNumbersAreRefreshedBeforeDeletionAndUnsupportedNetworksNeverSend() =
        runTest {
            val sent = mutableListOf<String>()
            val task = ServiceTask.Delete(ServiceMemo(1, "From: sol Sent: Saturday"))
            for (network in ServiceNetwork.entries) {
                val result =
                    performServiceTask(network, rules, "river", task) {
                        sent.add(it)
                        listOf("You have 1 memo (1 new).", "- 1 From: someone Sent: Sunday")
                    }
                assertEquals(ServiceResult.Unconfirmed, result)
            }
            assertEquals(listOf("LIST"), sent)
        }
}
