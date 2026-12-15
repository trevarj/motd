package io.github.trevarj.motd.di

import io.github.trevarj.motd.service.ForegroundBufferTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Tracks actual chat visibility separately from the launch target used to prioritize history. */
@Singleton
class ForegroundBufferTrackerImpl
    @Inject
    constructor() : ForegroundBufferTracker {
        private val _foreground = MutableStateFlow<Long?>(null)
        private var owner: Any? = null
        private var historyOpenOwner: Any? = null
        private var pendingHistoryOpenTargetId: Long? = null
        override val foregroundBufferId: StateFlow<Long?> = _foreground.asStateFlow()

        @get:Synchronized
        override val historyOpenTargetId: Long?
            get() = pendingHistoryOpenTargetId

        @Synchronized
        internal fun setHistoryOpenTarget(
            owner: Any,
            bufferId: Long?,
        ) {
            if (bufferId == null && historyOpenOwner !== owner) return
            val pendingId = bufferId?.takeUnless { it == _foreground.value }
            historyOpenOwner = owner.takeIf { pendingId != null }
            pendingHistoryOpenTargetId = pendingId
        }

        @Synchronized
        override fun set(
            owner: Any,
            bufferId: Long?,
        ) {
            if (bufferId == null && this.owner !== owner) return
            if (bufferId != null && (this.owner !== owner || bufferId == pendingHistoryOpenTargetId)) {
                historyOpenOwner = null
                pendingHistoryOpenTargetId = null
            }
            this.owner = owner.takeIf { bufferId != null }
            _foreground.value = bufferId
        }

        @Synchronized
        override fun isOwner(owner: Any): Boolean = this.owner === owner
    }
