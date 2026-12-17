package io.github.trevarj.motd.service

import io.github.trevarj.motd.irc.client.ServiceNetwork
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceReadbacksTest {
    private val rules = IrcIdentityRules()
    private val access = ServiceTask.MyAccess("#test")
    private val ergoInfo = listOf("Channel #test is registered", "Founder: owner", "Registered at: Thu, 17 Dec 2026 12:34:56 UTC")
    private val oftcHeader = "Channel information for #test"
    private val oftcEnd = "End of ACCESS LIST for channel #test."
    private val oftcNick = "Nickname information for river (Private Real Name)"
    private val liberaNick = "Information on river (account river):"

    private suspend fun account(
        network: ServiceNetwork,
        vararg lines: String,
    ) = performServiceTask(network, rules, "river", ServiceTask.Account) {
        assertEquals(if (network == ServiceNetwork.ERGO) "INFO" else "INFO river", it)
        lines.asList()
    }

    @Test
    fun readsNeverAcceptUserSuppliedTargetsMasksOrLoggedOutSessions() =
        runTest {
            for (network in ServiceNetwork.entries) {
                for (task in listOf(ServiceTask.Account, access)) {
                    for (invalid in listOf(null, "*", "+s", "river other", "@river", "river!*@*", "river\u202e")) {
                        assertEquals(ServiceResult.Unconfirmed, performServiceTask(network, rules, invalid, task) { error("not self") })
                    }
                }
                for (channel in listOf("river", "#test,#other", "#test LIST", "#test\n")) {
                    assertEquals(ServiceResult.Unconfirmed, performServiceTask(network, rules, "river", ServiceTask.MyAccess(channel)) { error("not a single channel") })
                }
            }
        }

    @Test
    fun liberaAccessRequiresOneExactSelfTargetWithLiteralDirectFlags() =
        runTest {
            suspend fun load(vararg lines: String) =
                performServiceTask(ServiceNetwork.LIBERA, rules, "river", access) {
                    assertEquals("FLAGS #test river", it)
                    lines.asList()
                }
            val exact = "Flags for river in #test are +AFiosv."
            val result = load(exact) as ServiceResult.Access
            assertEquals("+AFiosv", result.flags)
            assertNull(result.role)
            assertNull((load("No flags for river in #test.") as ServiceResult.Access).flags)
            assertEquals(ServiceResult.Rejected, load("You are not authorized to perform this operation."))
            assertEquals(ServiceResult.Unconfirmed, load(exact, exact))
            for (invalid in listOf("+o+s", "s", "+ss", "++", "+s private", "+s\u0003")) {
                assertEquals(ServiceResult.Unconfirmed, load("Flags for river in #test are $invalid."))
            }
            for (other in listOf("!river", "river!*@*", "other", "river_")) {
                assertEquals(ServiceResult.Unconfirmed, load("Flags for $other in #test are +s."))
            }
            assertEquals(ServiceResult.Unconfirmed, load("Flags for river in #other are +s."))
        }

    @Test
    fun oftcAccessRequiresTheEntireNumberedPrimaryListAndItsOwnTerminator() =
        runTest {
            suspend fun load(vararg lines: String) =
                performServiceTask(ServiceNetwork.OFTC, rules, "river", access) {
                    assertEquals("ACCESS #test LIST", it)
                    lines.asList()
                }
            val row = "1: river MEMBER"
            for (role in listOf(ServiceAccessRole.MASTER, ServiceAccessRole.CHANOP, ServiceAccessRole.MEMBER)) {
                val result = load("1: @river MASTER", "2: river $role", "3: other CHANOP", oftcEnd) as ServiceResult.Access
                assertEquals(role, result.role)
                assertNull(result.flags)
            }
            assertNull((load(oftcEnd) as ServiceResult.Access).role)
            assertNull((load("1: @river MASTER", "2: primary CHANOP", oftcEnd) as ServiceResult.Access).role)
            assertEquals(ServiceResult.Rejected, load("You do not have access to the ACCESS command on channel #test."))
            assertEquals(ServiceResult.Unconfirmed, load(row))
            assertEquals(ServiceResult.Unconfirmed, load(row, "End of ACCESS LIST for channel #other."))
            assertEquals(ServiceResult.Unconfirmed, load(row, oftcEnd, "2: other CHANOP"))
            for (bad in listOf("3: other MEMBER", "1: other MASTER", "2: RIVER CHANOP", "2: other UNKNOWN", "2: other!ident@host MASTER", "Access denied")) {
                assertEquals(ServiceResult.Unconfirmed, load(row, bad, oftcEnd))
            }
        }

    @Test
    fun ergoDistinguishesTheRegisteredFounderFromEveryPersistentMode() =
        runTest {
            val owner =
                performServiceTask(ServiceNetwork.ERGO, rules, "owner", access) {
                    assertEquals("INFO #test", it)
                    ergoInfo
                } as ServiceResult.Access
            assertEquals(ServiceAccessRole.FOUNDER, owner.role)
            val roles =
                mapOf(
                    'q' to ServiceAccessRole.FOUNDER_MODE,
                    'a' to ServiceAccessRole.ADMINISTRATOR,
                    'o' to ServiceAccessRole.OPERATOR,
                    'h' to ServiceAccessRole.HALF_OPERATOR,
                    'v' to ServiceAccessRole.VOICE,
                )
            for ((letter, role) in roles) {
                val result =
                    performServiceTask(ServiceNetwork.ERGO, rules, "River", access) {
                        when (it) {
                            "INFO #test" -> ergoInfo
                            "AMODE #test" -> listOf("Channel #test has 2 persistent modes set", "Account owner receives mode +q", "Account river receives mode +$letter")
                            else -> error("unexpected command")
                        }
                    } as ServiceResult.Access
                assertEquals(role, result.role)
                assertNull(result.flags)
            }
        }

    @Test
    fun ergoAccessRejectsStaleWrongChannelDuplicateAndIncompleteReplies() =
        runTest {
            suspend fun load(
                modes: List<String>?,
                info: List<String> = ergoInfo,
            ) = performServiceTask(ServiceNetwork.ERGO, rules, "river", access) {
                when (it) {
                    "INFO #test" -> info
                    "AMODE #test" -> modes
                    else -> error("unexpected command")
                }
            }
            val header = "Channel #test has 2 persistent modes set"
            val self = "Account river receives mode +o"
            val other = "Account owner receives mode +q"
            val full = listOf(header, other, self)
            assertNull((load(listOf("Channel #test has 0 persistent modes set")) as ServiceResult.Access).role)
            assertEquals(ServiceResult.Rejected, load(listOf("Insufficient privileges")))
            assertEquals(ServiceResult.Unconfirmed, load(null))
            assertEquals(ServiceResult.Unconfirmed, load(full, listOf("Channel #other is registered", "Founder: river")))
            assertEquals(ServiceResult.Unconfirmed, load(full, listOf("Channel #test is registered")))
            assertEquals(ServiceResult.Unconfirmed, load(full, ergoInfo + "Founder: river"))
            assertEquals(ServiceResult.Unconfirmed, load(full, listOf("Channel #test is registered", "Founder: river", "Registered at: unknown")))
            assertEquals(ServiceResult.Unconfirmed, load(listOf(header, self)))
            assertEquals(ServiceResult.Unconfirmed, load(listOf(header.replace("#test", "#other"), other, self)))
            for (bad in listOf(self, "Account RIVER receives mode +v", "Account owner receives mode +k", "Account x!a@b receives mode +q", "Insufficient privileges")) {
                assertEquals(ServiceResult.Unconfirmed, load(listOf(header, self, bad)))
            }
        }

    @Test
    fun accountHeadersNeverAuthorizeAnotherPersonsInfo() =
        runTest {
            for ((network, heading) in mapOf(ServiceNetwork.LIBERA to liberaNick, ServiceNetwork.OFTC to oftcNick, ServiceNetwork.ERGO to "Account: river")) {
                val other = heading.replace("river", "other")
                assertEquals(ServiceResult.Unconfirmed, account(network, other))
                assertEquals(ServiceResult.Unconfirmed, account(network, heading, other))
            }
            assertEquals(ServiceResult.Unconfirmed, account(ServiceNetwork.LIBERA, "Information on river (account other):"))
            assertEquals(ServiceResult.Unconfirmed, account(ServiceNetwork.ERGO, "river", "Account river has 0 registered channel(s)."))
        }

    @Test
    fun liberaInfoUsesCompleteGroupedNamesAndExactCountsOnly() =
        runTest {
            val result =
                account(
                    ServiceNetwork.LIBERA,
                    liberaNick,
                    "Registered : Dec 17 12:34:56 2026 +0000 (1h 0m 0s ago)",
                    "User reg.  : Dec 17 12:34:56 2025 +0000 (1y 0w 0d ago)",
                    "Logins from: active",
                    "Nicks      : river sun",
                    "Nicks      : comet moon",
                    "Email      : private@example.test",
                    "Channels   : 0 founder, 12 other",
                    "*** End of Info ***",
                ) as ServiceResult.AccountDetails
            assertEquals("Dec 17 12:34:56 2025 +0000", result.registeredAt)
            assertEquals(listOf("sun", "comet", "moon"), result.linkedNicks)
            assertEquals(0, result.founderChannelCount)
            assertEquals(12, result.otherChannelCount)
            assertNull(result.verified)
            val unsafe =
                account(
                    ServiceNetwork.LIBERA,
                    liberaNick,
                    "Registered : Dec 17 12:34:56 2026 +0000 (key ago)",
                    "Nicks      : river moon user@example.test",
                    "Channels   : 3 founder, 2 other pending",
                ) as ServiceResult.AccountDetails
            assertTrue(unsafe.linkedNicks.isEmpty())
            assertNull(unsafe.registeredAt)
            assertNull(unsafe.founderChannelCount)
            assertNull(unsafe.otherChannelCount)
            val partial = account(ServiceNetwork.LIBERA, liberaNick, "Nicks      : river moon") as ServiceResult.AccountDetails
            assertTrue(partial.linkedNicks.isEmpty())
        }

    @Test
    fun oftcInfoKeepsOnlyExplicitVerifiedStateAndCorroboratedPrimaryNames() =
        runTest {
            val links = "The following nicks are linked in to this account: "
            val primary = "The primary nickname for this account is sun."
            for (verified in listOf("YES", "NO")) {
                val result =
                    account(
                        ServiceNetwork.OFTC,
                        oftcNick,
                        "Time registered: Thu 17 Dec 2026 12:34:56 +0000 (2m 1d 12:00:00 ago)",
                        "Last quit message: secret",
                        "VERIFIED: $verified",
                        "${links}sun, moon",
                        primary,
                        "This nick is on the following channel access lists:",
                        "#private: MASTER",
                    ) as ServiceResult.AccountDetails
                assertEquals("river", result.account)
                assertEquals("Thu 17 Dec 2026 12:34:56 +0000", result.registeredAt)
                assertEquals(verified == "YES", result.verified)
                assertEquals("sun", result.primaryNick)
                assertEquals(listOf("sun", "moon"), result.linkedNicks)
                assertTrue(result.foundedChannels.isEmpty())
            }
            for (names in listOf("sun, moon,", "sun, river", "sun, SUN", "sun, https://test", "sun, host.example", "sun, key\u202e")) {
                val result = account(ServiceNetwork.OFTC, oftcNick, "VERIFIED: YES", "VERIFIED: NO", links + names, primary) as ServiceResult.AccountDetails
                assertNull(result.verified)
                assertNull(result.primaryNick)
                assertTrue(result.linkedNicks.isEmpty())
            }
            val missing = account(ServiceNetwork.OFTC, oftcNick, "Time registered: reset-link", "VERIFIED: ON") as ServiceResult.AccountDetails
            assertNull(missing.registeredAt)
            assertNull(missing.verified)
            assertNull(missing.primaryNick)
        }

    @Test
    fun ergoInfoRequiresMatchingUniqueCountedChannelsAndPlainAdditionalNicks() =
        runTest {
            val heading = "Account: river"
            val count = "Account river has 2 registered channel(s)."
            val channel = "Registered channel: #one"
            val result =
                account(
                    ServiceNetwork.ERGO,
                    heading,
                    "Registered at: Thu, 17 Dec 2026 12:34:56 UTC",
                    "Email address: private@example.test",
                    "Additional grouped nick: sun",
                    "Additional grouped nick: comet",
                    count,
                    channel,
                    "Registered channel: ##two",
                ) as ServiceResult.AccountDetails
            assertEquals("Thu, 17 Dec 2026 12:34:56 UTC", result.registeredAt)
            assertEquals(listOf("sun", "comet"), result.linkedNicks)
            assertEquals(listOf("#one", "##two"), result.foundedChannels)
            assertEquals(2, result.founderChannelCount)
            val mixedCase =
                performServiceTask(ServiceNetwork.ERGO, rules, "rivière", ServiceTask.Account) {
                    assertEquals("INFO", it)
                    listOf("Account: Rivière", "Additional grouped nick: 月", "Account rivière has 1 registered channel(s).", "Registered channel: #café")
                } as ServiceResult.AccountDetails
            assertEquals("Rivière", mixedCase.account)
            assertEquals(listOf("月"), mixedCase.linkedNicks)
            assertEquals(listOf("#café"), mixedCase.foundedChannels)
            val empty = account(ServiceNetwork.ERGO, heading, "Account river has 0 registered channel(s).") as ServiceResult.AccountDetails
            assertEquals(0, empty.founderChannelCount)
            val invalid =
                listOf(
                    listOf(count, channel),
                    listOf(count, channel, "Registered channel: #ONE"),
                    listOf(count, channel, "Registered channel: #two private"),
                    listOf(count, channel, "Registered channel: #user@host"),
                    listOf(count, channel, count),
                    listOf(count.replace("river", "other"), channel, "Registered channel: #two"),
                )
            for (rows in invalid) {
                val incomplete =
                    account(
                        ServiceNetwork.ERGO,
                        heading,
                        "Registered at: Thu, 17 Dec 2026 12:34:56 UTC token",
                        "Additional grouped nick: sun",
                        "Additional grouped nick: x!ident@host",
                        *rows.toTypedArray(),
                    ) as ServiceResult.AccountDetails
                assertTrue(incomplete.foundedChannels.isEmpty())
                assertNull(incomplete.founderChannelCount)
                assertNull(incomplete.registeredAt)
                assertTrue(incomplete.linkedNicks.isEmpty())
            }
        }

    @Test
    fun oftcOptionsComeOnlyFromMatchingInfoForStatusAndSettings() =
        runTest {
            val lines =
                listOf(
                    oftcHeader,
                    "TOPICLOCK: ON",
                    "PRIVATE: OFF",
                    "RESTRICTED: ON",
                    "VERBOSE: OFF",
                    "AUTOLIMIT: OFF",
                    "EXPIREBANS: ON",
                    "AUTOOP: ON",
                    "AUTOVOICE: OFF",
                    "AUTOSAVE: ON",
                    "LEAVEOPS: OFF",
                    "FLOODSERV: ON",
                )
            val expected =
                mapOf(
                    OftcChannelSetting.TOPIC_LOCK to true,
                    OftcChannelSetting.PRIVATE to false,
                    OftcChannelSetting.RESTRICTED to true,
                    OftcChannelSetting.VERBOSE to false,
                    OftcChannelSetting.AUTO_LIMIT to false,
                    OftcChannelSetting.EXPIRE_BANS to true,
                    OftcChannelSetting.AUTO_OP to true,
                    OftcChannelSetting.AUTO_VOICE to false,
                    OftcChannelSetting.AUTO_SAVE to true,
                    OftcChannelSetting.LEAVE_OPS to false,
                    OftcChannelSetting.FLOOD_SERV to true,
                )

            suspend fun read(command: String): List<String> {
                assertEquals("INFO #test", command)
                return lines
            }
            val signedOut = performServiceTask(ServiceNetwork.OFTC, rules, null, ServiceTask.Status("#test"), ::read) as ServiceResult.Registered
            val settings = performServiceTask(ServiceNetwork.OFTC, rules, "river", ServiceTask.Settings("#test"), ::read) as ServiceResult.Settings
            assertEquals(expected, signedOut.oftcSettings)
            assertEquals(expected, settings.oftcSettings)
            assertFalse(settings.editable)
            assertNull(settings.current)
        }

    @Test
    fun oftcOptionsRejectContradictionsNonBooleanValuesAndUnrelatedHeaders() =
        runTest {
            suspend fun load(vararg lines: String) =
                performServiceTask(ServiceNetwork.OFTC, rules, "river", ServiceTask.Settings("#test")) {
                    assertEquals("INFO #test", it)
                    lines.asList()
                }
            val other = "Channel information for #other"
            assertEquals(ServiceResult.Unconfirmed, load(other, "PRIVATE: OFF"))
            assertEquals(ServiceResult.Unconfirmed, load(oftcHeader, other, "PRIVATE: OFF"))
            val result =
                load(
                    oftcHeader,
                    "PRIVATE: ON",
                    "PRIVATE: OFF",
                    "PRIVATE: ON",
                    "RESTRICTED: ON key",
                    "TOPICLOCK: on",
                    "EXPIREBANS: 3600",
                    "Entry message: FLOODSERV: ON",
                    "AUTOOP: ON\u0003",
                    "VERBOSE: OFF",
                ) as ServiceResult.Settings
            assertEquals(mapOf(OftcChannelSetting.VERBOSE to false), result.oftcSettings)
        }

    @Test
    fun modeLocksAndArgumentsNeverReachStatusOrSettingsEvenWithBrokenOrFormattedModes() =
        runTest {
            for (network in listOf(ServiceNetwork.LIBERA, ServiceNetwork.OFTC)) {
                val libera = network == ServiceNetwork.LIBERA
                val heading = if (libera) "Information on #test:" else oftcHeader
                val safe = if (libera) "Founder    : river" else "Channel masters: river"
                val lines =
                    listOf(
                        heading,
                        safe,
                        "Mode lock  : +ntkl secret 10",
                        "Mode lock: +k secret",
                        "Mode lock: +k\u0002l\u0002 secret 50",
                        "Mode lock  : ++-bogus secret",
                        "Mode lock: secret",
                        "Flags      : GUARD Mode lock: +k secret",
                        "$safe\nMode lock: +k secret",
                    )
                val registered = performServiceTask(network, rules, null, ServiceTask.Status("#test")) { lines } as ServiceResult.Registered
                val settings = performServiceTask(network, rules, "river", ServiceTask.Settings("#test")) { lines } as ServiceResult.Settings
                assertEquals(listOf(safe), registered.details)
                assertEquals(listOf(safe), settings.details)
                assertFalse(settings.editable)
            }
        }
}
