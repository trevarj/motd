package io.github.trevarj.motd.ui.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import io.github.trevarj.motd.call.CallProvider
import io.github.trevarj.motd.data.prefs.decodePalette
import io.github.trevarj.motd.data.repo.LinkPreview
import io.github.trevarj.motd.data.repo.LinkPreviewKind
import io.github.trevarj.motd.ui.components.linkifiedBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentPreviewPolicyTest {
    @Test
    fun call_takes_only_its_existing_preview_slot_and_does_not_replace_media() {
        val image = "https://example.test/cover.png"
        val article = "https://example.test/article"
        val invite = "https://meet.google.com/abc-defg-hij?authuser=1#room"

        val firstArticle = "$image $article $invite"
        val laterCalls = detectedCallLinks(firstArticle, emptyMap())
        val articleUrls = messageUrls(firstArticle, laterCalls)
        assertEquals(article, articleUrls.metadataPreviewUrl(laterCalls))
        assertNull(articleUrls.callPreview(laterCalls, enabled = true))

        val firstCall = "$image $invite $article"
        val calls = detectedCallLinks(firstCall, emptyMap())
        val callUrls = messageUrls(firstCall, calls)
        assertEquals(listOf(image), callUrls.mediaUrls)
        assertEquals(CallProvider.GOOGLE_MEET, callUrls.callPreview(calls, enabled = true)?.provider)
        assertNull(callUrls.callPreview(calls, enabled = false))
        assertNull(callUrls.metadataPreviewUrl(calls))
        assertNull(callUrls.gated(showImages = true, showLinkPreviews = false).callPreview(calls, enabled = true))
    }

    @Test
    fun explicit_invite_keeps_exact_token_and_never_hides_prose_or_additional_links() {
        val invite = "https://voice.example.test/room.png?pass=one%2Ftwo#secret!"
        val next = "https://example.test/details"
        val bare = "Call link: $invite"
        val text = "Join later\n$bare Bring a friend $next"
        val calls = detectedCallLinks(text, emptyMap())
        val parsed = messageUrls(text, calls)
        val call = requireNotNull(parsed.callPreview(calls, enabled = true))
        assertNull(call.provider)
        assertEquals(invite, call.url)
        assertTrue(parsed.mediaUrls.isEmpty())
        assertNull(parsed.metadataPreviewUrl(calls))
        assertTrue(call.replacesBody(bare))
        assertFalse(call.replacesBody(text))
        assertEquals(listOf(invite, next), conversationBodyLinks(text))
        val body = linkifiedBody(text, Color.Unspecified, mentionsActive = false)
        assertEquals(listOf(invite, next), body.getLinkAnnotations(0, body.length).map { (it.item as LinkAnnotation.Url).url })
        assertTrue(detectedCallLinks("`Call link: $invite`", emptyMap()).isEmpty())
        assertTrue(detectedCallLinks("`not an envelope` Call link: $invite", emptyMap()).isEmpty())
    }

    @Test
    fun credential_free_mumble_is_an_external_link_and_never_a_remote_preview() {
        val invite = "MUMBLE://voice.example.test:64738/Team?version=1.5.0"
        val credentialed = "mumble://alice:secret@voice.example.test/Team"
        val text = "$invite $credentialed"
        val calls = detectedCallLinks(text, emptyMap())
        val parsed = messageUrls(text, calls)
        assertEquals(listOf(invite), conversationBodyLinks(text))
        assertEquals(ChatLinkKind.EXTERNAL, chatLinkKind(invite))
        assertEquals(invite, parsed.callPreview(calls, enabled = true)?.url)
        assertNull(parsed.metadataPreviewUrl(calls))
        assertTrue(extractUrls(text).isEmpty())
    }

    @Test fun palette_snapshot_survives_image_gate_but_disabled_links_remove_candidate() {
        val palette =
            decodePalette(
                requireNotNull(
                    javaClass.getResourceAsStream(
                        "/palettes/duplicate-last-valid.motd-palette.json",
                    ),
                ).use { it.readBytes() },
            )
        val url = "https://example.test/pair.motd-palette.json"
        val preview =
            LinkPreview(
                url = url,
                title = palette.name,
                description = null,
                imageUrl = null,
                siteName = null,
                kind = LinkPreviewKind.PALETTE,
                palette = palette,
            )
        assertEquals(preview, preview.withImageGate(showImages = false))
        assertEquals(palette, preview.withImageGate(showImages = false).palette)
        assertEquals(MessageUrls.Empty, messageUrls(url).gated(showImages = false, showLinkPreviews = false))
        assertEquals(url, messageUrls(url).gated(showImages = false, showLinkPreviews = true).linkUrl)
    }

    private val urls =
        MessageUrls(
            mediaUrls = listOf("https://example.test/image.png", "https://example.test/second.webp"),
            linkUrl = "https://example.test/article",
        )

    @Test
    fun image_and_link_gates_form_an_independent_matrix() {
        assertEquals(urls, urls.gated(showImages = true, showLinkPreviews = true))
        assertEquals(
            MessageUrls(mediaUrls = emptyList(), linkUrl = urls.linkUrl),
            urls.gated(showImages = false, showLinkPreviews = true),
        )
        assertEquals(
            MessageUrls(mediaUrls = urls.mediaUrls, linkUrl = null),
            urls.gated(showImages = true, showLinkPreviews = false),
        )
        assertEquals(
            MessageUrls.Empty,
            urls.gated(showImages = false, showLinkPreviews = false),
        )
    }

    @Test
    fun disabling_images_also_disables_albums() {
        val parsed = messageUrls("Caption https://example.test/one.png https://example.test/two.jpg")
        assertEquals(parsed.mediaUrls, parsed.gated(showImages = true, showLinkPreviews = false).albumUrls)
        assertEquals(MessageUrls.Empty, parsed.gated(showImages = false, showLinkPreviews = true))
    }

    @Test
    fun disabling_images_removes_link_card_thumbnail_but_keeps_metadata() {
        val preview =
            LinkPreview(
                url = urls.linkUrl!!,
                title = "Article",
                description = "Description",
                imageUrl = urls.mediaUrls.first(),
                siteName = "Example",
                kind = LinkPreviewKind.TEXT,
            )

        val gated = preview.withImageGate(showImages = false)

        assertNull(gated.imageUrl)
        assertEquals(preview.title, gated.title)
        assertEquals(preview.description, gated.description)
        assertEquals(LinkPreviewKind.TEXT, gated.kind)
        assertEquals(preview, preview.withImageGate(showImages = true))
    }
}
