package com.dd3boh.outertune.db

import kotlinx.coroutines.Deferred

/** An unpersisted authorization for one identified Media3 occurrence, not a recovery record. */
internal class ListeningPrefixTicket internal constructor(
    internal val historyGeneration: Long,
    internal val songId: String,
) {
    // These are only read and changed by the Room transaction executor.
    internal var rowId: Long? = null
    internal var measuredMs: Long = 0
    internal var retired: Boolean = false
}

/** There is no true receipt until both the revocation and the preference edit are known. */
internal class ListeningPrivacyChange internal constructor(
    internal val token: Any,
    internal val revoked: Deferred<Boolean>,
)
