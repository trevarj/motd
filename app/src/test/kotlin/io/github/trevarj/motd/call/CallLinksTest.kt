package io.github.trevarj.motd.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class CallLinksTest {
    @Test fun `official guest URLs retain the exact original`() {
        val cases =
            listOf(
                "https://meet.google.com:443/abc-defg-hij" to CallProvider.GOOGLE_MEET,
                "HTTPS://US02WEB.ZOOM.US/j/12345678901?pwd=a%2Bb%3D&omn=203" to CallProvider.ZOOM,
                "https://zoom.us/wc/12345678901/join?pwd=abc" to CallProvider.ZOOM,
                "https://zoom.us/my/example.room" to CallProvider.ZOOM,
                "https://signal.link/call/#key=abcd-efgh-ijkl-mnpq" to CallProvider.SIGNAL,
                "https://call.whatsapp.com/video/Abcdefghijklmnop123456" to CallProvider.WHATSAPP,
                "https://call.whatsapp.com/voice/Abcdefghijklmnop123456" to CallProvider.WHATSAPP,
                "https://talk.brave.com/0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefg" to CallProvider.BRAVE_TALK,
                "https://framatalk.org/FramaRoom" to CallProvider.FRAMATALK,
                "https://meet.jit.si/Weekly%20Call#config.startWithAudioMuted=true" to CallProvider.JITSI,
                "https://meet.livekit.io/rooms/abc-defg?codec=vp9#abc%2Fdef" to CallProvider.LIVEKIT,
            )
        for ((url, provider) in cases) {
            assertEquals(url, provider, recognizeCallLink(url)?.provider)
            assertEquals(url, recognizeCallLink(url)?.url)
        }
        assertEquals("meet.google.com", recognizeCallLink(cases.first().first)?.host)
    }

    @Test fun `Discord channel and invite routes only gain a brand when explicitly shared`() {
        val discordLinks =
            listOf(
                "https://discord.gg/a1B2c3",
                "https://discord.com/invite/a1B2c3",
                "https://discord.com/channels/123456789012345678/234567890123456789",
                "https://discord.com/channels/@me/234567890123456789",
            )
        for (link in discordLinks) {
            assertNull(link, recognizeCallLink(link))
            assertEquals(CallProvider.DISCORD, recognizeCallLink(link, explicit = true)?.provider)
        }
        val message = "https://discord.com/channels/123/456/789"
        assertEquals(CallLink(message, "discord.com", null), recognizeCallLink(message, explicit = true))
    }

    @Test fun `Mumble accepts server and channel addresses without credentials`() {
        val channel = "mumble://[2001:db8::1]:64739/ChanA/Chan%20B?version=1.2.0&title=My%20Server"
        assertEquals(CallLink(channel, "[2001:db8::1]:64739", CallProvider.MUMBLE), recognizeCallLink(channel))
        val server = "mumble://voice.example.org:64738/"
        assertEquals(CallLink(server, "voice.example.org", CallProvider.MUMBLE), recognizeCallLink(server))
        assertNull(recognizeCallLink("mumble://nick:secret@voice.example.org/Room", explicit = true))
        assertNull(recognizeCallLink("mumble://nick@voice.example.org/Room"))
        assertNull(recognizeCallLink("mumble://voice.example.org/Room?password=secret", explicit = true))
    }

    @Test fun `custom recognition requires the installation origin and the provider guest route`() {
        val providers =
            mapOf(
                CallProvider.JITSI to "https://calls.example.org:8443/video/",
                CallProvider.NEXTCLOUD_TALK to "https://calls.example.org:8443/cloud",
                CallProvider.ELEMENT_CALL to "https://calls.example.org:8443/matrix",
                CallProvider.LIVEKIT to "https://calls.example.org:8443/meet",
            )
        val root = "https://calls.example.org:8443"
        val cases =
            listOf(
                "$root/video/Weekly%20Room" to CallProvider.JITSI,
                "$root/cloud/call/a1b2c3d4" to CallProvider.NEXTCLOUD_TALK,
                "$root/cloud/index.php/call/abcd1234?access=guest%2Btoken" to CallProvider.NEXTCLOUD_TALK,
                "$root/matrix/room/#/weekly-sync?roomId=%21abc123%3Aexample.org&password=abc%2Bdef" to CallProvider.ELEMENT_CALL,
                "$root/matrix/room/#/weekly-sync?roomId=!opaqueRoomId&intent=join_existing" to CallProvider.ELEMENT_CALL,
                "$root/meet/rooms/weekly-sync#abc%2Fdef" to CallProvider.LIVEKIT,
            )
        for ((url, provider) in cases) {
            assertNull(url, recognizeCallLink(url))
            assertEquals(CallLink(url, "calls.example.org:8443", provider), recognizeCallLink(url, providers))
        }
        for (url in listOf(
            "$root/video/",
            "$root/videos/WeeklyRoom",
            "$root/video%2fWeeklyRoom",
            "$root/video/%2e%2e/WeeklyRoom",
            "$root/video/http-bind",
            "$root/cloud/apps/spreed/WeeklyRoom",
            "$root/cloud/call/abcd1234/recording",
            "$root/matrix/room/#/weekly-sync?password=abc",
            "$root/matrix/room/#/weekly-sync?roomId=!abc123:example.org&parentUrl=https://elsewhere.example",
            "$root/meet/weekly-sync",
            "$root/meet/rooms/weekly-sync?%72edirect_url=https://elsewhere.example",
            "$root/meeting/rooms/weekly-sync",
            "https://calls.example.org/video/WeeklyRoom",
            "https://calls.example.org:8444/video/WeeklyRoom",
            "https://calls.example.org.evil.example:8443/video/WeeklyRoom",
        )) {
            assertNull(url, recognizeCallLink(url, providers))
        }

        val defaultPort = "https://calls.example.org:443/video/WeeklyRoom"
        val jitsi = mapOf(CallProvider.JITSI to "https://calls.example.org/video")
        assertEquals(CallLink(defaultPort, "calls.example.org", CallProvider.JITSI), recognizeCallLink(defaultPort, jitsi))
    }

    @Test fun `explicit format shares unknown HTTPS without trusting names or redirect hints`() {
        val unknownLinks =
            listOf(
                "https://guest.example.net:9443/r/Brunch%20Call?k=a%2Bb#one",
                "https://teams.microsoft.com/l/meetup-join/example",
                "https://meet.google.com.evil.example/abc-defg-hij",
                "https://meet.google.com:444/abc-defg-hij",
                "https://zoom.us/signin?redirect=https://zoom.us/j/12345678901",
                "https://zoom.us/j/12345678901?next=https://elsewhere.example",
                "https://signal.link/call/",
                "https://signal.link/#key=abcd-efgh",
                "https://chat.whatsapp.com/Abcdefghijklmnop123456",
                "https://call.whatsapp.com/group/Abcdefghijklmnop123456",
                "https://talk.brave.com/widget",
                "https://framatalk.org/abc/en/",
                "https://meet.jit.si/config.js",
            )
        for (link in unknownLinks) {
            assertNull(link, recognizeCallLink(link))
            val explicit = recognizeCallLink(link, explicit = true)
            assertEquals(link, explicit?.url)
            assertNull(link, explicit?.provider)
        }
        assertEquals("guest.example.net:9443", recognizeCallLink(unknownLinks.first(), explicit = true)?.host)
    }

    @Test fun `even explicit shares reject malformed URLs and raw LiveKit connections`() {
        val liveKit = mapOf(CallProvider.LIVEKIT to "https://guest.example.net/meet")
        val invalid =
            listOf(
                "example.net/Room",
                "https:example.net/Room",
                "https:///example.net/Room",
                "https://example.net:/Room",
                "https://example.net:65536/Room",
                "https://example.net:0/Room",
                "https://example.net/room%ZZ",
                "https://example.net/room\n",
                "https://example.net/room?key=a%0db",
                "https://example.net\\@meet.google.com/abc-defg-hij",
                "https://meet.google.com@elsewhere.example/abc-defg-hij",
                "https://nickname@meet.google.com/abc-defg-hij",
                "https://name:password@elsewhere.example/room",
                "http://meet.google.com/abc-defg-hij",
                "intent://meet.google.com/abc-defg-hij",
                "https://meet.google.com/new",
                "https://zoom.us/s/12345678901",
                "https://zoom.us/start",
                "https://zoom.us/j/12345678901?zak=secret",
                "https://meet.jit.si/WeeklyRoom?j%77t=secret",
                "mumble://",
                "wss://test.livekit.cloud/rtc",
                "https://test.livekit.cloud/rtc",
                "https://meet.livekit.io/custom/?liveKitUrl=wss://example.net&token=secret",
                "https://guest.example.net/meet/rtc",
                "https://guest.example.net/meet/rooms/weekly?access_token=secret",
                "https://example.net/" + "x".repeat(8192),
            )
        for (link in invalid) assertNull(recognizeCallLink(link, liveKit, explicit = true))
    }

    @Test fun `raw LiveKit signaling URLs are rejected without a matching frontend base`() {
        assertNull(recognizeCallLink("https://voice.example.org/rtc?access_token=secret", explicit = true))
        val liveKit = mapOf(CallProvider.LIVEKIT to "https://voice.example.org/meet")
        val signaling = "https://voice.example.org/proxy/rtc?%61ccess_token=secret"
        assertNull(recognizeCallLink(signaling, liveKit, explicit = true))
        val guest = "https://voice.example.org/proxy/guest?access_token=invite"
        assertEquals(CallLink(guest, "voice.example.org", null), recognizeCallLink(guest, liveKit, explicit = true))
    }

    @Test fun `new Jitsi room stays under its validated installation base`() {
        val base = "https://calls.example.org:8443/Our%20Calls/"
        assertTrue(validCallProviderBase(base))
        val first = requireNotNull(newJitsiCallLink(base))
        val second = requireNotNull(newJitsiCallLink(base.removeSuffix("/")))
        for (link in listOf(first, second)) {
            assertTrue(link.startsWith(base))
            assertEquals(link, base + UUID.fromString(link.removePrefix(base)).toString())
            assertEquals(CallProvider.JITSI, recognizeCallLink(link, mapOf(CallProvider.JITSI to base))?.provider)
        }
        assertNotEquals(first, second)
        for (invalid in listOf(
            "http://calls.example.org/",
            "https://calls.example.org?next=one",
            "https://calls.example.org/meet#one",
            "https://calls.example.org/meet//other",
            "https://calls.example.org/meet/%2fother",
            "https://calls.example.org/meet/../other",
            "https://calls.example.org/meet/%2e./other",
            "https://user:pass@calls.example.org/",
        )) {
            assertFalse(invalid, validCallProviderBase(invalid))
            assertNull(newJitsiCallLink(invalid))
        }
    }
}
