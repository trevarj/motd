package io.github.trevarj.motd.ui.feed

import androidx.paging.PagingData
import io.github.trevarj.motd.data.db.SearchHit
import io.github.trevarj.motd.data.db.network
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.PresenceMode
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GlobalFeedViewModelTest {
    @Test
    fun changingTheSpec_rebuildsThePager_whileAnEqualSpecKeepsIt() =
        runTest {
            val specs = MutableStateFlow(MessageVisibilitySpec())
            var generations = 0
            val pages =
                globalFeedPages(
                    source = {
                        generations++
                        flowOf(PagingData.empty<SearchHit>())
                    },
                    specs = specs,
                )
            val job =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    pages.collect()
                }
            runCurrent()
            assertEquals(1, generations)

            // An equal value republished is not a spec change.
            specs.value = MessageVisibilitySpec()
            runCurrent()
            assertEquals(1, generations)

            specs.value = MessageVisibilitySpec(fools = setOf("motdadb2"), foolsMode = FoolsMode.HIDE)
            runCurrent()
            assertEquals(2, generations)

            job.cancel()
        }

    /**
     * The global feed query reads fool membership only, so toggling the presence or fools-mode
     * prefs must not tear the Pager down and drop the reader's scroll position.
     */
    @Test
    fun aSpecChangeTheQueryDoesNotReadKeepsThePagerAndItsScrollPosition() =
        runTest {
            val specs = MutableStateFlow(MessageVisibilitySpec(fools = setOf("motdadb2")))
            var generations = 0
            val pages =
                globalFeedPages(
                    source = {
                        generations++
                        flowOf(PagingData.empty<SearchHit>())
                    },
                    specs = specs,
                )
            val job =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    pages.collect()
                }
            runCurrent()
            assertEquals(1, generations)

            specs.value =
                specs.value.copy(
                    presenceMode = PresenceMode.HIDDEN,
                    foolsMode = FoolsMode.HIDE,
                    revealHiddenFools = true,
                )
            runCurrent()
            assertEquals(1, generations)

            // A membership change still rebuilds it.
            specs.value = specs.value.copy(fools = setOf("someone-else"))
            runCurrent()
            assertEquals(2, generations)

            job.cancel()
        }

    @Test
    fun activityProjectionRetainsPermissionsAndVisibilityButGlobalFeedKeepsNarrowMembershipProjection() =
        runTest {
            val specs = MutableStateFlow(MessageVisibilitySpec(fools = setOf("b")))
            val activityGenerations = mutableListOf<MessageVisibilitySpec>()
            var allGenerations = 0
            val activity =
                globalFeedPages(
                    source = { spec ->
                        activityGenerations += spec
                        flowOf(PagingData.empty<SearchHit>())
                    },
                    specs = specs,
                    activity = true,
                )
            val all =
                globalFeedPages(
                    source = {
                        allGenerations++
                        flowOf(PagingData.empty<SearchHit>())
                    },
                    specs = specs,
                )
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { activity.collect() }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { all.collect() }
            runCurrent()
            assertEquals(1, activityGenerations.size)
            specs.value = specs.value.copy(foolPreferences = mapOf("b" to FoolPreferences(FoolsMode.COLLAPSE, notifyMentions = true)))
            runCurrent()
            assertEquals(2, activityGenerations.size)
            assertEquals(specs.value.foolPreferences, activityGenerations.last().foolPreferences)
            specs.value = specs.value.copy(foolPreferences = mapOf("b" to FoolPreferences(FoolsMode.COLLAPSE)))
            runCurrent()
            assertEquals(3, activityGenerations.size)
            specs.value = specs.value.copy(foolsMode = FoolsMode.HIDE)
            runCurrent()
            assertEquals(4, activityGenerations.size)
            specs.value = specs.value.copy(presenceMode = PresenceMode.HIDDEN, showRedactedMessages = false, revealHiddenFools = true)
            runCurrent()
            assertEquals(4, activityGenerations.size)
            assertEquals(1, allGenerations)

            specs.value = specs.value.copy(foolAccounts = mapOf(1L to mapOf("account" to FoolPreferences())))
            runCurrent()
            assertEquals(5, activityGenerations.size)
            assertEquals(2, allGenerations)
            val customized = mapOf(1L to mapOf("account" to FoolPreferences(FoolsMode.HIDE, notifyDirectMessages = true)))
            specs.value = specs.value.copy(foolAccounts = customized)
            runCurrent()
            assertEquals(6, activityGenerations.size)
            assertEquals(customized, activityGenerations.last().foolAccounts)
            assertEquals(2, allGenerations)
        }

    @Test
    fun rowsNameTheirNetworkOnlyOnceMoreThanOneExists() =
        runTest {
            val networks =
                flowOf(
                    emptyList(),
                    listOf(network("libera")),
                    listOf(network("libera"), network("oftc")),
                )

            assertEquals(listOf(false, false, true), showsNetworkName(networks).toList())
        }
}
