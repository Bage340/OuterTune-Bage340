package com.dd3boh.outertune.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.db.MusicDatabase
import com.dd3boh.outertune.utils.DuplicateReviewController
import com.dd3boh.outertune.utils.DuplicateReviewPresentation
import com.dd3boh.outertune.utils.loadDuplicateReviewSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Retains one read-only review for one Library settings destination, not for the whole app. */
@HiltViewModel
class DuplicateReviewViewModel @Inject constructor(database: MusicDatabase) : ViewModel() {
    private val controller = DuplicateReviewController(viewModelScope, { database.loadDuplicateReviewSnapshot() })
    internal val progress = controller.progress

    internal fun start() { controller.start() }
    internal fun cancel() = controller.cancel()
    internal fun openResults() = controller.openResults()
    internal fun dismissResults() = controller.dismissResults()
    internal fun toggleGroup(presentation: DuplicateReviewPresentation, id: String) = controller.toggleGroup(presentation, id)

    override fun onCleared() {
        controller.close()
        super.onCleared()
    }
}
