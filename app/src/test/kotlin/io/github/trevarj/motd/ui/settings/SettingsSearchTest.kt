package io.github.trevarj.motd.ui.settings

import io.github.trevarj.motd.attachment.AttachmentBackend
import io.github.trevarj.motd.attachment.PasteBackendConfig
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.ui.nav.NetworkSettingsTarget
import io.github.trevarj.motd.ui.nav.SettingsTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en")
class SettingsSearchTest {
    @Test
    fun `search matches title summary and keywords case insensitively with title prefix first`() {
        val entries =
            listOf(
                entry("Media previews", "Download images", "photos"),
                entry("Preview links", "Metadata", "media"),
                entry("Images", "Media previews", "photos"),
            )

        assertEquals(listOf("Media previews", "Images", "Preview links"), searchSettings("MEDIA", entries).map { it.title })
        assertEquals(listOf("Images", "Media previews"), searchSettings("photos", entries).map { it.title })
    }

    @Test
    fun `static keywords map to exact typed targets`() {
        val entries =
            buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle) +
                entry("Unrelated result", "", "bold encrypted tabs unassigned")

        listOf(
            "app language" to SettingsSearchDestination.Language,
            "bold" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.COMPOSER_FORMATTING),
            "microphone record" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.VOICE_MESSAGE_BUTTON),
            "user menu tap" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.NICKNAME_TAP_ACTION),
            "encrypted" to SettingsSearchDestination.Page(SettingsSearchPage.BACKUP, SettingsTarget.EXPORT_BACKUP),
            "emoji" to SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.APPEARANCE_EMOJI),
            "openmoji" to SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.APPEARANCE_EMOJI),
            "tabs" to SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.FOLDER_LAYOUT),
            "bubble background" to SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.BUBBLE_COLORS),
            "authored palette" to SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.ADJUST_PALETTE_READABILITY),
            "readability" to SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.ADJUST_PALETTE_READABILITY),
            "unassigned" to SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.SHOW_FOLDER_CHATS_IN_ALL),
            "orthodox pascha" to SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.SEASONAL_WORDMARKS),
            "dickord" to SettingsSearchDestination.Page(SettingsSearchPage.LABS, SettingsTarget.DICKORD),
            "aggressive lazy" to SettingsSearchDestination.Page(SettingsSearchPage.HISTORY, SettingsTarget.HISTORY_SYNC_MODE),
            "swipe" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.CHAT_LIST_SWIPE),
            "last message preview" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.CHAT_LIST_MESSAGES_ONLY),
            "channel modes" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.MODE_CHANGES),
            "mirc spoiler" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.REVEAL_SAME_COLOR_IRC_TEXT),
            "reply swipe" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.SWIPE_TO_REPLY),
            "replies feed" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.MENTIONS),
            "mentions drawer" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.MENTIONS_LOCATION),
            "activity keyword highlight" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.MENTIONS),
            "activity keyword highlight" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.KEYWORD_HIGHLIGHTS),
            "ircv3 typing" to SettingsSearchDestination.Page(SettingsSearchPage.SECURITY, SettingsTarget.SEND_TYPING),
            "blur reveal" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.FOOLS_MODE),
            "channel privilege prefixes" to SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.CHANNEL_PREFIXES),
            "exif" to SettingsSearchDestination.Page(SettingsSearchPage.UPLOADS, SettingsTarget.UPLOAD_METADATA),
        ).forEach { (query, destination) ->
            assertEquals(destination, searchSettings(query, entries).single { it.destination == destination }.destination)
        }
    }

    @Test
    fun embeddedDeliveryIsSearchableByGoogleAndUnifiedPushWithoutAdvertisingItInStock() {
        val embedded = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle, usesGooglePush = true)
        val external = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val target = SettingsSearchDestination.Page(SettingsSearchPage.DELIVERY, SettingsTarget.UNIFIED_PUSH)
        assertEquals(target, searchSettings("FCM", embedded).single().destination)
        assertEquals(target, searchSettings("UnifiedPush", embedded).single { it.destination == target }.destination)
        assertFalse(searchSettings("FCM", external).any { it.destination == target })
    }

    @Test
    fun testAlertIsSearchableByItsVisibleTitle() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val result = searchSettings("Test this alert", entries).first()
        assertEquals("Test This Alert", result.title)
        assertEquals(SettingsSearchDestination.Page(SettingsSearchPage.DELIVERY, SettingsTarget.TEST_ALERT), result.destination)
    }

    @Test
    fun removedLabsFeatureIsNotSearchable() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        assertTrue(searchSettings("agentwire", entries).isEmpty())
        assertTrue(searchSettings("harness", entries).isEmpty())
        assertTrue(entries.any { it.destination == SettingsSearchDestination.Page(SettingsSearchPage.LABS, SettingsTarget.GESTURES) })
        assertTrue(entries.any { it.destination == SettingsSearchDestination.Page(SettingsSearchPage.LABS, SettingsTarget.GLOBAL_FEED) })
    }

    @Test
    fun composerStyleKeywordsOpenAppearanceInputStyle() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val destination = SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.COMPOSER_STYLE)

        listOf("input", "composer", "default", "large", "nickname", "nick", "compact", "pill", "floating").forEach { query ->
            assertEquals(destination, searchSettings(query, entries).single { it.destination == destination }.destination)
        }
    }

    @Test
    fun typingTrailIsSearchableByTitleAndCursorAnimation() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val destination = SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.COMPOSER_CARET_TRAIL)

        assertEquals(destination, searchSettings("Typing trail", entries).first().destination)
        assertEquals(destination, searchSettings("cursor animation", entries).single().destination)
    }

    @Test
    fun nickMentionStyleQueriesOpenGlobalAppearanceControl() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val destination = SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.NICK_MENTION_STYLE)
        for (query in listOf("nick mention style", "nickname mentions", "chip", "bold")) {
            assertEquals(destination, searchSettings(query, entries).single { it.destination == destination }.destination)
        }
    }

    @Test
    fun typingPlacementQueriesOpenTypedAppearanceControl() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val destination = SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.TYPING_INDICATOR_PLACEMENT)
        for (query in listOf("typing position", "above composer", "header")) {
            assertEquals(destination, searchSettings(query, entries).single { it.destination == destination }.destination)
        }
    }

    @Test
    fun messageBackgroundOpacityQueriesOpenTheirTypedAppearanceControl() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val destination = SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.MESSAGE_BACKGROUND_OPACITY)
        for (query in listOf("message background opacity", "transparency", "compact opacity", "two line opacity")) {
            assertEquals(destination, searchSettings(query, entries).single { it.destination == destination }.destination)
        }
    }

    @Test
    fun messageBackgroundBlurQueriesOpenTheirIndependentTypedControl() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val destination = SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.MESSAGE_BACKGROUND_BLUR)
        for (query in listOf("message background blur", "wallpaper backdrop", "blur intensity", "compact blur", "two line blur")) {
            assertEquals(destination, searchSettings(query, entries).single { it.destination == destination }.destination)
        }
    }

    @Test
    fun linkedGlobalSlidersQueriesOpenEffectsSubcategory() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val destination = SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.SURFACE_EFFECTS)
        for (query in listOf("link all opacity sliders", "link all blur sliders", "global transparency", "floating buttons blur")) {
            assertEquals(destination, searchSettings(query, entries).single { it.destination == destination }.destination)
        }
    }

    @Test
    fun surfaceShapeQueriesOpenTheirTypedAppearanceTargets() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        listOf(
            SettingsTarget.INPUT_SHAPE to listOf("input corners", "composer roundness", "input 28"),
            SettingsTarget.AVATAR_SHAPE to listOf("avatar shape", "profile image shape", "channel corners", "network roundness", "people circles"),
            SettingsTarget.CHAT_CARD_SHAPE to listOf("chat card corners", "list roundness", "archive shape", "chat card 16"),
            SettingsTarget.MEDIA_SHAPE to listOf("media corners", "image corners", "video shape", "link roundness", "audio corners", "mixed corners"),
        ).forEach { (target, queries) ->
            val destination = SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, target)
            queries.forEach { query ->
                assertEquals("$query must expose $target", destination, searchSettings(query, entries).single { it.destination == destination }.destination)
            }
        }
    }

    @Test
    fun iconSetQueriesOpenTheTypedAppearanceControl() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val destination = SettingsSearchDestination.Page(SettingsSearchPage.APPEARANCE, SettingsTarget.UI_ICON_SET)
        for (query in listOf("icon set", "lucide", "material", "ui icons", "glyphs")) {
            assertEquals(destination, searchSettings(query, entries).single { it.destination == destination }.destination)
        }
    }

    @Test
    fun `sound controls search opens the dedicated sound page`() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val destination = SettingsSearchDestination.Page(SettingsSearchPage.CHAT_SOUNDS, SettingsTarget.CHAT_SOUNDS)

        listOf("melody", "pitch", "tone", "volume", "soft glass", "terminal tick", "arcade pluck", "16-bit synth").forEach { query ->
            assertTrue("sound controls must be searchable by $query", searchSettings(query, entries).any { it.destination == destination })
        }
    }

    @Test
    fun `moved privacy controls open Security`() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        listOf(
            SettingsTarget.IMAGES,
            SettingsTarget.LINK_PREVIEWS,
            SettingsTarget.MEDIA_UNMETERED,
            SettingsTarget.MEDIA_METERED,
            SettingsTarget.CHANNEL_AUTO_LOAD,
            SettingsTarget.SHARED_AVATARS,
            SettingsTarget.VOICE_ENCRYPTION,
            SettingsTarget.DIRECT_CONNECTIONS,
            SettingsTarget.SEND_TYPING,
            SettingsTarget.SHOW_TYPING,
        ).forEach { target ->
            assertEquals(
                SettingsSearchDestination.Page(SettingsSearchPage.SECURITY, target),
                entries.single { (it.destination as? SettingsSearchDestination.Page)?.target == target }.destination,
            )
        }
    }

    @Test
    fun channelBudgetsAndNetworkSafeguardsHaveIndependentSecurityTargets() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val budget = SettingsSearchDestination.Page(SettingsSearchPage.SECURITY, SettingsTarget.CHANNEL_AUTO_LOAD)
        for (query in listOf("Channel Auto-Load", "media budget", "limit per item", "videos", "MB")) {
            assertTrue(query, searchSettings(query, entries).any { it.destination == budget })
        }
        val metered = SettingsSearchDestination.Page(SettingsSearchPage.SECURITY, SettingsTarget.MEDIA_METERED)
        for (query in listOf("Data Saver", "roaming")) {
            val results = searchSettings(query, entries)
            assertTrue(query, results.any { it.destination == metered })
            assertFalse(query, results.any { it.destination == budget })
        }
    }

    @Test
    fun voiceInviteSearchFindsLabsWhileOffAndExposesCallControlsOnlyWhileOn() {
        val off = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val on = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle, voiceInvitesEnabled = true)
        val lab = SettingsSearchDestination.Page(SettingsSearchPage.LABS, SettingsTarget.VOICE_INVITES)
        val cards = SettingsSearchDestination.Page(SettingsSearchPage.SECURITY, SettingsTarget.CALL_CARDS)
        val providers = SettingsSearchDestination.Page(SettingsSearchPage.SECURITY, SettingsTarget.CALL_PROVIDERS)

        assertTrue(searchSettings("Voice and video invites", off).any { it.destination == lab })
        assertTrue(searchSettings("Voice and video invites", on).any { it.destination == lab })
        assertTrue(searchSettings("call cards", off).any { it.destination == lab })
        assertTrue(searchSettings("LiveKit", off).any { it.destination == lab })
        assertFalse(off.any { it.destination == cards || it.destination == providers })
        assertTrue(searchSettings("call cards", on).any { it.destination == cards })
        assertTrue(searchSettings("LiveKit", on).any { it.destination == providers })
    }

    @Test
    fun `notification policy searches open the notifications page rather than delivery`() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)
        val destination = SettingsSearchDestination.Page(SettingsSearchPage.NOTIFICATIONS, SettingsTarget.NOTIFICATIONS)

        assertEquals(destination, searchSettings("notifications", entries).first().destination)
        listOf("alerts", "mentions", "mute", "watch", "all messages").forEach { query ->
            assertTrue("notification scope must be searchable by $query", searchSettings(query, entries).any { it.destination == destination })
        }
        assertEquals(listOf(destination), searchSettings("watch all messages", entries).map { it.destination })
        assertEquals(SettingsSearchDestination.Page(SettingsSearchPage.NOTIFICATIONS, SettingsTarget.NOTIFICATION_QUIET_HOURS), searchSettings("overnight", entries).first().destination)
        assertEquals(SettingsSearchDestination.Page(SettingsSearchPage.NOTIFICATIONS, SettingsTarget.NOTIFICATION_MUTE_WHILE_AWAY), searchSettings("while away", entries).first().destination)
    }

    @Test
    fun `AI search opens shared setup and independent feature targets without exposing model data`() {
        val entries = buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle)

        listOf(
            "ggml" to SettingsSearchDestination.Page(SettingsSearchPage.AI_LABS, SettingsTarget.AI_MODELS),
            "speech audio" to SettingsSearchDestination.Page(SettingsSearchPage.AI_LABS, SettingsTarget.AI_TRANSCRIPTION),
            "dictation" to SettingsSearchDestination.Page(SettingsSearchPage.AI_LABS, SettingsTarget.AI_DICTATION),
            "TinyASR" to SettingsSearchDestination.Page(SettingsSearchPage.AI_LABS, SettingsTarget.AI_DICTATION),
            "AI Editing" to SettingsSearchDestination.Page(SettingsSearchPage.AI_LABS, SettingsTarget.AI_TEXT_TOOLS),
            "Translation" to SettingsSearchDestination.Page(SettingsSearchPage.AI_LABS, SettingsTarget.AI_TRANSLATION),
            "language packs" to SettingsSearchDestination.Page(SettingsSearchPage.AI_LABS, SettingsTarget.AI_TRANSLATION),
            "local on device" to SettingsSearchDestination.Page(SettingsSearchPage.AI_LABS, SettingsTarget.AI),
            "GGUF" to SettingsSearchDestination.Page(SettingsSearchPage.AI_LABS, SettingsTarget.AI),
            "Qwen" to SettingsSearchDestination.Page(SettingsSearchPage.AI_LABS, SettingsTarget.AI_MODELS),
            "grammar spelling" to SettingsSearchDestination.Page(SettingsSearchPage.AI_LABS, SettingsTarget.AI_TEXT_TOOLS),
            "speed" to SettingsSearchDestination.Page(SettingsSearchPage.CHAT, SettingsTarget.READ_ALOUD),
        ).forEach { (query, destination) ->
            assertEquals(destination, searchSettings(query, entries).single { it.destination == destination }.destination)
        }
        listOf("private-model.bin", "/storage/emulated/0/models").forEach { query ->
            assertTrue("Model data must not enter search results for $query", searchSettings(query, entries).isEmpty())
        }
    }

    @Test
    fun `dynamic network entries use concrete network id and eligible sections without secrets`() {
        val direct = network(7, "Libera", NetworkRole.DIRECT)
        val root = network(8, "Home", NetworkRole.BOUNCER_ROOT)
        val child = network(9, "Libera", NetworkRole.BOUNCER_CHILD).copy(parentId = root.id)
        val entries = buildSettingsSearchEntries(listOf(direct, root, child), ::resolve, ::networkTitle)
        val directRows = entries.filter { (it.destination as? SettingsSearchDestination.Network)?.networkId == 7L }
        val childRows = entries.filter { (it.destination as? SettingsSearchDestination.Network)?.networkId == 9L }

        listOf(
            "proxy" to SettingsSearchDestination.Network(7L, NetworkSettingsTarget.OBFUSCATION),
            "sasl" to SettingsSearchDestination.Network(7L, NetworkSettingsTarget.AUTHENTICATION),
            "filehost" to SettingsSearchDestination.Network(7L, NetworkSettingsTarget.TRUSTED_FILE_HOST),
            "private notices" to SettingsSearchDestination.Network(7L, NetworkSettingsTarget.HISTORY),
            "ignores" to SettingsSearchDestination.Network(7L, NetworkSettingsTarget.TOOLS),
            "server messages" to SettingsSearchDestination.Network(7L, NetworkSettingsTarget.SERVER_MESSAGES),
        ).forEach { (query, destination) ->
            assertEquals(destination, searchSettings(query, directRows).single { it.destination == destination }.destination)
        }
        listOf(
            NetworkSettingsTarget.CONNECTION,
            NetworkSettingsTarget.AUTHENTICATION,
            NetworkSettingsTarget.OBFUSCATION,
            NetworkSettingsTarget.AVATAR,
            NetworkSettingsTarget.TRUSTED_FILE_HOST,
            NetworkSettingsTarget.HISTORY,
            NetworkSettingsTarget.TOOLS,
        ).forEach { target ->
            val destination = SettingsSearchDestination.Network(7L, target)
            assertEquals(destination, directRows.single { it.destination == destination }.destination)
        }
        listOf(
            NetworkSettingsTarget.CONNECTION,
            NetworkSettingsTarget.AVATAR,
            NetworkSettingsTarget.TOOLS,
        ).forEach { target ->
            val destination = SettingsSearchDestination.Network(9L, target)
            assertEquals(destination, childRows.single { it.destination == destination }.destination)
        }
        assertTrue(childRows.all { "Via Home" in it.title })
        assertTrue(directRows.all { "Direct IRC" in it.title })
        assertEquals(
            listOf(SettingsSearchDestination.Network(9L, NetworkSettingsTarget.TRUSTED_FILE_HOST)),
            searchSettings("filehost", childRows).map { it.destination },
        )
        listOf(
            "manage soju networks" to NetworkSettingsTarget.SOJU_NETWORKS,
            "detached channels" to NetworkSettingsTarget.SOJU_CHANNELS,
            "upstream sign-in" to NetworkSettingsTarget.UPSTREAM_SIGN_IN,
        ).forEach { (query, target) ->
            assertEquals(
                listOf(SettingsSearchDestination.Network(root.id, target)),
                searchSettings(query, entries).mapNotNull { it.destination as? SettingsSearchDestination.Network },
            )
        }
        listOf(
            "hidden-host.example",
            "private-nick",
            "private-user",
            "private-realname",
            "private-sasl-user",
            "sasl-secret-value",
            "server-secret-value",
            "nickserv-secret-value",
            "private-wss.example",
            "private-proxy.example",
            "private-vless-value",
        ).forEach { enteredValue ->
            assertTrue("entered value must not be indexed: $enteredValue", searchSettings(enteredValue, entries).isEmpty())
        }
        assertTrue(searchSettings("Libera", directRows).isNotEmpty())
        assertTrue(childRows.none { (it.destination as SettingsSearchDestination.Network).target == NetworkSettingsTarget.AUTHENTICATION })
        assertTrue(childRows.none { (it.destination as SettingsSearchDestination.Network).target == NetworkSettingsTarget.OBFUSCATION })
    }

    @Test
    fun `global index omits destructive targets and includes upload controls only when eligible`() {
        fun targets(backend: AttachmentBackend) =
            buildSettingsSearchEntries(
                networks = emptyList(),
                resolve = ::resolve,
                networkTitle = ::networkTitle,
                uploads = PasteBackendConfig().copy(backend = backend),
            ).mapNotNull { (it.destination as? SettingsSearchDestination.Page)?.target }

        val crafterBin = targets(AttachmentBackend.CRAFTERBIN)
        val custom = targets(AttachmentBackend.CUSTOM_0X0)
        val catbox = targets(AttachmentBackend.CATBOX)
        assertFalse(SettingsTarget.AUDIO_CACHE in crafterBin)
        assertFalse(SettingsTarget.UPLOAD_CONNECTION in crafterBin)
        assertTrue(SettingsTarget.UPLOAD_PRIVACY in crafterBin)
        assertEquals(
            SettingsSearchDestination.Page(SettingsSearchPage.SECURITY, SettingsTarget.UPLOAD_PRIVACY),
            buildSettingsSearchEntries(emptyList(), ::resolve, ::networkTitle, PasteBackendConfig().copy(backend = AttachmentBackend.CRAFTERBIN))
                .single { (it.destination as? SettingsSearchDestination.Page)?.target == SettingsTarget.UPLOAD_PRIVACY }
                .destination,
        )
        assertTrue(SettingsTarget.UPLOAD_CONNECTION in custom)
        assertTrue(SettingsTarget.UPLOAD_PRIVACY in custom)
        assertFalse(SettingsTarget.UPLOAD_CONNECTION in catbox)
        assertFalse(SettingsTarget.UPLOAD_PRIVACY in catbox)
        assertTrue(SettingsTarget.UPLOAD_PROVIDER in catbox)
        assertTrue(SettingsTarget.UPLOAD_LIMIT in catbox)
        AttachmentBackend.entries.forEach { backend ->
            assertTrue(SettingsTarget.UPLOAD_METADATA in targets(backend))
        }
    }

    private fun entry(
        title: String,
        summary: String,
        keywords: String,
    ) = SettingsSearchEntry(title, summary, keywords, SettingsSearchDestination.Page(SettingsSearchPage.ROOT, SettingsTarget.NETWORKS))

    private fun resolve(id: Int): String = RuntimeEnvironment.getApplication().getString(id)

    private fun networkTitle(
        network: String,
        section: String,
    ) = "$network · $section"

    private fun network(
        id: Long,
        name: String,
        role: NetworkRole,
    ) = NetworkEntity(
        id = id,
        name = name,
        role = role,
        host = "hidden-host.example",
        port = 6697,
        nick = "private-nick",
        username = "private-user",
        realname = "private-realname",
        saslUser = "private-sasl-user",
        saslPassword = "sasl-secret-value",
        serverPassword = "server-secret-value",
        nickServPassword = "nickserv-secret-value",
        wsUrl = "wss://private-wss.example/socket",
        proxyHost = "private-proxy.example",
        obfsLink = "private-vless-value",
    )
}
