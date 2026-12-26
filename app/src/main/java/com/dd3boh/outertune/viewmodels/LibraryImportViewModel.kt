package com.dd3boh.outertune.viewmodels

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.transfer.AndroidLocalReferenceAccess
import com.dd3boh.outertune.transfer.ForeignLibraryImport
import com.dd3boh.outertune.transfer.LibraryImportChoices
import com.dd3boh.outertune.transfer.LibraryImportConsent
import com.dd3boh.outertune.transfer.LibraryImportSession
import com.dd3boh.outertune.transfer.TransferImportPreview
import com.dd3boh.outertune.transfer.TransferRepository
import com.dd3boh.outertune.transfer.detectTransferFormat
import com.dd3boh.outertune.transfer.readBoundedDocument
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
internal class LibraryImportViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    database: MusicDatabase,
) : ViewModel() {
    private val repository = TransferRepository(database, AndroidLocalReferenceAccess(context))
    private val session = LibraryImportSession(viewModelScope, repository::commitImport)
    val state = session.state

    fun requestPicker() = session.requestPicker()
    fun markPickerLaunched(ticket: Long) = session.markPickerLaunched(ticket)
    fun pickerLaunchFailed(ticket: Long) = session.pickerLaunchFailed(ticket)
    fun pickerResult(ticket: Long, uri: Uri?) {
        val load: (suspend () -> TransferImportPreview)? = if (uri == null) null else ({ readReview(uri) })
        session.pickerResult(ticket, load)
    }
    fun change(consent: LibraryImportConsent, choices: LibraryImportChoices) = session.change(consent, choices)
    fun confirm(consent: LibraryImportConsent) = session.confirm(consent)
    fun dismiss() = session.dismiss()
    fun onScreenDisposed(changingConfiguration: Boolean) = session.onScreenDisposed(changingConfiguration)

    private suspend fun readReview(uri: Uri): TransferImportPreview {
        val (bytes, name, mime) = withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val displayName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
            Triple(readBoundedDocument(resolver.openInputStream(uri)), displayName, resolver.getType(uri))
        }
        return if (ForeignLibraryImport.recognizes(bytes)) repository.prepareForeignImport(bytes, context.cacheDir)
        else repository.prepareImport(detectTransferFormat(name, mime, bytes), bytes)
    }
}
