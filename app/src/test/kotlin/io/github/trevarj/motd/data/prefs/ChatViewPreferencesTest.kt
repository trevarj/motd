package io.github.trevarj.motd.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChatViewPreferencesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = context.settingsDataStore

    private fun withViews(block: suspend (ChatViewPreferences) -> Unit) =
        runTest {
            val original = store.data.first()[CHAT_VIEWS_KEY]
            try {
                store.edit { it.remove(CHAT_VIEWS_KEY) }
                block(ChatViewPreferences(context))
            } finally {
                store.edit {
                    if (original == null) it.remove(CHAT_VIEWS_KEY) else it[CHAT_VIEWS_KEY] = original
                }
            }
        }

    @Test
    fun `default order and scoped custom rules survive reopening and deletion resets the default`() =
        withViews { views ->
            assertEquals(ChatViewsState(), views.state.first())
            val rules =
                ChatViewRules(
                    type = ChatViewType.CHANNELS,
                    activity = ChatViewActivity.MENTIONS,
                    order = ChatViewOrder.NAME,
                    mute = ChatViewMute.MUTED,
                    priority = ChatViewPriority.PINNED,
                    folder = ChatViewFolder.IN_FOLDER,
                    latest = ChatViewLatest.VOICE,
                    groupBy = ChatViewGrouping.NETWORK_THEN_CHAT_TYPE,
                )
            val voice = SavedChatView("voice", "Quoted \"Voice\"", rules, networkId = 42)
            val work = SavedChatView("work", "Work", BuiltInChatView.DMS_ONLY.rules)
            val order = listOf(BuiltInChatView.ALL) + BuiltInChatView.entries.drop(1).reversed()
            views.update { it.copy(builtIns = order, custom = listOf(voice, work), defaultId = voice.id) }
            val reopened = ChatViewPreferences(context)
            val restored = reopened.state.first()
            assertEquals(ChatViewsState(voice.id, order, listOf(voice, work)), restored)
            assertEquals(rules, restored.rulesFor(restored.defaultId))
            assertEquals(42L, restored.networkFor(restored.defaultId))
            reopened.update { it.copy(custom = it.custom.filterNot { view -> view.id == voice.id }) }
            assertEquals(ChatViewsState(builtIns = order, custom = listOf(work)), views.state.first())
            views.update { it.copy(defaultId = BuiltInChatView.NEEDS_ATTENTION.id) }
            assertEquals(BuiltInChatView.NEEDS_ATTENTION.id, reopened.state.first().defaultId)
            views.update { it.copy(defaultId = voice.id) }
            assertEquals(BuiltInChatView.ALL.id, reopened.state.first().defaultId)
        }

    @Test
    fun `v1 active custom becomes the default without losing ordering or bot overrides`() =
        withViews { views ->
            store.edit {
                it[CHAT_VIEWS_KEY] =
                    """{"activeId":"work","builtIns":["all","bots","needs_attention","channels_only","dms_first","dms_only"],"custom":[{"id":"work","name":"Work","rules":{"type":"DMS"}}],"botOverrides":{"2":false}}"""
            }
            val migrated = views.state.first()
            assertEquals("work", migrated.defaultId)
            assertEquals(listOf(SavedChatView("work", "Work", BuiltInChatView.DMS_ONLY.rules)), migrated.custom)
            assertEquals(
                listOf("all", "bots", "unread", "needs_attention", "channels_only", "dms_first", "dms_only", "needs_sending_attention", "drafts"),
                migrated.builtIns.map { it.id },
            )
            assertEquals(mapOf(2L to false), migrated.botOverrides)
            val reordered = migrated.builtIns - BuiltInChatView.UNREAD + BuiltInChatView.UNREAD
            views.update { it.copy(defaultId = BuiltInChatView.UNREAD.id, builtIns = reordered) }
            assertEquals(migrated.copy(defaultId = "unread", builtIns = reordered), ChatViewPreferences(context).state.first())
        }

    @Test
    fun `pinned tabs retain ordered valid ids across renaming reordering and deletion`() =
        withViews { views ->
            store.edit {
                it[CHAT_VIEWS_KEY] =
                    """
                    {
                      "defaultId":"work",
                      "custom":[{"id":"work","name":"Work","rules":{}},{"id":"bad","name":"","rules":{}}],
                      "pinnedIds":["unread","work","bad",false,null,{},"unread","missing","all","work"]
                    }
                    """.trimIndent()
            }
            val saved = views.state.first()
            assertEquals(listOf("unread", "work", "all"), saved.pinnedIds)
            val renamed = saved.custom.single().copy(name = "Projects")
            val pins = listOf("work", "all", "unread")
            views.update { it.copy(custom = listOf(renamed), pinnedIds = pins + listOf("work", "missing")) }
            val reopened = ChatViewPreferences(context)
            assertEquals(saved.copy(custom = listOf(renamed), pinnedIds = pins), reopened.state.first())
            reopened.update { it.copy(custom = emptyList()) }
            assertEquals(ChatViewsState(pinnedIds = listOf("all", "unread")), views.state.first())
        }

    @Test
    fun `independent writers apply their transforms to the latest saved state`() =
        withViews { views ->
            val other = ChatViewPreferences(context)
            val custom = SavedChatView("chats", "Chats", ChatViewRules(type = ChatViewType.DMS))
            coroutineScope {
                launch { views.update { it.copy(custom = it.custom + custom) } }
                launch { other.update { it.copy(defaultId = BuiltInChatView.CHANNELS_ONLY.id) } }
            }
            assertEquals(ChatViewsState(BuiltInChatView.CHANNELS_ONLY.id, custom = listOf(custom)), views.state.first())
        }

    @Test
    fun `unknown and malformed records do not erase valid siblings or shadow built ins`() =
        withViews { views ->
            store.edit {
                it[CHAT_VIEWS_KEY] =
                    """
                    {
                      "activeId":"bad",
                      "builtIns":["channels_only","unknown","all","channels_only",false,"dms_only"],
                      "custom":[
                        {"id":"bad","name":"Invalid","rules":{"type":"UNKNOWN"}},
                        null,
                        {"id":"all","name":"Override","rules":{"type":"DMS"}},
                        {"id":"","name":"Empty ID","rules":{}},
                        {"id":"with spaces","name":"Bad ID","rules":{}},
                        {"id":"blank","name":" ","rules":{}},
                        {"id":"control","name":"Two\nLines","rules":{}},
                        {"id":"long","name":"${"x".repeat(CHAT_VIEW_NAME_LIMIT + 1)}","rules":{}},
                        {"id":"ok","name":"  Triage  ","rules":{"activity":"MENTIONS","futureOption":true}},
                        {"id":"ok","name":"Duplicate","rules":{}},
                        {"id":"other","name":"Other","rules":{}}
                      ]
                    }
                    """.trimIndent()
            }
            val state = views.state.first()
            assertEquals("all", state.defaultId)
            assertEquals(ChatViewRules(), state.rulesFor(state.defaultId))
            val requested = listOf(BuiltInChatView.ALL, BuiltInChatView.CHANNELS_ONLY, BuiltInChatView.DMS_ONLY)
            assertEquals(requested + (BuiltInChatView.entries - requested.toSet()), state.builtIns)
            assertEquals(
                listOf(
                    SavedChatView("ok", "Triage", ChatViewRules(activity = ChatViewActivity.MENTIONS)),
                    SavedChatView("other", "Other", ChatViewRules()),
                ),
                state.custom,
            )
        }

    @Test
    fun `legacy grouping migrates independently and never supersedes explicit grouping`() =
        withViews { views ->
            store.edit {
                it[CHAT_VIEWS_KEY] =
                    """
                    {"defaultId":"old","pinnedIds":["old"],"custom":[
                      {"id":"old","name":"Old","networkId":7,"rules":{"groupByType":true,"order":"CHANNELS_FIRST"}},
                      {"id":"off","name":"Off","rules":{"groupByType":false}},
                      {"id":"new","name":"New","rules":{"groupByType":true,"groupBy":"NETWORK"}}
                    ]}
                    """.trimIndent()
            }
            val saved = views.state.first()
            assertEquals(ChatViewRules(order = ChatViewOrder.CHANNELS_FIRST, groupBy = ChatViewGrouping.CHAT_TYPE), saved.rulesFor(saved.defaultId))
            assertEquals(7L, saved.networkFor("old"))
            assertEquals(ChatViewGrouping.NONE, saved.rulesFor("off")?.groupBy)
            assertEquals(ChatViewGrouping.NETWORK, saved.rulesFor("new")?.groupBy)
            views.update { it.copy(pinnedIds = it.pinnedIds + "new") }
            assertEquals(saved.copy(pinnedIds = listOf("old", "new")), ChatViewPreferences(context).state.first())
        }

    @Test
    fun `legacy bot views keep their scope and rules alongside independent filters and invalid siblings`() =
        withViews { views ->
            store.edit {
                it[CHAT_VIEWS_KEY] =
                    """
                    {
                      "defaultId":"services",
                      "builtIns":["all","bots","unread"],
                      "custom":[
                        {"id":"bad","name":"Invalid","rules":{"type":"BOTS","activity":"UNKNOWN"}},
                        {"id":"services","name":"Services","networkId":42,"rules":{"type":"BOTS","activity":"UNREAD","order":"NAME","groupByType":true}},
                        {"id":"unknown","name":"Unknown","rules":{"bots":"UNKNOWN"}},
                        {"id":"other","name":"Other","rules":{"type":"DMS"}}
                      ],
                      "botOverrides":{"2":false,"3":true}
                    }
                    """.trimIndent()
            }
            val migrated = views.state.first()
            val rules = ChatViewRules(bots = ChatViewBots.ONLY, activity = ChatViewActivity.UNREAD, order = ChatViewOrder.NAME, groupBy = ChatViewGrouping.CHAT_TYPE)
            assertEquals("services", migrated.defaultId)
            assertEquals(listOf("all", "bots", "unread"), migrated.builtIns.take(3).map { it.id })
            assertEquals(ChatViewRules(bots = ChatViewBots.ONLY), migrated.rulesFor("bots"))
            assertEquals(listOf(SavedChatView("services", "Services", rules, 42), SavedChatView("other", "Other", BuiltInChatView.DMS_ONLY.rules)), migrated.custom)
            assertEquals(mapOf(2L to false, 3L to true), migrated.botOverrides)
            views.update { it.copy(defaultId = "bots") }
            assertEquals(migrated.copy(defaultId = "bots"), ChatViewPreferences(context).state.first())
        }

    @Test
    fun `bot additions and exclusions survive changing the default`() =
        withViews { views ->
            val overrides = mapOf(9L to true, 7L to false)
            val saved = SavedChatView("dms-unread", "Unread DMs", ChatViewRules(type = ChatViewType.DMS, bots = ChatViewBots.EXCLUDE, activity = ChatViewActivity.UNREAD))
            views.update {
                it.copy(custom = listOf(saved), botOverrides = overrides + (0L to true), defaultId = BuiltInChatView.BOTS.id)
            }
            val reopened = ChatViewPreferences(context)
            assertEquals(ChatViewsState(defaultId = "bots", custom = listOf(saved), botOverrides = overrides), reopened.state.first())
            reopened.update { it.copy(defaultId = saved.id) }
            assertEquals(saved.rules, views.state.first().rulesFor(saved.id))
            assertEquals(overrides, views.state.first().botOverrides)
        }

    @Test
    fun `bot overrides require positive room ids and real boolean values`() =
        withViews { views ->
            store.edit {
                it[CHAT_VIEWS_KEY] =
                    """
                    {
                      "activeId":"bots",
                      "botOverrides":{
                        "1":true, "2":false, "0":true, "-1":true, "n/a":false, "9999999999999999999999":true,
                        "3":"true", "4":0, "5":null, "6":[], "7":{}, "8":"false"
                      }
                    }
                    """.trimIndent()
            }
            assertEquals(ChatViewsState(defaultId = "bots", botOverrides = mapOf(1L to true, 2L to false)), views.state.first())
        }

    @Test
    fun `invalid documents recover to all and allow subsequent updates`() =
        withViews { views ->
            for (raw in listOf("{", "[]", "null", "{\"activeId\":\"deleted\",\"custom\":false}")) {
                store.edit { it[CHAT_VIEWS_KEY] = raw }
                assertEquals(ChatViewsState(), views.state.first())
            }
            views.update { it.copy(defaultId = BuiltInChatView.DMS_FIRST.id) }
            assertEquals(BuiltInChatView.DMS_FIRST.id, views.state.first().defaultId)
        }
}
