package io.github.trevarj.motd.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ChatReceiveSoundPresentation
    @Inject
    constructor() {
        class Session internal constructor(
            internal val bufferId: Long,
        )

        private data class Viewport(
            val session: Session,
            val liveEnd: Boolean,
            val readableRows: Set<Long>,
        ) {
            fun needsRow(rowId: Long) = liveEnd && rowId !in readableRows
        }

        internal class Arrival(
            internal val session: Session,
            internal val rowId: Long,
            internal val readable: CompletableDeferred<Job?>?,
        ) {
            internal var job: Job? = null
        }

        private val lock = Any()

        @Volatile
        private var viewport: Viewport? = null
        private val pending = mutableListOf<Arrival>()

        fun open(bufferId: Long): Session =
            synchronized(lock) {
                Session(bufferId).also {
                    viewport = Viewport(it, liveEnd = false, readableRows = emptySet())
                    cancelPending()
                }
            }

        fun close(session: Session) {
            synchronized(lock) {
                if (viewport?.session !== session) return
                viewport = null
                cancelPending()
            }
        }

        fun update(
            session: Session,
            liveEnd: Boolean,
            readableRows: Set<Long>,
        ) {
            synchronized(lock) {
                if (viewport?.session !== session) return
                val current = Viewport(session, liveEnd, readableRows)
                viewport = current
                var preceding: Job? = null
                var index = 0
                while (index < pending.size) {
                    val cue = pending[index]
                    if (!current.needsRow(cue.rowId) && cue.readable?.complete(preceding) == true) {
                        preceding = cue.job ?: preceding
                    }
                    if (pending.getOrNull(index) === cue) index++
                }
            }
        }

        internal fun atArrival(
            bufferId: Long,
            rowId: Long,
        ): Arrival? =
            synchronized(lock) {
                val current = viewport?.takeIf { it.session.bufferId == bufferId } ?: return null
                val readable = if (current.needsRow(rowId)) CompletableDeferred<Job?>() else null
                Arrival(current.session, rowId, readable).also {
                    if (readable != null) pending += it
                }
            }

        internal fun isCurrent(arrival: Arrival): Boolean = viewport?.session === arrival.session

        internal fun discard(arrival: Arrival) {
            synchronized(lock) {
                if (arrival.job == null) pending.remove(arrival)
            }
        }

        internal fun dispatch(
            arrival: Arrival,
            applicationScope: CoroutineScope,
            preferencesStillAllowSound: suspend () -> Boolean,
            play: () -> Unit,
        ) {
            val job =
                synchronized(lock) {
                    if (!isCurrent(arrival)) return
                    val readable = arrival.readable
                    if (readable == null) {
                        null
                    } else {
                        val waiting =
                            applicationScope.launch(start = CoroutineStart.LAZY) {
                                withTimeoutOrNull(750L) { readable.join() }
                                readable.complete(null)
                                val preceding = readable.await()
                                val checked =
                                    withTimeoutOrNull<Unit>(750L) {
                                        preceding?.join()
                                        val eligible = preferencesStillAllowSound()
                                        if (eligible) {
                                            synchronized(lock) {
                                                ensureActive()
                                                if (isCurrent(arrival)) play()
                                            }
                                        }
                                    }
                                if (checked == null) preceding?.join()
                            }
                        arrival.job = waiting
                        pending.remove(arrival)
                        val unaccepted = pending.indexOfFirst { it.job == null }
                        pending.add(if (unaccepted < 0) pending.size else unaccepted, arrival)
                        waiting.invokeOnCompletion { synchronized(lock) { pending.remove(arrival) } }
                        waiting
                    }
                }
            if (job != null) {
                job.start()
            } else {
                synchronized(lock) {
                    if (isCurrent(arrival)) play()
                }
            }
        }

        private fun cancelPending() {
            while (pending.isNotEmpty()) pending.removeAt(pending.lastIndex).job?.cancel()
        }
    }
