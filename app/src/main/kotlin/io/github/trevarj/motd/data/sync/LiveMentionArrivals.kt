package io.github.trevarj.motd.data.sync

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LiveMentionArrivals
    @Inject
    constructor() {
        data class Arrival(
            val bufferId: Long,
            val messageId: Long,
        )

        private val emissions = MutableSharedFlow<Arrival>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        internal val arrivals: SharedFlow<Arrival> = emissions.asSharedFlow()

        internal fun publish(
            bufferId: Long,
            messageId: Long,
        ) {
            emissions.tryEmit(Arrival(bufferId, messageId))
        }
    }
