package com.dd3boh.outertune.lyrics

import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.LyricsEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Which document is actually rendered, not merely whether Room happens to have a row. */
enum class LyricsDocumentSource { NONE, LOCAL_FILE, STORED_TEXT, NEGATIVE_CACHE }

internal fun String?.isUsableStoredLyrics(): Boolean = !isNullOrBlank() && this != LyricsEntity.LYRICS_NOT_FOUND

/** Immutable view of one menu/editor opening. Exact Room entity is an optimistic version witness. */
internal data class LyricsMenuSnapshot(
    val mediaId: String,
    val expectedRow: LyricsEntity?,
    val displaySource: LyricsDocumentSource,
    val editorText: String,
) {
    val canDelete: Boolean get() = displaySource == LyricsDocumentSource.STORED_TEXT &&
        expectedRow?.id == mediaId && expectedRow?.lyrics.isUsableStoredLyrics()
}

internal fun makeLyricsMenuSnapshot(
    mediaId: String, expectedRow: LyricsEntity?, displaySource: LyricsDocumentSource, localText: String?,
): LyricsMenuSnapshot? {
    if (expectedRow != null && expectedRow.id != mediaId) return null
    val editorText = expectedRow?.lyrics?.takeIf { it.isUsableStoredLyrics() }
        ?: localText?.takeIf { it.isUsableStoredLyrics() }.orEmpty()
    return LyricsMenuSnapshot(mediaId, expectedRow, displaySource, editorText)
}

internal sealed interface StoredLyricsChange {
    data class Save(val raw: String) : StoredLyricsChange
    data object Delete : StoredLyricsChange
}

internal enum class StoredLyricsOutcome { SAVED, DELETED, UNCHANGED, STALE, INVALID, FAILED }
private class StaleLyricsOwner : Exception()

/**
 * The user explicitly confirms one app-stored change. Compare/read/write within Room's
 * existing transaction; the local sidecar is never a mutation target. Check the active
 * owner again after the write so a detected intervening track switch rolls it back.
 * Cancellation is not success and propagates through the transaction.
 */
internal suspend fun mutateStoredLyrics(
    database: MusicDatabase,
    snapshot: LyricsMenuSnapshot,
    change: StoredLyricsChange,
    stillCurrent: suspend () -> Boolean,
): StoredLyricsOutcome = withContext(Dispatchers.IO) {
    try {
        if (!stillCurrent()) return@withContext StoredLyricsOutcome.STALE
        database.withTransferTransaction {
            val row = lyrics(snapshot.mediaId).first()
            if (!stillCurrent() || row != snapshot.expectedRow) return@withTransferTransaction StoredLyricsOutcome.STALE
            val outcome = when (change) {
                is StoredLyricsChange.Save -> {
                    if (!change.raw.isUsableStoredLyrics()) return@withTransferTransaction StoredLyricsOutcome.INVALID
                    if (row?.lyrics == change.raw) return@withTransferTransaction StoredLyricsOutcome.UNCHANGED
                    upsert(LyricsEntity(snapshot.mediaId, change.raw))
                    StoredLyricsOutcome.SAVED
                }
                StoredLyricsChange.Delete -> {
                    if (!snapshot.canDelete || row == null) return@withTransferTransaction StoredLyricsOutcome.INVALID
                    delete(row)
                    StoredLyricsOutcome.DELETED
                }
            }
            if (!stillCurrent()) throw StaleLyricsOwner()
            outcome
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: StaleLyricsOwner) {
        StoredLyricsOutcome.STALE
    } catch (_: Exception) {
        StoredLyricsOutcome.FAILED
    }
}
