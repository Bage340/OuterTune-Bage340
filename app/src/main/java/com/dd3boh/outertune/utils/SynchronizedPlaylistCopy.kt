package com.dd3boh.outertune.utils

import android.util.AtomicFile
import android.os.Build
import androidx.annotation.RequiresApi
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.ui.dialog.PlaylistAdditionProgress
import com.dd3boh.outertune.ui.dialog.addConfirmedPlaylistSongs
import com.dd3boh.outertune.ui.dialog.preparePlaylistAddition
import com.zionhuang.innertube.YouTube
import com.zionhuang.innertube.models.body.CreatePlaylistBody
import com.zionhuang.innertube.models.response.PlaylistAddedVideo
import com.zionhuang.innertube.pages.PlaylistPage
import com.zionhuang.innertube.utils.completed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

internal enum class SynchronizedCopyPrivacy(val apiValue: String) {
    PRIVATE(CreatePlaylistBody.PrivacyStatus.PRIVATE),
    UNLISTED(CreatePlaylistBody.PrivacyStatus.UNLISTED),
    PUBLIC(CreatePlaylistBody.PrivacyStatus.PUBLIC),
}

internal class SynchronizedCopyUnresolved : IllegalStateException("Verify the existing synchronized copy")

internal fun copyIdentityDigest(vararg values: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for (value in values) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        digest.update((bytes.size.toString() + ":").toByteArray(Charsets.US_ASCII))
        digest.update(bytes)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** App-private, excluded from backup; never stores credentials or signed URLs. */
internal class SynchronizedPlaylistCopyJournal(directory: File, sourceId: String) {
    private val file = AtomicFile(File(directory, "copy-" + copyIdentityDigest(sourceId.removePrefix("VL")) + ".json"))
    private val pending = File(file.baseFile.path + ".candidate")

    enum class Stage { CREATE_PENDING, TARGET_KNOWN, ADD_PENDING, COMPLETED }

    data class Record(
        val account: String,
        val request: String,
        val sourceOrder: String,
        val localId: String,
        val browseId: String?,
        val stage: Stage,
    )

    fun read(): Record? {
        if (pending.exists()) throw SynchronizedCopyUnresolved()
        val bytes = try {
            file.readFully()
        } catch (_: FileNotFoundException) {
            // A damaged or unreadable existing journal must not become permission for a new POST.
            if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists() ||
                File(file.baseFile.path + ".new").exists()
            ) throw SynchronizedCopyUnresolved()
            return null
        }
        try {
            val value = JSONObject(bytes.toString(Charsets.UTF_8))
            check(value.getInt("version") == 1)
            val stage = Stage.valueOf(value.getString("stage"))
            val browseId = if (value.isNull("target")) null else value.getString("target")
            check((stage == Stage.CREATE_PENDING) == (browseId == null))
            return Record(
                value.getString("account"), value.getString("request"), value.getString("sourceOrder"),
                value.getString("localId"), browseId, stage,
            )
        } catch (_: Exception) {
            throw SynchronizedCopyUnresolved()
        }
    }

    fun write(record: Record) {
        val bytes = JSONObject().put("version", 1)
            .put("account", record.account).put("request", record.request)
            .put("sourceOrder", record.sourceOrder).put("localId", record.localId)
            .put("target", record.browseId ?: JSONObject.NULL)
            .put("stage", record.stage.name).toString().toByteArray(Charsets.UTF_8)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            writeAndReplace(bytes)
        } else {
            val output = file.startWrite()
            try {
                output.write(bytes)
                file.finishWrite(output)
            } catch (failure: Exception) {
                file.failWrite(output)
                throw failure
            }
        }
        // AtomicFile.finishWrite may only log certain filesystem failures.
        check(read() == record) { "Synchronized copy journal could not be verified" }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun writeAndReplace(bytes: ByteArray) {
        // Explicit atomic replacement (same directory). File.renameTo cannot replace an
        // existing record on every supported test filesystem; never fall back to delete/move.
        val directory = checkNotNull(file.baseFile.parentFile)
        check(directory.isDirectory || directory.mkdirs()) { "Copy journal directory is unavailable" }
        check(pending.createNewFile()) { "An incomplete copy journal must be reconciled" }
        FileOutputStream(pending).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        Files.move(pending.toPath(), file.baseFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
}

internal class SynchronizedPlaylistCopyRequest(
    private val database: MusicDatabase,
    sourceId: String,
    name: String,
    private val privacy: SynchronizedCopyPrivacy,
    private val journal: SynchronizedPlaylistCopyJournal,
    private val accountTag: () -> String?,
    private val load: suspend (String) -> PlaylistPage = {
        YouTube.playlist(it).completed(MAX_LOCAL_PLAYLIST_COPY_TRACKS).getOrThrow()
    },
    private val create: suspend (String, SynchronizedCopyPrivacy) -> String = { title, value ->
        YouTube.createPlaylistWithPrivacy(title, value.apiValue)
    },
    private val append: suspend (String, List<String>) -> List<PlaylistAddedVideo> = { target, ids ->
        YouTube.addToPlaylist(target, ids).getOrThrow()
    },
) {
    private val source = sourceId.removePrefix("VL")
    private val title = name.trim()
    private val mutablePhase = MutableStateFlow(LocalPlaylistCopyPhase.IDLE)
    val phase = mutablePhase.asStateFlow()
    private val mutableProgress = MutableStateFlow<PlaylistAdditionProgress?>(null)
    val progress = mutableProgress.asStateFlow()

    init {
        require(source.isNotBlank() && source !in setOf("LM", "SE") && title.isNotBlank())
    }

    /**
     * A pending marker is read back before every first irreversible operation.
     * A lost create acknowledgement cannot be matched by title. A possibly applied
     * append can only be read back, never repeated, even after process death.
     */
    suspend fun execute(checkOnly: Boolean = false): PlaylistEntity = withContext(Dispatchers.IO) {
        playlistTargetOperations.withTarget("copy:source:" + copyIdentityDigest(source), wait = false) {
            try {
                val account = accountTag() ?: throw SynchronizedCopyUnresolved()
                val request = copyIdentityDigest(source, title, privacy.name)
                var record = journal.read()
                val saved = record
                if (saved != null && saved.account != account) throw SynchronizedCopyUnresolved()
                if (saved?.stage == SynchronizedPlaylistCopyJournal.Stage.CREATE_PENDING) throw SynchronizedCopyUnresolved()
                if (saved?.stage == SynchronizedPlaylistCopyJournal.Stage.COMPLETED &&
                    saved.request == request) {
                    verifyAccount(account)
                    val target = targetIdentity(saved)
                    val existing = database.playlistEntities().singleOrNull {
                        it.id == saved.localId && !it.isLocal && !it.isLocalBookmark &&
                            it.browseId?.removePrefix("VL") == target
                    } ?: throw SynchronizedCopyUnresolved()
                    mutablePhase.value = LocalPlaylistCopyPhase.COMPLETED
                    return@withTarget existing
                }
                if (saved != null && saved.request != request &&
                    saved.stage != SynchronizedPlaylistCopyJournal.Stage.COMPLETED) throw SynchronizedCopyUnresolved()
                if (saved?.stage == SynchronizedPlaylistCopyJournal.Stage.COMPLETED) record = null
                if (checkOnly && record == null) throw SynchronizedCopyUnresolved()
                mutablePhase.value = LocalPlaylistCopyPhase.LOADING
                val initial = checkedSnapshot(load(source), source)
                verifyAccount(account)
                val ids = initial.songs.map { it.id }
                if (ids.distinct().chunked(900).any { chunk ->
                    database.transferSongEntities(chunk).any { it.isLocal }
                }) throw SynchronizedCopyUnresolved()
                val fingerprint = copyIdentityDigest(*initial.songs.flatMap { listOf(it.id, checkNotNull(it.setVideoId)) }.toTypedArray())
                if (record != null && record.sourceOrder != fingerprint) throw SynchronizedCopyUnresolved()
                val createdNow = record == null
                if (record == null) {
                    if (checkOnly) throw SynchronizedCopyUnresolved()
                    val localId = PlaylistEntity.generatePlaylistId()
                    check(database.playlistEntities().none { it.id == localId })
                    val before = SynchronizedPlaylistCopyJournal.Record(
                        account, request, fingerprint, localId, null, SynchronizedPlaylistCopyJournal.Stage.CREATE_PENDING,
                    )
                    verifyAccount(account)
                    journal.write(before)
                    val id = unresolvedCall { create(title, privacy).removePrefix("VL") }
                    if (id.isBlank() || id == source) throw SynchronizedCopyUnresolved()
                    record = before.copy(browseId = id, stage = SynchronizedPlaylistCopyJournal.Stage.TARGET_KNOWN)
                    journal.write(record)
                    verifyAccount(account)
                }
                val current = checkNotNull(record)
                val target = targetIdentity(current)
                mutablePhase.value = LocalPlaylistCopyPhase.SAVING

                if (current.stage == SynchronizedPlaylistCopyJournal.Stage.ADD_PENDING || checkOnly) {
                    return@withTarget reconcile(current, initial, account)
                }
                val entity = playlistTargetOperations.withTarget(playlistTargetKey(target, current.localId), wait = false) {
                    if (!createdNow) {
                        val existing = checkedTarget(load(target), target)
                        if (existing.songs.isNotEmpty()) throw SynchronizedCopyUnresolved()
                    }
                    verifyAccount(account)
                    bindLocalTarget(current)
                }
                val prepared = database.preparePlaylistAddition(initial)
                check(prepared == ids)
                val pending = current.copy(stage = SynchronizedPlaylistCopyJournal.Stage.ADD_PENDING)
                verifyAccount(account)
                journal.write(pending)
                var appliedReadback: PlaylistPage? = null
                unresolvedCall {
                    database.addConfirmedPlaylistSongs(
                        entity, ids,
                        remoteAdd = { actual, chunk ->
                            verifyAccount(account)
                            check(actual == target)
                            append(actual, chunk)
                        },
                        fetchSnapshot = { actual ->
                            check(actual == target)
                            checkedOwnedReadback(actual, account).also { appliedReadback = it }
                        },
                        onProgress = { mutableProgress.value = it },
                    )
                }
                reconcile(pending, initial, account, appliedReadback)
            } finally {
                if (mutablePhase.value != LocalPlaylistCopyPhase.COMPLETED) mutablePhase.value = LocalPlaylistCopyPhase.IDLE
            }
        }
    }

    private fun verifyAccount(account: String) {
        if (accountTag() != account) throw SynchronizedCopyUnresolved()
    }

    private fun targetIdentity(record: SynchronizedPlaylistCopyJournal.Record): String =
        record.browseId?.takeIf { it.isNotBlank() && it != source } ?: throw SynchronizedCopyUnresolved()

    private fun checkedSnapshot(page: PlaylistPage, expected: String): PlaylistPage {
        val ids = page.songs.map { it.setVideoId }
        if (!page.snapshotComplete || page.songsContinuation != null || page.continuation != null ||
            page.playlist.id.removePrefix("VL") != expected || page.songs.size > MAX_LOCAL_PLAYLIST_COPY_TRACKS ||
            page.songs.any { it.id.isBlank() } || ids.any { it.isNullOrBlank() } || ids.distinct().size != ids.size
        ) throw SynchronizedCopyUnresolved()
        return page
    }

    private fun checkedTarget(page: PlaylistPage, expected: String): PlaylistPage =
        checkedSnapshot(page, expected).also { if (!it.playlist.isEditable) throw SynchronizedCopyUnresolved() }

    private suspend fun checkedOwnedReadback(target: String, account: String): PlaylistPage {
        verifyAccount(account)
        val result = unresolvedCall { checkedTarget(load(target), target) }
        verifyAccount(account)
        return result
    }

    private suspend fun bindLocalTarget(record: SynchronizedPlaylistCopyJournal.Record): PlaylistEntity =
        database.withTransferTransaction {
            currentCoroutineContext().ensureActive()
            val target = targetIdentity(record)
            val local = playlistEntities()
            if (local.any { it.id != record.localId && it.browseId?.removePrefix("VL") == target }) {
                throw SynchronizedCopyUnresolved()
            }
            val existing = local.singleOrNull { it.id == record.localId }
            if (existing != null) {
                if (existing.isLocal || existing.isLocalBookmark || !existing.isEditable ||
                    existing.browseId?.removePrefix("VL") != target
                ) throw SynchronizedCopyUnresolved()
                return@withTransferTransaction existing
            }
            PlaylistEntity(
                id = record.localId, name = title, browseId = target, isLocal = false, isEditable = true,
                bookmarkedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS),
            ).also { entity ->
                insert(entity)
                check(playlistEntities().singleOrNull { it.id == entity.id } == entity)
            }
        }

    private suspend fun reconcile(
        record: SynchronizedPlaylistCopyJournal.Record,
        sourcePage: PlaylistPage,
        account: String,
        appliedReadback: PlaylistPage? = null,
    ): PlaylistEntity {
        val target = targetIdentity(record)
        return playlistTargetOperations.withTarget(playlistTargetKey(target, record.localId), wait = false) {
            verifyAccount(account)
            val page = appliedReadback ?: checkedOwnedReadback(target, account)
            val expected = sourcePage.songs.map { it.id }
            val actual = page.songs.map { it.id }
            if (actual != expected) throw SynchronizedCopyUnresolved()
            val entity = bindLocalTarget(record)
            if (appliedReadback != null) {
                val maps = database.transferPlaylistSongs(entity.id).map { it.map }
                if (maps.map { it.songId } != expected ||
                    maps.map { it.setVideoId } != page.songs.map { it.setVideoId }
                ) throw SynchronizedCopyUnresolved()
            } else if (!database.replaceSyncedPlaylist(entity.id, page)) {
                throw SynchronizedCopyUnresolved()
            }
            verifyAccount(account)
            journal.write(record.copy(stage = SynchronizedPlaylistCopyJournal.Stage.COMPLETED))
            mutablePhase.value = LocalPlaylistCopyPhase.COMPLETED
            entity
        }
    }

    private suspend fun <T> unresolvedCall(action: suspend () -> T): T = try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        throw SynchronizedCopyUnresolved()
    }
}
