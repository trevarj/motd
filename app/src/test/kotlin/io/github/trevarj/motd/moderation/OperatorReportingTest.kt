package io.github.trevarj.motd.moderation

import android.content.Intent
import io.github.trevarj.motd.data.db.BufferEntity
import io.github.trevarj.motd.data.db.BufferType
import io.github.trevarj.motd.irc.proto.IrcIdentityRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OperatorReportingTest {
    private val rules = IrcIdentityRules()
    private val direct = HostPort("irc.review.example", 6697)
    private val proxy = HostPort("soju.review.example", 6697)
    private val staff = OperatorRoute("Fixture", direct, null, null, "staff@review.example", "https://review.example/policy")
    private val channel = staff.copy(channel = "#[review]", email = "mods@review.example")

    @Test
    fun channelAndNetworkReasonsNeverFallbackToAnotherRecipientOrTransport() {
        val boundStaff = staff.copy(bouncer = proxy, email = "proxy-staff@review.example")
        val routes = listOf(staff, channel, boundStaff)
        assertEquals(channel, operatorRoute(routes, direct, null, "#{REVIEW}", rules, ReportReason.HARASSMENT))
        assertEquals(staff, operatorRoute(routes, direct, null, "#{REVIEW}", rules, ReportReason.CHANNEL_STAFF))
        assertEquals(boundStaff, operatorRoute(routes, direct, proxy, null, rules, ReportReason.HATE))
        assertNull(operatorRoute(routes, direct, proxy, "#{REVIEW}", rules, ReportReason.HARASSMENT))
        assertNull(operatorRoute(routes, direct.copy(port = 7000), null, null, rules, ReportReason.HATE))
        assertNull(operatorRoute(routes + channel, direct, null, "#{REVIEW}", rules, ReportReason.HARASSMENT))
    }

    @Test
    fun privateDraftUsesOnlyExplicitlySelectedRedactedEvidence() {
        val query = BufferEntity(id = 1, networkId = 2, name = "peer", displayName = "peer", type = BufferType.QUERY)
        val subject = ReportSubject(query, "peer", ReportMessage(0, "wire-id", "secret phrase https://upload.example/file"))
        val metadataOnly = reportBody(subject, staff, "Harassment", false, subject.message!!.excerpt)
        assertTrue(metadataOnly.contains("Message ID: wire-id"))
        assertFalse(metadataOnly.contains("secret phrase"))
        val editedBody = reportBody(subject, staff, "Harassment", true, "Edited phrase with redaction & no file https://upload.example/file")
        assertTrue(editedBody.contains("Edited phrase with redaction & no file"))
        assertFalse(editedBody.contains("upload.example"))
        assertFalse(editedBody.contains("secret phrase"))
        val intent = operatorDraft(staff, editedBody)
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        val url = intent.data.toString()
        assertTrue(url.startsWith("mailto:staff@review.example?subject="))
        assertTrue(url.contains("%26%20no%20file"))
        assertFalse(url.contains("upload.example"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun packagedRouteRejectsMailHeaderInjection() {
        parseOperatorRoutes(
            """[{"network":"Fixture","host":"irc.review.example","port":6697,"email":"staff@review.example?bcc=other@review.example","documentation":"https://review.example/policy"}]""",
        )
    }

    @Test
    fun oldOrAbsentConsentCannotPostInPlayButDoesNotChangeOtherDistributions() {
        assertFalse(mayPost(true, 0))
        assertFalse(mayPost(true, POSTING_TERMS_VERSION + 1))
        assertTrue(mayPost(true, POSTING_TERMS_VERSION))
        assertTrue(mayPost(false, 0))
    }
}
