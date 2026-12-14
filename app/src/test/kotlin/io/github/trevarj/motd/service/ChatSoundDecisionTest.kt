package io.github.trevarj.motd.service

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.audio.AudioActivityTracker
import io.github.trevarj.motd.audio.AudioAttachment
import io.github.trevarj.motd.audio.AudioCacheStatus
import io.github.trevarj.motd.audio.AudioPlaybackController
import io.github.trevarj.motd.audio.AudioPlaybackRequest
import io.github.trevarj.motd.audio.AudioPlaybackState
import io.github.trevarj.motd.audio.AudioWaveform
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.data.db.MessageEntity
import io.github.trevarj.motd.data.db.MessageKind
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.db.NetworkEntity
import io.github.trevarj.motd.data.db.NetworkRole
import io.github.trevarj.motd.data.prefs.ChatSoundConfig
import io.github.trevarj.motd.data.prefs.ChatSoundMelody
import io.github.trevarj.motd.data.prefs.ChatSoundPrefs
import io.github.trevarj.motd.data.prefs.ChatSoundVariation
import io.github.trevarj.motd.data.prefs.ChatSoundVoice
import io.github.trevarj.motd.data.prefs.DataStoreSettingsRepository
import io.github.trevarj.motd.data.prefs.FoolPreferences
import io.github.trevarj.motd.data.prefs.FoolsMode
import io.github.trevarj.motd.data.prefs.KeywordHighlightRule
import io.github.trevarj.motd.data.prefs.KeywordMatch
import io.github.trevarj.motd.data.prefs.Settings
import io.github.trevarj.motd.data.prefs.matchesConfiguredNick
import io.github.trevarj.motd.data.sync.EventProcessor
import io.github.trevarj.motd.data.sync.MessageNotifier
import io.github.trevarj.motd.data.sync.TypingTrackerImpl
import io.github.trevarj.motd.data.visibility.MessageVisibilityPolicy
import io.github.trevarj.motd.data.visibility.MessageVisibilitySpec
import io.github.trevarj.motd.di.ForegroundBufferTrackerImpl
import io.github.trevarj.motd.diagnostics.DiagnosticLogger
import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.event.MessageContext
import io.github.trevarj.motd.irc.proto.IrcCaseMapping
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import io.github.trevarj.motd.irc.proto.Prefix
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ChatSoundDecisionTest {
    @Test
    fun `navigation or recording during preference loading suppresses playback`() =
        runTest {
            for (changeForeground in listOf(true, false)) {
                val readStarted = CompletableDeferred<Unit>()
                val loaded = CompletableDeferred<ChatSoundConfig>()
                var foreground: Long? = 7
                var audioActive = false
                var played = false
                val job =
                    launch {
                        dispatchConfiguredChatSound(
                            config =
                                flow {
                                    readStarted.complete(Unit)
                                    emit(loaded.await())
                                },
                            stillEligible = { foreground == 7L && !audioActive },
                            play = { played = true },
                        )
                    }
                readStarted.await()
                if (changeForeground) foreground = null else audioActive = true
                loaded.complete(ChatSoundConfig())
                job.join()
                assertFalse(played)
            }
        }

    @Test
    fun `receive waits for the exact placed row and does not play it twice`() =
        runTest {
            val presentation = ChatReceiveSoundPresentation()
            val session = presentation.open(7)
            presentation.update(session, liveEnd = true, readableRows = setOf(40))
            val arrival = requireNotNull(presentation.atArrival(7, 42))
            var plays = 0
            presentation.dispatch(arrival, backgroundScope, { true }) { plays++ }
            testScheduler.runCurrent()
            presentation.update(session, liveEnd = true, readableRows = setOf(41))
            testScheduler.advanceTimeBy(300)
            testScheduler.runCurrent()
            assertEquals(0, plays)

            presentation.update(session, liveEnd = true, readableRows = setOf(42))
            presentation.update(session, liveEnd = true, readableRows = setOf(43))
            testScheduler.runCurrent()
            assertEquals(1, plays)
            testScheduler.advanceTimeBy(1_000)
            testScheduler.runCurrent()
            assertEquals(1, plays)

            val preparing = requireNotNull(presentation.atArrival(7, 44))
            presentation.update(session, liveEnd = true, readableRows = setOf(44))
            presentation.update(session, liveEnd = true, readableRows = setOf(45))
            presentation.dispatch(preparing, backgroundScope, { true }) { plays++ }
            presentation.discard(preparing)
            testScheduler.runCurrent()
            assertEquals(2, plays)
        }

    @Test
    fun `receive times out for a stalled row and releases immediately when parked`() =
        runTest {
            val presentation = ChatReceiveSoundPresentation()
            assertNull(presentation.atArrival(7, 41))
            val session = presentation.open(7)
            presentation.update(session, liveEnd = true, readableRows = setOf(40))
            val arrival = requireNotNull(presentation.atArrival(7, 41))
            val played = mutableListOf<Long>()
            presentation.dispatch(arrival, backgroundScope, { true }) { played += 41L }
            testScheduler.runCurrent()
            testScheduler.advanceTimeBy(749)
            testScheduler.runCurrent()
            assertTrue(played.isEmpty())
            testScheduler.advanceTimeBy(1)
            testScheduler.runCurrent()
            assertEquals(listOf(41L), played)

            val following = requireNotNull(presentation.atArrival(7, 42))
            presentation.dispatch(following, backgroundScope, { true }) { played += 42L }
            presentation.update(session, liveEnd = false, readableRows = emptySet())
            presentation.update(session, liveEnd = true, readableRows = setOf(40))
            testScheduler.runCurrent()
            assertEquals(listOf(41L, 42L), played)

            presentation.update(session, liveEnd = false, readableRows = emptySet())
            val parked = requireNotNull(presentation.atArrival(7, 43))
            presentation.update(session, liveEnd = true, readableRows = setOf(40))
            presentation.dispatch(parked, backgroundScope, { true }) { played += 43L }
            assertEquals(listOf(41L, 42L, 43L), played)
        }

    @Test
    fun `room or session replacement drops old cues even after placement starts dispatch`() =
        runTest {
            val presentation = ChatReceiveSoundPresentation()
            val session = presentation.open(7)
            presentation.update(session, liveEnd = true, readableRows = emptySet())
            val arrival = requireNotNull(presentation.atArrival(7, 41))
            val pending = requireNotNull(presentation.atArrival(7, 42))
            val preparing = requireNotNull(presentation.atArrival(7, 43))
            val preferences = CompletableDeferred<Boolean>()
            val played = mutableListOf<Long>()
            presentation.dispatch(arrival, backgroundScope, { preferences.await() }) { played += 41L }
            presentation.dispatch(pending, backgroundScope, { true }) { played += 42L }
            testScheduler.runCurrent()
            presentation.update(session, liveEnd = true, readableRows = setOf(41))
            testScheduler.runCurrent()

            presentation.open(8)
            assertNull(presentation.atArrival(7, 41))
            val reopened = presentation.open(7)
            presentation.close(session)
            presentation.update(session, liveEnd = true, readableRows = setOf(42))
            presentation.dispatch(preparing, backgroundScope, { true }) { played += 43L }
            preferences.complete(true)
            testScheduler.advanceTimeBy(1_000)
            testScheduler.runCurrent()
            assertTrue(played.isEmpty())

            presentation.update(reopened, liveEnd = true, readableRows = emptySet())
            val replacement = requireNotNull(presentation.atArrival(7, 44))
            val selected = ChatSoundConfig()
            var current = selected
            presentation.dispatch(replacement, backgroundScope, { current.hasSameReceiveSound(selected) }) { played += 44L }
            current = current.copy(masterVolume = 1)
            presentation.update(reopened, liveEnd = true, readableRows = setOf(44))
            testScheduler.runCurrent()
            assertTrue(played.isEmpty())
        }

    @Test
    fun `jointly placed receives play in acceptance order even with slow preference reads`() =
        runTest {
            val presentation = ChatReceiveSoundPresentation()
            val session = presentation.open(7)
            presentation.update(session, liveEnd = true, readableRows = emptySet())
            val first = requireNotNull(presentation.atArrival(7, 41))
            val second = requireNotNull(presentation.atArrival(7, 42))
            val preferences = CompletableDeferred<Boolean>()
            val played = mutableListOf<Long>()
            presentation.dispatch(first, backgroundScope, { preferences.await() }) { played += 41L }
            presentation.update(session, liveEnd = true, readableRows = setOf(42, 41))
            presentation.dispatch(second, backgroundScope, { true }) { played += 42L }
            testScheduler.runCurrent()
            assertTrue(played.isEmpty())
            preferences.complete(true)
            testScheduler.runCurrent()
            assertEquals(listOf(41L, 42L), played)
        }

    @Test
    fun `expired and scope canceled deferred receives do not replay`() =
        runTest {
            val presentation = ChatReceiveSoundPresentation()
            val session = presentation.open(7)
            presentation.update(session, liveEnd = true, readableRows = emptySet())
            val preferences = CompletableDeferred<Boolean>()
            val expired = requireNotNull(presentation.atArrival(7, 41))
            val fallback = requireNotNull(presentation.atArrival(7, 42))
            var plays = 0
            presentation.dispatch(expired, backgroundScope, { preferences.await() }) { plays++ }
            presentation.dispatch(fallback, backgroundScope, { true }) { plays++ }
            presentation.update(session, liveEnd = true, readableRows = setOf(41))
            testScheduler.runCurrent()
            testScheduler.advanceTimeBy(750)
            testScheduler.runCurrent()
            preferences.complete(true)
            testScheduler.runCurrent()
            assertEquals(1, plays)

            val waiting = requireNotNull(presentation.atArrival(7, 43))
            presentation.dispatch(waiting, backgroundScope, { true }) { plays++ }
            backgroundScope.coroutineContext.cancelChildren()
            presentation.update(session, liveEnd = true, readableRows = setOf(43))
            testScheduler.runCurrent()
            assertEquals(1, plays)
        }

    @Test
    fun `queued receive config ignores send only changes`() {
        val selected = ChatSoundConfig()
        assertTrue(selected.hasSameReceiveSound(selected.copy(send = selected.send.copy(enabled = false))))
        assertFalse(selected.hasSameReceiveSound(selected.copy(receive = selected.receive.copy(pitch = 1))))
        assertFalse(selected.hasSameReceiveSound(selected.copy(variation = ChatSoundVariation.FIXED)))
        assertFalse(selected.hasSameReceiveSound(selected.copy(receiveMelody = ChatSoundMelody.VICTORY)))
    }

    @Test
    fun `conversation resets partial phrases and preserves receive burst across sends`() {
        val conversation = ChatSoundConversation()
        val config = ChatSoundConfig()

        fun receive(
            at: Long,
            buffer: Long = 7,
        ) = conversation.next(ChatSoundCue.RECEIVE, buffer, at, config)?.semitones
        assertEquals(0, receive(0))
        assertEquals(4, receive(100))
        assertEquals(0, conversation.next(ChatSoundCue.SEND, 8, 200, config)?.semitones)
        assertEquals(7, receive(300))
        assertEquals(0, receive(2_000_000_300))
        assertEquals(4, receive(2_000_000_400))
        assertEquals(0, receive(2_000_000_500, buffer = 8))
        listOf(4, 7, 2, 0).forEachIndexed { index, note -> assertEquals(note, receive(2_000_000_600L + index, buffer = 8)) }
        assertNull(receive(2_000_000_700, buffer = 8))
        assertNull(receive(4_000_000_699, buffer = 8))
        assertEquals(0, receive(6_000_000_699, buffer = 8))
        assertEquals(0, conversation.next(ChatSoundCue.RECEIVE, 8, 6_000_000_700, config.copy(receiveMelody = ChatSoundMelody.VICTORY))?.semitones)
    }

    @Test
    fun `five approved melodies preserve their configured phrases for every voice`() {
        val sequence = ChatSoundSequence()
        for (voice in ChatSoundVoice.entries) {
            for (melody in ChatSoundMelody.entries) {
                val config = ChatSoundConfig(receive = ChatSoundConfig().receive.copy(voice = voice), receiveMelody = melody)
                val actual = (0 until 5).map { sequence.next(ChatSoundCue.RECEIVE, config).semitones }
                assertEquals("$voice $melody", ChatSoundSequence.motifs.getValue(voice to melody).toList(), actual)
                sequence.reset()
            }
        }
    }

    @Test
    fun `natural variants use all takes without adjacent repeats`() {
        val sequence = ChatSoundSequence { 0.37 }
        val config = ChatSoundConfig(variation = ChatSoundVariation.NATURAL)
        val takes = (0 until 10).map { sequence.next(ChatSoundCue.RECEIVE, config).take }
        assertEquals((0..4).toSet(), takes.take(5).toSet())
        assertTrue(takes.zipWithNext().none { (left, right) -> left == right })
    }

    @Test
    fun `receive gate caps a burst while suppressed arrivals extend its reset window`() {
        val gate = ChatReceiveBurstGate()
        assertTrue((0 until 5).all { gate.accept(7, it.toLong()).accepted })
        assertFalse(gate.accept(7, 6).accepted)
        assertFalse(gate.accept(7, 1_999_999_999).accepted)
        assertTrue(gate.accept(7, 4_000_000_000).accepted)
    }

    @Test
    fun `send and receive select distinct cues`() {
        assertEquals(
            ChatSoundCue.SEND,
            outgoingChatSoundCue(
                enabled = true,
                foregroundBufferId = 7,
                bufferId = 7,
                muted = false,
            ),
        )
        assertEquals(
            ChatSoundCue.RECEIVE,
            incomingChatSoundCue(
                enabled = true,
                foregroundBufferId = 7,
                bufferId = 7,
                type = BufferType.CHANNEL,
                muted = false,
                senderAllowsNotification = true,
            ),
        )
    }

    @Test
    fun `incoming sound is limited to the open foreground chat`() {
        assertTrue(
            shouldPlayIncomingChatSound(
                enabled = true,
                foregroundBufferId = 7,
                bufferId = 7,
                type = BufferType.CHANNEL,
                muted = false,
                senderAllowsNotification = true,
            ),
        )
        assertFalse(
            shouldPlayIncomingChatSound(
                enabled = true,
                foregroundBufferId = 8,
                bufferId = 7,
                type = BufferType.CHANNEL,
                muted = false,
                senderAllowsNotification = true,
            ),
        )
    }

    @Test
    fun `incoming sound respects master mute category permission and server buffers`() {
        assertFalse(
            shouldPlayIncomingChatSound(
                enabled = false,
                foregroundBufferId = 7,
                bufferId = 7,
                type = BufferType.QUERY,
                muted = false,
                senderAllowsNotification = true,
            ),
        )
        assertFalse(
            shouldPlayIncomingChatSound(
                enabled = true,
                foregroundBufferId = 7,
                bufferId = 7,
                type = BufferType.QUERY,
                muted = true,
                senderAllowsNotification = true,
            ),
        )
        assertFalse(
            shouldPlayIncomingChatSound(
                enabled = true,
                foregroundBufferId = 7,
                bufferId = 7,
                type = BufferType.QUERY,
                muted = false,
                senderAllowsNotification = false,
            ),
        )
        assertFalse(
            shouldPlayIncomingChatSound(
                enabled = true,
                foregroundBufferId = 7,
                bufferId = 7,
                type = BufferType.SERVER,
                muted = false,
                senderAllowsNotification = true,
            ),
        )
    }

    @Test
    fun `outgoing sound requires enabled open unmuted chat`() {
        assertTrue(
            shouldPlayOutgoingChatSound(
                enabled = true,
                foregroundBufferId = 7,
                bufferId = 7,
                muted = false,
            ),
        )
        assertFalse(
            shouldPlayOutgoingChatSound(
                enabled = true,
                foregroundBufferId = null,
                bufferId = 7,
                muted = false,
            ),
        )
        assertFalse(
            shouldPlayOutgoingChatSound(
                enabled = true,
                foregroundBufferId = 7,
                bufferId = 7,
                muted = true,
            ),
        )
        assertNull(
            outgoingChatSoundCue(
                enabled = true,
                foregroundBufferId = null,
                bufferId = 7,
                muted = false,
            ),
        )
    }

    @Test
    fun `sound fool suppression follows the networks casemapping`() {
        val configured = setOf("listener~")
        val rfc = IrcIdentityRules(caseMapping = IrcCaseMapping.Rfc1459)
        val strict = IrcIdentityRules(caseMapping = IrcCaseMapping.Rfc1459Strict)

        assertFalse(
            shouldPlayIncomingChatSound(
                enabled = true,
                foregroundBufferId = 7,
                bufferId = 7,
                type = BufferType.QUERY,
                muted = false,
                senderAllowsNotification = !rfc.matchesConfiguredNick("listener^", configured),
            ),
        )
        assertTrue(
            shouldPlayIncomingChatSound(
                enabled = true,
                foregroundBufferId = 7,
                bufferId = 7,
                type = BufferType.QUERY,
                muted = false,
                senderAllowsNotification = !strict.matchesConfiguredNick("listener^", configured),
            ),
        )
    }

    @Test
    fun `sound fool suppression follows canonical account across nick changes`() {
        val rules = IrcIdentityRules(caseMapping = IrcCaseMapping.Ascii)

        assertTrue(
            isFoolForChatSound(
                settings = Settings(fools = setOf("stable-account")),
                networkId = 1,
                identityRules = rules,
                senderAccount = "stable-account",
                normalizedActor = rules.normalize("new-nick"),
            ),
        )
        assertFalse(
            isFoolForChatSound(
                settings = Settings(fools = setOf("old-nick")),
                networkId = 1,
                identityRules = rules,
                senderAccount = null,
                normalizedActor = rules.normalize("new-nick"),
            ),
        )
    }

    @Test
    fun `receive sounds use independent categories including hidden fools and mentioned DMs`() {
        for (visibility in FoolsMode.entries) {
            for (mentions in listOf(false, true)) {
                for (directMessages in listOf(false, true)) {
                    val settings =
                        Settings(
                            fools = setOf("fool"),
                            foolPreferences =
                                mapOf("fool" to FoolPreferences(visibility, mentions, directMessages)),
                        )
                    val policy = MessageVisibilityPolicy(MessageVisibilitySpec.from(settings))
                    for (type in listOf(BufferType.CHANNEL, BufferType.QUERY)) {
                        for (hasMention in listOf(false, true)) {
                            val allowed = policy.allowsNotification(null, "fool", type == BufferType.QUERY, hasMention)
                            val expected = if (type == BufferType.QUERY) directMessages else hasMention && mentions
                            assertEquals(
                                expected,
                                shouldPlayIncomingChatSound(true, 7, 7, type, false, allowed),
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `canonical reply and account facts govern receive sound without enabling TTS membership`() {
        val rules = IrcIdentityRules(caseMapping = IrcCaseMapping.Ascii)
        val settings =
            Settings(
                fools = setOf("stable-account"),
                foolPreferences =
                    mapOf("stable-account" to FoolPreferences(visibility = FoolsMode.HIDE, notifyMentions = true)),
            )
        val policy = MessageVisibilityPolicy(MessageVisibilitySpec.from(settings), rules)
        val canonical =
            MessageEntity(
                bufferId = 7,
                serverTime = 1_000,
                sender = "renamed",
                normalizedActor = rules.normalize("renamed"),
                senderAccount = "stable-account",
                kind = MessageKind.PRIVMSG,
                text = "reply without a literal nickname",
                hasMention = true,
                replyToMsgid = "self-parent",
                dedupKey = "reply",
            )

        fun cue(row: MessageEntity) =
            incomingChatSoundCue(
                true,
                7,
                row.bufferId,
                BufferType.CHANNEL,
                false,
                policy.allowsNotification(row.senderAccount, row.normalizedActor, false, row.hasMention),
            )
        assertEquals(ChatSoundCue.RECEIVE, cue(canonical))
        assertNull(cue(canonical.copy(hasMention = false)))
        assertFalse(policy.mentionAttention(canonical, directMessage = false))
        assertTrue(isFoolForChatSound(settings, 1, rules, canonical.senderAccount, canonical.normalizedActor))

        val colliding =
            MessageVisibilityPolicy(
                MessageVisibilitySpec.from(settings.copy(fools = settings.fools + "renamed")),
                rules,
            )
        assertFalse(colliding.allowsNotification(canonical.senderAccount, canonical.normalizedActor, false, true))
    }

    @Test
    fun `canonical reply and receipt-time keyword provenance reach the actual foreground sound gate`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val db = Room.inMemoryDatabaseBuilder(context, MotdDatabase::class.java).allowMainThreadQueries().build()
            val repo = DataStoreSettingsRepository(context)
            val prefs = ChatSoundPrefs(context)
            val originalSettings = repo.settings.first()
            val originalConfig = prefs.config.first()
            val fool = "canonical-sound-fool"
            try {
                val networkId =
                    db.networkDao().insert(
                        NetworkEntity(
                            name = "sound",
                            role = NetworkRole.DIRECT,
                            host = "irc.example.org",
                            port = 6697,
                            nick = "me",
                            username = "me",
                            realname = "Me",
                        ),
                    )
                val bufferId =
                    db.bufferDao().insert(
                        BufferEntity(networkId = networkId, name = "#sound", displayName = "#sound", type = BufferType.CHANNEL),
                    )
                repo.setFool(fool, true)
                repo.setFoolPreferences(fool, FoolPreferences(notifyMentions = true))
                repo.setChatSoundsEnabled(true)
                prefs.replace(ChatSoundConfig())
                val tracker = ForegroundBufferTrackerImpl().also { it.set(it, bufferId) }
                val backend = SoundPoolChatSoundBackend(context, DiagnosticLogger.Noop, prefs, backgroundScope, StandardTestDispatcher(testScheduler))
                val playback =
                    object : AudioPlaybackController {
                        override val state = MutableStateFlow(AudioPlaybackState())
                        override val waveforms = MutableStateFlow<Map<String, AudioWaveform>>(emptyMap())
                        override val cacheStatuses = MutableStateFlow<Map<String, AudioCacheStatus>>(emptyMap())

                        override fun play(
                            request: AudioPlaybackRequest,
                            speed: Float,
                        ) = error("Unexpected media playback")

                        override fun toggle(request: AudioPlaybackRequest) = error("Unexpected media playback")

                        override fun inspectCache(attachment: AudioAttachment) = error("Unexpected media playback")

                        override fun toggleActive() = error("Unexpected media playback")

                        override fun pause() = error("Unexpected media playback")

                        override fun dismiss(itemId: String) = error("Unexpected media playback")

                        override fun cancelLoading() = error("Unexpected media playback")

                        override fun retryActive() = error("Unexpected media playback")

                        override fun seekTo(
                            itemId: String,
                            positionMs: Long,
                        ) = error("Unexpected media playback")

                        override fun setSpeed(
                            itemId: String,
                            speed: Float,
                        ) = error("Unexpected media playback")
                    }
                val canonical =
                    MessageEntity(
                        bufferId = bufferId,
                        serverTime = 1_000,
                        sender = "renamed",
                        normalizedActor = "renamed",
                        senderAccount = fool,
                        kind = MessageKind.PRIVMSG,
                        text = "reply without a literal nickname",
                        replyToMsgid = "self-parent",
                        dedupKey = "canonical-sound",
                    )
                val message =
                    IrcEvent.ChatMessage(
                        ctx = MessageContext(msgid = null, serverTime = 1_000, account = null, batchId = null, label = null),
                        kind = IrcEvent.ChatKind.PRIVMSG,
                        source = Prefix("renamed"),
                        target = "#sound",
                        text = canonical.text,
                        isSelf = false,
                        replyToMsgid = "self-parent",
                    )
                val presentation = ChatReceiveSoundPresentation()

                fun newPlayer() = AndroidChatSoundPlayer(db, tracker, repo, prefs, backend, playback, AudioActivityTracker(), presentation, backgroundScope)

                for (hasMention in listOf(false, true)) {
                    val player = newPlayer()
                    player.onCanonicalIncoming(bufferId, BufferType.CHANNEL, message, canonical.copy(hasMention = hasMention, directMention = hasMention))
                    // Observe accepted cues before SoundPool's asynchronous asset-loading boundary.
                    val conversation = ReflectionHelpers.getField<ChatSoundConversation>(player, "conversation")
                    assertEquals(
                        if (hasMention) 4 else 0,
                        conversation.next(ChatSoundCue.RECEIVE, bufferId, android.os.SystemClock.elapsedRealtimeNanos(), ChatSoundConfig())?.semitones,
                    )
                }

                val processor = EventProcessor(db, TypingTrackerImpl(), MessageNotifier.Noop, settingsRepository = repo)
                processor.onRegistered(networkId, "me", emptyMap())
                val silent = message.copy(ctx = message.ctx.copy(msgid = "sound-silent", account = fool), text = "project silent")
                val alert = message.copy(ctx = message.ctx.copy(msgid = "sound-alert", account = fool), text = "project alert")
                repo.setKeywordHighlightRules(listOf(KeywordHighlightRule("silent", false), KeywordHighlightRule("alert", true)))
                processor.process(networkId, silent)
                processor.process(networkId, alert)
                repo.setKeywordHighlightRules(listOf(KeywordHighlightRule("silent", true), KeywordHighlightRule("alert", false)))
                for ((incoming, match) in listOf(silent to KeywordMatch.SILENT, alert to KeywordMatch.ALERT)) {
                    val stored = requireNotNull(db.messageDao().byMsgid(bufferId, checkNotNull(incoming.ctx.msgid)))
                    assertEquals(match, stored.keywordMatch)
                    assertFalse(stored.directMention)
                    val player = newPlayer()
                    player.onCanonicalIncoming(bufferId, BufferType.CHANNEL, incoming, stored)
                    val conversation = ReflectionHelpers.getField<ChatSoundConversation>(player, "conversation")
                    assertEquals(
                        if (match == KeywordMatch.ALERT) 4 else 0,
                        conversation.next(ChatSoundCue.RECEIVE, bufferId, android.os.SystemClock.elapsedRealtimeNanos(), ChatSoundConfig())?.semitones,
                    )
                }
            } finally {
                repo.setFool(fool, false)
                repo.setChatSoundsEnabled(originalSettings.chatSoundsEnabled)
                prefs.replace(originalConfig)
                repo.setKeywordHighlightRules(originalSettings.keywordHighlightRules)
                db.close()
            }
        }
}
