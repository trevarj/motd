package io.github.trevarj.motd.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.db.inMemoryDb
import io.github.trevarj.motd.data.repo.NetworkRepositoryImpl
import io.github.trevarj.motd.data.sync.EventProcessor
import io.github.trevarj.motd.data.sync.MessageNotifier
import io.github.trevarj.motd.data.sync.TypingTrackerImpl
import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.proto.IrcCaseMapping
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Fool-set round-trip over the real DataStore repository (mirrors CertTrustStoreTest infra).
 * Regression cover for the add-to-fools crash: adding the same nick twice, adding an
 * un-normalized nick, and the friends/fools disjoint invariant must all be crash-free and stable.
 */
@RunWith(RobolectricTestRunner::class)
class FoolsRepositoryTest {
    private val repo = DataStoreSettingsRepository(ApplicationProvider.getApplicationContext<Context>())

    @Before
    fun resetPreferences() =
        runTest {
            ApplicationProvider.getApplicationContext<Context>().settingsDataStore.edit { it.clear() }
        }

    @Test
    fun accountMembershipUsesExactNetworkAndAccountWithoutChangingNickRules() =
        runTest {
            val optedIn = FoolPreferences(FoolsMode.HIDE, notifyMentions = true)
            repo.setFool("Canonical", true)
            repo.setFoolAccount(10, "Canonical", true)
            repo.setFoolAccount(11, "Canonical", true)
            repo.setFoolAccount(10, "canonical", true)
            repo.updateFoolAccount(10, "Canonical") { optedIn }
            repo.setFoolAccount(10, "Canonical", true)
            repo.updateFoolAccount(11, "missing") { error("A missing entry must not be edited") }

            assertEquals(
                mapOf(
                    10L to mapOf("Canonical" to optedIn, "canonical" to FoolPreferences()),
                    11L to mapOf("Canonical" to FoolPreferences()),
                ),
                repo.settings.first().foolAccounts,
            )
            assertTrue(repo.renameFool("canonical", "new-nick"))

            repo.setFoolAccount(10, "canonical", false)
            val saved = repo.settings.first()
            assertEquals(setOf("new-nick"), saved.fools)
            assertEquals(
                mapOf(10L to mapOf("Canonical" to optedIn), 11L to mapOf("Canonical" to FoolPreferences())),
                saved.foolAccounts,
            )
        }

    @Test
    fun removingBouncerChildAndDeletingLocalTreeOnlyClearTheirAccountRules() =
        runTest {
            val db = inMemoryDb()
            try {
                val dao = db.networkDao()
                val root =
                    NetworkEntity(
                        name = "soju",
                        role = NetworkRole.BOUNCER_ROOT,
                        host = "bnc.example",
                        port = 6697,
                        nick = "me",
                        username = "me",
                        realname = "Me",
                    )
                val parent = dao.insert(root)
                val child = root.copy(role = NetworkRole.BOUNCER_CHILD, parentId = parent, bouncerNetId = "42")
                val remotelyRemoved = dao.insert(child)
                val locallyRemoved = dao.insert(child.copy(bouncerNetId = "43"))
                val unrelated = dao.insert(root.copy(role = NetworkRole.DIRECT, host = "irc.example"))
                val accounts = mapOf("Exact" to FoolPreferences())
                listOf(parent, remotelyRemoved, locallyRemoved, unrelated).forEach { repo.setFoolAccount(it, "Exact", true) }

                val processor = EventProcessor(db, TypingTrackerImpl(), MessageNotifier.Noop, accountSettings = repo)
                processor.process(parent, IrcEvent.BouncerNetworkState("42", emptyMap()))
                assertEquals(mapOf(parent to accounts, locallyRemoved to accounts, unrelated to accounts), repo.settings.first().foolAccounts)

                NetworkRepositoryImpl(dao, accountSettings = repo).deleteNetwork(parent)
                assertEquals(mapOf(unrelated to accounts), repo.settings.first().foolAccounts)
            } finally {
                db.close()
            }
        }

    @Test
    fun corruptAccountOverridesDoNotEnableAlertsOrDiscardOtherNetworks() =
        runTest {
            ApplicationProvider.getApplicationContext<Context>().settingsDataStore.edit {
                it[PrefKeys.FOOL_ACCOUNTS] =
                    """
                    {
                      "4": {"Exact": {"visibility": "UNKNOWN", "notifyMentions": true}, "*": {}},
                      "5": {"Exact": {"visibility": "HIDE", "notifyMentions": true, "notifyDirectMessages": "true"}},
                      "6": false
                    }
                    """.trimIndent()
            }

            val saved = repo.settings.first()
            assertEquals(
                mapOf(
                    4L to mapOf("Exact" to FoolPreferences(notifyMentions = true)),
                    5L to mapOf("Exact" to FoolPreferences()),
                ),
                saved.foolAccounts,
            )
        }

    @Test
    fun blurMergeStaysBetweenDimmedAndCollapsedAndKeepsNotificationPermissionsIndependent() {
        val blurred = FoolPreferences(FoolsMode.BLUR, notifyMentions = true)
        assertEquals(FoolPreferences(FoolsMode.BLUR), blurred.merge(FoolPreferences(FoolsMode.DIMMED), FoolsMode.DIMMED))
        assertEquals(FoolPreferences(FoolsMode.COLLAPSE), blurred.merge(FoolPreferences(FoolsMode.COLLAPSE), FoolsMode.DIMMED))
    }

    @Test
    fun freshDefaultsAndFirstAddedFoolUseDimmed() =
        runTest {
            assertEquals(FoolsMode.DIMMED, Settings().foolsMode)
            assertEquals(FoolsMode.DIMMED, repo.settings.first().foolsMode)
            repo.setFool("alice", true)
            val settings = repo.settings.first()
            assertEquals(FoolsMode.DIMMED, settings.foolsMode)
            assertTrue(settings.foolPreferences.isEmpty())
        }

    @Test
    fun legacyPopulatedFallbackAndValidSavedModesSurvive() =
        runTest {
            val store = ApplicationProvider.getApplicationContext<Context>().settingsDataStore
            for (saved in listOf(null, "broken", "COLLAPSE", "HIDE", "DIMMED", "BLUR")) {
                store.edit {
                    it[PrefKeys.FOOL_NICKS] = encodeNickSet(setOf("alice"))
                    if (saved == null) it.remove(PrefKeys.FOOLS_MODE) else it[PrefKeys.FOOLS_MODE] = saved
                }
                val expected = saved?.let { runCatching { FoolsMode.valueOf(it) }.getOrNull() } ?: FoolsMode.COLLAPSE
                assertEquals(expected, repo.settings.first().foolsMode)
                repo.setFool("bob", true)
                assertEquals(expected, repo.settings.first().foolsMode)
            }
            store.edit {
                it.remove(PrefKeys.FOOL_NICKS)
                it[PrefKeys.FOOLS_MODE] = "broken"
            }
            assertEquals(FoolsMode.DIMMED, repo.settings.first().foolsMode)
        }

    @Test
    fun preferencesAreSparseIndependentAndMembershipOwned() =
        runTest {
            val selected = FoolPreferences(FoolsMode.BLUR, notifyMentions = true)
            repo.setFoolPreferences("missing", selected)
            assertTrue(
                repo.settings
                    .first()
                    .fools
                    .isEmpty(),
            )
            assertTrue(
                repo.settings
                    .first()
                    .foolPreferences
                    .isEmpty(),
            )
            repo.setFool("Alice", true)
            repo.setFoolPreferences(" ALICE ", selected)
            repo.setFool("alice", true)
            assertEquals(selected, repo.settings.first().foolPreferences["alice"])
            val dmOnly = FoolPreferences(notifyDirectMessages = true)
            repo.setFoolPreferences("alice", dmOnly)
            assertEquals(dmOnly, repo.settings.first().foolPreferences["alice"])
            repo.setFoolPreferences("alice", FoolPreferences())
            assertTrue(
                repo.settings
                    .first()
                    .foolPreferences
                    .isEmpty(),
            )
            repo.setFoolPreferences("alice", selected)
            repo.setFool("alice", false)
            assertTrue(
                repo.settings
                    .first()
                    .foolPreferences
                    .isEmpty(),
            )
            repo.setFool("alice", true)
            assertTrue(
                repo.settings
                    .first()
                    .foolPreferences
                    .isEmpty(),
            )
            repo.setFoolPreferences("alice", selected)
            repo.setFriend("alice", true)
            assertTrue(
                repo.settings
                    .first()
                    .foolPreferences
                    .isEmpty(),
            )
            assertFalse("alice" in repo.settings.first().fools)
        }

    @Test
    fun inheritedModeRemainsLiveAndExplicitModeSurvivesGlobalChanges() =
        runTest {
            repo.setFool("alice", true)
            repo.setFool("bob", true)
            repo.setFoolPreferences("alice", FoolPreferences(notifyMentions = true))
            repo.setFoolPreferences("bob", FoolPreferences(FoolsMode.COLLAPSE))
            for (mode in FoolsMode.entries) {
                repo.setFoolsMode(mode)
                val policy =
                    io.github.trevarj.motd.data.visibility.MessageVisibilityPolicy(
                        io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
                            .from(repo.settings.first()),
                    )
                assertEquals(mode, policy.foolPreferences(null, "alice")?.visibility)
                assertEquals(FoolsMode.COLLAPSE, policy.foolPreferences(null, "bob")?.visibility)
            }
        }

    @Test
    fun renameFoolMovesExplicitAndInheritedOverridesUsingGlobalNickKeys() =
        runTest {
            val explicit = FoolPreferences(FoolsMode.DIMMED, notifyDirectMessages = true)
            val inherited = FoolPreferences(notifyMentions = true)
            val unrelated = FoolPreferences(FoolsMode.HIDE)
            repo.setFoolsMode(FoolsMode.DIMMED)
            repo.setFriend("friend", true)
            repo.setFool("old[", true)
            repo.setFool("alice", true)
            repo.setFool("other", true)
            repo.setFoolPreferences("old[", explicit)
            repo.setFoolPreferences("alice", inherited)
            repo.setFoolPreferences("other", unrelated)

            assertTrue(repo.renameFool(" OLD[ ", " Old{ "))
            assertTrue(repo.renameFool(" ALICE ", " NewNick "))

            val settings = repo.settings.first()
            assertEquals(setOf("old{", "newnick", "other"), settings.fools)
            assertEquals(mapOf("old{" to explicit, "newnick" to inherited, "other" to unrelated), settings.foolPreferences)
            assertEquals(FoolsMode.DIMMED, settings.foolsMode)
            assertEquals(setOf("friend"), settings.friends)
        }

    @Test
    fun renameFoolWithoutOverrideKeepsLegacyVisibilityAndDoesNotAdoptOrphans() =
        runTest {
            val store = ApplicationProvider.getApplicationContext<Context>().settingsDataStore
            store.edit {
                it[PrefKeys.FOOL_NICKS] = encodeNickSet(setOf("old"))
                it[PrefKeys.FOOL_PREFERENCES] = encodeFoolPreferences(mapOf("new" to FoolPreferences(notifyMentions = true)))
            }

            assertTrue(repo.renameFool("old", "new"))

            val settings = repo.settings.first()
            assertEquals(setOf("new"), settings.fools)
            assertEquals(emptyMap<String, FoolPreferences>(), settings.foolPreferences)
            assertEquals(FoolsMode.COLLAPSE, settings.foolsMode)
            assertFalse(PrefKeys.FOOLS_MODE in store.data.first())
        }

    @Test
    fun renameFoolRejectsConflictsUnchangedKeysAndStaleSourcesWithoutWrites() =
        runTest {
            val store = ApplicationProvider.getApplicationContext<Context>().settingsDataStore
            repo.setFool("alice", true)
            repo.setFoolPreferences("alice", FoolPreferences(FoolsMode.BLUR, notifyMentions = true))
            repo.setFool("bob", true)
            repo.setFoolPreferences("bob", FoolPreferences(notifyDirectMessages = true))
            repo.setFriend("carol", true)
            repo.setFool("stale", true)
            repo.setFool("stale", false)
            val before = store.data.first()

            for ((nick, replacement) in listOf("alice" to " BOB ", "alice" to " CAROL ", "alice" to " ALICE ", "stale" to "new")) {
                assertFalse(repo.renameFool(nick, replacement))
                assertEquals(before, store.data.first())
            }
        }

    @Test
    fun rulesAwareEditingAndRekeyMergeConservativelyInEitherOrder() =
        runTest {
            val rules = IrcIdentityRules(IrcCaseMapping.Rfc1459)
            for (reverse in listOf(false, true)) {
                val keys = if (reverse) listOf("nick{", "nick[") else listOf("nick[", "nick{")
                for (key in keys) repo.setFool(key, true)
                repo.setFoolPreferences("nick[", FoolPreferences(FoolsMode.HIDE, notifyMentions = true))
                repo.setFoolPreferences("nick{", FoolPreferences(FoolsMode.DIMMED, notifyDirectMessages = true))
                repo.setFool("NICK[", true, rules)
                assertEquals(setOf("nick["), repo.settings.first().fools)
                assertEquals(FoolPreferences(FoolsMode.HIDE), repo.settings.first().foolPreferences["nick["])
                val selected = FoolPreferences(FoolsMode.COLLAPSE, notifyMentions = true)
                repo.setFoolPreferences("NICK{", selected, rules)
                assertEquals(mapOf("nick[" to selected), repo.settings.first().foolPreferences)
                repo.setFool("NICK{", true, rules)
                assertEquals(mapOf("nick{" to selected), repo.settings.first().foolPreferences)
                repo.setFriend("nick[", true, rules)
                assertTrue(
                    repo.settings
                        .first()
                        .foolPreferences
                        .isEmpty(),
                )
                assertTrue(
                    repo.settings
                        .first()
                        .fools
                        .isEmpty(),
                )
                repo.setFool("inherit[", true)
                val inherited = FoolPreferences(notifyMentions = true)
                repo.setFoolPreferences("inherit[", inherited)
                repo.setFool("inherit{", true, rules)
                assertEquals(mapOf("inherit{" to inherited), repo.settings.first().foolPreferences)
                repo.setFool("inherit[", false, rules)
                assertTrue(
                    repo.settings
                        .first()
                        .foolPreferences
                        .isEmpty(),
                )
            }
        }

    @Test
    fun corruptPreferencesFailClosedPerRecordAndUnknownVisibilityInherits() =
        runTest {
            val store = ApplicationProvider.getApplicationContext<Context>().settingsDataStore
            store.edit {
                it[PrefKeys.FOOL_NICKS] = encodeNickSet(setOf("alice", "bob", "carol", "dave"))
                it[PrefKeys.FOOL_PREFERENCES] =
                    """{"alice":{"visibility":"FUTURE","notifyMentions":true},"bob":{"notifyMentions":"true"},"carol":false,"dave":{"notifyDirectMessages":true,"notifyMentions":17},"orphan":{"notifyMentions":true}}"""
            }
            assertEquals(mapOf("alice" to FoolPreferences(notifyMentions = true)), repo.settings.first().foolPreferences)
            for (raw in listOf(
                """{" ALICE ":{"notifyMentions":true},"alice":{"notifyMentions":"true"}}""",
                """{"alice":{"notifyMentions":"true"}," ALICE ":{"notifyMentions":true}}""",
            )) {
                store.edit { it[PrefKeys.FOOL_PREFERENCES] = raw }
                assertTrue(
                    repo.settings
                        .first()
                        .foolPreferences
                        .isEmpty(),
                )
            }
            store.edit { it[PrefKeys.FOOL_PREFERENCES] = """["bad top level"]""" }
            assertTrue(
                repo.settings
                    .first()
                    .foolPreferences
                    .isEmpty(),
            )
            store.edit { it[PrefKeys.FOOL_PREFERENCES] = "{" }
            assertTrue(
                repo.settings
                    .first()
                    .foolPreferences
                    .isEmpty(),
            )
        }

    @Test
    fun addFool_thenObserved() =
        runTest {
            repo.setFool("Alice", true)
            assertTrue("alice" in repo.settings.first().fools)
        }

    /** Adding the same fool twice must be idempotent, not crash or duplicate. */
    @Test
    fun addSameFoolTwice_isIdempotent() =
        runTest {
            repo.setFool("Bob", true)
            repo.setFool("bob", true) // same nick, un-normalized second time
            val fools = repo.settings.first().fools
            assertEquals(setOf("bob"), fools)
        }

    /** Un-normalized input is stored normalized so membership checks match the UI's normalizeNick. */
    @Test
    fun addFool_normalizesNick() =
        runTest {
            repo.setFool("  CaRoL  ", true)
            assertTrue("carol" in repo.settings.first().fools)
        }

    /** Adding a fool drops it from friends (disjoint invariant), and vice versa. */
    @Test
    fun foolAndFriendAreDisjoint() =
        runTest {
            repo.setFriend("dave", true)
            repo.setFool("dave", true)
            val s = repo.settings.first()
            assertTrue("dave" in s.fools)
            assertFalse("dave" in s.friends)

            repo.setFriend("dave", true)
            val s2 = repo.settings.first()
            assertTrue("dave" in s2.friends)
            assertFalse("dave" in s2.fools)
        }

    /** Removing a fool that was never added must not crash and leaves the set empty. */
    @Test
    fun removeMissingFool_isNoop() =
        runTest {
            repo.setFool("ghost", false)
            assertFalse("ghost" in repo.settings.first().fools)
        }

    @Test
    fun rulesAwareMutationRemovesEquivalentStoredEntryAndKeepsSetsDisjoint() =
        runTest {
            val rfc = IrcIdentityRules(IrcCaseMapping.Rfc1459)
            val strict = IrcIdentityRules(IrcCaseMapping.Rfc1459Strict)
            repo.setFriend("Social[Fixture", true)
            repo.setFriend("Social{Fixture", true)

            repo.setFool("social{fixture", true, rfc)

            val moved = repo.settings.first()
            assertFalse(moved.friends.any { rfc.normalize(it) == rfc.normalize("social[fixture") })
            assertTrue(rfc.matchesConfiguredNick("social[fixture", moved.fools))

            repo.setFool("SOCIAL[FIXTURE", false, rfc)
            assertFalse(rfc.matchesConfiguredNick("social{fixture", repo.settings.first().fools))

            repo.setFriend("Strict~Fixture", true, strict)
            repo.setFool("strict^fixture", true, strict)
            val distinct = repo.settings.first()
            assertTrue(strict.matchesConfiguredNick("strict~fixture", distinct.friends))
            assertTrue(strict.matchesConfiguredNick("strict^fixture", distinct.fools))
        }
}
