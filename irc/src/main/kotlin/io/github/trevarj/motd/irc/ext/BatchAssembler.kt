package io.github.trevarj.motd.irc.ext

import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.proto.IrcMessage

internal data class BatchTree(
    val ref: String,
    val type: String,
    val params: List<String>,
    val opening: IrcMessage,
    val children: List<BatchChild>,
    val openedAtNanos: Long = 0L,
)

internal sealed interface BatchChild {
    data class Message(
        val message: IrcMessage,
        val streamed: Boolean = false,
    ) : BatchChild

    data class Nested(
        val batch: BatchTree,
    ) : BatchChild
}

/** Assembles an immutable, ordered IRCv3 batch tree without flattening nested semantics. */
internal class BatchAssembler(
    private val maxOpenBatches: Int = MAX_OPEN_BATCHES,
    private val maxBufferedMessages: Int = MAX_BUFFERED_MESSAGES,
    private val streamNetworkBatches: Boolean = false,
) {
    init {
        require(maxOpenBatches > 0)
        require(maxBufferedMessages > 0)
    }

    private sealed interface MutableChild {
        data class Message(
            val message: IrcMessage,
            val streamed: Boolean = false,
        ) : MutableChild

        data class Pending(
            val ref: String,
        ) : MutableChild

        data class Nested(
            val batch: BatchTree,
        ) : MutableChild
    }

    private class OpenBatch(
        val ref: String,
        val type: String,
        val params: List<String>,
        val opening: IrcMessage,
        val parent: OpenBatch?,
        val openedAtNanos: Long,
        streamNetworkBatches: Boolean,
    ) {
        val children = mutableListOf<MutableChild>()
        val responseLabel: String? = opening.tags["label"] ?: parent?.responseLabel
        val canStream: Boolean =
            streamNetworkBatches && (parent?.canStream ?: true) &&
                "draft/chathistory-context" !in opening.tags &&
                when (type) {
                    "chathistory", "znc.in/playback", "draft/multiline", "metadata" -> false
                    else -> true
                }
        val transparent = canStream && type.equals("labeled-response", ignoreCase = true)
        val liveNetworkEvents = if (canStream && (type == "netjoin" || type == "netsplit")) mutableListOf<IrcEvent>() else null
        val streamOwner: OpenBatch? = if (liveNetworkEvents != null) this else parent?.streamOwner.takeIf { canStream }
        var streamedMessages = 0
    }

    private val open = HashMap<String, OpenBatch>()
    private var bufferedMessages = 0

    sealed interface Outcome {
        data object Buffered : Outcome

        data class Closed(
            val tree: BatchTree,
            val liveNetworkEvents: List<IrcEvent>? = null,
            val responseLabel: String? = null,
            val complete: Boolean,
        ) : Outcome

        data class LiveMessage(
            val networkRef: String?,
            val label: String?,
            val summarize: Boolean,
        ) : Outcome

        data object PassThrough : Outcome

        data class Overflow(
            val detail: String,
        ) : Outcome
    }

    val hasOpenBatch: Boolean get() = open.isNotEmpty()

    fun reset() {
        open.clear()
        bufferedMessages = 0
    }

    fun recordNetworkEvent(
        ref: String,
        event: IrcEvent,
    ) {
        open.getValue(ref).liveNetworkEvents!!.add(event)
    }

    fun route(msg: IrcMessage): Outcome {
        if (msg.command == "BATCH" && msg.params.firstOrNull()?.startsWith("+") == true) {
            val ref = msg.params[0].substring(1)
            if (ref.isEmpty() || ref in open) return Outcome.PassThrough
            if (open.size >= maxOpenBatches) return overflow("more than $maxOpenBatches batches are open")
            val parent = msg.tags["batch"]?.let(open::get)
            val type = msg.params.getOrNull(1).orEmpty()
            val openedAtNanos = if (type == "metadata") System.nanoTime() else 0L
            open[ref] = OpenBatch(ref, type, msg.params.drop(2), msg, parent, openedAtNanos, streamNetworkBatches)
            parent?.children?.add(MutableChild.Pending(ref))
            return Outcome.Buffered
        }

        if (msg.command == "BATCH" && msg.params.firstOrNull()?.startsWith("-") == true) {
            val ref = msg.params[0].substring(1)
            val closed = open.remove(ref) ?: return Outcome.PassThrough
            val complete =
                msg.params.size == 1 &&
                    (msg.tags["batch"] == null || msg.tags["batch"] == closed.parent?.ref) &&
                    closed.children.none { it is MutableChild.Pending }
            discardOpenDescendants(closed)
            val tree = closed.freeze()
            val parent = closed.parent
            if (parent != null) {
                val index = parent.children.indexOfFirst { it is MutableChild.Pending && it.ref == ref }
                val independent = parent.transparent && complete && !tree.containsMetadata()
                if (closed.liveNetworkEvents == null && !independent) {
                    if (index >= 0) parent.children[index] = MutableChild.Nested(tree)
                    return Outcome.Buffered
                }
                if (index >= 0) parent.children.removeAt(index)
            }
            bufferedMessages -= closed.streamedMessages + tree.messageCount()
            return Outcome.Closed(tree, closed.liveNetworkEvents?.let { if (complete) it else emptyList() }, closed.responseLabel, complete)
        }

        msg.tags["batch"]?.let { ref ->
            open[ref]?.let { batch ->
                if (bufferedMessages >= maxBufferedMessages) {
                    return overflow("more than $maxBufferedMessages messages are buffered")
                }
                bufferedMessages++
                val owner = batch.streamOwner
                val live = batch.canStream && "draft/chathistory-context" !in msg.tags
                // Keep wrapper leaves in the tree for nested metadata correlation, not for redispatch.
                val transparent = live && batch.transparent
                if (owner != null && live) {
                    if (transparent) {
                        batch.children += MutableChild.Message(msg, streamed = true)
                    } else {
                        owner.streamedMessages++
                    }
                    val expected = if (owner.type == "netjoin") "JOIN" else "QUIT"
                    return Outcome.LiveMessage(owner.ref, batch.responseLabel, owner.params.size == 2 && msg.command == expected)
                }
                batch.children += MutableChild.Message(msg, streamed = transparent)
                return if (transparent) Outcome.LiveMessage(null, batch.responseLabel, summarize = false) else Outcome.Buffered
            }
        }
        return Outcome.PassThrough
    }

    private fun OpenBatch.freeze(): BatchTree =
        BatchTree(
            ref = ref,
            type = type,
            params = params.toList(),
            opening = opening,
            openedAtNanos = openedAtNanos,
            children =
                children.mapNotNull { child ->
                    when (child) {
                        is MutableChild.Message -> BatchChild.Message(child.message, child.streamed)
                        is MutableChild.Nested -> BatchChild.Nested(child.batch)
                        is MutableChild.Pending -> null
                    }
                },
        )

    private fun discardOpenDescendants(batch: OpenBatch) {
        batch.children.filterIsInstance<MutableChild.Pending>().forEach { pending ->
            open.remove(pending.ref)?.let { descendant ->
                bufferedMessages -= descendant.retainedMessageCount()
                discardOpenDescendants(descendant)
            }
        }
    }

    private fun OpenBatch.retainedMessageCount(): Int {
        val retained =
            children.sumOf { child ->
                when (child) {
                    is MutableChild.Message -> 1
                    is MutableChild.Nested -> child.batch.messageCount()
                    is MutableChild.Pending -> 0
                }
            }
        return streamedMessages + retained
    }

    private fun BatchTree.messageCount(): Int =
        children.sumOf { child ->
            when (child) {
                is BatchChild.Message -> 1
                is BatchChild.Nested -> child.batch.messageCount()
            }
        }

    private fun BatchTree.containsMetadata(): Boolean {
        if (type == "metadata") return true
        return children.any { it is BatchChild.Nested && it.batch.containsMetadata() }
    }

    private fun overflow(detail: String): Outcome.Overflow {
        reset()
        return Outcome.Overflow(detail)
    }

    private companion object {
        const val MAX_OPEN_BATCHES = 64
        const val MAX_BUFFERED_MESSAGES = 4_096
    }
}
