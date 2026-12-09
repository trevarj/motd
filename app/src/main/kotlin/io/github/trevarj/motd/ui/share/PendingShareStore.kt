package io.github.trevarj.motd.ui.share

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.trevarj.motd.call.CallPrefs
import io.github.trevarj.motd.call.CallProvider
import io.github.trevarj.motd.data.db.DirectShareRoomRow
import io.github.trevarj.motd.data.db.MotdDatabase
import io.github.trevarj.motd.data.prefs.SettingsRepository
import io.github.trevarj.motd.service.NotificationPreview
import io.github.trevarj.motd.service.isPublishedDirectShareTarget
import io.github.trevarj.motd.ui.chat.ComposerDraftStore
import io.github.trevarj.motd.ui.chat.ComposerPrefill
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

class AssignedAttachment(
    val share: PendingShare.Attachment,
    val batchLease: AutoCloseable?,
) {
    internal val transferred = CompletableDeferred<Unit>()
}

/**
 * Process-local hand-off for an inbound share: MainActivity parks the payload, the picker assigns
 * it to a buffer, and the destination screen consumes it exactly once. Mirrors the one-shot prefill
 * seam in [io.github.trevarj.motd.ui.chat.ComposerDraftStore]; nothing here survives process death.
 */
@Singleton
class PendingShareStore
    @Inject
    constructor() {
        private val pending = AtomicReference<PendingShare?>(null)
        private val attachmentLock = Any()
        private val attachmentsByBuffer = mutableMapOf<Long, AssignedAttachment>()
        private var batchReview: BatchReviewLease? = null

        val hasActiveBatchReview: Boolean
            get() = synchronized(attachmentLock) { batchReview != null }

        private inner class BatchReviewLease : AutoCloseable {
            override fun close() {
                synchronized(attachmentLock) {
                    if (batchReview === this) batchReview = null
                }
            }
        }

        /** Park the newest share; an older un-picked payload is abandoned. */
        fun set(share: PendingShare) {
            pending.set(share)
        }

        fun peek(): PendingShare? = pending.get()

        fun consumeIfUnchanged(share: PendingShare): Boolean = pending.compareAndSet(share, null)

        internal fun handOff(
            bufferId: Long,
            share: PendingShare,
            providerBases: Map<CallProvider, String>? = null,
            pushText: (ComposerPrefill) -> Unit,
        ): Boolean =
            when (share) {
                is PendingShare.Attachment -> {
                    assignPendingAttachment(bufferId, share)
                }

                // Only an enabled picker hands off call recognition; direct reviews choose their own action.
                is PendingShare.Text -> {
                    consumeIfUnchanged(share).also { claimed ->
                        if (claimed) {
                            val prefill = providerBases?.let { callInviteFromSharedText(share.text, it) }
                            pushText(prefill ?: ComposerPrefill(share.text))
                        }
                    }
                }
            }

        /** Return and clear the un-assigned payload. */
        fun consume(): PendingShare? = pending.getAndSet(null)

        /** Reserve the batch review as part of assigning it, before the chat can consume it. */
        fun assignAttachment(
            bufferId: Long,
            share: PendingShare.Attachment,
        ): Boolean = assignAttachment(bufferId, share, claimPending = false)

        /** Assign only the exact share still owned by this picker. A failed assignment leaves it pending. */
        internal fun assignPendingAttachment(
            bufferId: Long,
            share: PendingShare.Attachment,
        ): Boolean = assignAttachment(bufferId, share, claimPending = true)

        private fun assignAttachment(
            bufferId: Long,
            share: PendingShare.Attachment,
            claimPending: Boolean,
        ): Boolean =
            synchronized(attachmentLock) {
                if (batchReview != null || bufferId in attachmentsByBuffer) return@synchronized false
                if (claimPending && !consumeIfUnchanged(share)) return@synchronized false
                val lease = if (share is PendingShare.Files) BatchReviewLease() else null
                attachmentsByBuffer[bufferId] = AssignedAttachment(share, lease)
                batchReview = lease
                true
            }

        /** Transfer one assignment and any batch lease to its destination. */
        fun consumeAttachment(bufferId: Long): AssignedAttachment? =
            synchronized(attachmentLock) {
                attachmentsByBuffer.remove(bufferId)?.also { it.transferred.complete(Unit) }
            }

        fun peekAttachment(bufferId: Long): AssignedAttachment? = synchronized(attachmentLock) { attachmentsByBuffer[bufferId] }

        /** Remove only the claim owned by the abandoned route. */
        fun discardAttachment(
            bufferId: Long,
            expected: AssignedAttachment,
        ): Boolean =
            synchronized(attachmentLock) {
                if (attachmentsByBuffer[bufferId] !== expected) return@synchronized false
                attachmentsByBuffer.remove(bufferId)
                expected.batchLease?.close()
                expected.transferred.complete(Unit)
                true
            }
    }

class ShareDestinations
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val db: MotdDatabase,
        private val settings: SettingsRepository,
        private val shares: PendingShareStore,
        private val drafts: ComposerDraftStore,
        private val callPrefs: CallPrefs,
    ) {
        internal val callInvitesEnabled get() = callPrefs.enabled

        suspend fun directTarget(roomId: Long): DirectShareRoomRow? =
            try {
                if (settings.notificationPreview.first() == NotificationPreview.GENERIC ||
                    !withContext(Dispatchers.IO) { context.isPublishedDirectShareTarget(roomId) }
                ) {
                    null
                } else {
                    db
                        .bufferDao()
                        .observeDirectShareRooms()
                        .first()
                        .find { it.id == roomId }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }

        internal fun pick(
            roomId: Long,
            share: PendingShare,
            providerBases: Map<CallProvider, String>? = null,
        ): Boolean = shares.handOff(roomId, share, providerBases) { drafts.push(roomId, it) }
    }
