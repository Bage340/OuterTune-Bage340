package com.dd3boh.outertune.utils.scanners

import java.io.File

internal enum class ScanFilePresence { PRESENT, MISSING, UNKNOWN }

/**
 * A negative File.exists() is not proof of absence under a failed/changed grant.
 * Only a successful read of the actual parent can prove that its named child is absent.
 */
internal fun observeScanFile(path: String, checkMissing: Boolean = true): ScanFilePresence {
    val file = File(path)
    if (!file.isAbsolute || file.path.split(File.separatorChar).any { it == "." || it == ".." }) {
        return ScanFilePresence.UNKNOWN
    }
    val parent = file.parentFile ?: return ScanFilePresence.UNKNOWN
    if (file.name.isBlank()) return ScanFilePresence.UNKNOWN
    return try {
        if (file.exists()) return ScanFilePresence.PRESENT
        if (!checkMissing || !parent.isDirectory || !parent.canRead()) return ScanFilePresence.UNKNOWN
        val entries = parent.list { _, name -> name.equals(file.name, ignoreCase = true) }
            ?: return ScanFilePresence.UNKNOWN
        // An exact directory entry is still not absent if unreadable. A differently
        // cased entry is not enough to prove either state on mixed storage providers.
        when {
            entries.any { it == file.name } || file.exists() -> ScanFilePresence.PRESENT
            entries.isNotEmpty() -> ScanFilePresence.UNKNOWN
            else -> ScanFilePresence.MISSING
        }
    } catch (_: SecurityException) {
        ScanFilePresence.UNKNOWN
    }
}

internal data class ScanIdentityWrite<D : Any, R : Any>(
    val discovery: D,
    val existing: R?,
    val relocates: Boolean = false,
)

/**
 * Builds the writes for one already discovered, verified scan. Metadata similarity
 * can suppress an additional loose-mode copy, but it does not own another file's ID.
 * Keep every existing exact path before considering any metadata-only match. In loose
 * mode, allow an old ID to move only on a genuine, unambiguous one-to-one relocation.
 *
 * The supplied title is a cheap candidate bucket; actual equivalence remains the
 * configured scanner's predicate. Do not retain duplicate audio, file contents, or
 * consume a missing candidate more than once.
 */
internal fun <D : Any, R : Any> planScanIdentityWrites(
    discoveries: List<D>,
    existing: List<R>,
    discoveryPath: (D) -> String?,
    existingPath: (R) -> String?,
    discoveryTitle: (D) -> String,
    existingTitle: (R) -> String,
    matchesStoredMetadata: (D, R) -> Boolean,
    matchesOtherDiscovery: (D, D) -> Boolean,
    strictFilePaths: Boolean,
    allowRelocation: Boolean,
    observePath: (String) -> ScanFilePresence,
    checkpoint: () -> Unit = {},
): List<ScanIdentityWrite<D, R>> {
    val oldByPath = HashMap<String, R>()
    val sharedOldPaths = HashSet<String>()
    val oldByTitle = HashMap<String, MutableList<R>>()
    for (row in existing) {
        checkpoint()
        existingPath(row)?.takeIf(String::isNotBlank)?.let { path ->
            // Exact refresh can keep the established row. Do not relocate any of
            // several saved identities that historically refer to the same old path.
            if (oldByPath.putIfAbsent(path, row) != null) sharedOldPaths.add(path)
        }
        if (!strictFilePaths) oldByTitle.getOrPut(existingTitle(row)) { arrayListOf() }.add(row)
    }

    val exactDiscoveries = HashMap<String, MutableList<D>>()
    val unclaimedDiscoveries = HashMap<String, MutableList<D>>()
    val recordedPaths = HashSet<String>()
    val ordered = ArrayList<Pair<String, D>>()
    for (entry in discoveries) {
        checkpoint()
        val path = discoveryPath(entry)?.takeIf(String::isNotBlank) ?: continue
        if (!recordedPaths.add(path)) continue
        ordered.add(path to entry)
        if (!strictFilePaths) {
            val buckets = if (oldByPath.containsKey(path)) exactDiscoveries else unclaimedDiscoveries
            buckets.getOrPut(discoveryTitle(entry)) { arrayListOf() }.add(entry)
        }
    }

    val presentCache = HashMap<String, ScanFilePresence>()
    fun presence(path: String): ScanFilePresence = presentCache.getOrPut(path) { observePath(path) }
    val admittedFresh = HashMap<String, MutableList<D>>()
    val claimedMissingPaths = HashSet<String>()
    val writes = ArrayList<ScanIdentityWrite<D, R>>(ordered.size)
    for ((path, entry) in ordered) {
        checkpoint()
        val exact = oldByPath[path]
        if (exact != null || strictFilePaths) {
            writes.add(ScanIdentityWrite(entry, exact))
            continue
        }

        val title = discoveryTitle(entry)
        if (exactDiscoveries[title].orEmpty().any { other ->
                checkpoint()
                matchesOtherDiscovery(entry, other)
            } || admittedFresh[title].orEmpty().any { other ->
                checkpoint()
                matchesOtherDiscovery(entry, other)
            }) continue

        val oldMatches = oldByTitle[title].orEmpty().filter {
            checkpoint()
            matchesStoredMetadata(entry, it)
        }
        if (oldMatches.any { old ->
                checkpoint()
                existingPath(old)?.let(::presence) == ScanFilePresence.PRESENT
            }) continue // The retained file still represents this loose-mode match; do not rebind it.

        val unique = oldMatches.singleOrNull()
        val from = unique?.let(existingPath)
        val movesIt = allowRelocation && unique != null && from != null &&
            from !in sharedOldPaths && from !in claimedMissingPaths &&
            presence(from) == ScanFilePresence.MISSING &&
            unclaimedDiscoveries[title].orEmpty().count { other ->
                checkpoint()
                matchesStoredMetadata(other, unique)
            } == 1
        if (movesIt) {
            claimedMissingPaths.add(checkNotNull(from))
            writes.add(ScanIdentityWrite(entry, unique, relocates = true))
        } else {
            // Keep the old row and its links when there is no trustworthy relocation.
            writes.add(ScanIdentityWrite(entry, null))
        }
        admittedFresh.getOrPut(title) { arrayListOf() }.add(entry)
    }
    return writes
}