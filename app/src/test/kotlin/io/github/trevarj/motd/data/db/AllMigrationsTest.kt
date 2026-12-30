package io.github.trevarj.motd.data.db

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import io.github.trevarj.motd.data.prefs.KeywordMatch
import io.github.trevarj.motd.data.repo.SUPPRESS_UNREAD
import io.github.trevarj.motd.data.saved.SavedNote
import io.github.trevarj.motd.data.saved.SavedNoteDraft
import io.github.trevarj.motd.data.saved.SavedNoteDraftEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.URL

/** Validates the complete released schema path and the intentional v10 timeline reset. */
@RunWith(RobolectricTestRunner::class)
class AllMigrationsTest {
    private var legacyHelper: SupportSQLiteOpenHelper? = null

    @After
    fun tearDown() {
        legacyHelper?.close()
        ApplicationProvider.getApplicationContext<Context>().deleteDatabase(DB_NAME)
    }

    @Test
    fun migrateVersion1ToCurrent_preservesNetworkAndResetsIrcDerivedState() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(DB_NAME)
        legacyHelper =
            FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration
                    .builder(context)
                    .name(DB_NAME)
                    .callback(
                        object : SupportSQLiteOpenHelper.Callback(1) {
                            override fun onCreate(db: SupportSQLiteDatabase) = createExportedVersion1(db)

                            override fun onUpgrade(
                                db: SupportSQLiteDatabase,
                                old: Int,
                                new: Int,
                            ) = Unit
                        },
                    ).build(),
            )
        legacyHelper!!.writableDatabase.apply {
            execSQL(
                """INSERT INTO networks
                    (id, name, role, host, port, tls, nick, username, realname, saslMechanism,
                     autoConnect, ordering)
                    VALUES (1, 'libera', 'DIRECT', 'irc.libera.chat', 6697, 1, 'me', 'me', 'Me',
                            'NONE', 1, 0)""",
            )
            execSQL(
                """INSERT INTO buffers
                    (id, networkId, name, displayName, type, joined, pinned, muted, ordering,
                     historyComplete)
                    VALUES (1, 1, '#motd', '#motd', 'CHANNEL', 1, 1, 0, 0, 0)""",
            )
            execSQL(
                """INSERT INTO messages
                    (id, bufferId, msgid, serverTime, sender, kind, text, isSelf, hasMention,
                     failed, dedupKey)
                    VALUES (1, 1, 'm1', 1000, 'alice', 'PRIVMSG', 'hello', 0, 0, 0, 'm1')""",
            )
            execSQL(
                "INSERT INTO users(networkId, nick, account, away) " +
                    "VALUES (1, 'alice', 'alice-account', 0)",
            )
            execSQL("INSERT INTO members(bufferId, nick, prefixes) VALUES (1, 'alice', '@')")
            execSQL(
                """INSERT INTO reactions
                    (id, bufferId, targetMsgid, sender, emoji, serverTime)
                    VALUES (1, 1, 'm1', 'bob', '+1', 1001)""",
            )
        }
        legacyHelper!!.close()
        legacyHelper = null

        val migrated =
            Room
                .databaseBuilder(
                    context,
                    MotdDatabase::class.java,
                    DB_NAME,
                ).addMigrations(*ALL_MIGRATIONS)
                .build()
        try {
            val sqlite = migrated.openHelper.writableDatabase
            sqlite
                .query(
                    """SELECT name, host, port, nick, autoRegainPreferredNick, routePrivateNoticesToServer FROM networks WHERE id = 1""",
                ).use { cursor ->
                    check(cursor.moveToFirst())
                    assertEquals("libera", cursor.getString(0))
                    assertEquals("irc.libera.chat", cursor.getString(1))
                    assertEquals(6697, cursor.getInt(2))
                    assertEquals("me", cursor.getString(3))
                    assertEquals(0, cursor.getInt(4))
                    assertEquals(0, cursor.getInt(5))
                }
            // The v1 row is ranked into the manual drawer order rather than left at the default.
            sqlite.query("SELECT ordering FROM networks WHERE id = 1").use { cursor ->
                check(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
            listOf(
                "buffers",
                "messages",
                "users",
                "members",
                "reactions",
                "room_aliases",
                "event_aliases",
                "event_observations",
                "history_cursors",
                "network_history_cursors",
                "connection_generations",
                "composer_drafts",
                "network_identity",
            ).forEach { table ->
                sqlite.query("SELECT COUNT(*) FROM $table").use { cursor ->
                    check(cursor.moveToFirst())
                    assertEquals("$table must reset", 0, cursor.getInt(0))
                }
            }
        } finally {
            migrated.close()
        }
    }

    @Test
    fun migrateVersion28To29_preservesNetworkAndDisablesNickServ() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(DB_NAME)
        legacyHelper =
            FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration
                    .builder(context)
                    .name(DB_NAME)
                    .callback(
                        object : SupportSQLiteOpenHelper.Callback(28) {
                            override fun onCreate(db: SupportSQLiteDatabase) = createExportedVersion(db, 28)

                            override fun onUpgrade(
                                db: SupportSQLiteDatabase,
                                oldVersion: Int,
                                newVersion: Int,
                            ) = Unit
                        },
                    ).build(),
            )
        legacyHelper!!.writableDatabase.execSQL(
            """INSERT INTO networks
                (id, name, role, host, port, tls, nick, username, realname, saslMechanism,
                 autoConnect, ordering, restoreAutoConnect)
                VALUES (1, 'libera', 'DIRECT', 'irc.libera.chat', 6697, 1, 'me', 'me', 'Me',
                        'NONE', 1, 0, 0)""",
        )
        legacyHelper!!.close()
        legacyHelper = null

        val migrated =
            Room
                .databaseBuilder(context, MotdDatabase::class.java, DB_NAME)
                .addMigrations(*ALL_MIGRATIONS)
                .build()
        try {
            migrated.openHelper.writableDatabase
                .query(
                    """SELECT nickServPassword, nickServIdentifySyntax, nickServRecoveryEnabled,
                          nickServRecoverySequence FROM networks WHERE id = 1""",
                ).use { cursor ->
                    check(cursor.moveToFirst())
                    assertNull(cursor.getString(0))
                    assertNull(cursor.getString(1))
                    assertEquals(0, cursor.getInt(2))
                    assertNull(cursor.getString(3))
                }
        } finally {
            migrated.close()
        }
    }

    @Test
    fun migrateVersion29To30_preservesBuffersAndMessagesAndAddsWritableAvatarOverride() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(DB_NAME)
        legacyHelper =
            FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration
                    .builder(context)
                    .name(DB_NAME)
                    .callback(
                        object : SupportSQLiteOpenHelper.Callback(29) {
                            override fun onCreate(db: SupportSQLiteDatabase) = createExportedVersion(db, 29)

                            override fun onUpgrade(
                                db: SupportSQLiteDatabase,
                                oldVersion: Int,
                                newVersion: Int,
                            ) = Unit
                        },
                    ).build(),
            )
        legacyHelper!!.writableDatabase.apply {
            execSQL(
                """INSERT INTO networks
                    (id, name, role, host, port, tls, nick, username, realname, saslMechanism,
                     autoConnect, ordering, restoreAutoConnect, nickServRecoveryEnabled)
                    VALUES (1, 'libera', 'DIRECT', 'irc.libera.chat', 6697, 1, 'me', 'me', 'Me',
                            'NONE', 1, 0, 0, 0)""",
            )
            execSQL(
                """INSERT INTO buffers
                    (id, networkId, name, displayName, type, joined, membershipCycle, pinned, muted,
                     archived, ordering, historyComplete, dismissed)
                    VALUES (1, 1, '#motd', '#motd', 'CHANNEL', 1, 0, 0, 0, 0, 0, 0, 0)""",
            )
            execSQL(
                """INSERT INTO messages
                    (id, bufferId, serverTime, sender, normalizedActor, kind, text, isSelf,
                     hasMention, failed, dedupKey, serverTimeAuthoritative, timelineOrder,
                     timelineOrderConfirmed, timeProvenance, notificationHandled,
                     notificationClaimed, soundHandled)
                    VALUES (1, 1, 1000, 'alice', 'alice', 'PRIVMSG', 'hello', 0, 0, 0, 'm1',
                            1, 1, 0, 'SERVER_TAG', 0, 0, 0)""",
            )
        }
        legacyHelper!!.close()
        legacyHelper = null

        val migrated =
            Room
                .databaseBuilder(context, MotdDatabase::class.java, DB_NAME)
                .addMigrations(*ALL_MIGRATIONS)
                .build()
        try {
            val sqlite = migrated.openHelper.writableDatabase
            sqlite.query("SELECT avatarOverrideModel FROM buffers WHERE id = 1").use { cursor ->
                check(cursor.moveToFirst())
                assertNull(cursor.getString(0))
            }
            sqlite.query("SELECT COUNT(*) FROM messages WHERE bufferId = 1").use { cursor ->
                check(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
            sqlite.execSQL("UPDATE buffers SET avatarOverrideModel = 'https://example.com/a.png' WHERE id = 1")
            sqlite.execSQL("UPDATE buffers SET avatarOverrideModel = 'file:///owned/a.image' WHERE id = 1")
            sqlite.query("SELECT avatarOverrideModel FROM buffers WHERE id = 1").use { cursor ->
                check(cursor.moveToFirst())
                assertEquals("file:///owned/a.image", cursor.getString(0))
            }
        } finally {
            migrated.close()
        }
    }

    @Test
    fun migrateVersion30To31_preservesPlainRowsAndAddsFormattedPayload() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(DB_NAME)
        legacyHelper =
            FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration
                    .builder(context)
                    .name(DB_NAME)
                    .callback(
                        object : SupportSQLiteOpenHelper.Callback(30) {
                            override fun onCreate(db: SupportSQLiteDatabase) = createExportedVersion(db, 30)

                            override fun onUpgrade(
                                db: SupportSQLiteDatabase,
                                oldVersion: Int,
                                newVersion: Int,
                            ) = Unit
                        },
                    ).build(),
            )
        legacyHelper!!.writableDatabase.apply {
            execSQL(
                """INSERT INTO networks
                    (id, name, role, host, port, tls, nick, username, realname, saslMechanism,
                     autoConnect, ordering, restoreAutoConnect, nickServRecoveryEnabled)
                    VALUES (1, 'libera', 'DIRECT', 'irc.libera.chat', 6697, 1, 'me', 'me', 'Me',
                            'NONE', 1, 0, 0, 0)""",
            )
            execSQL(
                """INSERT INTO buffers
                    (id, networkId, name, displayName, type, joined, membershipCycle, pinned, muted,
                     archived, ordering, historyComplete, dismissed)
                    VALUES (1, 1, '#motd', '#motd', 'CHANNEL', 1, 0, 0, 0, 0, 0, 0, 0)""",
            )
            execSQL(
                """INSERT INTO messages
                    (id, bufferId, serverTime, sender, normalizedActor, kind, text, isSelf,
                     hasMention, failed, dedupKey, serverTimeAuthoritative, timelineOrder,
                     timelineOrderConfirmed, timeProvenance, notificationHandled,
                     notificationClaimed, soundHandled)
                    VALUES (1, 1, 1000, 'alice', 'alice', 'PRIVMSG', 'hello', 0, 0, 0, 'm1',
                            1, 1, 0, 'SERVER_TAG', 0, 0, 0)""",
            )
        }
        legacyHelper!!.close()
        legacyHelper = null

        val migrated =
            Room
                .databaseBuilder(context, MotdDatabase::class.java, DB_NAME)
                .addMigrations(*ALL_MIGRATIONS)
                .build()
        try {
            val sqlite = migrated.openHelper.writableDatabase
            sqlite.query("SELECT text, ircFormattedText FROM messages WHERE id = 1").use { cursor ->
                check(cursor.moveToFirst())
                assertEquals("hello", cursor.getString(0))
                assertNull(cursor.getString(1))
            }
            sqlite.execSQL("UPDATE messages SET ircFormattedText = char(2) || 'hello' || char(2) WHERE id = 1")
            sqlite.query("SELECT length(ircFormattedText) FROM messages WHERE id = 1").use { cursor ->
                check(cursor.moveToFirst())
                assertEquals(7, cursor.getInt(0))
            }
        } finally {
            migrated.close()
        }
    }

    @Test
    fun migrateVersion31To32_backfillsOnlyQueryMonitorActivityAndPreservesHistory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(DB_NAME)
        legacyHelper =
            FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration
                    .builder(context)
                    .name(DB_NAME)
                    .callback(
                        object : SupportSQLiteOpenHelper.Callback(31) {
                            override fun onCreate(db: SupportSQLiteDatabase) = createExportedVersion(db, 31)

                            override fun onUpgrade(
                                db: SupportSQLiteDatabase,
                                oldVersion: Int,
                                newVersion: Int,
                            ) = Unit
                        },
                    ).build(),
            )
        legacyHelper!!.writableDatabase.apply {
            execSQL(
                """INSERT INTO networks
                    (id, name, role, host, port, tls, nick, username, realname, saslMechanism,
                     autoConnect, ordering, restoreAutoConnect, nickServRecoveryEnabled)
                    VALUES (1, 'libera', 'DIRECT', 'irc.libera.chat', 6697, 1, 'me', 'me', 'Me',
                            'NONE', 1, 0, 0, 0)""",
            )
            execSQL(
                """INSERT INTO buffers
                    (id, networkId, name, displayName, type, joined, membershipCycle, pinned, muted,
                     archived, ordering, historyComplete, dismissed)
                    VALUES (1, 1, 'alice', 'Alice', 'QUERY', 0, 0, 0, 0, 0, 0, 0, 0),
                           (2, 1, '#motd', '#motd', 'CHANNEL', 1, 0, 0, 0, 0, 0, 0, 0)""",
            )
            execSQL(
                """INSERT INTO messages
                    (id, bufferId, serverTime, sender, normalizedActor, kind, text, isSelf,
                     hasMention, failed, dedupKey, serverTimeAuthoritative, timelineOrder,
                     timelineOrderConfirmed, timeProvenance, notificationHandled,
                     notificationClaimed, soundHandled, ircFormattedText)
                    VALUES (1, 1, 1000, 'alice', 'alice', 'PRIVMSG', 'hello', 0, 0, 0, 'm1',
                            1, 1, 0, 'SERVER_TAG', 0, 0, 0, NULL),
                           (2, 1, 2000, 'alice', 'alice', 'JOIN', 'joined', 0, 0, 0, 'm2',
                            1, 2, 0, 'SERVER_TAG', 0, 0, 0, NULL),
                           (3, 2, 3000, 'bob', 'bob', 'PRIVMSG', 'channel', 0, 1, 0, 'm3',
                            1, 3, 0, 'SERVER_TAG', 0, 0, 0, NULL)""",
            )
            execSQL("INSERT INTO users(networkId, nick, away) VALUES (1, 'alice', 0)")
            execSQL("INSERT INTO members(bufferId, nick, prefixes) VALUES (2, 'alice', '')")
        }
        legacyHelper!!.close()
        legacyHelper = null

        val migrated =
            Room
                .databaseBuilder(context, MotdDatabase::class.java, DB_NAME)
                .addMigrations(*ALL_MIGRATIONS)
                .build()
        try {
            val sqlite = migrated.openHelper.writableDatabase
            sqlite.query("SELECT serverIconUrl FROM networks WHERE id = 1").use { cursor ->
                check(cursor.moveToFirst())
                assertTrue(cursor.isNull(0))
            }
            sqlite.query("SELECT monitorActivityTime FROM buffers WHERE id = 1").use { cursor ->
                check(cursor.moveToFirst())
                assertEquals(1_000L, cursor.getLong(0))
            }
            sqlite.query("SELECT monitorActivityTime FROM buffers WHERE id = 2").use { cursor ->
                check(cursor.moveToFirst())
                assertTrue(cursor.isNull(0))
            }
            sqlite.query("SELECT COUNT(*), SUM(isBot), COUNT(channelContext) FROM messages").use { cursor ->
                check(cursor.moveToFirst())
                assertEquals(3, cursor.getInt(0))
                assertEquals(0, cursor.getInt(1))
                assertEquals(0, cursor.getInt(2))
            }
            sqlite.query("SELECT isBot FROM users UNION ALL SELECT isBot FROM members").use { cursor ->
                while (cursor.moveToNext()) assertEquals(0, cursor.getInt(0))
            }
            sqlite.query("PRAGMA index_list(messages)").use { cursor ->
                val name = cursor.getColumnIndexOrThrow("name")
                val names = buildSet { while (cursor.moveToNext()) add(cursor.getString(name)) }
                assertTrue("mention index missing", "index_messages_bufferId_hasMention_isSelf_kind_serverTime_timelineOrder_id" in names)
            }
        } finally {
            migrated.close()
        }
    }

    @Test
    fun migrateVersion38ToCurrent_preservesHistoryWithoutInventingWatchEligibility() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.deleteDatabase(DB_NAME)
            legacyHelper =
                FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration
                        .builder(context)
                        .name(DB_NAME)
                        .callback(
                            object : SupportSQLiteOpenHelper.Callback(38) {
                                override fun onCreate(db: SupportSQLiteDatabase) = createExportedVersion(db, 38)

                                override fun onUpgrade(
                                    db: SupportSQLiteDatabase,
                                    old: Int,
                                    new: Int,
                                ) = Unit
                            },
                        ).build(),
                )
            legacyHelper!!.writableDatabase.apply {
                execSQL(
                    """INSERT INTO networks
                        (id, name, role, host, port, tls, nick, username, realname, saslMechanism,
                         autoConnect, ordering, restoreAutoConnect)
                        VALUES (1, 'libera', 'DIRECT', 'irc.libera.chat', 6697, 1, 'me', 'me', 'Me',
                                'NONE', 1, 0, 1)""",
                )
                execSQL(
                    """INSERT INTO buffers
                        (id, networkId, name, displayName, type, joined, membershipCycle, pinned,
                         muted, archived, ordering, historyComplete, dismissed)
                        VALUES (1, 1, '#motd', '#motd', 'CHANNEL', 1, 0, 0, 1, 0, 0, 0, 0)""",
                )
                execSQL(
                    """INSERT INTO messages
                        (id, bufferId, serverTime, sender, normalizedActor, kind, text, isSelf,
                         hasMention, failed, dedupKey, serverTimeAuthoritative, timelineOrder,
                         timelineOrderConfirmed, timeProvenance, notificationHandled,
                         notificationClaimed, soundHandled)
                        VALUES (1, 1, 1000, 'alice', 'alice', 'PRIVMSG', 'ordinary', 0, 0, 0, 'm1',
                                1, 1, 0, 'SERVER_TAG', 0, 0, 0),
                               (2, 1, 2000, 'alice', 'alice', 'PRIVMSG', 'me: mention', 0, 1, 0, 'm2',
                                1, 2, 0, 'SERVER_TAG', 0, 0, 0)""",
                )
                execSQL(
                    """INSERT INTO event_observations
                        (networkId, timelineEventId, origin, receiveOrder, timeProvenance,
                         semanticFingerprint, observedAt)
                        SELECT 1, id, 'LIVE', id, 'SERVER_TAG', X'01', serverTime FROM messages""",
                )
            }
            legacyHelper!!.close()
            legacyHelper = null

            val migrated =
                Room
                    .databaseBuilder(context, MotdDatabase::class.java, DB_NAME)
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
            try {
                assertEquals(
                    listOf("ordinary", "me: mention"),
                    migrated.messageDao().historyRowsForMerge(1).map { it.text },
                )
                assertEquals(
                    listOf("me: mention"),
                    migrated.canonicalTimelineDao().pendingNotifications(10, window = Long.MAX_VALUE / 2, maxRows = Int.MAX_VALUE).map { it.text },
                )
                assertEquals(
                    listOf("me: mention"),
                    migrated
                        .messageDao()
                        .recentNotifiable(
                            bufferId = 1,
                            afterTime = Long.MIN_VALUE,
                            afterEventId = Long.MIN_VALUE,
                            excludeEventId = -1,
                            limit = 10,
                            hasMention = null,
                        ).map { it.text },
                )
            } finally {
                migrated.close()
            }
        }

    @Test
    fun migrateVersion56ToCurrent_preservesDirectMentionsWithoutClassifyingOldBodies() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            legacyHelper =
                FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration
                        .builder(context)
                        .name(DB_NAME)
                        .callback(
                            object : SupportSQLiteOpenHelper.Callback(56) {
                                override fun onCreate(db: SupportSQLiteDatabase) = createExportedVersion(db, 56)

                                override fun onUpgrade(
                                    db: SupportSQLiteDatabase,
                                    old: Int,
                                    new: Int,
                                ) = Unit
                            },
                        ).build(),
                )
            legacyHelper!!.writableDatabase.apply {
                execSQL(
                    """INSERT INTO networks
                        (id, name, role, host, port, tls, nick, username, realname, saslMechanism,
                         autoConnect, ordering, restoreAutoConnect)
                        VALUES (1, 'Network', 'DIRECT', 'irc.example.org', 6697, 1, 'me', 'me', 'Me',
                                'NONE', 1, 0, 1)""",
                )
                execSQL(
                    """INSERT INTO buffers
                        (id, networkId, name, displayName, type, joined, membershipCycle, pinned,
                         muted, archived, ordering, historyComplete, dismissed)
                        VALUES (1, 1, '#room', '#room', 'CHANNEL', 1, 0, 0, 0, 0, 0, 0, 0)""",
                )
                execSQL(
                    """INSERT INTO messages
                        (id, bufferId, serverTime, sender, normalizedActor, kind, text, isSelf,
                         hasMention, failed, dedupKey, serverTimeAuthoritative, timelineOrder,
                         timelineOrderConfirmed, timeProvenance, notificationHandled,
                         notificationClaimed, soundHandled)
                        VALUES (1, 1, 1000, 'alice', 'alice', 'PRIVMSG', 'ordinary', 0, 0, 0, 'ordinary',
                                1, 1, 0, 'SERVER_TAG', 0, 0, 0),
                               (2, 1, 2000, 'alice', 'alice', 'PRIVMSG', 'me: mention', 0, 1, 0, 'mention',
                                1, 2, 0, 'SERVER_TAG', 0, 0, 0),
                               (3, 1, 3000, 'alice', 'alice', 'REDACTED', 'Message deleted', 0, 0, 0, 'redacted',
                                1, 3, 0, 'SERVER_TAG', 0, 0, 0)""",
                )
            }
            legacyHelper!!.close()
            legacyHelper = null

            val migrated = Room.databaseBuilder(context, MotdDatabase::class.java, DB_NAME).addMigrations(*ALL_MIGRATIONS).build()
            try {
                val events = migrated.canonicalTimelineDao().eventsForRoom(1)
                assertEquals(listOf(false, true, false), events.map { it.hasMention })
                assertEquals(listOf(false, true, false), events.map { it.directMention })
                assertEquals(listOf(KeywordMatch.NONE, KeywordMatch.NONE, null), events.map { it.keywordMatch })
            } finally {
                migrated.close()
            }
        }

    @Test
    fun migrateVersion57ToCurrent_keepsHardRulesAndFreezesExistingPeerRows() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            legacyHelper =
                FrameworkSQLiteOpenHelperFactory().create(
                    SupportSQLiteOpenHelper.Configuration
                        .builder(context)
                        .name(DB_NAME)
                        .callback(
                            object : SupportSQLiteOpenHelper.Callback(57) {
                                override fun onCreate(db: SupportSQLiteDatabase) = createExportedVersion(db, 57)

                                override fun onUpgrade(
                                    db: SupportSQLiteDatabase,
                                    old: Int,
                                    new: Int,
                                ) = Unit
                            },
                        ).build(),
                )
            legacyHelper!!.writableDatabase.apply {
                execSQL(
                    """INSERT INTO networks
                        (id, name, role, host, port, tls, nick, username, realname, saslMechanism,
                         autoConnect, ordering, restoreAutoConnect)
                        VALUES (1, 'Network', 'DIRECT', 'irc.example.org', 6697, 1, 'me', 'me', 'Me',
                                'NONE', 1, 0, 1)""",
                )
                execSQL(
                    """INSERT INTO buffers
                        (id, networkId, name, displayName, type, joined, membershipCycle, pinned,
                         muted, archived, ordering, historyComplete, dismissed)
                        VALUES (1, 1, '#room', '#room', 'CHANNEL', 1, 0, 0, 0, 0, 0, 0, 0)""",
                )
                execSQL("INSERT INTO network_ignores (id, networkId, pattern, enabled, createdAt) VALUES (7, 1, 'alice!*@*', 1, 1)")
                execSQL(
                    """INSERT INTO messages
                        (id, bufferId, serverTime, sender, normalizedActor, kind, text, isSelf,
                         hasMention, failed, dedupKey, serverTimeAuthoritative, timelineOrder,
                         timelineOrderConfirmed, timeProvenance, notificationHandled,
                         notificationClaimed, soundHandled)
                        VALUES (1, 1, 1000, 'alice', 'alice', 'PRIVMSG', 'old peer', 0, 0, 0, 'peer',
                                1, 1, 0, 'SERVER_TAG', 0, 0, 0),
                               (2, 1, 2000, 'me', 'me', 'PRIVMSG', 'own', 1, 0, 0, 'self',
                                1, 2, 0, 'SERVER_TAG', 0, 0, 0)""",
                )
                execSQL(
                    """INSERT INTO reactions (id, bufferId, targetMsgid, actorKey, sender, emoji, serverTime, targetEventId)
                       VALUES (8, 1, 'own', 'nick:bob', 'Bob', '+1', 3000, 2),
                              (9, 1, 'pruned', 'nick:bob', 'Bob', '+1', 3001, 99)""",
                )
            }
            legacyHelper!!.close()
            legacyHelper = null

            val migrated = Room.databaseBuilder(context, MotdDatabase::class.java, DB_NAME).addMigrations(*ALL_MIGRATIONS).build()
            try {
                val dao = migrated.networkIgnoreDao()
                val hard = dao.allForNetwork(1).single()
                assertEquals(7L, hard.id)
                assertTrue(hard.enabled && hard.dropMessages)
                assertEquals(0, hard.suppressedSignals)
                dao.upsert(hard.copy(id = 0, dropMessages = false, suppressedSignals = SUPPRESS_UNREAD))
                assertEquals(listOf(true, false), dao.allForNetwork(1).map { it.dropMessages })
                val events = migrated.canonicalTimelineDao().eventsForRoom(1)
                assertEquals(listOf(0, null), events.map { it.suppressedSignals })
                assertTrue(events.all { it.suppressionClassifiedAtOrder == null })
                val reactions = migrated.reactionDao().forRoom(1)
                assertEquals(listOf(8L, 9L), reactions.map { it.id })
                assertEquals(listOf(2L, null), reactions.map { it.targetEventId })
                assertTrue(
                    reactions.all {
                        it.activityAt == null && it.activitySender == null && it.activityAccount == null &&
                            !it.activityHasWireTime && it.activityEventMsgid == null
                    },
                )
                assertEquals(2, migrated.historyPruneDao().deleteOldest(1, 2_001L, presence = false, chunk = 2))
                assertEquals(listOf(9L), migrated.reactionDao().forRoom(1).map { it.id })
            } finally {
                migrated.close()
            }
        }

    @Test
    fun migrateVersion61ToCurrent_doesNotMakeLegacyDisplayNamesAuthoritative() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            legacyHelper = openExportedDatabase(context, 61)
            legacyHelper!!.writableDatabase.execSQL(
                """INSERT INTO networks
                    (id, name, role, parentId, bouncerNetId, host, port, tls, nick, username,
                     realname, saslMechanism, autoConnect, ordering, restoreAutoConnect)
                    VALUES (1, 'Direct', 'DIRECT', NULL, NULL, 'irc.example.org', 6697, 1, 'me', 'me', 'Me', 'NONE', 1, 0, 1),
                           (2, 'Soju', 'BOUNCER_ROOT', NULL, NULL, 'bnc.example.org', 6697, 1, 'me', 'me', 'Me', 'NONE', 1, 1, 1),
                           (3, 'Local alias', 'BOUNCER_CHILD', 2, '42', 'irc.example.net', 6697, 1, 'me', 'me', 'Me', 'NONE', 1, 2, 1)""",
            )
            legacyHelper!!.close()
            legacyHelper = null

            val migrated = Room.databaseBuilder(context, MotdDatabase::class.java, DB_NAME).addMigrations(*ALL_MIGRATIONS).build()
            try {
                val dao = migrated.networkDao()
                assertNull(requireNotNull(dao.byId(1)).bouncerNetworkName)
                assertNull(requireNotNull(dao.byId(2)).bouncerNetworkName)
                val child = dao.childrenOf(2).single()
                assertEquals(3L, child.id)
                assertEquals("42", child.bouncerNetId)
                assertEquals("Local alias", child.name)
                assertNull(child.bouncerNetworkName)
            } finally {
                migrated.close()
            }
        }

    @Test
    fun migrateVersion62ToCurrent_keepsPermanentMuteAndReadStateWithoutSnoozing() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            legacyHelper = openExportedDatabase(context, 62)
            legacyHelper!!.writableDatabase.apply {
                execSQL(
                    """INSERT INTO networks(id,name,role,host,port,tls,nick,username,realname,saslMechanism,autoConnect,ordering,restoreAutoConnect)
                       VALUES (1,'Net','DIRECT','irc.example.org',6697,1,'me','me','Me','NONE',1,0,1)""",
                )
                execSQL(
                    """INSERT INTO buffers(id,networkId,name,displayName,type,joined,membershipCycle,pinned,muted,archived,ordering,
                                           historyComplete,dismissed,readMarkerTime,localReadAnchorTime,localReadAnchorEventId,localUnreadFloorTime)
                       VALUES (2,1,'#room','#room','CHANNEL',1,1,0,1,0,0,0,0,100,200,7,300)""",
                )
            }
            legacyHelper!!.close()
            legacyHelper = null
            val migrated = Room.databaseBuilder(context, MotdDatabase::class.java, DB_NAME).addMigrations(*ALL_MIGRATIONS).build()
            try {
                val dao = migrated.bufferDao()
                val room = requireNotNull(dao.observeById(2))
                assertNull(room.notificationMuteUntil)
                assertTrue(room.muted)
                assertEquals(100L, room.readMarkerTime)
                assertEquals(200L, room.localReadAnchorTime)
                assertEquals(7L, room.localReadAnchorEventId)
                assertEquals(300L, room.localUnreadFloorTime)
                dao.extendNotificationMute(2, 4_000)
                assertEquals(room.copy(notificationMuteUntil = 4_000), dao.observeById(2))
            } finally {
                migrated.close()
            }
        }

    @Test
    fun migrateVersion63ToCurrent_keepsRoomsInheritingUntilAnOverrideIsSaved() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            legacyHelper = openExportedDatabase(context, 63)
            legacyHelper!!.writableDatabase.apply {
                execSQL(
                    """INSERT INTO networks(id,name,role,host,port,tls,nick,username,realname,saslMechanism,autoConnect,ordering,restoreAutoConnect)
                       VALUES (1,'Net','DIRECT','irc.example.org',6697,1,'me','me','Me','NONE',1,0,1)""",
                )
                execSQL(
                    """INSERT INTO buffers(id,networkId,name,displayName,type,joined,membershipCycle,pinned,muted,archived,ordering,
                                           historyComplete,dismissed,messageBackgroundOpacityOverride)
                       VALUES (2,1,'#room','#room','CHANNEL',1,1,0,0,0,0,0,0,37),
                              (3,1,'*server*','Net','SERVER',0,0,0,0,0,0,0,0,NULL)""",
                )
            }
            legacyHelper!!.close()
            legacyHelper = null

            val builder = Room.databaseBuilder(context, MotdDatabase::class.java, DB_NAME).addMigrations(*ALL_MIGRATIONS)
            val migrated = builder.build()
            try {
                assertEquals(DECLARED_VERSION, migrated.openHelper.writableDatabase.version)
                val dao = migrated.bufferDao()
                assertNull(requireNotNull(dao.observeById(2)).twoLineMessageBordersOverride)
                assertNull(requireNotNull(dao.observeById(3)).twoLineMessageBordersOverride)
                assertEquals(1, dao.setTwoLineMessageBordersOverride(2, false))
                assertEquals(1, dao.setTwoLineMessageBordersOverride(3, true))
                assertEquals(0, dao.setTwoLineMessageBordersOverride(-1, false))
            } finally {
                migrated.close()
            }

            val reopened = builder.build()
            try {
                val dao = reopened.bufferDao()
                assertEquals(false, dao.observeById(2)?.twoLineMessageBordersOverride)
                assertEquals(true, dao.observeById(3)?.twoLineMessageBordersOverride)
                assertEquals(1, dao.setTwoLineMessageBordersOverride(2, null))
                val reset = requireNotNull(dao.observeById(2))
                assertNull(reset.twoLineMessageBordersOverride)
                assertEquals(37, reset.messageBackgroundOpacityOverride)
                assertEquals(true, dao.observeById(3)?.twoLineMessageBordersOverride)
            } finally {
                reopened.close()
            }
        }

    @Test
    fun migrateVersion64ToCurrent_keepsExistingSojuChatsVisibleAndInFolders() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            legacyHelper = openExportedDatabase(context, 64)
            legacyHelper!!.writableDatabase.apply {
                execSQL(
                    """INSERT INTO networks(id,name,role,parentId,bouncerNetId,host,port,tls,nick,username,realname,
                                            saslMechanism,autoConnect,ordering,restoreAutoConnect)
                       VALUES (1,'soju','BOUNCER_ROOT',NULL,NULL,'soju.example.org',6697,1,'me','me','Me','NONE',1,0,1),
                              (2,'Work','BOUNCER_CHILD',1,'42','irc.example.org',6697,1,'me','me','Me','NONE',1,1,1)""",
                )
                execSQL("INSERT INTO chat_folders(id,displayName,normalizedName,iconKind,iconKey,ordering,expanded) VALUES (3,'Work','work','GENERIC','folder',0,1)")
                execSQL(
                    """INSERT INTO buffers(id,networkId,name,displayName,type,joined,membershipCycle,pinned,muted,archived,ordering,
                                           historyComplete,dismissed,folderId)
                       VALUES (4,2,'#team','#team','CHANNEL',1,1,0,0,0,0,0,0,3)""",
                )
            }
            legacyHelper!!.close()
            legacyHelper = null

            val builder = Room.databaseBuilder(context, MotdDatabase::class.java, DB_NAME).addMigrations(*ALL_MIGRATIONS)
            val migrated = builder.build()
            try {
                val networks = migrated.networkDao()
                val chats = migrated.bufferDao().observeChatList()
                assertEquals(listOf(1L, 2L), networks.observeVisible().first().map { it.id })
                assertEquals(3L, chats.first().single().folderId)
                networks.setBouncerChildHidden(2, true)
            } finally {
                migrated.close()
            }
            val reopened = builder.build()
            try {
                val chats = reopened.bufferDao().observeChatList()
                assertTrue(chats.first().isEmpty())
                assertEquals(mapOf(3L to listOf(4L)), reopened.chatFolderDao().observeMemberships().first())
                reopened.networkDao().setBouncerChildHidden(2, false)
                val room = chats.first().single()
                assertEquals(4L, room.bufferId)
                assertEquals(3L, room.folderId)
            } finally {
                reopened.close()
            }
        }

    @Test
    fun migrateVersion65ToCurrent_preservesDuplicateMirrorsAndUpdatesOnlyTheOldest() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            legacyHelper = openExportedDatabase(context, 65)
            legacyHelper!!.writableDatabase.execSQL(
                """INSERT INTO networks
                    (id,name,role,parentId,bouncerNetId,bouncerNetworkName,host,port,tls,nick,username,realname,
                     saslMechanism,autoConnect,ordering,restoreAutoConnect,hiddenLocally)
                    VALUES (1,'Soju','BOUNCER_ROOT',NULL,NULL,NULL,'bnc.example',6697,1,'me','me','Me','NONE',1,0,0,0),
                           (3,'Second','BOUNCER_CHILD',1,'42','Other','irc.two',6697,1,'two','me','Me','NONE',1,1,0,0),
                           (2,'First','BOUNCER_CHILD',1,'42',NULL,'irc.one',6698,1,'one','me','Me','NONE',1,2,0,1)""",
            )
            legacyHelper!!.close()
            legacyHelper = null

            val migrated = Room.databaseBuilder(context, MotdDatabase::class.java, DB_NAME).addMigrations(*ALL_MIGRATIONS).build()
            try {
                val dao = migrated.networkDao()
                val first = requireNotNull(dao.byId(2))
                val second = requireNotNull(dao.byId(3))
                assertEquals("First", first.name)
                assertTrue(first.hiddenLocally)
                assertNull(first.bouncerNetworkName)
                assertEquals("Second", second.name)
                assertEquals("Other", second.bouncerNetworkName)
                assertEquals(2L, dao.bouncerChildId(1, "42"))
                assertEquals(1, dao.updateBouncerConnection(1, "42", null, null, null, "First"))
                assertEquals(0, dao.updateBouncerConnection(1, "42", "irc.one", 6698, "one", "First"))
                assertEquals(first.copy(bouncerNetworkName = "First"), dao.byId(2))
                assertEquals(second, dao.byId(3))
            } finally {
                migrated.close()
            }
        }

    @Test
    fun migrateVersion67ToCurrent_onlyUnsentRowsInheritTheOriginalDeadline() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            legacyHelper = openExportedDatabase(context, 67)
            legacyHelper!!.writableDatabase.apply {
                execSQL(
                    """INSERT INTO networks(id,name,role,host,port,tls,nick,username,realname,saslMechanism,autoConnect,ordering,restoreAutoConnect)
                       VALUES (1,'Net','DIRECT','irc.example.org',6697,1,'me','me','Me','NONE',1,0,1)""",
                )
                execSQL(
                    """INSERT INTO buffers(id,networkId,name,displayName,type,joined,membershipCycle,pinned,muted,archived,ordering,
                                           historyComplete,dismissed)
                       VALUES (2,1,'alice','alice','QUERY',1,0,0,0,0,0,0,0)""",
                )
                execSQL(
                    """INSERT INTO messages(id,bufferId,serverTime,sender,normalizedActor,kind,text,isSelf,hasMention,failed,dedupKey,
                                              serverTimeAuthoritative,timelineOrder,timelineOrderConfirmed,timeProvenance,
                                              notificationHandled,notificationClaimed,soundHandled,pendingLabel,composerDestination,composerDelivery)
                       VALUES (3,2,1000,'me','me','PRIVMSG','pending',1,0,0,'p',0,3,0,'LOCAL_CLOCK',0,0,0,'first','1:2:QUERY:alice','QUEUED'),
                              (4,2,2000,'me','me','PRIVMSG','sent',1,0,0,'s',0,4,0,'LOCAL_CLOCK',0,0,0,'second','1:2:QUERY:alice','SENDING')""",
                )
            }
            legacyHelper!!.close()
            legacyHelper = null

            val migrated = Room.databaseBuilder(context, MotdDatabase::class.java, DB_NAME).addMigrations(*ALL_MIGRATIONS).build()
            try {
                val dao = migrated.messageDao()
                assertEquals(91_000L, dao.byId(3)?.composerDeadline)
                assertEquals(1_000L, dao.byId(3)?.serverTime)
                assertNull(dao.byId(4)?.composerDeadline)
                dao.expireQueued(91_000L)
                assertEquals(true, dao.byId(3)?.failed)
                assertEquals(ComposerDelivery.SENDING, dao.byId(4)?.composerDelivery)
                assertEquals(false, dao.byId(4)?.failed)
            } finally {
                migrated.close()
            }
        }

    @Test
    fun migrateVersion68ToCurrent_preservesSavedMessagesAndKeepsNotesIndependentOfNetworks() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            legacyHelper = openExportedDatabase(context, 68)
            legacyHelper!!.writableDatabase.apply {
                execSQL(
                    """INSERT INTO networks(id,name,role,host,port,tls,nick,username,realname,saslMechanism,autoConnect,ordering,restoreAutoConnect)
                       VALUES (1,'Net','DIRECT','irc.example.org',6697,1,'me','me','Me','NONE',1,0,1)""",
                )
                execSQL(
                    """INSERT INTO saved_messages(id,eventId,bufferId,networkId,channelName,msgid,sender,text,savedAt,serverTime,networkName,conversationName)
                       VALUES (4,3,2,1,'#room','original','alice','saved text',2000,1000,'Net','#room'),
                              (5,6,2,1,'#room','redacted','bob',NULL,3000,2000,'Net','#room')""",
                )
                execSQL("INSERT INTO saved_message_redactions(networkId,bufferId,msgid,channelName) VALUES (1,2,'redacted','#room')")
            }
            legacyHelper!!.close()
            legacyHelper = null

            val builder = Room.databaseBuilder(context, MotdDatabase::class.java, DB_NAME).addMigrations(*ALL_MIGRATIONS)
            val note = SavedNote("798c1ef2-724b-430f-b3ca-5914d0bdf631", "local only", 4000, null)
            val draft = SavedNoteDraft("editing", note.id)
            val migrated = builder.build()
            try {
                val messages = migrated.savedMessagesDao()
                assertEquals(listOf(5L to null, 4L to "saved text"), messages.observe().first().map { it.id to it.text })
                assertTrue(messages.wasRedacted(1, 2, "redacted"))
                val notes = migrated.savedNotesDao()
                assertTrue(notes.observe().first().isEmpty())
                assertNull(notes.draft())
                notes.insert(note)
                notes.upsertDraft(SavedNoteDraftEntity(draft))
                migrated.networkDao().deleteLocalTree(1)
                assertTrue(messages.observe().first().isEmpty())
            } finally {
                migrated.close()
            }

            val reopened = builder.build()
            try {
                val notes = reopened.savedNotesDao()
                assertEquals(listOf(note), notes.observe().first())
                assertEquals(draft, notes.draft())
            } finally {
                reopened.close()
            }
        }

    @Test
    fun migrateVersion69ToCurrent_preservesNotebookAndAddsIndependentVoiceAndScheduleStorage() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val note = SavedNote("offline-note", "keep this text", 1000, 2000)
            val draft = SavedNoteDraft("unfinished edit", note.id)
            legacyHelper = openExportedDatabase(context, 69)
            legacyHelper!!.writableDatabase.apply {
                execSQL(
                    "INSERT INTO saved_notes(id,text,createdAt,editedAt) VALUES (?,?,?,?)",
                    arrayOf<Any?>(note.id, note.text, note.createdAt, note.editedAt),
                )
                execSQL(
                    "INSERT INTO saved_note_draft(id,text,editingId) VALUES (1,?,?)",
                    arrayOf(draft.text, draft.editingId),
                )
            }
            legacyHelper!!.close()
            legacyHelper = null

            val migrated = Room.databaseBuilder(context, MotdDatabase::class.java, DB_NAME).addMigrations(*ALL_MIGRATIONS).build()
            try {
                assertEquals(listOf(note), migrated.savedNotesDao().observe().first())
                assertEquals(draft, migrated.savedNotesDao().draft())
                val voices = migrated.savedVoiceNotesDao().observe().first()
                assertTrue(voices.isEmpty())
            } finally {
                migrated.close()
            }
        }

    @Test
    fun migrateVersion70ToCurrent_preservesReactorWithoutInventingBotEvidenceAndInheritsModeVisibility() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            legacyHelper = openExportedDatabase(context, 70)
            legacyHelper!!.writableDatabase.apply {
                execSQL(
                    """INSERT INTO networks(id,name,role,host,port,tls,nick,username,realname,saslMechanism,autoConnect,ordering,restoreAutoConnect)
                       VALUES (1,'Net','DIRECT','irc.example.org',6697,1,'me','me','Me','NONE',1,0,1)""",
                )
                execSQL(
                    """INSERT INTO buffers(id,networkId,name,displayName,type,joined,membershipCycle,pinned,muted,archived,ordering,historyComplete,dismissed)
                       VALUES (1,1,'#room','#room','CHANNEL',1,0,0,0,0,0,0,0)""",
                )
                execSQL(
                    """INSERT INTO reactions(id,bufferId,targetMsgid,actorKey,sender,emoji,serverTime,activityAt,activitySender)
                       VALUES (1,1,'parent','nick:alice','Alice','+1',1000,1000,'Alice')""",
                )
            }
            legacyHelper!!.close()
            legacyHelper = null

            val migrated = Room.databaseBuilder(context, MotdDatabase::class.java, DB_NAME).addMigrations(*ALL_MIGRATIONS).build()
            try {
                assertNull(checkNotNull(migrated.bufferDao().byName(1, "#room")).showModeChangesOverride)
                val reaction = migrated.reactionDao().forRoom(1).single()
                assertEquals("Alice", reaction.activitySender)
                assertEquals(1000L, reaction.activityAt)
                assertEquals(false, reaction.activityIsBot)
            } finally {
                migrated.close()
            }
        }

    private fun openExportedDatabase(
        context: Context,
        version: Int,
    ): SupportSQLiteOpenHelper =
        FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration
                .builder(context)
                .name(DB_NAME)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(version) {
                        override fun onCreate(db: SupportSQLiteDatabase) = createExportedVersion(db, version)

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                ).build(),
        )

    private fun schemaResource(version: Int): URL? = javaClass.classLoader?.getResource("${MotdDatabase::class.java.canonicalName}/$version.json")

    /** Creates the real v1 tables, indices, FTS triggers, and Room identity from the tracked JSON. */
    private fun createExportedVersion1(db: SupportSQLiteDatabase) = createExportedVersion(db, 1)

    private companion object {
        const val DB_NAME = "all-migrations-test.db"

        /** Mirrors the CLASS-retained `@Database` version for the migrated database check. */
        const val DECLARED_VERSION = 71
    }
}
