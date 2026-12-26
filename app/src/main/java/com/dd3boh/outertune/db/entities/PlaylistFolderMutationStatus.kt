package com.dd3boh.outertune.db.entities

/** Outcomes for local virtual folder metadata, independent of the sync and file layers. */
enum class PlaylistFolderMutationStatus {
    APPLIED,
    UNCHANGED,
    NAME_IN_USE,
    SOURCE_MISSING,
    DESTINATION_MISSING,
    INVALID,
    STALE_PAGE,
    FAILED,
    ;

    val accepted: Boolean get() = this == APPLIED || this == UNCHANGED
}
