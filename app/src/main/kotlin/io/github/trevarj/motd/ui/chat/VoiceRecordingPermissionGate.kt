package io.github.trevarj.motd.ui.chat

/** Keeps microphone permission results on the same recording-start path as pointer and semantic input. */
internal class VoiceRecordingPermissionGate(
    private val permissionGranted: () -> Boolean,
    private val onStart: (locked: Boolean) -> Unit,
    private val onDenied: () -> Unit,
) {
    private var pending = false

    /** Returns whether the caller must launch Android's permission request. */
    fun start(locked: Boolean): Boolean {
        if (permissionGranted()) {
            onStart(locked)
            return false
        }
        if (pending) return false
        pending = true
        return true
    }

    fun onPermissionResult(granted: Boolean) {
        if (!pending) return
        pending = false
        // The permission dialog took the initiating pointer; only hands-free controls can finish now.
        if (granted) onStart(true) else onDenied()
    }
}
