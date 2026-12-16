package io.github.trevarj.motd.service

import io.github.trevarj.motd.irc.event.IrcEvent
import io.github.trevarj.motd.irc.proto.IrcCaseMapping
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal suspend fun collectReadMarkerFloors(
    markers: List<BufferReadMarker>,
    events: Flow<IrcEvent>,
    caseMapping: () -> IrcCaseMapping,
    ownsConnection: () -> Boolean,
    timeoutMs: Long,
    markRead: suspend (String, Long) -> Unit,
    fetchReadMarker: suspend (String) -> Unit,
    nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    normalize: (IrcCaseMapping, String) -> String = IrcCaseMapping::normalize,
): MutableMap<Long, Long> {
    val floors = mutableMapOf<Long, Long>()
    if (markers.isEmpty() || !ownsConnection()) return floors
    return coroutineScope {
        val pending = PendingReadMarkers(caseMapping, nowMs, normalize)
        val changed = Channel<Unit>(Channel.CONFLATED)
        val collector =
            launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
                events.collect { event ->
                    if (event is IrcEvent.ReadMarker && (!ownsConnection() || pending.answer(event))) {
                        changed.trySend(Unit)
                    }
                }
            }
        try {
            for (marker in markers) {
                ensureActive()
                if (!ownsConnection()) return@coroutineScope floors
                val request = pending.arm(marker, timeoutMs)
                try {
                    marker.timestamp?.let { markRead(marker.target, it) } ?: fetchReadMarker(marker.target)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    pending.failed(request)
                }
            }
            while (ownsConnection()) {
                val remaining = pending.drain(floors) ?: return@coroutineScope floors
                withTimeoutOrNull(remaining) { changed.receive() }
            }
            floors.clear()
            floors
        } finally {
            collector.cancelAndJoin()
        }
    }
}

private class PendingReadMarkers(
    private val caseMapping: () -> IrcCaseMapping,
    private val nowMs: () -> Long,
    private val normalize: (IrcCaseMapping, String) -> String,
) {
    class Request(
        val marker: BufferReadMarker,
        val deadline: Long,
    ) {
        var collision: Request? = null
        var waiting = true
        var timestamp: Long? = null
    }

    private val deadlines = ArrayDeque<Request>()
    private val byTarget = HashMap<String, Request>()
    private var mapping = caseMapping()

    private fun index(request: Request) {
        request.collision = byTarget.put(normalize(mapping, request.marker.target), request)
    }

    private fun refreshMapping(now: Long) {
        val current = caseMapping()
        if (mapping == current) return
        mapping = current
        byTarget.clear()
        for (request in deadlines) {
            if (request.waiting && now < request.deadline) index(request)
        }
    }

    @Synchronized
    fun arm(
        marker: BufferReadMarker,
        timeoutMs: Long,
    ): Request {
        val now = nowMs()
        refreshMapping(now)
        val request = Request(marker, now + timeoutMs)
        deadlines.addLast(request)
        index(request)
        return request
    }

    @Synchronized
    fun failed(request: Request) {
        request.waiting = false
        request.timestamp = null
    }

    @Synchronized
    fun answer(event: IrcEvent.ReadMarker): Boolean {
        val now = nowMs()
        refreshMapping(now)
        var request = byTarget.remove(normalize(mapping, event.target)) ?: return false
        while (true) {
            if (request.waiting && now < request.deadline) {
                request.waiting = false
                request.timestamp = event.timestamp
            }
            request = request.collision ?: break
        }
        return true
    }

    @Synchronized
    fun drain(floors: MutableMap<Long, Long>): Long? {
        val now = nowMs()
        while (deadlines.isNotEmpty()) {
            val request = deadlines.first()
            if (request.waiting && now < request.deadline) return request.deadline - now
            deadlines.removeFirst()
            request.timestamp?.let { floors[request.marker.bufferId] = it }
        }
        return null
    }
}
