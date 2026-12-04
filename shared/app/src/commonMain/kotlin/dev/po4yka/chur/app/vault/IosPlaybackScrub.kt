package dev.po4yka.chur.app.vault

internal data class IosPlaybackScrub(
    val preview: Float? = null,
    val target: Float? = null,
    val revision: Int = 0,
) {
    val active: Boolean get() = preview != null || target != null

    fun displayedPosition(confirmed: Float): Float = preview ?: target ?: confirmed

    fun previewAt(position: Float): IosPlaybackScrub = copy(preview = position)

    fun commit(): IosPlaybackScrub = preview?.let {
        copy(preview = null, target = it, revision = revision + 1)
    } ?: this

    fun complete(completedRevision: Int): IosPlaybackScrub =
        if (completedRevision == revision) copy(target = null) else this
}
