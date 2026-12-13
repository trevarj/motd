package io.github.trevarj.motd.audio

import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MicrophoneArbiter
    @Inject
    constructor() {
        private val leased = AtomicBoolean()

        internal fun tryAcquire(): Closeable? = if (leased.compareAndSet(false, true)) Closeable { leased.set(false) } else null
    }
