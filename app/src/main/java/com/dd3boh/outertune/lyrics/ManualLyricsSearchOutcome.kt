package com.dd3boh.outertune.lyrics

sealed interface ManualLyricsSearchError {
    data object Timeout : ManualLyricsSearchError
    data class Provider(val kind: LyricsFailureKind) : ManualLyricsSearchError
}

data class ManualLyricsSearchOutcome(
    val results: List<LyricsResult>,
    val failureKinds: Set<LyricsFailureKind> = emptySet(),
) {
    val error: ManualLyricsSearchError?
        get() = listOf(
            LyricsFailureKind.RATE_LIMIT,
            LyricsFailureKind.AUTH,
            LyricsFailureKind.TRANSIENT,
            LyricsFailureKind.PARSE,
            LyricsFailureKind.INTERNAL,
        ).firstOrNull { it in failureKinds }?.let { ManualLyricsSearchError.Provider(it) }
}
