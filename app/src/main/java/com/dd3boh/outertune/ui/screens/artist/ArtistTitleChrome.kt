package com.dd3boh.outertune.ui.screens.artist

internal const val ARTIST_HEADER_KEY = "header"

/** The detail hero can supply the title only if it is readable below the app bar. */
internal fun artistHeaderOwnsTitle(
    headerEndPx: Float?,
    titleTopPx: Float,
    toolbarBottomPx: Float,
    atListStart: Boolean,
): Boolean {
    // The title coordinates can briefly be stale when the lazy item has just left composition.
    if (headerEndPx == null) return atListStart && !titleTopPx.isFinite()
    if (headerEndPx <= toolbarBottomPx) return false
    return if (titleTopPx.isFinite()) titleTopPx >= toolbarBottomPx else atListStart
}
