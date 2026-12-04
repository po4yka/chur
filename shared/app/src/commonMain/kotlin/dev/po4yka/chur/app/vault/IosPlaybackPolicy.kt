package dev.po4yka.chur.app.vault

internal enum class IosPlaybackPhase { INITIAL, BUFFERING, PLAYING, PAUSED, ENDED }

internal fun iosPlaybackPhase(
    started: Boolean,
    advancing: Boolean,
    waiting: Boolean,
    position: Float,
    duration: Float,
): IosPlaybackPhase = when {
    waiting -> IosPlaybackPhase.BUFFERING
    advancing -> IosPlaybackPhase.PLAYING
    !started -> IosPlaybackPhase.INITIAL
    duration > 0 && position >= duration -> IosPlaybackPhase.ENDED
    else -> IosPlaybackPhase.PAUSED
}

internal fun iosPlaybackControlsHeld(
    pinned: Boolean,
    voiceOver: Boolean,
    keyboard: Boolean,
    focused: Boolean,
    scrubbing: Boolean,
): Boolean = pinned || voiceOver || keyboard || focused || scrubbing

internal fun iosPlaybackShouldReveal(
    started: Boolean,
    phase: IosPlaybackPhase,
    held: Boolean,
): Boolean = held || (started && phase != IosPlaybackPhase.PLAYING)
