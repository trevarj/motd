package io.github.trevarj.motd.di

import io.github.trevarj.motd.service.ForegroundBufferTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Trivial [ForegroundBufferTracker]: a single [MutableStateFlow] holding the bufferId currently
 * visible in the UI. Set by [io.github.trevarj.motd.ui.chat.ChatViewModel], read by the
 * notification-suppression logic. Replaces WP1's stub.
 */
@Singleton
class ForegroundBufferTrackerImpl
    @Inject
    constructor() : ForegroundBufferTracker {
        private val _foreground = MutableStateFlow<Long?>(null)
        private var owner: Any? = null
        override val foregroundBufferId: StateFlow<Long?> = _foreground.asStateFlow()

        @Synchronized
        override fun set(
            owner: Any,
            bufferId: Long?,
        ) {
            if (bufferId == null && this.owner !== owner) return
            this.owner = owner.takeIf { bufferId != null }
            _foreground.value = bufferId
        }

        @Synchronized
        override fun isOwner(owner: Any): Boolean = this.owner === owner
    }
